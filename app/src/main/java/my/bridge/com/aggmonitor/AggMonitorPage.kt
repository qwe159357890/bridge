package my.bridge.com.aggmonitor

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import my.bridge.com.core.common.DiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "聚合监控"
private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)

/**
 * 聚合监控全局 UI 状态（对标相册/极空页沉浸范式）。
 *
 * immersive=true 时由 MainScreen 隐藏主页顶部 Tab 栏与 APP 底部工具栏；
 * 进入聚合监控页自动开启，双击返回键退出沉浸重新显示工具栏，再双击返回主页。
 */
object AggMonitorUiState {
    /** 是否处于沉浸模式（进入聚合监控页自动开启）。 */
    var immersive by mutableStateOf(false)

    /** 直播横屏全屏时置 true：系统状态栏/导航栏已隐藏，MainScreen 取消系统栏 padding 让窗口铺满全屏。 */
    var fullscreenLandscape by mutableStateOf(false)

    /**
     * 竖屏正常状态下缓存的系统栏高度（像素）。
     * 横屏隐藏系统栏后再转回竖屏时，Compose WindowInsets 可能残留横屏方向 inset
     * （导航栏 inset 在右侧而不是底部），导致右侧白边与底部工具栏被系统导航栏遮挡；
     * 竖屏时直接用缓存值做 root padding，彻底规避该问题。
     */
    var portraitTopInsetPx by mutableIntStateOf(0)
    var portraitBottomInsetPx by mutableIntStateOf(0)
}

/** 从 Context 逐级解包 Activity（用于监听回到前台时刷新设备在线状态）。 */
private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 「聚合监控」独立页面（主页顶部 Tab id=9，与旧「监控」页完全无关）。
 *
 * P1 功能：
 * - 平台筛选芯片（全部 + 六平台）；
 * - 设备列表按平台分组展示（卡片含封面/平台角标/在线点/设备名/型号）；
 * - 账号面板（六平台行：状态、脱敏账号、登录/退出）+ 账号密码登录弹窗；
 * - 实时直播覆盖层（AggLivePlayer，首帧自动存封面）；
 * - 消息页 P1 占位（后续平台阶段接入告警）。
 *
 * 返回键梯子：直播覆盖层 → 返回设备 Tab → 二次确认回主页（对齐旧监控页范式）。
 */
@Composable
fun AggMonitorPage(onExitToHome: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 初始化六平台状态快照（无网络）
    AggMonitorStore.init(context)

    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(AggPrefs.platformFilter(context)) }
    // 设备页视图模式（grid=网格每行2个，list=列表每行1个；持久化到本地偏好，重启 APP 仍恢复）
    var viewMode by remember { mutableStateOf(AggPrefs.deviceViewMode(context)) }
    var showAccounts by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var loginPlatform by remember { mutableStateOf<AggPlatform?>(null) }
    var playingDevice by remember { mutableStateOf<AggDevice?>(null) }
    // SD 卡回放覆盖层（仅千里眼设备，右键菜单「SD 卡回放」进入）
    var playbackDevice by remember { mutableStateOf<AggDevice?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    // 自动截取封面队列（在线设备逐台串行截取；受设置页「自动截取在线设备封面」开关或手动刷新触发）
    var autoCoverQueue by remember { mutableStateOf<List<AggDevice>>(emptyList()) }
    var pendingManualCovers by remember { mutableStateOf(false) }
    // 卡片长按菜单弹窗状态（设备信息/查看封面/设置昵称）
    var nicknameDevice by remember { mutableStateOf<AggDevice?>(null) }
    var coverDevice by remember { mutableStateOf<AggDevice?>(null) }
    var infoDialog by remember { mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null) }
    // 和家亲设备信息与凭证（分组弹窗，后台查 fullInfo/macCap 后展示）
    var infoSections by remember { mutableStateOf<Pair<String, List<AggInfoSection>>?>(null) }
    // 和家亲设备类型库查看弹窗
    var showTypeLibrary by remember { mutableStateOf(false) }
    // 卡片左上角刷新按钮：当前正在重新截取封面的设备（null=无）
    var coverRefreshDevice by remember { mutableStateOf<AggDevice?>(null) }

    // 卡片左上角刷新按钮：重新截取该设备此刻画面作为封面（对齐参考项目 refresh_one_cover）
    fun startRefreshCover(dev: AggDevice) {
        val displayName = AggPrefs.displayName(context, dev.platform, dev.deviceId, dev.name)
        if (!dev.online) {
            Toast.makeText(context, "设备离线，暂时无法刷新封面", Toast.LENGTH_SHORT).show()
            return
        }
        if (coverRefreshDevice != null) {
            Toast.makeText(context, "正在截取封面，请稍等", Toast.LENGTH_SHORT).show()
            return
        }
        if (!AggMonitorStore.adapter(dev.platform).supportsLive) {
            DiagLog.w(TAG, "刷新封面被拦：${dev.platform.label} 实时观看尚未接入（$displayName）")
            Toast.makeText(context, "${dev.platform.label} 实时观看尚未接入，暂不能刷新封面", Toast.LENGTH_SHORT).show()
            return
        }
        DiagLog.i(TAG, "点击卡片刷新按钮：${dev.platform.label} $displayName（${dev.deviceId}）")
        coverRefreshDevice = dev
    }

    // 卡片菜单动作处理（对齐参考项目 DeviceCard.contextMenuEvent 动作清单）
    fun handleDeviceAction(action: DeviceMenuAction, dev: AggDevice) {
        val displayName = AggPrefs.displayName(context, dev.platform, dev.deviceId, dev.name)
        DiagLog.i(TAG, "卡片菜单操作：${action.label} -> ${dev.platform.label} $displayName（${dev.deviceId}）")
        when (action) {
            DeviceMenuAction.REFRESH_STATUS -> scope.launch {
                val ad = AggMonitorStore.adapter(dev.platform)
                if (ad.state != AggAccountState.ONLINE) {
                    Toast.makeText(context, "「${dev.platform.label}」平台未登录，请先登录", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val before = dev.online
                Toast.makeText(context, "正在刷新「$displayName」在线状态…", Toast.LENGTH_SHORT).show()
                AggMonitorStore.refreshPlatform(context, dev.platform)
                val updated = AggMonitorStore.devices[dev.platform]?.firstOrNull { it.deviceId == dev.deviceId }
                if (updated == null) {
                    DiagLog.w(TAG, "刷新状态：账号下已查不到 $displayName（${dev.deviceId}）")
                    Toast.makeText(context, "账号下已查不到该设备（可能已被移除）", Toast.LENGTH_SHORT).show()
                } else if (updated.online) {
                    DiagLog.i(TAG, "刷新状态：$displayName 已上线（before=$before）")
                    Toast.makeText(context, "「$displayName」已上线 ✓", Toast.LENGTH_SHORT).show()
                } else {
                    val ot = updated.offlineTime
                    DiagLog.i(TAG, "刷新状态：$displayName 仍离线（最后离线=$ot）")
                    Toast.makeText(
                        context,
                        "「$displayName」仍在离线" + if (ot.isNotBlank()) "（最后离线 $ot）" else "",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            DeviceMenuAction.VIEW_COVER -> coverDevice = dev
            DeviceMenuAction.OPEN_WEB_UI -> infoDialog = "设备管理页" to listOf(
                "设备" to displayName,
                "说明" to "大华 Web 管理页需通过 Tou 隧道（P2PDll）映射本地端口实现，Android 端暂未接入；可先在参考 PC 客户端使用该功能。",
            )
            DeviceMenuAction.SD_PLAYBACK -> {
                val ad = AggMonitorStore.adapter(AggPlatform.QLY)
                if (ad.state != AggAccountState.ONLINE) {
                    Toast.makeText(context, "千里眼平台未登录，请先登录", Toast.LENGTH_SHORT).show()
                    return
                }
                DiagLog.i(TAG, "打开 SD 卡回放：$displayName（${dev.deviceId}，协议栈=${dev.videoPlatform}）")
                // 若该设备正在刷新封面，先停掉封面会话，避免抢占设备单路流
                if (coverRefreshDevice?.deviceId == dev.deviceId) coverRefreshDevice = null
                playbackDevice = dev
            }
            DeviceMenuAction.FETCH_RTSP -> scope.launch {
                val ad = AggMonitorStore.adapter(dev.platform)
                if (dev.platform == AggPlatform.QLY && dev.videoPlatform == 10) {
                    Toast.makeText(context, "该设备为 closeli 协议栈，无 RTSP 地址", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                if (!ad.supportsLive) {
                    Toast.makeText(context, "该平台暂不支持获取 RTSP 地址", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                Toast.makeText(context, "正在获取 RTSP 地址…", Toast.LENGTH_SHORT).show()
                val result = withContext(Dispatchers.IO) {
                    runCatching { ad.liveSource(context, dev)?.url.orEmpty() }
                }
                result.onSuccess { url ->
                    if (url.isBlank()) {
                        Toast.makeText(context, "未获取到 RTSP 地址", Toast.LENGTH_SHORT).show()
                    } else {
                        DiagLog.i(TAG, "RTSP 地址已获取（长度=${url.length}）：$displayName")
                        infoDialog = "千里眼 RTSP 地址" to listOf(
                            "设备" to displayName,
                            "RTSP 地址" to url,
                            "说明" to "取流票据约 1 小时，超期后重新长按设备卡片获取即可",
                        )
                    }
                }.onFailure { e ->
                    DiagLog.e(TAG, "获取 RTSP 地址失败（$displayName）：${e.message}", e)
                    Toast.makeText(context, "获取 RTSP 地址失败：${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
            DeviceMenuAction.VIEW_TYPE_LIBRARY -> showTypeLibrary = true
            DeviceMenuAction.DEVICE_INFO -> {
                if (dev.platform == AggPlatform.HEJIAQIN) {
                    // 和家亲：后台查官方类型库/fullInfo/macCap/凭证摘要，分组弹窗展示
                    Toast.makeText(context, "正在查询设备信息…", Toast.LENGTH_SHORT).show()
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            runCatching {
                                (AggMonitorStore.adapter(AggPlatform.HEJIAQIN) as HejiaqinAdapter)
                                    .deviceInfo(context, dev.deviceId)
                            }
                        }
                        res.onSuccess { sections ->
                            infoSections = "设备信息与凭证" to sections
                        }.onFailure { e ->
                            DiagLog.w(TAG, "查询和家亲设备信息失败（$displayName）：${e.message}")
                            Toast.makeText(context, "查询设备信息失败：${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return
                }
                val nick = AggPrefs.nickname(context, dev.platform, dev.deviceId)
                val rows = mutableListOf(
                    "平台" to dev.platform.label,
                    "设备标识" to dev.deviceId,
                    "实际名称" to dev.name,
                    "自定义昵称" to nick.ifBlank { "（未设置）" },
                    "设备型号" to dev.model.ifBlank { "（未知）" },
                    "在线状态" to (
                        if (dev.online) "在线" else "离线" +
                            if (dev.offlineTime.isNotBlank()) "（最后离线 ${dev.offlineTime}）" else ""
                        ),
                )
                if (dev.platform == AggPlatform.DAHUA) {
                    rows += "凭证说明" to "playInfo 解密与 Tou 隧道凭据需大华原生库，Android 端暂未接入"
                }
                if (dev.platform == AggPlatform.QLY) {
                    rows += "设备凭证" to if (dev.deviceToken.isNotBlank()) "deviceToken 已缓存（${dev.deviceToken.length} 位，不展开）" else "deviceToken 缺失，请刷新设备列表"
                    rows += "协议栈" to if (dev.videoPlatform == 10) {
                        "closeli（IPC-CMCC-E437 等；WSS + 自定义 FLV，支持直播/封面/对讲/SD 回放）"
                    } else {
                        "vnsp（C4651 等；relay RTSP 直播 + vnsp WSS 对讲 + SD 回放）"
                    }
                    if (dev.productKey.isNotBlank()) {
                        rows += "productKey" to "已缓存（${dev.productKey.length} 位，不展开）"
                    }
                }
                infoDialog = "设备信息与凭证" to rows
            }
            DeviceMenuAction.SET_NICKNAME -> nicknameDevice = dev
            DeviceMenuAction.SHOW_REAL_NAME -> infoDialog = "实际名称" to listOf(
                "平台" to dev.platform.label,
                "设备标识" to dev.deviceId,
                "实际名称" to dev.name,
                "自定义昵称" to AggPrefs.nickname(context, dev.platform, dev.deviceId).ifBlank { "（未设置）" },
            )
        }
    }

    // 首次进入自动登录已保存凭据的平台（各平台并发、互不阻塞），并自动进入沉浸模式
    LaunchedEffect(Unit) {
        AggMonitorUiState.immersive = true
        AggMonitorStore.startup(context)
    }
    // 45 秒告警轮询：仅应用前台（RESUMED）运行；退后台自动停止，回前台先补拉一次
    val pollLifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(pollLifecycleOwner) {
        pollLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(3000)
            var pauseLogged = false
            while (true) {
                if (AggMonitorStore.isMessagePollingPaused()) {
                    if (!pauseLogged) {
                        DiagLog.i(TAG, "告警轮询处于凭据失效暂停中，等待重新登录或手动刷新恢复")
                        pauseLogged = true
                    }
                } else {
                    pauseLogged = false
                    AggMonitorStore.pollMessagesOnce(context)
                }
                delay(45000)
            }
        }
    }
    // 离开页面时复位沉浸态，避免下次进入残留（与相册页范式一致）
    DisposableEffect(Unit) {
        onDispose {
            AggMonitorUiState.immersive = false
            DiagLog.i(TAG, "离开聚合监控页，复位沉浸模式")
        }
    }
    // 回到前台时按设置页配置的节流时长刷新设备在线状态，避免长期后台驻留导致卡片显示过期的“在线”
    DisposableEffect(Unit) {
        val owner = context.findActivity() as? androidx.lifecycle.LifecycleOwner
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                scope.launch { AggMonitorStore.refreshIfStale(context) }
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    // 全平台刷新完成后按设置页开关/手动刷新排队自动截取在线设备封面（对齐 Python _queue_covers）
    LaunchedEffect(AggMonitorStore.refreshVersion) {
        val v = AggMonitorStore.refreshVersion
        if (v <= 0) return@LaunchedEffect
        val manual = pendingManualCovers
        pendingManualCovers = false
        val autoOn = AggPrefs.autoCover(context)
        if (!manual && !autoOn) return@LaunchedEffect
        val candidates = AggMonitorStore.devices.values.flatten()
            .filter { it.online && AggMonitorStore.adapter(it.platform).supportsLive }
        autoCoverQueue = candidates
        DiagLog.i(TAG, "封面队列：${if (manual) "手动刷新" else "自动封面"}触发，在线可截取 ${candidates.size} 台")
    }
    // 自动封面队列串行驱动：一次只截一台（复用 AggCoverRefresher 覆盖层），播直播/回放时暂停等待
    LaunchedEffect(autoCoverQueue, coverRefreshDevice, playingDevice, playbackDevice) {
        if (coverRefreshDevice != null || playingDevice != null || playbackDevice != null) return@LaunchedEffect
        if (autoCoverQueue.isEmpty()) return@LaunchedEffect
        val next = autoCoverQueue.first()
        autoCoverQueue = autoCoverQueue.drop(1)
        val live = AggMonitorStore.devices[next.platform]?.firstOrNull { it.deviceId == next.deviceId }
        if (live != null && live.online && AggMonitorStore.adapter(live.platform).supportsLive) {
            DiagLog.i(TAG, "自动截取封面队列开始：${live.platform.label} ${live.name}（${live.deviceId}）")
            coverRefreshDevice = live
        }
    }

    // 返回键梯子：设置页 → 直播覆盖层 → 消息 Tab 切回设备 Tab → 双击退出沉浸 → 双击返回主页
    var lastBackAt by remember { mutableLongStateOf(0L) }
    BackHandler {
        if (showSettings) {
            showSettings = false
            return@BackHandler
        }
        if (playbackDevice != null) {
            playbackDevice = null
            return@BackHandler
        }
        if (playingDevice != null) {
            playingDevice = null
            return@BackHandler
        }
        if (currentTab != 0) {
            currentTab = 0
            return@BackHandler
        }
        val window = my.bridge.com.ui.BackPressPrefs.homeWindowMs(context)
        val now = System.currentTimeMillis()
        if (AggMonitorUiState.immersive) {
            // 沉浸中：第 1 次提示，窗口内第 2 次退出沉浸（重新显示顶部 Tab 与底部工具栏）
            if (now - lastBackAt < window) {
                AggMonitorUiState.immersive = false
                lastBackAt = 0L
                DiagLog.i(TAG, "双击返回退出聚合监控沉浸模式")
            } else {
                lastBackAt = now
                Toast.makeText(context, "再按一次退出沉浸模式", Toast.LENGTH_SHORT).show()
            }
            return@BackHandler
        }
        if (now - lastBackAt < window) {
            onExitToHome()
        } else {
            lastBackAt = now
            Toast.makeText(context, "再按一次返回主页", Toast.LENGTH_SHORT).show()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏：标题 + 刷新 + 账号
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "聚合监控",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (refreshing || AggMonitorStore.loadingPlatforms.isNotEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                IconButton(onClick = {
                    if (!refreshing) {
                        refreshing = true
                        pendingManualCovers = true
                        DiagLog.i(TAG, "用户点击顶栏刷新：刷新全部平台设备列表")
                        scope.launch {
                            try {
                                AggMonitorStore.refreshAll(context)
                            } finally {
                                refreshing = false
                            }
                        }
                    }
                }) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新设备",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                IconButton(onClick = {
                    DiagLog.i(TAG, "用户打开聚合监控设置页")
                    showSettings = true
                }) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "设置",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                IconButton(onClick = {
                    DiagLog.i(TAG, "用户打开账号管理面板")
                    showAccounts = true
                }) {
                    Icon(
                        Icons.Filled.AccountCircle,
                        contentDescription = "账号管理",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            // 平台筛选芯片（全部 + 六平台；已登录平台显示彩色描边/底色/✓ 高亮）
            val orderVersion = AggMonitorStore.platformOrderVersion
            val order = remember(orderVersion) { AggPrefs.platformOrder(context) }
            val snapshots = AggMonitorStore.snapshots
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChipItem("全部", selected = filter.isBlank(), color = BrandBlue) {
                    if (filter.isNotBlank()) DiagLog.i(TAG, "筛选平台：全部")
                    filter = ""
                    AggPrefs.savePlatformFilter(context, "")
                }
                order.forEach { p ->
                    FilterChipItem(
                        label = p.label,
                        selected = filter == p.id,
                        color = p.color,
                        loggedIn = snapshots[p]?.state == AggAccountState.ONLINE,
                    ) {
                        if (filter != p.id) DiagLog.i(TAG, "筛选平台：${p.label}")
                        filter = p.id
                        AggPrefs.savePlatformFilter(context, p.id)
                    }
                }
            }

            // 二级 Tab：设备 / 消息（设备 Tab 右侧放网格/列表视图切换，消息 Tab 隐藏）
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("设备", "消息").forEachIndexed { index, title ->
                    val selected = currentTab == index
                    Column(
                        modifier = Modifier
                            .clickable {
                                if (currentTab != index) {
                                    DiagLog.i(TAG, "切换二级 Tab → $title")
                                    currentTab = index
                                }
                            }
                            .padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            title,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) BrandBlue else InactiveColor,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(3.dp)
                                .background(
                                    if (selected) BrandBlue else Color.Transparent,
                                    RoundedCornerShape(2.dp),
                                ),
                        )
                    }
                }
                if (currentTab == 0) {
                    Spacer(Modifier.weight(1f))
                    DeviceViewSwitch(
                        mode = viewMode,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .padding(end = 12.dp),
                        onChange = { next ->
                            if (next != viewMode) {
                                viewMode = next
                                AggPrefs.saveDeviceViewMode(context, next)
                                DiagLog.i(
                                    TAG,
                                    "设备页视图切换：${if (next == "list") "列表模式（每行 1 个）" else "网格模式（每行 2 个）"}",
                                )
                            }
                        },
                    )
                }
            }

            // 内容区
            Box(modifier = Modifier.weight(1f)) {
                when (currentTab) {
                    0 -> DeviceListContent(
                        context = context,
                        filter = filter,
                        viewMode = viewMode,
                        onPlay = { dev ->
                            val displayName = AggPrefs.displayName(context, dev.platform, dev.deviceId, dev.name)
                            DiagLog.i(TAG, "点击设备卡片：${dev.platform.label} $displayName（${dev.deviceId}，在线=${dev.online}，型号=${dev.model}）")
                            if (AggMonitorStore.adapter(dev.platform).supportsLive) {
                                // 进入直播强制恢复沉浸，隐藏主页顶部 Tab 与底部工具栏
                                AggMonitorUiState.immersive = true
                                playingDevice = dev
                            } else {
                                Toast.makeText(
                                    context,
                                    "${dev.platform.label} 实时观看将在后续阶段接入",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onAction = { action, dev -> handleDeviceAction(action, dev) },
                        onRefreshCover = { dev -> startRefreshCover(dev) },
                    )
                    1 -> MessagesPageContent(context = context, platformFilter = filter)
                }
            }
        }

        // 全屏直播覆盖层（盖住本页全部内容）
        val pd = playingDevice
        if (pd != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .background(Color.Black),
            ) {
                AggLivePlayer(
                    device = pd,
                    title = AggPrefs.displayName(context, pd.platform, pd.deviceId, pd.name),
                    onClose = { playingDevice = null },
                )
            }
        }

        // SD 卡回放覆盖层（千里眼 vnsp / closeli 双协议栈）
        val pbd = playbackDevice
        if (pbd != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .background(MaterialTheme.colorScheme.background),
            ) {
                QlyPlaybackPage(
                    device = pbd,
                    title = AggPrefs.displayName(context, pbd.platform, pbd.deviceId, pbd.name),
                    onClose = { playbackDevice = null },
                )
            }
        }

        // 单台封面刷新覆盖层（透明底 + 顶部提示，首帧保存后自动结束）
        coverRefreshDevice?.let { cd ->
            AggCoverRefresher(
                device = cd,
                title = AggPrefs.displayName(context, cd.platform, cd.deviceId, cd.name),
                onDone = { coverRefreshDevice = null },
            )
        }

        // 设置页覆盖层（移植 Python 客户端设置页）
        if (showSettings) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(3f)
                    .background(MaterialTheme.colorScheme.background),
            ) {
                AggSettingsPage(context = context, onBack = { showSettings = false })
            }
        }

        // 轮询新告警应用内横幅（可点击进入消息页；5 秒自动消失）
        val banner = AggMonitorStore.alertBanner
        if (banner != null) {
            LaunchedEffect(banner) {
                delay(5000)
                if (AggMonitorStore.alertBanner == banner) AggMonitorStore.clearAlertBanner()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(5f)
                    .padding(top = 8.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(BrandBlue)
                        .clickable {
                            DiagLog.i(TAG, "点击新告警横幅：跳转消息页并清除提示")
                            AggMonitorStore.clearAlertBanner()
                            currentTab = 1
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "新告警",
                        color = Color.White,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        banner,
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    // 账号面板弹窗
    if (showAccounts) {
        AccountPanelDialog(
            context = context,
            onDismiss = { showAccounts = false },
            onLogin = { p ->
                showAccounts = false
                loginPlatform = p
            },
        )
    }

    // 登录弹窗
    loginPlatform?.let { p ->
        AggLoginDialog(
            context = context,
            platform = p,
            onDismiss = { loginPlatform = null },
            onSuccess = { loginPlatform = null },
        )
    }

    // 卡片菜单：设置昵称弹窗
    nicknameDevice?.let { dev ->
        NicknameDialog(context = context, dev = dev, onDismiss = { nicknameDevice = null })
    }

    // 卡片菜单：查看封面弹窗
    coverDevice?.let { dev ->
        CoverDialog(
            context = context,
            dev = dev,
            coverVersion = AggMonitorStore.coverVersion,
            onDismiss = { coverDevice = null },
        )
    }

    // 卡片菜单：通用键值信息弹窗（设备信息与凭证 / 实际名称 / RTSP 地址 / 设备管理页说明）
    infoDialog?.let { (title, rows) ->
        AggInfoDialog(title = title, rows = rows, onDismiss = { infoDialog = null })
    }
    // 和家亲设备信息与凭证（分组滚动弹窗）
    infoSections?.let { (title, sections) ->
        AggSectionInfoDialog(title = title, sections = sections, onDismiss = { infoSections = null })
    }
    // 和家亲设备类型库查看弹窗
    if (showTypeLibrary) {
        AggTypeLibraryDialog(onDismiss = { showTypeLibrary = false })
    }
}

/** 设备卡片长按菜单动作（对齐参考项目 DeviceCard.contextMenuEvent）。 */
private enum class DeviceMenuAction(val label: String) {
    REFRESH_STATUS("刷新状态"),
    VIEW_COVER("查看封面"),
    OPEN_WEB_UI("浏览器打开设备管理页"),
    SD_PLAYBACK("SD 卡回放"),
    FETCH_RTSP("获取 RTSP 地址"),
    VIEW_TYPE_LIBRARY("查看设备类型库"),
    DEVICE_INFO("设备信息与凭证"),
    SET_NICKNAME("设置昵称"),
    SHOW_REAL_NAME("显示实际名称"),
}

/** 按参考项目规则生成某设备卡片的菜单动作列表（closeli 设备隐藏「获取 RTSP 地址」）。 */
private fun menuActionsFor(device: AggDevice): List<DeviceMenuAction> {
    val items = mutableListOf(DeviceMenuAction.REFRESH_STATUS, DeviceMenuAction.VIEW_COVER)
    if (device.platform == AggPlatform.DAHUA) items.add(DeviceMenuAction.OPEN_WEB_UI)
    if (device.platform == AggPlatform.QLY) {
        items.add(DeviceMenuAction.SD_PLAYBACK)
        if (device.videoPlatform != 10) items.add(DeviceMenuAction.FETCH_RTSP)
    }
    if (device.platform == AggPlatform.HEJIAQIN) items.add(DeviceMenuAction.VIEW_TYPE_LIBRARY)
    items += DeviceMenuAction.DEVICE_INFO
    items += DeviceMenuAction.SET_NICKNAME
    items += DeviceMenuAction.SHOW_REAL_NAME
    return items
}

/** 卡片角标简称（对齐参考项目 _card_short：大华/乔安/小翼用简称，其余用平台名）。 */
private fun cardShortLabel(platform: AggPlatform): String = when (platform) {
    AggPlatform.DAHUA -> "大华"
    AggPlatform.QIAOAN -> "乔安"
    AggPlatform.XIAOYI -> "小翼"
    else -> platform.label
}

/** 通用键值信息弹窗：逐行展示键值 + 一键复制全部。 */
@Composable
private fun AggInfoDialog(title: String, rows: List<Pair<String, String>>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                rows.forEach { (k, v) ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text(k, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val text = rows.joinToString("\n") { "${it.first}：${it.second}" }
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText(title, text))
                Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                DiagLog.i(TAG, "弹窗内容已复制到剪贴板：$title（${text.length} 字符）")
            }) { Text("复制全部") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 查看封面弹窗：读取本地封面缓存放大展示。 */
@Composable
private fun CoverDialog(context: Context, dev: AggDevice, coverVersion: Int, onDismiss: () -> Unit) {
    val file = remember(dev.platform, dev.deviceId, coverVersion) {
        AggPrefs.coverFile(context, dev.platform, dev.deviceId)
    }
    val lastMod = remember(coverVersion, file.path) {
        if (file.exists()) file.lastModified() else 0L
    }
    val bmp by produceState<ImageBitmap?>(initialValue = null, file.path, lastMod) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
            }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "查看封面 · ${AggPrefs.displayName(context, dev.platform, dev.deviceId, dev.name)}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val b = bmp
                if (b != null) {
                    Image(
                        bitmap = b,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    )
                } else {
                    Text(
                        "暂无封面\n进入实时观看后会自动保存首帧作为设备封面",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 设置昵称弹窗：留空提交 = 清除昵称恢复实际名称。 */
@Composable
private fun NicknameDialog(context: Context, dev: AggDevice, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(AggPrefs.nickname(context, dev.platform, dev.deviceId)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置昵称", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "设备：${dev.name}\n标识：${dev.deviceId}（云端改名不影响昵称映射）\n留空提交 = 清除昵称恢复原名",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("自定义昵称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                AggPrefs.setNickname(context, dev.platform, dev.deviceId, text)
                AggMonitorStore.onNicknameChanged()
                DiagLog.i(TAG, "设置昵称：${dev.platform.label} ${dev.deviceId} -> '${text.trim()}'")
                Toast.makeText(
                    context,
                    if (text.trim().isEmpty()) "已清除昵称" else "昵称已保存",
                    Toast.LENGTH_SHORT,
                ).show()
                onDismiss()
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 筛选芯片（自定义轻量样式）。
 *
 * 平台芯片支持三态：默认灰（未登录）、已登录（平台色浅底 + 描边 + 文字激活 + 末尾 ✓）、
 * 选中（更强底色 + 平台色描边）。消息类型芯片只用默认/选中两态。
 */
@Composable
private fun FilterChipItem(
    label: String,
    selected: Boolean,
    color: Color,
    loggedIn: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val active = selected || loggedIn
    val bgColor = when {
        selected -> color.copy(alpha = 0.20f)
        loggedIn -> color.copy(alpha = 0.10f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val borderColor = when {
        selected -> color
        loggedIn -> color.copy(alpha = 0.55f)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .clip(shape)
            .background(bgColor, shape)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(
                    if (active) color else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    CircleShape,
                ),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            color = if (active) color else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (loggedIn) {
            Spacer(Modifier.width(4.dp))
            Text(
                "✓",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = color,
            )
        }
    }
}

/**
 * 设备列表页：按平台分组展示设备卡片。
 *
 * - 无筛选时只展示有设备的平台分组（附总设备数/在线数）；
 * - 筛选到具体平台时，无设备/未登录/待接入显示对应引导文案；
 * - 点击设备卡片进入实时直播。
 */
@Composable
private fun DeviceListContent(
    context: Context,
    filter: String,
    viewMode: String,
    onPlay: (AggDevice) -> Unit,
    onAction: (DeviceMenuAction, AggDevice) -> Unit,
    onRefreshCover: (AggDevice) -> Unit,
) {
    val orderVersion = AggMonitorStore.platformOrderVersion
    val order = remember(orderVersion) { AggPrefs.platformOrder(context) }
    val devicesMap = AggMonitorStore.devices
    val snapshots = AggMonitorStore.snapshots
    val loading = AggMonitorStore.loadingPlatforms
    val coverVersion = AggMonitorStore.coverVersion
    val nicknameVersion = AggMonitorStore.nicknameVersion
    val shown = if (filter.isBlank()) order else order.filter { it.id == filter }
    val allDevices = shown.flatMap { devicesMap[it].orEmpty() }
    val onlineCount = allDevices.count { it.online }

    Column(Modifier.fillMaxSize()) {
        if (filter.isBlank()) {
            Text(
                "共 ${allDevices.size} 台设备 · 在线 $onlineCount 台",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        if (allDevices.isEmpty() && loading.isEmpty()) {
            // 空态：区分「全部无设备」与「筛选平台无设备/未登录/待接入」
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        Icons.Filled.Videocam,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    if (filter.isNotBlank()) {
                        val p = AggPlatform.fromId(filter)
                        val snap = p?.let { snapshots[it] }
                        Text(
                            snap?.message ?: "暂无设备",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (p != null && snap != null &&
                            snap.state == AggAccountState.NONE && !AggMonitorStore.isPlaceholder(p)
                        ) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "点击右上角「账号」登录 ${p.label} 账号后拉取设备",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        Text("还没有设备", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "点击右上角「账号」登录平台账号后拉取设备",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else if (viewMode == "list") {
            // 列表模式：每行 1 个横向卡片
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                shown.forEach { p ->
                    val list = devicesMap[p].orEmpty()
                    if (list.isEmpty()) return@forEach
                    item(key = "header_${p.id}") {
                        PlatformHeader(
                            platform = p,
                            count = list.size,
                            snapshot = snapshots[p],
                            loading = p in loading,
                        )
                    }
                    items(items = list, key = { "${p.id}_${it.deviceId}" }) { dev ->
                        AggDeviceCard(
                            context = context,
                            device = dev,
                            coverVersion = coverVersion,
                            nicknameVersion = nicknameVersion,
                            listMode = true,
                            onClick = { onPlay(dev) },
                            onAction = onAction,
                            onRefreshCover = { onRefreshCover(dev) },
                        )
                    }
                }
            }
        } else {
            // 网格模式（默认）：每行 2 个卡片
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                shown.forEach { p ->
                    val list = devicesMap[p].orEmpty()
                    if (list.isEmpty()) return@forEach
                    item(key = "header_${p.id}", span = { GridItemSpan(maxLineSpan) }) {
                        PlatformHeader(
                            platform = p,
                            count = list.size,
                            snapshot = snapshots[p],
                            loading = p in loading,
                        )
                    }
                    items(items = list, key = { "${p.id}_${it.deviceId}" }) { dev ->
                        AggDeviceCard(
                            context = context,
                            device = dev,
                            coverVersion = coverVersion,
                            nicknameVersion = nicknameVersion,
                            onClick = { onPlay(dev) },
                            onAction = onAction,
                            onRefreshCover = { onRefreshCover(dev) },
                        )
                    }
                }
            }
        }
    }
}

/** 平台分组抬头：平台色点 + 平台名 + 设备数 + 非在线状态提示 + 加载指示。 */
@Composable
private fun PlatformHeader(
    platform: AggPlatform,
    count: Int,
    snapshot: AggAccountSnapshot?,
    loading: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(platform.color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(platform.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text("$count 台", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (snapshot != null && snapshot.state != AggAccountState.ONLINE) {
            Spacer(Modifier.width(8.dp))
            Text(
                snapshot.message,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (loading) {
            Spacer(Modifier.width(8.dp))
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
        }
    }
}

/**
 * 设备卡片（对齐参考项目 DeviceCard）：
 * - 在线：绿色描边 + 正常封面 + 绿色「● 在线」状态文字；
 * - 离线：灰色描边 + 封面深色遮罩「设备离线 / 最后离线 xx」+ 灰色「● 离线」+ 标题变灰；
 * - 单击进入实时观看，长按弹出右键菜单（刷新状态/查看封面/平台专属/设备信息/设置昵称/显示实际名称）；
 * - 封面文件变化（coverVersion 自增）或昵称变化（nicknameVersion 自增）时自动刷新。
 */
/** 设备页视图切换：两段式分段按钮（左网格每行2个 / 右列表每行1个），选中段品牌蓝底白图标。 */
@Composable
private fun DeviceViewSwitch(
    mode: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                RoundedCornerShape(10.dp),
            )
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        DeviceViewSwitchSegment(
            icon = Icons.Filled.GridView,
            label = "网格视图（每行 2 个）",
            selected = mode != "list",
            onClick = { onChange("grid") },
        )
        DeviceViewSwitchSegment(
            icon = Icons.Filled.ViewList,
            label = "列表视图（每行 1 个）",
            selected = mode == "list",
            onClick = { onChange("list") },
        )
    }
}

/** 视图切换分段项：图标按钮，选中品牌蓝底白图标。 */
@Composable
private fun DeviceViewSwitchSegment(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(34.dp)
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) BrandBlue else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(17.dp),
        )
    }
}

/** 设备封面区域（网格/列表共用）：封面图、离线遮罩、左上刷新按钮、左下刷新时间角标。 */
@Composable
private fun DeviceCoverBox(
    device: AggDevice,
    displayName: String,
    cover: ImageBitmap?,
    lastMod: Long,
    onRefreshCover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.background(Color(0xFF10141A))) {
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无封面", color = Color(0xFF8A919F), fontSize = 12.sp)
            }
        }
        // 离线遮罩：深色半透明覆盖封面 + 居中提示（一眼区分在线/离线）
        if (!device.online) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color(0xB3000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "设备离线",
                        color = Color(0xFFE6EAF0),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (device.offlineTime.isNotBlank()) {
                        Text(
                            "最后离线 ${device.offlineTime}",
                            color = Color(0xFFB7C0CC),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        // 左上角刷新按钮（仅在线设备显示，与参考项目 DeviceCard.rbtn 对齐）
        if (device.online) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .clickable(onClick = onRefreshCover),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "刷新封面",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        // 左下角刷新时间角标（有封面时显示：近 5 分钟为绿色「实时画面」，否则「上次画面」）
        if (lastMod > 0) {
            val nowMs = System.currentTimeMillis()
            val isFresh = nowMs - lastMod < 5 * 60 * 1000L
            val timeText = remember(lastMod, isFresh) {
                val pattern = if (isFresh) "HH:mm:ss" else "MM-dd HH:mm:ss"
                runCatching {
                    java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
                        .format(java.util.Date(lastMod))
                }.getOrDefault("")
            }
            Text(
                (if (isFresh) "实时画面 " else "上次画面 ") + timeText,
                color = Color.White,
                fontSize = 10.sp,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .background(
                        if (isFresh) Color(0xCC1F9D55) else Color(0xAA000000),
                        RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AggDeviceCard(
    context: Context,
    device: AggDevice,
    coverVersion: Int,
    nicknameVersion: Int,
    listMode: Boolean = false,
    onClick: () -> Unit,
    onAction: (DeviceMenuAction, AggDevice) -> Unit,
    onRefreshCover: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val displayName = remember(device.platform, device.deviceId, device.name, nicknameVersion) {
        AggPrefs.displayName(context, device.platform, device.deviceId, device.name)
    }
    val coverFile = remember(device.platform, device.deviceId) {
        AggPrefs.coverFile(context, device.platform, device.deviceId)
    }
    // 依赖 coverVersion 与文件修改时间去重触发解码
    val lastMod = remember(coverVersion, coverFile.path) {
        if (coverFile.exists()) coverFile.lastModified() else 0L
    }
    val cover by produceState<ImageBitmap?>(initialValue = null, coverFile.path, lastMod) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (coverFile.exists()) {
                    BitmapFactory.decodeFile(coverFile.absolutePath)?.asImageBitmap()
                } else {
                    null
                }
            }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(12.dp)
    val onlineColor = Color(0xFF34C77B)
    val offlineColor = Color(0xFF9AA1AC)
    val cardModifier = Modifier
        .clip(shape)
        .background(
            if (device.online) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            shape,
        )
        .border(
            if (device.online) 1.5.dp else 1.dp,
            if (device.online) onlineColor else Color(0xFFB8BFC9),
            shape,
        )
        .combinedClickable(
            onClick = onClick,
            onLongClick = {
                DiagLog.i(TAG, "长按设备卡片：${device.platform.label} $displayName（${device.deviceId}）")
                menuOpen = true
            },
        )
    Box {
        if (listMode) {
            // 列表模式：左侧 132dp 封面 + 右侧设备信息，每行 1 个
            Row(
                modifier = cardModifier,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DeviceCoverBox(
                    device = device,
                    displayName = displayName,
                    cover = cover,
                    lastMod = lastMod,
                    onRefreshCover = onRefreshCover,
                    modifier = Modifier
                        .width(132.dp)
                        .aspectRatio(16f / 10f),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        displayName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (device.online) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            cardShortLabel(device.platform),
                            color = Color.White,
                            fontSize = 10.sp,
                            modifier = Modifier
                                .background(device.platform.color, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            device.model.ifBlank { displayName },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        if (device.online) "● 在线" else "● 离线",
                        fontSize = 11.sp,
                        color = if (device.online) onlineColor else offlineColor,
                    )
                }
            }
        } else {
            // 网格模式（默认）：封面在上 + 信息行在下，每行 2 个
            Column(modifier = cardModifier) {
                DeviceCoverBox(
                    device = device,
                    displayName = displayName,
                    cover = cover,
                    lastMod = lastMod,
                    onRefreshCover = onRefreshCover,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                )
                // 封面下方信息行：平台角标 + 昵称/原名 + 在线状态（对齐参考项目 DeviceCard 布局）
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        cardShortLabel(device.platform),
                        color = Color.White,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .background(device.platform.color, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        displayName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (device.online) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (device.online) "● 在线" else "● 离线",
                        fontSize = 11.sp,
                        color = if (device.online) onlineColor else offlineColor,
                    )
                }
            }
        }
        // 卡片长按菜单（每一项之间加分隔线，对齐参考项目右键菜单）
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            val actions = menuActionsFor(device)
            actions.forEachIndexed { index, action ->
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    )
                }
                DropdownMenuItem(
                    text = { Text(action.label, fontSize = 13.sp) },
                    onClick = {
                        menuOpen = false
                        onAction(action, device)
                    },
                )
            }
        }
    }
}

/**
 * 账号面板弹窗：六平台分行展示状态、脱敏账号、登录/退出/退出全部。
 *
 * 占位平台显示「后续阶段接入」并禁用登录；已接入平台可登录/重登/退出。
 */
@Composable
private fun AccountPanelDialog(
    context: Context,
    onDismiss: () -> Unit,
    onLogin: (AggPlatform) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val orderVersion = AggMonitorStore.platformOrderVersion
    val order = remember(orderVersion) { AggPrefs.platformOrder(context) }
    val snapshots = AggMonitorStore.snapshots
    val loading = AggMonitorStore.loadingPlatforms

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("账号管理", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                order.forEach { p ->
                    val snap = snapshots[p] ?: AggAccountSnapshot(p)
                    val placeholder = AggMonitorStore.isPlaceholder(p)
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(8.dp).background(p.color, CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (placeholder) "待接入" else stateLabel(snap.state),
                                        fontSize = 11.sp,
                                        color = if (placeholder) InactiveColor else stateColor(snap.state),
                                    )
                                }
                                val sub = when {
                                    placeholder -> "后续阶段接入"
                                    snap.username.isNotBlank() -> "${snap.username} · ${snap.message}"
                                    else -> snap.message
                                }
                                Text(
                                    sub,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (p in loading) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else if (!placeholder) {
                                if (snap.state == AggAccountState.ONLINE || snap.username.isNotBlank()) {
                                    TextButton(
                                        onClick = { scope.launch { AggMonitorStore.logout(context, p) } },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    ) { Text("退出", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                                TextButton(
                                    onClick = { onLogin(p) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                ) { Text(if (snap.state == AggAccountState.ONLINE) "重登" else "登录", fontSize = 12.sp) }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(onClick = { AggMonitorStore.logoutAll(context) }) {
                Text("退出全部", color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

/** 平台状态中文名。 */
private fun stateLabel(state: AggAccountState): String = when (state) {
    AggAccountState.ONLINE -> "在线"
    AggAccountState.OFFLINE -> "已失效"
    AggAccountState.ERROR -> "异常"
    AggAccountState.NONE -> "未登录"
}

/** 平台状态配色（对齐参考项目四态色）。 */
private fun stateColor(state: AggAccountState): Color = when (state) {
    AggAccountState.ONLINE -> Color(0xFF2E9E5B)
    AggAccountState.OFFLINE -> Color(0xFFEFAA17)
    AggAccountState.ERROR -> Color(0xFFE8463A)
    AggAccountState.NONE -> InactiveColor
}

/**
 * 账号登录弹窗：账号 + 密码 + 记住密码，登录走后端 IO 并在弹窗内显示错误。
 */
@Composable
private fun AggLoginDialog(
    context: Context,
    platform: AggPlatform,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val savedCred = remember(platform) { AggPrefs.loadCred(context, platform) }
    var username by remember {
        mutableStateOf(savedCred["username"].orEmpty().ifBlank { AggDefaults.USERNAME })
    }
    var password by remember {
        mutableStateOf(savedCred["password"].orEmpty().ifBlank { AggDefaults.password(platform) })
    }
    var remember by remember { mutableStateOf(true) }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("登录 ${platform.label}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("账号") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = if (showPassword) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        Text(
                            if (showPassword) "隐藏" else "显示",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { showPassword = !showPassword }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("记住密码", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = remember, onCheckedChange = { remember = it }, enabled = !busy)
                }
                val err = error
                if (err != null) {
                    Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (busy) return@TextButton
                    if (username.isBlank() || password.isBlank()) {
                        error = "请输入账号和密码"
                        return@TextButton
                    }
                    busy = true
                    error = null
                    scope.launch {
                        val err = AggMonitorStore.login(context, platform, username, password, remember)
                        busy = false
                        if (err == null) onSuccess() else error = err
                    }
                },
                enabled = !busy,
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("登录")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        },
    )
}
