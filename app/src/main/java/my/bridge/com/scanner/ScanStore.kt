package my.bridge.com.scanner

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.InstanceCreator
import com.google.gson.annotations.SerializedName
import timber.log.Timber
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 快递扫码本地存储（v0.3.021 起：服务端权威 + 本地缓存 + 多端同步）。
 *
 * 定位变化：从「v1 纯本地闭环」升级为「本地缓存」——服务端（scan_store）是唯一权威，
 * 本对象只负责本地读写 + 合并远端增量 + 记录待上行墓碑。同步动作由 [ScanSyncClient]
 * 触发（本地变更 → 回调 → 上报；广播/进页 → 拉取 → mergeIncremental）。
 *
 * 关键机制：
 * - 会话一等键 = UUID（id）；date 仅作日期分组与「今日会话」判定；
 * - 记录一等键 = **全局 UUID 字符串**（v0.3.021 由 Long 改造，跨设备唯一）；
 * - 每个实体带 [updatedAt]（LWW 依据），本地每次修改都会刷新；
 * - **墓碑队列**：删除会话/记录 → 记入 tombstone，随下次 sync 上报（deleted=true），
 *   上报成功（[markSynced]）后清空；
 * - **增量合并** [mergeIncremental]：把服务端快照（平铺 sessions + records）按 id + LWW
 *   合并进本地缓存，墓碑移除对应实体，随后 [rebuildSeen] 重建全局已见集合；
 * - **迁移** [normalizeForMigration]：旧档 Long id 记录重生成 UUID + 同日多会话按 date
 *   合并（用户拍板），迁移后进入「服务端权威」模式。
 */
object ScanStore {

    private const val TAG = "快递扫码"
    private const val MAX_SEEN = 50_000

    /** 标准 UUID 格式（8-4-4-4-12），用于迁移时识别「已是全局 UUID」的记录 id。 */
    private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /** 判重结果。 */
    sealed class Decision {
        /** 通过，可入库。 */
        data object Accept : Decision()

        /** 重复且被忽略（附提示文案）。 */
        data class Duplicate(val reason: String) : Decision()

        /** 重复且策略要求询问用户（由 UI 弹窗，用户接受后 forceAdd）。 */
        data object Ask : Decision()
    }

    /** 单条记录墓碑（删除意图，待上行）。 */
    private data class RecordTombstone(
        @SerializedName("sessionId") val sessionId: String,
        @SerializedName("deletedAt") val deletedAt: Long,
    )

    /** Gson 持久化根对象。 */
    private data class PersistedData(
        @SerializedName("sessions") val sessions: List<ScanSession> = emptyList(),
        /** 全局已见值：value → 首见日期（yyyy-MM-dd）。 */
        @SerializedName("seen") val seen: Map<String, String> = emptyMap(),
        /** 待上行会话墓碑：session_id → deletedAt。 */
        @SerializedName("tombstoneSessions") val tombstoneSessions: Map<String, Long> = emptyMap(),
        /** 待上行记录墓碑：record_id → {sessionId, deletedAt}。 */
        @SerializedName("tombstoneRecords") val tombstoneRecords: Map<String, RecordTombstone> = emptyMap(),
        /** 已同步到的服务端全局 rev。 */
        @SerializedName("rev") val rev: Long = 0L,
        /** 是否已完成存量迁移。 */
        @SerializedName("migrated") val migrated: Boolean = false,
    )

    private val gson = GsonBuilder()
        // v0.3.022 修复线上启动崩溃：Gson 反序列化 Kotlin data class 时用 Unsafe 绕过构造器，
        // 旧档缺失的新增字段（uploadState/result/receiver/town）会变成 null，后续 ScanRecord.copy
        // 非空校验抛 NPE。注册 InstanceCreator 让 Gson 先走构造器拿到默认值，再按 JSON 逐字段覆盖，
        // 缺失字段即保持默认值（非 null），从根上杜绝 null 穿透。
        .registerTypeAdapter(ScanRecord::class.java, InstanceCreator<ScanRecord> {
            ScanRecord(id = "", value = "", format = "", timestamp = 0L)
        })
        .registerTypeAdapter(ScanSession::class.java, InstanceCreator<ScanSession> {
            ScanSession(id = null, date = "", name = "", createdAt = 0L, records = emptyList())
        })
        .create()
    private val saveExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "scan-store") }
    private val lock = Any()

    /** 本地变更回调（由 ScanSyncClient 注册，收到后触发节流上报）。 */
    @Volatile
    var onLocalChange: ((Context) -> Unit)? = null

    private var loaded = false
    private var sessions: List<ScanSession> = emptyList()
    private var seen: Map<String, String> = emptyMap()

    /** 待上行会话墓碑。 */
    private var tombstoneSessions: MutableMap<String, Long> = mutableMapOf()

    /** 待上行记录墓碑。 */
    private var tombstoneRecords: MutableMap<String, RecordTombstone> = mutableMapOf()

    /** 已同步到的服务端全局 rev。 */
    private var localRev: Long = 0L

    /** 是否已完成存量迁移。 */
    private var migrated: Boolean = false

    private fun file(context: Context): File =
        File(context.applicationContext.filesDir, "scan/scan_sessions.json")

    fun ensureLoaded(context: Context) {
        synchronized(lock) {
            if (loaded) return
            try {
                val f = file(context)
                if (f.exists()) {
                    val data = gson.fromJson(f.readText(), PersistedData::class.java)
                    // 逐条 sanitize（v0.3.022 崩溃后加固）：Gson 反序列化 Kotlin data class 用
                    // Unsafe 绕过构造器，旧档里「显式为 null」的字段（date/records 等）仍会穿透成
                    // null，后续 copy/排序/records.size 会 NPE。这里对每条会话单独容错——
                    // 坏条丢弃、好条保留，绝不让任何一条坏数据拖垮整档、更不能崩启动。
                    sessions = (data?.sessions ?: emptyList()).mapNotNull { s ->
                        runCatching {
                            val d = s.date.ifBlank { todayKey() }
                            val rid = if (s.id.isNullOrBlank()) d else s.id
                            // records 若实为 null（Unsafe 穿透），copy 的非空参数校验会抛 → 该条丢弃
                            s.copy(id = rid, date = d, records = s.records)
                        }.getOrNull()
                    }
                    seen = (data?.seen ?: emptyMap()).filterKeys { it.isNotBlank() }
                    tombstoneSessions = (data?.tombstoneSessions ?: emptyMap()).toMutableMap()
                    tombstoneRecords = (data?.tombstoneRecords ?: emptyMap()).toMutableMap()
                    localRev = data?.rev ?: 0L
                    migrated = data?.migrated ?: false
                }
            } catch (e: Exception) {
                // 整档解析失败（JSON 损坏 / 结构剧变）：回退空数据，绝不崩溃；原档保留在磁盘，
                // 下次 persistAsync 写正常数据时覆盖。宁可丢显示、不可崩进程。
                Timber.tag(TAG).e(e, "读取扫码存档失败，回退空数据（原档保留在磁盘）")
                sessions = emptyList()
                seen = emptyMap()
                tombstoneSessions = mutableMapOf()
                tombstoneRecords = mutableMapOf()
                localRev = 0L
                migrated = false
            }
            loaded = true
            runCatching { publish() }.onFailure { Timber.tag(TAG).e(it, "发布扫码状态失败") }
        }
    }

    // ------------------------------------------------------------------
    // 日期与会话（v0.1.95：会话自由增删改，id 为一等键）
    // ------------------------------------------------------------------

    // v0.3.022 加固：SimpleDateFormat 非线程安全，todayKey 会被 UI 重组（主线程）与
    // ScanStore 后台线程并发调用，共享实例 format 可能抛 ArrayIndexOutOfBoundsException。
    // 用既有 lock 串行化（synchronized 可重入，且 todayKey 调用频率低，开销可忽略）。
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** 今天的一等键（yyyy-MM-dd）。 */
    fun todayKey(): String = synchronized(lock) { dateFmt.format(Date()) }

    /** 会话默认名：「10月30日」（v0.1.95 起：创建弹窗默认文本，可编辑，不带「出库单」后缀）。 */
    fun defaultName(date: String): String = runCatching {
        val parts = date.split("-")
        "${parts[1].toInt()}月${parts[2].toInt()}日"
    }.getOrDefault(date)

    /** 今日会话列表（可能多个，按创建时间倒序，最新在前）。 */
    fun todaySessions(): List<ScanSession> = synchronized(lock) {
        sessions.filter { it.date == todayKey() }.sortedByDescending { it.createdAt }
    }

    /** 今日最新会话（不存在返回 null，不自动创建；自动创建只在落库时刻发生）。 */
    fun todaySession(): ScanSession? = todaySessions().firstOrNull()

    fun sessionById(id: String): ScanSession? = synchronized(lock) {
        sessions.find { it.key == id }
    }

    /**
     * 创建会话（跨天提示 / 会话管理页「新建」入口）。
     * @param date 创建日期，默认今天（历史补录场景可传过去日期）。
     */
    fun createSession(context: Context, name: String, date: String = todayKey()): ScanSession = synchronized(lock) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        val created = ScanSession(
            id = java.util.UUID.randomUUID().toString(),
            date = date,
            name = name.ifBlank { defaultName(date) },
            createdAt = now,
            records = emptyList(),
            updatedAt = now,
        )
        sessions = sessions + created
        Timber.tag(TAG).i("创建会话 %s（%s）", created.name, date)
        persistAsync(context)
        publish()
        notifyChange(context)
        created
    }

    /** 重命名会话。 */
    fun renameSession(context: Context, id: String, newName: String) = synchronized(lock) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return@synchronized
        val now = System.currentTimeMillis()
        sessions = sessions.map { if (it.key == id) it.copy(name = trimmed, updatedAt = now) else it }
        persistAsync(context)
        publish()
        notifyChange(context)
    }

    /** 删除会话（按 id），其全部记录一并打墓碑，并按剩余记录重建全局已见集合。 */
    fun deleteSessionById(context: Context, id: String) = synchronized(lock) {
        val target = sessions.find { it.key == id } ?: return@synchronized
        val now = System.currentTimeMillis()
        tombstoneSessions[id] = now
        target.records.forEach { tombstoneRecords[it.id] = RecordTombstone(id, now) }
        sessions = sessions.filter { it.key != id }
        rebuildSeen()
        persistAsync(context)
        publish()
        notifyChange(context)
        Timber.tag(TAG).i("删除会话 %s", id)
    }

    // ------------------------------------------------------------------
    // 判重与入库
    // ------------------------------------------------------------------

    /**
     * 判重评估（按当前去重策略）。
     * @param lastValue 今日会话最后一条记录的值（相邻去重用），无记录传 null。
     */
    fun evaluate(context: Context, value: String, lastValue: String?): Decision {
        val strategy = ScanPrefs.dedup(context)
        val today = todaySession()
        val inToday = today?.records?.any { it.value == value } ?: false
        val seenDate = seen[value]
        return when (strategy) {
            DedupStrategy.ADJACENT ->
                if (value == lastValue) Decision.Duplicate("重复单号已忽略（相邻去重）") else Decision.Accept
            DedupStrategy.ASK ->
                if (inToday || seenDate != null) Decision.Ask else Decision.Accept
            DedupStrategy.ALWAYS_ACCEPT -> Decision.Accept
            DedupStrategy.SESSION_ALL ->
                if (inToday) Decision.Duplicate("重复单号已忽略（今日会话内已存在）") else Decision.Accept
            DedupStrategy.GLOBAL_ALL ->
                when {
                    inToday -> Decision.Duplicate("重复单号已忽略（今日会话内已存在）")
                    seenDate != null -> Decision.Duplicate("该单号 $seenDate 已扫过（全局去重）")
                    else -> Decision.Accept
                }
        }
    }

    /**
     * 入库：自动落「今日最新会话」（跨天 0 点分界自动切单），写全局已见集合，异步持久化。
     * 今日无会话时自动创建（默认名「10月30日」）。记录 id = 全局 UUID。
     * @param force true = 用户在「询问」弹窗点了接受。
     */
    fun addRecord(
        context: Context,
        value: String,
        format: String,
        manual: Boolean = false,
        force: Boolean = false,
    ): ScanRecord? = synchronized(lock) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        val today = todayKey()
        val session = sessions.filter { it.date == today }.maxByOrNull { it.createdAt } ?: run {
            val created = ScanSession(
                id = java.util.UUID.randomUUID().toString(),
                date = today,
                name = defaultName(today),
                createdAt = now,
                records = emptyList(),
                updatedAt = now,
            )
            sessions = sessions + created
            created
        }
        // 库内并发/重复防御：非 force 时同会话内不允许完全相同的值重复入库
        if (!force && session.records.any { it.value == value }) {
            Timber.tag(TAG).i("入库防御：重复值 %s 已存在，跳过", value)
            return@synchronized null
        }
        val record = ScanRecord(
            id = java.util.UUID.randomUUID().toString(),
            value = value,
            format = format,
            timestamp = now,
            manual = manual,
            uploadState = UploadState.PENDING,
            updatedAt = now,
        )
        sessions = sessions.map {
            if (it.key == session.key) it.copy(records = it.records + record, updatedAt = now) else it
        }
        seen = seen + (value to today)
        if (seen.size > MAX_SEEN) {
            // 按首见日期裁掉最旧的一部分
            val drop = seen.entries.sortedBy { it.value }.take(seen.size - MAX_SEEN).map { it.key }.toSet()
            seen = seen.filterKeys { it !in drop }
        }
        persistAsync(context)
        publish()
        notifyChange(context)
        Timber.tag(TAG).i("入库 %s (%s) 今日第 %d 条", value, format, session.records.size + 1)
        record
    }

    /** 清空指定会话的记录（保留会话本身），每条记录打墓碑，并按剩余记录重建全局已见集合。 */
    fun clearSession(context: Context, id: String) = synchronized(lock) {
        val target = sessions.find { it.key == id } ?: return@synchronized
        val now = System.currentTimeMillis()
        target.records.forEach { tombstoneRecords[it.id] = RecordTombstone(id, now) }
        sessions = sessions.map { if (it.key == id) it.copy(records = emptyList(), updatedAt = now) else it }
        rebuildSeen()
        persistAsync(context)
        publish()
        notifyChange(context)
        Timber.tag(TAG).i("清空会话 %s", id)
    }

    /** 修改单条记录的单号（记录级编辑），同步全局已见集合。 */
    fun updateRecord(context: Context, sessionId: String, recordId: String, newValue: String) = synchronized(lock) {
        val trimmed = newValue.trim()
        if (trimmed.isEmpty()) return@synchronized
        val now = System.currentTimeMillis()
        sessions = sessions.map { s ->
            if (s.key != sessionId) s
            else s.copy(
                records = s.records.map { if (it.id == recordId) it.copy(value = trimmed, updatedAt = now) else it },
                updatedAt = now,
            )
        }
        rebuildSeen()
        persistAsync(context)
        publish()
        notifyChange(context)
        Timber.tag(TAG).i("编辑记录 %s → %s", recordId, trimmed)
    }

    /** 删除单条记录（打墓碑），并按剩余记录重建全局已见集合。 */
    fun deleteRecord(context: Context, sessionId: String, recordId: String) = synchronized(lock) {
        val now = System.currentTimeMillis()
        tombstoneRecords[recordId] = RecordTombstone(sessionId, now)
        sessions = sessions.map { s ->
            if (s.key != sessionId) s
            else s.copy(records = s.records.filter { it.id != recordId }, updatedAt = now)
        }
        rebuildSeen()
        persistAsync(context)
        publish()
        notifyChange(context)
        Timber.tag(TAG).i("删除记录 %s", recordId)
    }

    /** 回写一条记录的上传状态与回执结果（上传回执 → 本地 → 触发同步广播给其他设备）。 */
    fun writeReceipt(
        context: Context,
        recordId: String,
        uploadState: String,
        result: String,
        receiver: String,
        town: String,
    ) = synchronized(lock) {
        val now = System.currentTimeMillis()
        var hit = false
        sessions = sessions.map { s ->
            val idx = s.records.indexOfFirst { it.id == recordId }
            if (idx < 0) s
            else {
                hit = true
                s.copy(
                    records = s.records.toMutableList().also {
                        it[idx] = it[idx].copy(
                            uploadState = uploadState,
                            result = result,
                            receiver = receiver,
                            town = town,
                            updatedAt = now,
                        )
                    },
                    updatedAt = now,
                )
            }
        }
        if (!hit) return@synchronized
        persistAsync(context)
        publish()
        notifyChange(context)
        Timber.tag(TAG).i("回写回执 %s → %s", recordId, uploadState)
    }

    /** 标记一条记录上传失败（待重传）。 */
    fun markUploadFailed(context: Context, recordId: String) = synchronized(lock) {
        val now = System.currentTimeMillis()
        var hit = false
        sessions = sessions.map { s ->
            val idx = s.records.indexOfFirst { it.id == recordId }
            if (idx < 0) s
            else {
                hit = true
                s.copy(
                    records = s.records.toMutableList().also {
                        it[idx] = it[idx].copy(uploadState = UploadState.FAILED, updatedAt = now)
                    },
                    updatedAt = now,
                )
            }
        }
        if (!hit) return@synchronized
        persistAsync(context)
        publish()
        notifyChange(context)
    }

    /** 按剩余会话记录重建全局已见集合（清空/删除后保证一致）。 */
    private fun rebuildSeen() {
        seen = sessions.flatMap { s -> s.records.map { it.value to s.date } }.toMap()
    }

    // ------------------------------------------------------------------
    // 多端同步（服务端权威）
    // ------------------------------------------------------------------

    /** 已同步到的服务端全局 rev。 */
    fun localRev(): Long = synchronized(lock) { localRev }

    /** 是否已完成存量迁移。 */
    fun isMigrated(): Boolean = synchronized(lock) { migrated }

    /** 标记迁移完成（push 成功后由 ScanSyncClient 调用）。 */
    fun markMigrated(context: Context) = synchronized(lock) {
        migrated = true
        persistAsync(context)
    }

    /**
     * 合并服务端增量快照（平铺 sessions + records，records 每项附 sessionId）。
     * 按 id + LWW 合并；deleted=true 的会话/记录从本地移除；随后重建已见集合、更新 rev。
     */
    fun mergeIncremental(
        context: Context,
        incomingSessions: List<ScanSession>,
        incomingRecords: List<Pair<String, ScanRecord>>,
        rev: Long,
    ) = synchronized(lock) {
        ensureLoaded(context)

        // 1. 删除的会话 id 集合
        val deletedSessionIds = incomingSessions.filter { it.deleted }.map { it.key }.toSet()
        // 2. 存活的 incoming 会话
        val incomingSessionByKey = incomingSessions.filter { !it.deleted }.associateBy { it.key }

        // 3. 应用会话层：移除删除的；upsert 存活的（元数据 LWW，records 走平铺合并）
        var next = sessions.filter { it.key !in deletedSessionIds }
        for ((key, inc) in incomingSessionByKey) {
            val existing = next.find { it.key == key }
            next = if (existing == null) {
                next + inc.copy(records = emptyList())
            } else if (inc.updatedAt > existing.updatedAt) {
                next.map { if (it.key == key) inc.copy(records = existing.records) else it }
            } else {
                next
            }
        }

        // 4. 记录墓碑：按 sessionId 归组，从对应会话移除
        val deletedRecordIdsBySession = mutableMapOf<String, MutableSet<String>>()
        incomingRecords.forEach { (sid, rec) ->
            if (rec.deleted) deletedRecordIdsBySession.getOrPut(sid) { mutableSetOf() }.add(rec.id)
        }
        if (deletedRecordIdsBySession.isNotEmpty()) {
            next = next.map { s ->
                val delIds = deletedRecordIdsBySession[s.key] ?: return@map s
                s.copy(records = s.records.filter { it.id !in delIds })
            }
        }

        // 5. 存活记录：按 sessionId 归组，按 id + LWW upsert
        val liveBySession = incomingRecords.filter { !it.second.deleted }.groupBy { it.first }
        if (liveBySession.isNotEmpty()) {
            next = next.map { s ->
                val live = liveBySession[s.key] ?: return@map s
                var recs = s.records
                for ((_, inc) in live) {
                    val idx = recs.indexOfFirst { it.id == inc.id }
                    if (idx < 0) {
                        recs = recs + inc
                    } else if (inc.updatedAt > recs[idx].updatedAt) {
                        recs = recs.toMutableList().also { it[idx] = inc }
                    }
                }
                s.copy(records = recs)
            }
        }

        sessions = next
        localRev = rev
        rebuildSeen()
        persistAsync(context)
        publish()
    }

    /**
     * 存量迁移归一化（一次性）：按 date 合并同日多会话（取 createdAt 最小为主），
     * 每条记录重生成全局 UUID（丢弃旧 Long id），返回合并后的会话列表。
     * 注意：只改本地缓存并落盘，不触发网络。
     */
    fun normalizeForMigration(context: Context): List<ScanSession> = synchronized(lock) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        val merged = sessions.groupBy { it.date }.map { (date, list) ->
            val primary = list.minByOrNull { it.createdAt } ?: return@map null
            val allRecords = list.flatMap { it.records }.sortedBy { it.timestamp }
                .map {
                    // 旧档 Long id（数字字符串）→ 重生成全局 UUID；已是 UUID（服务端已迁）→ 保留
                    if (UUID_REGEX.matches(it.id)) it
                    else it.copy(id = java.util.UUID.randomUUID().toString(), updatedAt = it.timestamp)
                }
            primary.copy(records = allRecords, updatedAt = now)
        }.filterNotNull().sortedByDescending { it.date }
        sessions = merged
        rebuildSeen()
        persistAsync(context)
        publish()
        merged
    }

    /** 构建待同步载荷：全量存活会话（内嵌其记录墓碑）+ 会话墓碑（内嵌其记录墓碑）。 */
    fun buildSyncPayload(): List<ScanSession> = synchronized(lock) {
        val out = mutableListOf<ScanSession>()
        fun recordTombstonesOf(sid: String): List<ScanRecord> =
            tombstoneRecords.filterValues { it.sessionId == sid }.map { (rid, t) ->
                ScanRecord(id = rid, value = "", format = "", timestamp = t.deletedAt, updatedAt = t.deletedAt, deleted = true)
            }
        // 1. 存活会话
        for (s in sessions) {
            out += s.copy(records = s.records + recordTombstonesOf(s.key))
        }
        // 2. 会话墓碑
        for ((sid, deletedAt) in tombstoneSessions) {
            out += ScanSession(
                id = sid, date = "", name = "", createdAt = 0L,
                updatedAt = deletedAt, deleted = true, records = recordTombstonesOf(sid),
            )
        }
        out
    }

    /** 同步上报成功：清空待上行墓碑（服务端已 deleted=1，后续 pull 会同步给其他设备）。 */
    fun markSynced(context: Context) = synchronized(lock) {
        if (tombstoneSessions.isEmpty() && tombstoneRecords.isEmpty()) return@synchronized
        tombstoneSessions = mutableMapOf()
        tombstoneRecords = mutableMapOf()
        persistAsync(context)
    }

    // ------------------------------------------------------------------
    // CSV 导出（照参考项目 ScanModel.ToCSV 语义：单号,码制,时间,来源）
    // ------------------------------------------------------------------

    fun exportCsv(context: Context, id: String): String? = synchronized(lock) {
        ensureLoaded(context)
        val session = sessions.find { it.key == id } ?: return null
        if (session.records.isEmpty()) return null
        val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        buildString {
            append("单号,码制,时间,来源\n")
            session.records.forEach { r ->
                val value = csvEscape(r.value)
                val source = if (r.manual) "手动输入" else "扫码"
                append("$value,${r.format},${timeFmt.format(Date(r.timestamp))},$source\n")
            }
        }
    }

    private fun csvEscape(v: String): String =
        if (v.contains(',') || v.contains('"') || v.contains('\n'))
            "\"${v.replace("\"", "\"\"")}\"" else v

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private fun notifyChange(context: Context) {
        onLocalChange?.invoke(context)
    }

    private fun persistAsync(context: Context) {
        val data = PersistedData(sessions, seen, tombstoneSessions, tombstoneRecords, localRev, migrated)
        val target = file(context)
        saveExecutor.execute {
            runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, target.name + ".tmp")
                tmp.writeText(gson.toJson(data))
                if (!tmp.renameTo(target)) {
                    target.writeText(gson.toJson(data))
                    tmp.delete()
                }
            }.onFailure { Timber.tag(TAG).e(it, "扫码存档写入失败") }
        }
    }

    private fun publish() {
        ScanState.replace(sessions, seen.size)
    }
}
