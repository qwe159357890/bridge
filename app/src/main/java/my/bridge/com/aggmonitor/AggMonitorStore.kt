package my.bridge.com.aggmonitor

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.bridge.com.core.common.DiagLog
import java.io.File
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

    /** 告警消息列表（本地缓存，按时间倒序）。 */
    var messages by mutableStateOf<List<AggMessage>>(emptyList())
        private set

    /** 告警消息是否正在同步。 */
    var messagesLoading by mutableStateOf(false)
        private set

    /** 告警消息是否已完成过首轮加载（避免重复拉起）。 */
    private var messagesLoaded = false

    /** 缩略图失败负缓存（键=平台_msgId，值=失败时间毫秒；5 分钟内不重复重试，避免 SD 回放空打）。 */
    private val thumbNegCache = ConcurrentHashMap<String, Long>()

    /**
     * 确保某条告警的缩略图已落盘（本地缓存优先；平台特殊逻辑优先，其次按 thumbnail URL 下载）。
     *
     * GST 事件走 SD 回放截帧（HejiaqinAdapter.fetchMessageThumbnail）；失败进入 5 分钟负缓存。
     */
    suspend fun ensureThumbnail(context: Context, msg: AggMessage): File? = withContext(Dispatchers.IO) {
        val file = AggPrefs.thumbFile(context, msg.platform, msg.msgId)
        if (file.exists() && file.length() > 0) return@withContext file
        val negKey = "${msg.platform.id}_${msg.msgId}"
        val now = System.currentTimeMillis()
        if (now - (thumbNegCache[negKey] ?: 0L) < 300_000L) return@withContext null
        try {
            val adapter = AggMonitorStore.adapter(msg.platform)
            val bytes = adapter.fetchMessageThumbnail(context, msg)
                ?: if (msg.thumbnail.isNotBlank()) {
                    AggHttp.getBytes(
                        msg.thumbnail,
                        mapOf("User-Agent" to "okhttp/4.9.3"),
                        AggHttp.trustAllClient,
                    )
                } else {
                    null
                }
            if (bytes != null && bytes.isNotEmpty()) {
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
                thumbNegCache.remove(negKey)
                DiagLog.i(TAG, "缩略图已缓存：${msg.platform.label} ${msg.msgId}（${bytes.size}B）")
                file
            } else {
                thumbNegCache[negKey] = now
                DiagLog.w(TAG, "缩略图暂无法获取：${msg.platform.label} ${msg.msgId}")
                null
            }
        } catch (e: Exception) {
            thumbNegCache[negKey] = now
            DiagLog.w(TAG, "缩略图生成失败：${msg.platform.label} ${msg.msgId}：${e.message}")
            null
        }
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

    /** 从本地 SQLite 加载已缓存告警消息（IO 线程读取后回主线程更新状态）。 */
    suspend fun loadMessages(context: Context) {
        messagesLoaded = true
        messagesLoading = true
        try {
            val list = withContext(Dispatchers.IO) { AggMessageStore.loadMessages(context) }
            messages = list
        } catch (e: Exception) {
            DiagLog.w(TAG, "加载本地告警消息失败：${e.message}")
        } finally {
            messagesLoading = false
        }
    }

    /**
     * 同步全部支持告警的平台（各平台并发、互不阻塞）：
     * 1) 读取每设备本地水位线（无则最近 7 天）；
     * 2) 调适配器拉取告警消息并幂等落库 + 抬升水位线；
     * 3) 重新读取本地消息列表刷新状态。
     */
    suspend fun syncMessages(context: Context) {
        init(context)
        if (messagesLoading) return
        messagesLoading = true
        DiagLog.i(TAG, "告警消息同步开始（各平台并发）")
        try {
            val targets = AggPlatform.entries.filter { p ->
                val ad = adapters.getValue(p)
                !ad.isPlaceholder && p.hasAlarm
            }
            coroutineScope {
                targets.forEach { p ->
                    launch {
                        val ad = adapters.getValue(p)
                        val devList = devices[p].orEmpty()
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                ad.fetchMessages(context, devList) { did ->
                                    AggMessageStore.lastTs(context, p, did)
                                }
                            }
                        }
                        result.onSuccess { msgs ->
                            if (msgs.isNotEmpty()) {
                                withContext(Dispatchers.IO) { AggMessageStore.saveMessages(context, msgs) }
                            }
                            DiagLog.i(TAG, "[${p.label}] 告警同步完成：${msgs.size} 条（设备 ${devList.size} 台）")
                        }.onFailure { e ->
                            DiagLog.e(TAG, "[${p.label}] 告警同步失败：${e.message}", e)
                        }
                    }
                }
            }
            val list = withContext(Dispatchers.IO) { AggMessageStore.loadMessages(context) }
            messages = list
            DiagLog.i(TAG, "告警消息同步结束：本地共 ${list.size} 条")
        } catch (e: Exception) {
            DiagLog.e(TAG, "告警同步异常：${e.message}", e)
        } finally {
            messagesLoading = false
        }
    }
}
