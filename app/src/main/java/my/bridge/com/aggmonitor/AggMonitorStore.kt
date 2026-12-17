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

    /** 是否已经执行过启动自动登录（避免重复进入页面反复登录）。 */
    var started by mutableStateOf(false)
        private set

    /** 告警消息列表（本地缓存，按时间倒序）。 */
    var messages by mutableStateOf<List<AggMessage>>(emptyList())
        private set

    /** 告警消息是否正在同步。 */
    var messagesLoading by mutableStateOf(false)
        private set

    /** 告警消息是否已完成过首轮加载（避免重复拉起）。 */
    private var messagesLoaded = false

    /** 取指定平台适配器。 */
    fun adapter(platform: AggPlatform): AggAdapter = adapters.getValue(platform)

    /** 判断平台是否仍是占位（未接入）。 */
    fun isPlaceholder(platform: AggPlatform): Boolean = adapters.getValue(platform).isPlaceholder

    /** 内部：更新某平台账号快照。 */
    private fun refreshSnapshot(context: Context, platform: AggPlatform) {
        snapshots = snapshots + (platform to adapters.getValue(platform).snapshot(context))
    }

    /** 初始化全部平台快照（无网络请求；页面首次组合时调用）。 */
    fun init(context: Context) {
        if (snapshots.isEmpty()) {
            AggPlatform.entries.forEach { p -> refreshSnapshot(context, p) }
        }
    }

    /** 启动自动登录：各已接入平台并发执行，谁先完成谁先显示，互不阻塞。 */
    suspend fun startup(context: Context) {
        init(context)
        if (started) return
        started = true
        coroutineScope {
            AggPlatform.entries
                .filter { !adapters.getValue(it).isPlaceholder }
                .forEach { p ->
                    launch { refreshPlatform(context, p) }
                }
        }
    }

    /** 手动刷新：并发重登并重拉所有已接入平台的设备列表。 */
    suspend fun refreshAll(context: Context) {
        init(context)
        coroutineScope {
            AggPlatform.entries
                .filter { !adapters.getValue(it).isPlaceholder }
                .forEach { p ->
                    launch { refreshPlatform(context, p) }
                }
        }
    }

    /** 内部：对单个平台静默登录并拉取设备列表，完成后更新状态与快照。 */
    private suspend fun refreshPlatform(context: Context, platform: AggPlatform) {
        val ad = adapters.getValue(platform)
        if (ad.isPlaceholder) return
        loadingPlatforms = loadingPlatforms + platform
        try {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val ok = ad.autoLogin(context)
                    if (ok) ad.listDevices(context) else emptyList()
                }
            }
            result.onSuccess { list ->
                devices = devices + (platform to list)
                if (ad.state == AggAccountState.ONLINE) {
                    DiagLog.i(TAG, "[${platform.label}] 设备列表 ${list.size} 台")
                }
            }.onFailure { e ->
                devices = devices + (platform to emptyList())
                DiagLog.w(TAG, "[${platform.label}] 设备列表刷新失败：${e.message}")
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
            }.onFailure { e ->
                error = e.message ?: "登录失败"
                ad.state = AggAccountState.ERROR
                ad.message = error ?: "登录失败"
                DiagLog.w(TAG, "[${platform.label}] 登录失败：$error")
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
                            DiagLog.i(TAG, "[${p.label}] 告警同步完成：${msgs.size} 条")
                        }.onFailure { e ->
                            DiagLog.w(TAG, "[${p.label}] 告警同步失败：${e.message}")
                        }
                    }
                }
            }
            val list = withContext(Dispatchers.IO) { AggMessageStore.loadMessages(context) }
            messages = list
        } catch (e: Exception) {
            DiagLog.w(TAG, "告警同步异常：${e.message}")
        } finally {
            messagesLoading = false
        }
    }
}
