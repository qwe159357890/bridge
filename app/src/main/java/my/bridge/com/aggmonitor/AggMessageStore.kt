package my.bridge.com.aggmonitor

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 聚合监控告警消息本地存储（SQLite，移植参考项目 client/messages_store.py）。
 *
 * 设计目标（用户定案）：
 * - 消息时间不可变：本地全量持久化后刷新只做增量拉取；
 * - 锚点独立存 (msg_id, start_ts)，只在一次完整拉取自然结束时更新；
 * - 缩略图失败台账独立存 thumb_fail，供预热器与「管理清理」联动；
 * - 清理消息时必须同步修复锚点，防止被删消息在下一轮增量中复活。
 *
 * 表结构：
 * - msgs(platform, device_id, msg_id, start_ts, data TEXT)，data 为完整消息 JSON；
 * - anchor(platform, device_id, msg_id, start_ts)，每设备完整拉取锚点；
 * - thumb_fail(cache_name PRIMARY KEY, tries, last)，缩略图失败台账。
 *
 * 所有方法均为同步阻塞调用，调用方必须放在 IO 线程执行。
 */
object AggMessageStore {

    private const val DB_NAME = "agg_monitor_messages.db"
    private const val DB_VERSION = 2

    /** 全局串行锁：与参考项目 _LOCK 同义，避免多线程读写交错。 */
    private val lock = Any()

    /** 单例 SQLiteOpenHelper（applicationContext 避免泄漏）。 */
    private var helper: Helper? = null

    /** 内部：台账清理命中的消息行。 */
    private data class Hit(val platform: String, val deviceId: String, val msgId: String, val name: String)

    /** 轻量 SQLiteOpenHelper：版本 2 为完整 JSON + 锚点 msg_id + 失败台账结构。 */
    private class Helper(context: Context) : SQLiteOpenHelper(
        context.applicationContext, DB_NAME, null, DB_VERSION
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            createSchema(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // 版本 1 仅存极简列且锚点只有 last_ts（会漏接断层），直接重建由增量重新拉取补齐
            db.execSQL("DROP TABLE IF EXISTS messages")
            db.execSQL("DROP TABLE IF EXISTS anchors")
            createSchema(db)
        }
    }

    /** 创建全部表与索引。 */
    private fun createSchema(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS msgs (" +
                "platform TEXT NOT NULL, device_id TEXT NOT NULL, msg_id TEXT NOT NULL, " +
                "start_ts INTEGER NOT NULL DEFAULT 0, data TEXT NOT NULL, " +
                "PRIMARY KEY (platform, device_id, msg_id))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS anchor (" +
                "platform TEXT NOT NULL, device_id TEXT NOT NULL, " +
                "msg_id TEXT NOT NULL DEFAULT '', start_ts INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY (platform, device_id))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS thumb_fail (" +
                "cache_name TEXT PRIMARY KEY, tries INTEGER NOT NULL DEFAULT 0, " +
                "last REAL NOT NULL DEFAULT 0)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_msgs_dev_ts " +
                "ON msgs(platform, device_id, start_ts DESC)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_msgs_ts ON msgs(start_ts DESC)")
    }

    /** 取单例数据库句柄（首次访问时建库/升级）。 */
    private fun db(context: Context): SQLiteDatabase {
        val app = context.applicationContext
        val h = helper ?: synchronized(lock) {
            helper ?: Helper(app).also { helper = it }
        }
        return h.writableDatabase
    }

    /** 由消息派生缓存名（与预热器、消息页、台账三处严格同构）。 */
    fun cacheName(msg: AggMessage): String = cacheNameFromMsgId(
        msgId = msg.msgId,
        fallback = "${msg.deviceId}:${msg.tag}:${msg.startTs}",
    )

    /** 仅按 msg_id 派生缓存名（无 msg_id 时回退）。 */
    fun cacheName(msgId: String, fallback: String = ""): String =
        cacheNameFromMsgId(msgId, fallback)

    /** 内部：非字母数字与 ._- 的字符统一替换为下划线（对齐 Python isalnum 规则）。 */
    private fun cacheNameFromMsgId(msgId: String, fallback: String = ""): String {
        val raw = msgId.ifBlank { fallback }
        return buildString {
            for (c in raw) {
                append(if (c.isLetterOrDigit() || c in "._-") c else '_')
            }
        }
    }

    /** 幂等写入一批消息（按 msg_id 去重），返回实际新增条数。 */
    fun addItems(context: Context, platform: AggPlatform, deviceId: String, items: List<AggMessage>): Int {
        if (items.isEmpty()) return 0
        val did = deviceId.ifBlank { items.first().deviceId }
        var added = 0
        synchronized(lock) {
            val d = db(context)
            d.beginTransaction()
            try {
                for (m in items) {
                    if (m.msgId.isBlank()) continue
                    val cv = ContentValues().apply {
                        put("platform", platform.id)
                        put("device_id", did)
                        put("msg_id", m.msgId)
                        put("start_ts", m.startTs)
                        put("data", m.toJson())
                    }
                    val rowId = d.insertWithOnConflict("msgs", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                    if (rowId != -1L) added++
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
        return added
    }

    /** 某平台下已缓存消息的设备 ID 列表（按字母序）。 */
    fun getDevices(context: Context, platform: AggPlatform): List<String> {
        val out = mutableListOf<String>()
        synchronized(lock) {
            db(context).rawQuery(
                "SELECT DISTINCT device_id FROM msgs WHERE platform=? ORDER BY device_id",
                arrayOf(platform.id),
            ).use { c ->
                while (c.moveToNext()) out.add(c.getString(0))
            }
        }
        return out
    }

    /** 某平台某设备全部缓存消息（按时间倒序）。 */
    fun getItems(context: Context, platform: AggPlatform, deviceId: String): List<AggMessage> {
        val out = mutableListOf<AggMessage>()
        synchronized(lock) {
            db(context).rawQuery(
                "SELECT msg_id, start_ts, data FROM msgs WHERE platform=? AND device_id=? " +
                    "ORDER BY start_ts DESC",
                arrayOf(platform.id, deviceId),
            ).use { c ->
                while (c.moveToNext()) {
                    val msgId = c.getString(0)
                    val ts = c.getLong(1)
                    val parsed = AggMessage.fromJson(platform, deviceId, msgId, ts, c.getString(2))
                    if (parsed != null) out.add(parsed)
                }
            }
        }
        return out
    }

    /** 读取全部平台全部设备的本地消息（按时间倒序，消息页本地先行加载用）。 */
    fun loadAllMessages(context: Context): List<AggMessage> {
        val out = mutableListOf<AggMessage>()
        synchronized(lock) {
            db(context).rawQuery(
                "SELECT platform, device_id, msg_id, start_ts, data FROM msgs ORDER BY start_ts DESC",
                null,
            ).use { c ->
                while (c.moveToNext()) {
                    val platform = AggPlatform.fromId(c.getString(0)) ?: continue
                    val did = c.getString(1)
                    val msgId = c.getString(2)
                    val ts = c.getLong(3)
                    val parsed = AggMessage.fromJson(platform, did, msgId, ts, c.getString(4))
                    if (parsed != null) out.add(parsed)
                }
            }
        }
        return out
    }

    /** 读取某设备完整拉取锚点 (msg_id, start_ts)；从未拉取返回 null。 */
    fun getLastMsg(context: Context, platform: AggPlatform, deviceId: String): Pair<String, Long>? {
        synchronized(lock) {
            db(context).rawQuery(
                "SELECT msg_id, start_ts FROM anchor WHERE platform=? AND device_id=?",
                arrayOf(platform.id, deviceId),
            ).use { c ->
                if (c.moveToFirst()) return c.getString(0) to c.getLong(1)
            }
        }
        return null
    }

    /** 读取某设备锚点时间（无记录返回 0）。 */
    fun lastTs(context: Context, platform: AggPlatform, deviceId: String): Long =
        getLastMsg(context, platform, deviceId)?.second ?: 0L

    /** 更新某设备完整拉取锚点（只在一次完整拉取自然结束时调用）。 */
    fun setLastComplete(
        context: Context,
        platform: AggPlatform,
        deviceId: String,
        msgId: String,
        startTs: Long,
    ) {
        synchronized(lock) {
            val cv = ContentValues().apply {
                put("platform", platform.id)
                put("device_id", deviceId)
                put("msg_id", msgId)
                put("start_ts", startTs)
            }
            db(context).insertWithOnConflict("anchor", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** 原位合并某条消息的 JSON 字段（媒体重签等时效字段用），返回是否命中。 */
    fun updateItem(
        context: Context,
        platform: AggPlatform,
        deviceId: String,
        msgId: String,
        patch: Map<String, String>,
    ): Boolean = synchronized(lock) {
        if (patch.isEmpty()) return@synchronized false
        val d = db(context)
        var raw: String? = null
        d.rawQuery(
            "SELECT data FROM msgs WHERE platform=? AND device_id=? AND msg_id=?",
            arrayOf(platform.id, deviceId, msgId),
        ).use { c -> if (c.moveToFirst()) raw = c.getString(0) }
        val text = raw ?: return@synchronized false
        val json = runCatching { org.json.JSONObject(text) }.getOrNull() ?: return@synchronized false
        patch.forEach { (k, v) -> json.put(k, v) }
        val cv = ContentValues().apply { put("data", json.toString()) }
        d.update(
            "msgs", cv, "platform=? AND device_id=? AND msg_id=?",
            arrayOf(platform.id, deviceId, msgId),
        ) > 0
    }

    /** 删除某条消息行（错位自愈迁移用）。 */
    fun deleteItem(context: Context, platform: AggPlatform, deviceId: String, msgId: String): Boolean =
        synchronized(lock) {
            db(context).delete(
                "msgs", "platform=? AND device_id=? AND msg_id=?",
                arrayOf(platform.id, deviceId, msgId),
            ) > 0
        }

    // ---- 缩略图失败台账 ----

    /** 失败台账记一笔：tries 为 null 时累计 +1，否则取旧值与指定值的较大者。 */
    fun thumbFailRecord(context: Context, cacheName: String, tries: Int? = null) {
        synchronized(lock) {
            val d = db(context)
            val now = System.currentTimeMillis() / 1000.0
            val old = thumbFailTriesLocked(d, cacheName)
            val next = if (tries == null) old + 1 else maxOf(old, tries)
            val cv = ContentValues().apply {
                put("cache_name", cacheName)
                put("tries", next)
                put("last", now)
            }
            d.insertWithOnConflict("thumb_fail", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** 查询某图累计失败次数（无记录返回 0）。 */
    fun thumbFailTries(context: Context, cacheName: String): Int = synchronized(lock) {
        thumbFailTriesLocked(db(context), cacheName)
    }

    /** 内部：台账查询失败次数（调用方已持锁）。 */
    private fun thumbFailTriesLocked(d: SQLiteDatabase, cacheName: String): Int =
        d.rawQuery("SELECT tries FROM thumb_fail WHERE cache_name=?", arrayOf(cacheName)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    /** 从台账摘除该图（手动重试成功/手动重下时调用）。 */
    fun thumbFailClear(context: Context, cacheName: String) {
        synchronized(lock) {
            db(context).delete("thumb_fail", "cache_name=?", arrayOf(cacheName))
        }
    }

    /** 取台账缓存名列表（按最少失败次数过滤：1=任意失败过，3=已定论无图）。 */
    fun thumbFailNames(context: Context, minTries: Int): List<String> {
        val out = mutableListOf<String>()
        synchronized(lock) {
            db(context).rawQuery(
                "SELECT cache_name FROM thumb_fail WHERE tries >= ?",
                arrayOf(minTries.toString()),
            ).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        }
        return out
    }

    /** 台账记录总数（按最少失败次数过滤）。 */
    fun thumbFailCount(context: Context, minTries: Int): Int = synchronized(lock) {
        db(context).rawQuery(
            "SELECT COUNT(*) FROM thumb_fail WHERE tries >= ?",
            arrayOf(minTries.toString()),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    /** 清理台账超龄记录（对齐消息保留期），返回删除条数。 */
    fun thumbFailCleanup(context: Context, maxAgeDays: Int = 30): Int = synchronized(lock) {
        val cutoff = System.currentTimeMillis() / 1000.0 - maxAgeDays * 86400.0
        db(context).delete("thumb_fail", "last < ?", arrayOf(cutoff.toString()))
    }

    /** 按台账键删除对应消息本体（库行 + 台账同事务 + 锚点重定位），返回 (删除条数, 命中缓存名)。 */
    fun deleteMsgsByCacheNames(context: Context, names: List<String>): Pair<Int, List<String>> {
        if (names.isEmpty()) return 0 to emptyList()
        val nameSet = names.toSet()
        return synchronized(lock) {
            val d = db(context)
            val hits = mutableListOf<Hit>()
            d.rawQuery("SELECT platform, device_id, msg_id FROM msgs", null).use { c ->
                while (c.moveToNext()) {
                    val mid = c.getString(2)
                    val cn = cacheNameFromMsgId(mid)
                    if (cn in nameSet) {
                        hits.add(Hit(c.getString(0), c.getString(1), mid, cn))
                    }
                }
            }
            if (hits.isEmpty()) {
                return@synchronized 0 to emptyList()
            }
            d.beginTransaction()
            try {
                for (h in hits) {
                    d.delete(
                        "msgs", "platform=? AND device_id=? AND msg_id=?",
                        arrayOf(h.platform, h.deviceId, h.msgId),
                    )
                    d.delete("thumb_fail", "cache_name=?", arrayOf(h.name))
                }
                // 锚点修复：若删掉的正是某设备锚点消息，重定位到剩余最新一条，避免增量把已删消息拉回来
                val hitByDevice = hits.groupBy { it.platform to it.deviceId }
                    .mapValues { (_, list) -> list.map { it.msgId }.toSet() }
                for ((key, deletedIds) in hitByDevice) {
                    val plat = key.first
                    val did = key.second
                    var anchorMid = ""
                    d.rawQuery(
                        "SELECT msg_id FROM anchor WHERE platform=? AND device_id=?",
                        arrayOf(plat, did),
                    ).use { c -> if (c.moveToFirst()) anchorMid = c.getString(0) }
                    if (anchorMid in deletedIds) {
                        var newMid = ""
                        var newTs = 0L
                        d.rawQuery(
                            "SELECT msg_id, start_ts FROM msgs WHERE platform=? AND device_id=? " +
                                "ORDER BY start_ts DESC LIMIT 1",
                            arrayOf(plat, did),
                        ).use { c ->
                            if (c.moveToFirst()) {
                                newMid = c.getString(0)
                                newTs = c.getLong(1)
                            }
                        }
                        if (newMid.isNotBlank()) {
                            val cv = ContentValues().apply {
                                put("msg_id", newMid)
                                put("start_ts", newTs)
                            }
                            d.update("anchor", cv, "platform=? AND device_id=?", arrayOf(plat, did))
                        } else {
                            val cv = ContentValues().apply { put("msg_id", "") }
                            d.update("anchor", cv, "platform=? AND device_id=?", arrayOf(plat, did))
                        }
                    }
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
            hits.size to hits.map { it.name }
        }
    }

    /** 预估按天数深度清理将删除的消息条数（不执行删除）。 */
    fun countOlderThan(context: Context, days: Int): Int {
        val cutoff = System.currentTimeMillis() / 1000 - days * 86400L
        return synchronized(lock) {
            db(context).rawQuery(
                "SELECT COUNT(*) FROM msgs WHERE start_ts < ? AND start_ts > 0",
                arrayOf(cutoff.toString()),
            ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        }
    }

    /**
     * 按保留天数深度删除消息行与台账（单条条件 DELETE 避免逐条全表扫描），
     * 并把早于截止点的锚点抬到截止点（清空 msg_id），防止清理后消息复活。
     *
     * @return (删除的消息条数, 派生缓存名列表)
     */
    fun deleteOlderThan(context: Context, days: Int): Pair<Int, List<String>> {
        val cutoff = System.currentTimeMillis() / 1000 - days * 86400L
        return synchronized(lock) {
            val d = db(context)
            val ids = mutableListOf<String>()
            d.rawQuery(
                "SELECT msg_id FROM msgs WHERE start_ts < ? AND start_ts > 0",
                arrayOf(cutoff.toString()),
            ).use { c -> while (c.moveToNext()) ids.add(c.getString(0)) }
            if (ids.isEmpty()) {
                return@synchronized 0 to emptyList()
            }
            val names = ids.map { cacheNameFromMsgId(it) }
            d.beginTransaction()
            try {
                d.delete("msgs", "start_ts < ? AND start_ts > 0", arrayOf(cutoff.toString()))
                for (n in names) {
                    d.delete("thumb_fail", "cache_name=?", arrayOf(n))
                }
                val cv = ContentValues().apply {
                    put("msg_id", "")
                    put("start_ts", cutoff)
                }
                d.update(
                    "anchor", cv, "start_ts > 0 AND start_ts < ?",
                    arrayOf(cutoff.toString()),
                )
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
            ids.size to names
        }
    }
}
