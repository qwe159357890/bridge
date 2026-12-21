package my.bridge.com.aggmonitor

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.bridge.com.core.common.DiagLog
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "聚合监控"

/**
 * 聚合监控全局状态与调度中枢（独立于旧监控页的 MonitorViewModel）。
 *
 * 职责：
 * - 持有六平台适配器（P1：千里眼真实适配器，其余为占位适配器）；
 * - 维护账号状态快照、设备列表、加载中平台集合、封面版本号（Compose 状态）；
 * - 提供启动自动登录、手动刷新、登录/退出等挂起函数，网络统一在 IO 线程执行；
 * - 所有状态更新在主线程调用（由界面 rememberCoroutineScope 驱动）。
 */
object AggMonitorStore {

    /** 六平台适配器注册表（全部已接入：登录/设备/告警；直播逐步接入）。 */
    private val adapters: Map<AggPlatform, AggAdapter> = linkedMapOf(
        AggPlatform.WOSEE to WoseeAdapter(),
        AggPlatform.DAHUA to DahuaAdapter(),
        AggPlatform.XIAOYI to XiaoyiAdapter(),
        AggPlatform.QIAOAN to QiaoanAdapter(),
        AggPlatform.HEJIAQIN to HejiaqinAdapter(),
        AggPlatform.QLY to QlyAdapter(),
    )

    /** 各平台账号状态快照。 */
    var snapshots by mutableStateOf<Map<AggPlatform, AggAccountSnapshot>>(emptyMap())
        private set

    /** 各平台设备列表（平台分组）。 */
    var devices by mutableStateOf<Map<AggPlatform, List<AggDevice>>>(emptyMap())
        private set

    /** 正在加载的平台集合（账号面板/平台抬头显示进度）。 */
    var loadingPlatforms by mutableStateOf<Set<AggPlatform>>(emptySet())
        private set

    /** 封面版本号：任一首帧封面更新后自增，驱动设备卡片重新加载封面文件。 */
    var coverVersion by mutableIntStateOf(0)
        private set

    /** 昵称版本号：自定义昵称变更后自增，驱动卡片/消息重新计算显示名。 */
    var nicknameVersion by mutableIntStateOf(0)
        private set

    /** 是否已经执行过启动自动登录（避免重复进入页面反复登录）。 */
    var started by mutableStateOf(false)
        private set

    /** 最近一次全平台设备列表刷新完成时间（毫秒；用于进入页面/回前台时判断是否需刷新在线状态）。 */
    private var lastRefreshAt: Long = 0L

    /** 是否已有全平台刷新在执行（主线程状态，防并发重复登录/拉列表）。 */
    private var refreshingAll: Boolean = false

    /** 全平台设备列表刷新完成版本（每次 startup/refreshAll 完成后自增，驱动自动封面队列）。 */
    var refreshVersion by mutableIntStateOf(0)
        private set

    /** 平台排序版本（设置页调整平台顺序后自增，驱动筛选芯片/设备分组/账号面板重组）。 */
    var platformOrderVersion by mutableIntStateOf(0)
        private set

    /** 设置页调整平台顺序后调用：通知消费方按新顺序重组。 */
    fun onPlatformOrderChanged() {
        platformOrderVersion += 1
    }

    /** 告警消息全量本地列表（按时间倒序；消息页本地先行加载/增量重载用）。 */
    var messages by mutableStateOf<List<AggMessage>>(emptyList())
        private set

    /** 告警消息是否正在同步（页面同步或轮询同步任一进行中）。 */
    var messagesLoading by mutableStateOf(false)
        private set

    /** 本地消息数据版本号：每批消息落库/清理后自增，驱动消息页重新从本地加载。 */
    var messageRevision by mutableIntStateOf(0)
        private set

    /** 轮询发现新告警时的应用内横幅文案（null=当前无横幅）。 */
    var alertBanner by mutableStateOf<String?>(null)
        private set

    /** 各平台消息体系设备目录（含暂无消息设备；供消息页设备筛选下拉，后台同步后更新）。 */
    var messageDeviceCatalog by mutableStateOf<Map<AggPlatform, List<Pair<String, String>>>>(emptyMap())
        private set

    /** 凭据彻底失效导致的轮询止损标记（重新登录或手动刷新后恢复）。 */
    @Volatile
    private var pollPausedByCredential = false

    /** 消息页是否已打开过（首次打开前轮询只记基线不弹提醒）。 */
    @Volatile
    var messagesPageOpened: Boolean = false
        private set

    /** 轮询已见过的 msg_id 集合（跨筛选共享；页面显示去重由此派生列表完成）。 */
    private val seenMsgIds: MutableSet<String> = ConcurrentHashMap.newKeySet<String>()

    /** 轮询是否正在执行（防重入）。 */
    private var polling = false

    /** 首轮轮询成功后每会话一次的缓存维护是否已执行。 */
    private var maintenanceDone = false

    /** 主线程 Handler：后台线程落库/回调后安全地通知 Compose 状态。 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 标记消息页已打开过（首次进入消息 Tab 时调用）。 */
    fun markMessagesPageOpened() {
        if (!messagesPageOpened) {
            messagesPageOpened = true
            DiagLog.i(TAG, "消息页首次打开：轮询基线切换为真实新告警提醒")
        }
    }

    /** 清除应用内新告警横幅。 */
    fun clearAlertBanner() {
        alertBanner = null
    }

    /** 告警轮询是否因凭据失效已止损暂停（UI 轮询循环据此跳过请求）。 */
    fun isMessagePollingPaused(): Boolean = pollPausedByCredential

    /** 恢复告警轮询（重新登录/手动刷新成功后调用）。 */
    fun resumeMessagePolling() {
        if (pollPausedByCredential) DiagLog.i(TAG, "告警轮询已恢复：凭据重新可用")
        pollPausedByCredential = false
    }

    /** 后台线程通知消息数据变更（切主线程自增版本号，避免跨线程写 Compose 状态）。 */
    private fun notifyMessagesChanged() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            messageRevision += 1
        } else {
            mainHandler.post { messageRevision += 1 }
        }
    }

    /** 从本地 SQLite 加载全部已缓存告警消息（IO 读取后回主线程更新状态）。 */
    suspend fun loadMessages(context: Context) {
        val list = try {
            withContext(Dispatchers.IO) { AggMessageStore.loadAllMessages(context) }
        } catch (e: Exception) {
            DiagLog.w(TAG, "加载本地告警消息失败：${e.message}")
            emptyList()
        }
        messages = list
    }

    /** 取指定平台适配器。 */
    fun adapter(platform: AggPlatform): AggAdapter = adapters.getValue(platform)

    /** 判断平台是否仍是占位（未接入）。 */
    fun isPlaceholder(platform: AggPlatform): Boolean = adapters.getValue(platform).isPlaceholder

    /** 内部：更新某平台账号快照。 */
    private fun refreshSnapshot(context: Context, platform: AggPlatform) {
        snapshots = snapshots + (platform to adapters.getValue(platform).snapshot(context))
    }

    /** 初始化全部平台快照（无网络请求；首次进入先预置六平台默认账号凭据）。 */
    fun init(context: Context) {
        AggPrefs.seedDefaultsIfMissing(context)
        // 恢复和家亲设备识别结果（型号/云栈），保证消息页等场景在设备列表刷新前也能正确判定 GST
        (adapters[AggPlatform.HEJIAQIN] as? HejiaqinAdapter)?.restoreMeta(context)
        if (snapshots.isEmpty()) {
            AggPlatform.entries.forEach { p -> refreshSnapshot(context, p) }
        }
    }

    /** 启动自动登录：各已接入平台并发执行，谁先完成谁先显示，互不阻塞。 */
    suspend fun startup(context: Context) {
        init(context)
        if (started) {
            // 之前已启动过：回到页面时按节流策略刷新一次在线状态，避免长期停留旧状态
            refreshIfStale(context)
            return
        }
        if (refreshingAll) return
        refreshingAll = true
        started = true
        DiagLog.i(TAG, "聚合监控启动：开始并发自动登录六平台（默认账号已预置）")
        try {
            coroutineScope {
                AggPlatform.entries
                    .filter { !adapters.getValue(it).isPlaceholder }
                    .forEach { p ->
                        launch { refreshPlatform(context, p) }
                    }
            }
            lastRefreshAt = System.currentTimeMillis()
            refreshVersion += 1
            DiagLog.i(TAG, "聚合监控启动：自动登录流程结束（各平台状态=${snapshots.values.joinToString { "${it.platform.label}:${it.state}/${it.message}" }}）")
        } finally {
            refreshingAll = false
        }
    }

    /** 手动刷新：并发重登并重拉所有已接入平台的设备列表。 */
    suspend fun refreshAll(context: Context) {
        init(context)
        if (refreshingAll) return
        refreshingAll = true
        DiagLog.i(TAG, "聚合监控：手动刷新全部平台设备列表")
        try {
            coroutineScope {
                AggPlatform.entries
                    .filter { !adapters.getValue(it).isPlaceholder }
                    .forEach { p ->
                        launch { refreshPlatform(context, p) }
                    }
            }
            lastRefreshAt = System.currentTimeMillis()
            refreshVersion += 1
            DiagLog.i(TAG, "聚合监控：手动刷新完成（设备总数=${devices.values.sumOf { it.size }}）")
        } finally {
            refreshingAll = false
        }
    }

    /**
     * 按节流间隔按需刷新设备在线状态（进入聚合监控页/从后台回前台时调用）。
     *
     * 默认 30 秒内不重复全平台登录刷新，避免频繁切页触发大量云接口请求；
     * 超过间隔则重新拉取各平台真实在线字段，修正长期驻留导致的过期状态。
     */
    suspend fun refreshIfStale(context: Context, minIntervalMs: Long = -1L) {
        init(context)
        if (!started || refreshingAll) return
        val intervalMs = if (minIntervalMs >= 0) minIntervalMs else AggPrefs.refreshThrottleSec(context) * 1000L
        val now = System.currentTimeMillis()
        if (now - lastRefreshAt < intervalMs) return
        DiagLog.i(
            TAG,
            "聚合监控：设备在线状态已过期（距上次 ${(now - lastRefreshAt) / 1000}s，节流 ${intervalMs / 1000}s），自动刷新",
        )
        refreshAll(context)
    }

    /** 对单个平台静默登录并拉取设备列表，完成后更新状态与快照（卡片菜单「刷新状态」也调用）。 */
    suspend fun refreshPlatform(context: Context, platform: AggPlatform) {
        val ad = adapters.getValue(platform)
        if (ad.isPlaceholder) return
        loadingPlatforms = loadingPlatforms + platform
        DiagLog.i(TAG, "[${platform.label}] 开始自动登录/刷新设备列表")
        try {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val ok = ad.autoLogin(context)
                    DiagLog.i(TAG, "[${platform.label}] autoLogin 结果=$ok 状态=${ad.state} 说明=${ad.message}")
                    if (ok) ad.listDevices(context) else emptyList()
                }
            }
            result.onSuccess { list ->
                devices = devices + (platform to list)
                DiagLog.i(
                    TAG,
                    "[${platform.label}] 设备列表刷新完成：${list.size} 台（在线 ${list.count { it.online }}）",
                )
            }.onFailure { e ->
                devices = devices + (platform to emptyList())
                ad.state = AggAccountState.ERROR
                ad.message = e.message ?: "设备列表刷新失败"
                DiagLog.e(TAG, "[${platform.label}] 设备列表刷新失败：${e.message}", e)
            }
        } finally {
            refreshSnapshot(context, platform)
            loadingPlatforms = loadingPlatforms - platform
        }
    }

    /**
     * 账号密码登录指定平台：登录成功后立即拉取设备列表。
     *
     * @return null 表示成功；否则返回错误提示（中文）
     */
    suspend fun login(
        context: Context,
        platform: AggPlatform,
        username: String,
        password: String,
        remember: Boolean,
    ): String? {
        val ad = adapters.getValue(platform)
        if (ad.isPlaceholder) return "${platform.label} 平台将在后续阶段接入"
        loadingPlatforms = loadingPlatforms + platform
        var error: String? = null
        DiagLog.i(TAG, "[${platform.label}] 手动登录开始：${AggPrefs.maskedUser(username)}")
        try {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ad.login(context, username.trim(), password, remember)
                    ad.listDevices(context)
                }
            }
            result.onSuccess { list ->
                devices = devices + (platform to list)
                error = null
                resumeMessagePolling()
                DiagLog.i(TAG, "[${platform.label}] 手动登录成功：设备 ${list.size} 台")
            }.onFailure { e ->
                error = e.message ?: "登录失败"
                ad.state = AggAccountState.ERROR
                ad.message = error ?: "登录失败"
                DiagLog.e(TAG, "[${platform.label}] 登录失败：$error", e)
            }
        } finally {
            refreshSnapshot(context, platform)
            loadingPlatforms = loadingPlatforms - platform
        }
        return error
    }

    /** 退出指定平台登录态并清掉其设备列表。 */
    fun logout(context: Context, platform: AggPlatform) {
        val ad = adapters.getValue(platform)
        if (ad.isPlaceholder) return
        DiagLog.i(TAG, "[${platform.label}] 退出登录")
        ad.logout(context)
        devices = devices - platform
        refreshSnapshot(context, platform)
        DiagLog.i(TAG, "[${platform.label}] 已退出登录")
    }

    /** 退出全部已接入平台（占位平台跳过）。 */
    fun logoutAll(context: Context) {
        adapters.forEach { (platform, ad) ->
            if (!ad.isPlaceholder) {
                ad.logout(context)
                devices = devices - platform
            }
        }
        AggPlatform.entries.forEach { p -> refreshSnapshot(context, p) }
        DiagLog.i(TAG, "已退出全部平台")
    }

    /** 直播首帧保存封面后调用：自增版本号驱动设备卡片重新加载封面。 */
    fun onCoverSaved() {
        coverVersion += 1
    }

    /** 自定义昵称保存后调用：自增版本号驱动卡片/消息重新计算显示名。 */
    fun onNicknameChanged() {
        nicknameVersion += 1
    }

    /** 内部：适配器逐设备回调统一入口（落库已由适配器完成，这里负责预热、已见集合与刷新通知）。 */
    private fun onDeviceItems(
        context: Context,
        platform: AggPlatform,
        deviceId: String,
        items: List<AggMessage>,
        freshCollector: MutableList<AggMessage>?,
        baseline: Boolean,
    ) {
        if (items.isEmpty()) return
        for (m in items) {
            if (freshCollector != null) {
                val isNew = seenMsgIds.add(m.msgId)
                if (isNew && !baseline) freshCollector.add(m)
            } else {
                seenMsgIds.add(m.msgId)
            }
        }
        AggMessageWarmer.enqueue(context, items)
        if (freshCollector == null || messagesPageOpened) notifyMessagesChanged()
        DiagLog.i(TAG, "[${platform.label}] 设备 $deviceId 增量回调 ${items.size} 条")
    }

    /**
     * 联网增量同步全部支持告警的平台（各平台并发、互不阻塞、逐设备即时回调刷新）。
     *
     * 每个平台内部由适配器完成按设备/按天/按页拉取、幂等落库、逐批 onDevice 回调与
     * 完整拉取结束后更新锚点；本方法汇总结束后再从本地重新加载一次消息列表。
     *
     * @param context 应用上下文
     * @param onlyPlatform 仅同步指定平台（消息页设备筛选单平台时传）
     * @param onlyDeviceId 仅同步指定设备（消息页设备筛选时传）
     * @return 所有目标平台是否全部同步成功
     */
    suspend fun syncMessages(
        context: Context,
        onlyPlatform: AggPlatform? = null,
        onlyDeviceId: String? = null,
    ): Boolean {
        init(context)
        if (messagesLoading || polling) return false
        messagesLoading = true
        val errors = CopyOnWriteArrayList<String>()
        try {
            val targets = AggPlatform.entries.filter { p ->
                val ad = adapters.getValue(p)
                !ad.isPlaceholder && p.hasAlarm && (onlyPlatform == null || p == onlyPlatform)
            }
            DiagLog.i(TAG, "告警消息同步开始（平台 ${targets.size} 个，单设备=${onlyDeviceId ?: "全部"}）")
            coroutineScope {
                targets.forEach { p ->
                    launch(Dispatchers.IO) {
                        val ad = adapters.getValue(p)
                        val devList = devices[p].orEmpty()
                        val result = runCatching {
                            ad.fetchMessages(
                                context = context,
                                devices = devList,
                                anchor = { did -> AggMessageStore.getLastMsg(context, p, did) },
                                onDevice = { did, items ->
                                    onDeviceItems(context, p, did, items, null, false)
                                },
                                onlyDeviceId = onlyDeviceId,
                            )
                        }
                        result.onSuccess { added ->
                            DiagLog.i(TAG, "[${p.label}] 告警同步完成：新增 $added 条（设备 ${devList.size} 台）")
                        }.onFailure { e ->
                            errors.add("${p.label}:${e.message}")
                            DiagLog.e(TAG, "[${p.label}] 告警同步失败：${e.message}", e)
                        }
                    }
                }
            }
            val list = try {
                withContext(Dispatchers.IO) { AggMessageStore.loadAllMessages(context) }
            } catch (e: Exception) {
                DiagLog.w(TAG, "同步后重读本地消息失败：${e.message}")
                messages
            }
            messages = list
            // 消息体系设备目录（含暂无消息设备，供筛选下拉；失败不影响同步结果）
            val catalog = withContext(Dispatchers.IO) {
                val m = mutableMapOf<AggPlatform, List<Pair<String, String>>>()
                for (p in AggPlatform.entries) {
                    if (!p.hasAlarm || adapters.getValue(p).isPlaceholder) continue
                    if (onlyPlatform != null && p != onlyPlatform) continue
                    runCatching {
                        adapters.getValue(p).messageDevices(context, devices[p].orEmpty())
                    }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { m[p] = it }
                }
                m
            }
            if (catalog.isNotEmpty()) messageDeviceCatalog = messageDeviceCatalog + catalog
            notifyMessagesChanged()
            if (errors.isEmpty()) resumeMessagePolling()
            DiagLog.i(TAG, "告警消息同步结束：本地共 ${list.size} 条（失败平台=${errors.size}）")
            return errors.isEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagLog.e(TAG, "告警同步异常：${e.message}", e)
            return false
        } finally {
            messagesLoading = false
        }
    }

    /**
     * 45 秒轮询一次：并行增量拉取在线平台告警，新 msg_id 弹应用内横幅提醒。
     *
     * - 仅当任一告警平台在线时轮询（离线平台不空打请求）；
     * - 首次打开消息页前只记基线不弹提醒；打开后新 msg_id 触发横幅；
     * - 首轮轮询成功后每会话一次缓存维护：清过期 → 清剪辑 → 历史缺口补齐；
     * - 即使本页无新消息也走完收尾，保证状态复位。
     *
     * @return 本轮是否实际执行了轮询（无在线平台/正在同步返回 false）
     */
    suspend fun pollMessagesOnce(context: Context): Boolean {
        init(context)
        if (pollPausedByCredential) return false
        if (polling || messagesLoading) return false
        val targets = AggPlatform.entries.filter { p ->
            p.hasAlarm && !adapters.getValue(p).isPlaceholder &&
                adapters.getValue(p).state == AggAccountState.ONLINE
        }
        if (targets.isEmpty()) {
            DiagLog.i(TAG, "告警轮询跳过：当前无在线告警平台")
            return false
        }
        polling = true
        val fresh = CopyOnWriteArrayList<AggMessage>()
        val errors = CopyOnWriteArrayList<String>()
        val baseline = !messagesPageOpened
        try {
            coroutineScope {
                targets.forEach { p ->
                    launch(Dispatchers.IO) {
                        val ad = adapters.getValue(p)
                        val devList = devices[p].orEmpty()
                        val result = runCatching {
                            ad.fetchMessages(
                                context = context,
                                devices = devList,
                                anchor = { did -> AggMessageStore.getLastMsg(context, p, did) },
                                onDevice = { did, items ->
                                    onDeviceItems(context, p, did, items, fresh, baseline)
                                },
                                onlyDeviceId = null,
                            )
                        }
                        result.onFailure { e ->
                            errors.add("${p.label}:${e.message}")
                            DiagLog.w(TAG, "[${p.label}] 告警轮询失败：${e.message}")
                        }
                    }
                }
            }
            if (!maintenanceDone && errors.size < targets.size) {
                maintenanceDone = true
                DiagLog.i(TAG, "首轮轮询成功：后台线程执行每会话一次的缓存维护（清过期→清剪辑→历史补齐）")
                // 放到独立后台线程：Wosee批量重签可能翻数百页，不能阻塞 45 秒轮询节奏
                Thread({
                    runCatching {
                        val expired = AggMessageWarmer.cleanupExpired(context)
                        val clips = AggMessageWarmer.cleanupClips(context)
                        val queued = AggMessageWarmer.warmMissing(context)
                        DiagLog.i(TAG, "缓存维护完成：清过期$expired 清剪辑$clips 历史补齐入队$queued")
                    }.onFailure { e ->
                        DiagLog.w(TAG, "缓存维护执行异常：${e.message}")
                    }
                }, "agg-msg-maint").apply {
                    isDaemon = true
                    start()
                }
            }
            if (fresh.isNotEmpty()) {
                val newest = fresh.maxByOrNull { it.startTs } ?: fresh.first()
                val display = AggPrefs.messageDisplayName(context, newest.platform, newest.deviceId, newest.nickname)
                val hhmm = formatMinute(newest.startTime, newest.startTs)
                val text = "${newest.platform.label}·${display.ifBlank { newest.deviceId }}：" +
                    "${newest.tagName.ifBlank { "告警" }} $hhmm" + if (fresh.size > 1) " 等" else ""
                alertBanner = text
                DiagLog.i(TAG, "轮询发现新告警 ${fresh.size} 条：$text")
            } else {
                val errText = errors.joinToString("；")
                if (errors.isNotEmpty() && (errText.contains("长期未登录") || errText.contains("令牌"))) {
                    pollPausedByCredential = true
                    DiagLog.w(TAG, "告警轮询已止损暂停（$errText），重新登录或手动刷新后自动恢复")
                } else {
                    DiagLog.i(TAG, "告警轮询完成：无新消息（在线平台 ${targets.size} 个）")
                }
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagLog.e(TAG, "告警轮询异常：${e.message}", e)
            return true
        } finally {
            polling = false
        }
    }

    /** 内部：把消息时间格式化为 HH:mm（优先 start_time 的时分，缺失回退时间戳）。 */
    private fun formatMinute(startTime: String, startTs: Long): String {
        if (startTime.length >= 16 && startTime[4] == '-' && startTime[13] == ':') {
            return startTime.substring(11, 16)
        }
        if (startTs <= 0) return ""
        return runCatching {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(startTs * 1000L))
        }.getOrDefault("")
    }
}
