package my.bridge.com.aggmonitor

import android.app.Activity
import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Environment
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.bridge.com.R
import my.bridge.com.core.common.DiagLog
import my.bridge.com.ui.BackPressPrefs
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAG = "聚合监控"
private const val MIN_SCALE = 1f
private const val MAX_SCALE = 6f

/** 限制放大后的平移范围，避免画面被拖出屏幕。 */
private fun clampOffset(raw: Offset, scale: Float, width: Int, height: Int): Offset {
    if (scale <= MIN_SCALE || width <= 0 || height <= 0) return Offset.Zero
    val maxX = (scale - 1f) * width / 2f
    val maxY = (scale - 1f) * height / 2f
    return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
}

/** 从 Context 逐级解包 Activity（用于横竖屏切换）。 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 后台清理作用域：离开播放页时的 stopLive 放到 IO 线程，避免主线程被管理器锁/网络阻塞。 */
private val liveCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** 返回平台对讲不可用的原因；空表示支持云对讲。 */
private fun talkUnsupportedReason(device: AggDevice): String? = when (device.platform) {
    AggPlatform.DAHUA -> "大华云联对讲协议尚未实装，暂不可用"
    AggPlatform.XIAOYI -> "小翼管家对讲待接入，暂不可用"
    else -> null
}

/** 返回平台/设备云台不可用的原因；空表示支持云台控制。 */
private fun ptzUnsupportedReason(device: AggDevice): String? = when (device.platform) {
    AggPlatform.DAHUA -> "大华云联云台参考端挂起等设备，暂不可用"
    AggPlatform.HEJIAQIN -> "和家亲平台下全部设备无云台能力（macCap ptz=false）"
    AggPlatform.QLY -> "千里眼平台下全部设备无云台（当前机型不支持）"
    AggPlatform.QIAOAN -> if (device.p2pType == 0 && device.deviceId.endsWith("#1")) {
        "乔安枪机单看（#1）无云台，云台在球机通道"
    } else {
        null
    }
    else -> null
}

/** 云台松手是否需要发送显式停止命令（乔安/小翼；Wosee 停发即自动停转）。 */
private fun ptzStopExplicit(platform: AggPlatform): Boolean =
    platform == AggPlatform.QIAOAN || platform == AggPlatform.XIAOYI

/** 云台按住心跳间隔（毫秒）：乔安官方 300ms，Wosee/小翼 500ms。 */
private fun ptzHeartbeatMs(platform: AggPlatform): Long =
    if (platform == AggPlatform.QIAOAN) 300L else 500L

/** 云台方向 → 统一 (h, v) 速度向量（+h 右、+v 上，幅度 ±5）。 */
private fun ptzVector(dir: String): Pair<Int, Int> = when (dir) {
    "up" -> 0 to 5
    "down" -> 0 to -5
    "left" -> -5 to 0
    else -> 5 to 0
}

/** 云台方向中文名（日志与状态文案用）。 */
private fun ptzDirLabel(dir: String): String = when (dir) {
    "up" -> "向上"
    "down" -> "向下"
    "left" -> "向左"
    else -> "向右"
}

/**
 * 聚合监控全屏直播播放器（P1：千里眼 relay RTSP）。
 *
 * 流程：
 * 1. 后台向适配器取实时播放地址（千里眼 = vnplayer BFF relay RTSP）；
 * 2. Media3 ExoPlayer + RtspMediaSource（强制 RTP over TCP）播放；
 * 3. 首帧渲染后从 TextureView 抓取一帧保存为设备封面，并通知设备列表刷新；
 * 4. 失败/断开显示错误与重试按钮（重新取址重建媒体源）；
 * 5. 离开组合时释放播放器（保证设备单路观看会话释放）。
 */
@Composable
fun AggLivePlayer(device: AggDevice, title: String = device.name, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 与收音机互斥：进入聚合监控直播播放页时暂停后台收音机，避免两路音频叠音
    androidx.compose.runtime.LaunchedEffect(Unit) {
        my.bridge.com.radio.RadioController.pauseIfPlaying()
    }
    var status by remember { mutableStateOf("正在获取云端播放地址…") }
    var connected by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var showAudioSettings by remember { mutableStateOf(false) }
    // 直播沉浸控制：点屏显示/隐藏控制栏（连接成功后 4 秒自动隐藏）
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsTick by remember { mutableIntStateOf(0) }
    // 画面数字缩放/平移状态
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // 顶部栏/底部控制栏在播放器内的边界：用于避免点击控制栏时空透到画面手势层导致“隐藏后又显示”
    var topBarBottom by remember { mutableFloatStateOf(0f) }
    var bottomPanelTop by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    // 应用内音量（0~1，映射 ExoPlayer.setVolume；按平台+设备ID 分开持久化记忆）
    val initialVolume = remember(device.deviceId) {
        AggPrefs.playerVolume(context, device.platform, device.deviceId)
    }
    var volume by remember(device.deviceId) { mutableFloatStateOf(initialVolume) }
    var lastVolume by remember(device.deviceId) {
        mutableFloatStateOf(if (initialVolume > 0.001f) initialVolume else 1f)
    }
    // 云对讲状态：idle 待机 / starting 开启中 / talking 对讲中
    var talkState by remember { mutableStateOf("idle") }
    var talkLevel by remember { mutableFloatStateOf(0f) }
    var talkT0 by remember { mutableLongStateOf(0L) }
    var talkStartAt by remember { mutableLongStateOf(0L) }
    var talkElapsed by remember { mutableIntStateOf(0) }
    var wavePhase by remember { mutableFloatStateOf(0f) }
    // 直播录像状态（当前仅千里眼双协议栈支持：closeli 旁路直播流、vnsp 另取 WSS 直播流）
    var recording by remember { mutableStateOf(false) }
    var recordBusy by remember { mutableStateOf(false) }
    var recordPath by remember { mutableStateOf<String?>(null) }
    // 录像读秒：开始录像时的单调时钟基准与当前已录秒数（顶部栏显示“录像中 m:ss”）
    var recordStartAt by remember { mutableLongStateOf(0L) }
    var recordElapsed by remember { mutableIntStateOf(0) }
    // 横屏播放状态：以实际屏幕方向为准（点击底部横屏/竖屏按钮切换，退出直播恢复自动旋转）
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 云台控制状态：面板展开 / 当前按住方向 / 面板尺寸与拖动位置（像素，按摄像头+横竖屏记忆）
    val ptzReason = remember(device) { ptzUnsupportedReason(device) }
    var ptzOpen by remember { mutableStateOf(false) }
    var ptzDir by remember { mutableStateOf("") }
    var ptzStopped by remember { mutableStateOf(false) }
    var ptzPanelSize by remember { mutableStateOf(IntSize.Zero) }
    var playerSize by remember { mutableStateOf(IntSize.Zero) }
    var ptzPosX by remember { mutableFloatStateOf(Float.NaN) }
    var ptzPosY by remember { mutableFloatStateOf(Float.NaN) }
    val ptzMode = if (isLandscape) "landscape" else "portrait"
    val ptzExec = remember {
        Executors.newSingleThreadExecutor { r -> Thread(r, "agg-ptz").apply { isDaemon = true } }
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { ptzExec.shutdownNow() } }
    }

    // 播放器随组合创建，离开组合立即释放（设备单路观看流约束）
    val exoPlayer = remember {
        // 六平台统一在 ExoPlayer PCM 阶段走 WebRTC APM（高通+降噪+AGC）
        ExoPlayer.Builder(context, AudioEnhanceRenderersFactory(context))
            .build()
            .apply {
                playWhenReady = true
                volume = initialVolume
            }
    }

    // 复位画面缩放与平移
    fun resetTransform() {
        scale = MIN_SCALE
        offset = Offset.Zero
        controlsTick++
    }

    // 设置目标缩放倍数并约束平移范围
    fun applyZoom(target: Float) {
        val ns = target.coerceIn(MIN_SCALE, MAX_SCALE)
        scale = ns
        offset = clampOffset(offset, ns, viewSize.width, viewSize.height)
        controlsTick++
        DiagLog.i(
            TAG,
            String.format(Locale.US, "画面缩放：%.1fx（%s %s）", ns, device.platform.label, title),
        )
    }

    // 请求系统重新分发 WindowInsets（横竖屏切换/系统栏显隐后避免 Compose 残留旧方向 inset）
    fun refreshWindowInsets() {
        val decor = activity?.window?.decorView ?: return
        decor.post {
            ViewCompat.requestApplyInsets(decor)
            decor.requestLayout()
        }
    }

    // 显示/隐藏系统状态栏与导航栏（横屏沉浸全屏时隐藏，竖屏/退出时恢复）
    fun applySystemBarsHidden(hidden: Boolean) {
        val act = activity ?: return
        val win = act.window ?: return
        val controller = WindowCompat.getInsetsController(win, win.decorView)
        if (hidden) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        refreshWindowInsets()
    }

    // 竖屏返回双击确认状态（第一次提示，窗口内第二次才关闭播放器）
    var lastBackAt by remember { mutableLongStateOf(0L) }

    // 切换横屏/竖屏播放并应用到 Activity（退出直播时恢复系统默认方向）
    fun toggleLandscape() {
        lastBackAt = 0L
        val next = !isLandscape
        activity?.requestedOrientation = if (next) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        controlsTick++
        DiagLog.i(
            TAG,
            "切换播放横竖屏：${if (next) "横屏" else "竖屏"}（${device.platform.label} $title）",
        )
    }

    // 横屏时隐藏系统状态栏/导航栏并扩展窗口；竖屏恢复显示
    LaunchedEffect(isLandscape) {
        applySystemBarsHidden(isLandscape)
        AggMonitorUiState.fullscreenLandscape = isLandscape
        // 旋转后系统 inset 更新有延迟，补一次刷新，避免带回横屏时的右侧导航栏 inset
        if (!isLandscape) {
            delay(120)
            refreshWindowInsets()
        }
        DiagLog.i(
            TAG,
            "直播系统栏：${if (isLandscape) "横屏隐藏系统状态栏/导航栏，窗口扩展全屏" else "竖屏恢复系统状态栏/导航栏"}（${device.platform.label} $title）",
        )
    }

    // 退出直播时恢复自动旋转方向与系统栏
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            applySystemBarsHidden(false)
            AggMonitorUiState.fullscreenLandscape = false
            refreshWindowInsets()
        }
    }

    // 同步应用内音量到 ExoPlayer
    LaunchedEffect(volume) {
        exoPlayer.volume = volume
    }

    // 复位对讲界面状态（不触发协议清理）
    fun resetTalkState() {
        talkState = "idle"
        talkLevel = 0f
        talkT0 = 0L
        talkElapsed = 0
    }

    // 云台面板位置钳制（限制在播放器内，留 6dp 边距）
    fun clampPtzPos(x: Float, y: Float): Pair<Float, Float> {
        val margin = 6f * context.resources.displayMetrics.density
        val maxX = (playerSize.width - ptzPanelSize.width - margin).coerceAtLeast(margin)
        val maxY = (playerSize.height - ptzPanelSize.height - margin).coerceAtLeast(margin)
        return x.coerceIn(margin, maxX) to y.coerceIn(margin, maxY)
    }

    // 记忆云台面板位置（归一化 0~1，按摄像头+横竖屏分别保存）
    fun persistPtzPanelPos() {
        if (ptzPosX.isNaN() || ptzPosY.isNaN() || ptzPanelSize.width <= 0 || playerSize.width <= 0) return
        val availW = (playerSize.width - ptzPanelSize.width).coerceAtLeast(1).toFloat()
        val availH = (playerSize.height - ptzPanelSize.height).coerceAtLeast(1).toFloat()
        AggPrefs.savePtzPanelPos(
            context, device.platform, device.deviceId, ptzMode,
            ptzPosX / availW, ptzPosY / availH,
        )
        DiagLog.i(
            TAG,
            "拖动云台面板：已按摄像头记忆位置（${device.platform.label} $title · ${if (isLandscape) "横屏" else "竖屏"}）",
        )
    }

    // 串行发送云台命令（单线程保证方向/停止顺序，避免主线程做网络发送）
    fun sendPtzAsync(h: Int, v: Int) {
        val adapter = AggMonitorStore.adapter(device.platform)
        val did = device.deviceId
        ptzExec.execute {
            val ok = runCatching { adapter.sendPtz(did, h, v) }.getOrDefault(false)
            if (!ok) DiagLog.w(TAG, "云台命令未受理（${device.platform.label} $title）：h=$h v=$v")
        }
    }

    // 松开/收起：停止重复发送；乔安/小翼发显式停止命令，Wosee 停发即自动停转
    fun stopPtzDir(reason: String) {
        val dir = ptzDir
        if (dir.isEmpty()) return
        ptzDir = ""
        ptzStopped = true
        val explicit = ptzStopExplicit(device.platform)
        if (explicit) sendPtzAsync(0, 0)
        DiagLog.i(
            TAG,
            "云台停止${ptzDirLabel(dir)}转动：${if (explicit) "已发显式停止命令" else "停发命令，设备自动停转"}，原因=$reason（${device.platform.label} $title）",
        )
    }

    // 开始按住某方向：进入转动状态，由 LaunchedEffect 持续按平台节拍重发
    fun startPtzDir(dir: String) {
        if (ptzReason != null) return
        if (talkState != "idle") {
            Toast.makeText(context, "对讲中，请先结束对讲再控制云台", Toast.LENGTH_SHORT).show()
            return
        }
        if (!connected || error != null) {
            Toast.makeText(context, "画面还没出来，等看到画面再控制云台", Toast.LENGTH_SHORT).show()
            return
        }
        if (ptzDir == dir) return
        if (ptzDir.isNotEmpty()) stopPtzDir("切换方向")
        ptzDir = dir
        ptzStopped = false
        controlsVisible = true
        controlsTick++
        val (h, v) = ptzVector(dir)
        DiagLog.i(
            TAG,
            "云台开始${ptzDirLabel(dir)}转动：h=$h v=$v（按住每 ${ptzHeartbeatMs(device.platform)}ms 重发，${device.platform.label} $title）",
        )
    }

    // 收起云台面板
    fun closePtzPanel(reason: String) {
        if (ptzDir.isNotEmpty()) stopPtzDir("收起云台面板")
        if (ptzOpen) {
            ptzOpen = false
            controlsTick++
            DiagLog.i(TAG, "收起云台面板：${device.platform.label} $title（原因=$reason）")
        }
    }

    // 点击云台按钮：支持平台展开/收起，不支持平台 Toast 说明原因
    fun handlePtzButton() {
        val reason = ptzReason
        if (reason != null) {
            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
            DiagLog.i(TAG, "云台不可用（${device.platform.label} $title）：$reason")
            return
        }
        if (ptzOpen) {
            closePtzPanel("点击云台按钮")
            return
        }
        if (talkState != "idle") {
            Toast.makeText(context, "对讲中，请先结束对讲再控制云台", Toast.LENGTH_SHORT).show()
            DiagLog.i(TAG, "云台不可用（${device.platform.label} $title）：对讲进行中")
            return
        }
        if (!connected || error != null) {
            Toast.makeText(context, "画面还没出来，等看到画面再控制云台", Toast.LENGTH_SHORT).show()
            return
        }
        ptzOpen = true
        controlsVisible = true
        controlsTick++
        DiagLog.i(TAG, "点击云台：展开云台面板（控制栏锁定显示，${device.platform.label} $title）")
    }

    // 直播截图：抓取当前 TextureView 画面保存为 JPEG（应用外部 Pictures 目录）
    fun captureScreenshot() {
        val tv = playerView?.videoSurfaceView as? android.view.TextureView
        val bmp = runCatching { tv?.bitmap }.getOrNull()
        if (bmp == null) {
            Toast.makeText(context, "画面尚未就绪，暂时无法截图", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val safe = device.deviceId.replace(Regex("[^0-9A-Za-z._-]"), "_")
                    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                    val fileName = "${device.platform.id}_${safe}_$ts.jpg"
                    MediaStorage.saveScreenshot(context, bmp, fileName)
                }.getOrNull()
            }
            if (saved != null) {
                Toast.makeText(context, "截图已保存：$saved", Toast.LENGTH_LONG).show()
                DiagLog.i(TAG, "截图已保存（${device.platform.label} $title）：$saved")
            } else {
                Toast.makeText(context, "截图保存失败", Toast.LENGTH_SHORT).show()
                DiagLog.w(TAG, "截图保存失败（${device.platform.label} $title）")
            }
        }
    }

    // 直播录像开关：开始/结束录像（仅支持录像的平台显示按钮）
    fun toggleRecord() {
        if (recordBusy) return
        val adapter = AggMonitorStore.adapter(device.platform)
        if (!adapter.supportsRecord(device)) {
            Toast.makeText(context, "${device.platform.label} 暂不支持直播录像", Toast.LENGTH_SHORT).show()
            return
        }
        if (recording) {
            val oldPath = recordPath
            recording = false
            recordPath = null
            recordBusy = true
            Toast.makeText(context, "正在结束录像…", Toast.LENGTH_SHORT).show()
            liveCleanupScope.launch {
                val res = runCatching { adapter.stopRecord(context, device.deviceId) }
                val saved = res.getOrNull()
                withContext(Dispatchers.Main.immediate) {
                    recordBusy = false
                    if (saved != null) {
                        Toast.makeText(context, "录像已保存：$saved", Toast.LENGTH_LONG).show()
                        DiagLog.i(TAG, "录像已保存（${device.platform.label} $title）：$saved")
                    } else {
                        val err = res.exceptionOrNull()?.message
                        Toast.makeText(context, "录像未保存${if (err != null) "：$err" else "（未收到有效数据）"}", Toast.LENGTH_SHORT).show()
                        DiagLog.w(TAG, "录像未保存（${device.platform.label} $title，原路径=${oldPath ?: "无"}，错误=${err ?: "无"}）")
                    }
                }
            }
        } else {
            if (!connected || error != null) {
                Toast.makeText(context, "画面还没出来，等看到画面再录像", Toast.LENGTH_SHORT).show()
                return
            }
            recordBusy = true
            Toast.makeText(context, "正在开始录像…", Toast.LENGTH_SHORT).show()
            liveCleanupScope.launch {
                val res = runCatching { adapter.startRecord(context, device) }
                val path = res.getOrNull()
                withContext(Dispatchers.Main.immediate) {
                    recordBusy = false
                    if (path != null) {
                        recording = true
                        recordPath = path
                        recordStartAt = SystemClock.elapsedRealtime()
                        recordElapsed = 0
                        controlsVisible = true
                        controlsTick++
                        Toast.makeText(context, "开始录像", Toast.LENGTH_SHORT).show()
                        DiagLog.i(TAG, "开始录像（${device.platform.label} $title）：$path")
                    } else {
                        val err = res.exceptionOrNull()?.message ?: "录像未启动"
                        Toast.makeText(context, "无法开始录像：$err", Toast.LENGTH_SHORT).show()
                        DiagLog.w(TAG, "无法开始录像（${device.platform.label} $title）：$err")
                    }
                }
            }
        }
    }

    // 结束对讲：立即复位界面，协议收尾放到 IO 线程（避免主线程等待握手）
    fun stopTalkFromUi(reason: String) {
        val wasActive = talkState != "idle"
        resetTalkState()
        if (wasActive) {
            DiagLog.i(TAG, "结束云对讲（$reason）：${device.platform.label} $title")
            liveCleanupScope.launch {
                runCatching { AggMonitorStore.adapter(device.platform).stopTalk(device.deviceId) }
            }
            controlsTick++
        }
    }

    // 真正发起对讲：切换开启中状态并调用适配器异步启动
    fun performTalkStart() {
        // 对讲优先：若云台面板打开先收起
        if (ptzOpen) closePtzPanel("开始对讲（对讲优先）")
        val adapter = AggMonitorStore.adapter(device.platform)
        talkLevel = 0f
        talkElapsed = 0
        talkT0 = 0L
        talkStartAt = SystemClock.elapsedRealtime()
        talkState = "starting"
        // 进入对讲模式立即强制显示并锁定控制栏
        controlsVisible = true
        controlsTick++
        DiagLog.i(TAG, "点击云对讲：进入开启中（${device.platform.label} $title）")
        liveCleanupScope.launch {
            val accepted = runCatching {
                adapter.startTalk(
                    context,
                    device,
                    { active, msg ->
                        scope.launch(Dispatchers.Main.immediate) {
                            if (active) {
                                if (talkState == "starting") {
                                    // 协议预热最短 650ms：保证用户能看到“开启中…”过程，不瞬间跳到对讲中
                                    val waitMs = 650L - (SystemClock.elapsedRealtime() - talkStartAt)
                                    if (waitMs > 0) delay(waitMs)
                                }
                                if (talkState != "starting") {
                                    // 超时/断开后迟到的成功回调：立即反向结束，避免残留上行
                                    DiagLog.w(TAG, "云对讲成功回调滞后，已反向结束（${device.platform.label} $title）")
                                    liveCleanupScope.launch {
                                        runCatching { adapter.stopTalk(device.deviceId) }
                                    }
                                } else {
                                    talkState = "talking"
                                    talkT0 = SystemClock.elapsedRealtime()
                                    talkLevel = 0.3f
                                    DiagLog.i(TAG, "云对讲已开始：${device.platform.label} $title")
                                }
                            } else {
                                val wasTalking = talkState == "talking"
                                resetTalkState()
                                if (msg.isNotBlank()) {
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    DiagLog.w(TAG, "云对讲失败/中断（${device.platform.label} $title）：$msg")
                                    // 失败/中途异常时确保协议侧资源也被收尾
                                    liveCleanupScope.launch {
                                        runCatching { adapter.stopTalk(device.deviceId) }
                                    }
                                } else if (wasTalking) {
                                    Toast.makeText(context, "对讲已结束", Toast.LENGTH_SHORT).show()
                                    DiagLog.i(TAG, "云对讲已结束：${device.platform.label} $title")
                                }
                            }
                        }
                    },
                    { lvl -> scope.launch(Dispatchers.Main.immediate) { talkLevel = lvl } },
                )
            }.getOrElse { e ->
                DiagLog.e(TAG, "云对讲启动异常（${device.platform.label} $title）：${e.message}", e)
                scope.launch(Dispatchers.Main.immediate) {
                    resetTalkState()
                    Toast.makeText(context, "对讲启动失败：${e.message ?: "未知错误"}", Toast.LENGTH_SHORT).show()
                }
                false
            }
            if (!accepted) {
                scope.launch(Dispatchers.Main.immediate) {
                    if (talkState == "starting") resetTalkState()
                }
            }
        }
    }

    // 麦克风权限申请回调：授权后继续发起对讲
    val talkPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            performTalkStart()
        } else {
            Toast.makeText(context, "需要麦克风权限才能云对讲", Toast.LENGTH_SHORT).show()
            DiagLog.w(TAG, "云对讲未授权麦克风权限（${device.platform.label} $title）")
        }
    }

    // 点击对讲前的检查：平台能力 → 画面就绪 → 麦克风权限
    fun beginTalk() {
        if (talkState != "idle") return
        val reason = talkUnsupportedReason(device)
        if (reason != null) {
            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
            DiagLog.i(TAG, "云对讲不可用（${device.platform.label} $title）：$reason")
            return
        }
        if (!connected || error != null) {
            Toast.makeText(context, "画面还没出来，等看到画面再对讲", Toast.LENGTH_SHORT).show()
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) performTalkStart() else talkPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // 对讲按钮：待机→开启，开启中忽略，对讲中→结束
    fun handleTalkButton() {
        // 对讲优先：若云台面板打开先收起
        if (ptzOpen) closePtzPanel("点击对讲（对讲优先）")
        when (talkState) {
            // 开启中（含提示音等待）允许点击取消，协议侧立即中断并走 BYE 收尾
            "starting" -> stopTalkFromUi("用户点击取消")
            "talking" -> stopTalkFromUi("用户点击结束")
            else -> beginTalk()
        }
    }

    // 控制栏自动隐藏（连接成功后 4 秒无操作隐藏；对讲模式/录像中/云台面板打开时锁定显示不自动隐藏）
    LaunchedEffect(controlsVisible, controlsTick, showAudioSettings, connected, error, talkState, ptzOpen, recording) {
        if (controlsVisible && connected && error == null && !showAudioSettings &&
            talkState == "idle" && !ptzOpen && !recording
        ) {
            delay(4000)
            if (talkState == "idle" && !ptzOpen && !recording) controlsVisible = false
        }
    }

    // 录像中锁定控制栏常驻（与对讲模式一致，禁止自动隐藏/点屏隐藏）
    LaunchedEffect(recording) {
        if (recording) controlsVisible = true
    }

    // 录像读秒：250ms 采样一次（对齐 Python 客户端，避免 1 秒定时器漂移导致跳格）
    LaunchedEffect(recording) {
        if (!recording) {
            recordElapsed = 0
            return@LaunchedEffect
        }
        val startAt = if (recordStartAt > 0L) recordStartAt else SystemClock.elapsedRealtime()
        while (true) {
            recordElapsed = ((SystemClock.elapsedRealtime() - startAt) / 1000L).toInt().coerceAtLeast(0)
            delay(250)
        }
    }

    // 云台面板位置初始化/恢复：按平台+设备+横竖屏读取记忆位置，无记录时用默认位置
    LaunchedEffect(ptzOpen, ptzMode, playerSize, ptzPanelSize, device.platform, device.deviceId) {
        if (!ptzOpen || playerSize.width <= 0 || ptzPanelSize.width <= 0) return@LaunchedEffect
        val density = context.resources.displayMetrics.density
        val saved = AggPrefs.ptzPanelPos(context, device.platform, device.deviceId, ptzMode)
        val availW = (playerSize.width - ptzPanelSize.width).coerceAtLeast(1).toFloat()
        val availH = (playerSize.height - ptzPanelSize.height).coerceAtLeast(1).toFloat()
        val pair = if (saved != null) {
            saved.first * availW to saved.second * availH
        } else if (isLandscape) {
            (playerSize.width - ptzPanelSize.width - 12f * density) to
                ((topBarBottom.takeIf { it > 0f } ?: (12f * density)) + 4f * density)
        } else {
            val anchor = bottomPanelTop.takeIf { it > 0f && it < playerSize.height }
                ?: (playerSize.height - 138f * density)
            ((playerSize.width - ptzPanelSize.width) / 2f) to (anchor - ptzPanelSize.height - 10f * density)
        }
        val c = clampPtzPos(pair.first, pair.second)
        ptzPosX = c.first
        ptzPosY = c.second
    }

    // 云台按住心跳：持续按平台节拍重发当前方向（松开置空或切换方向后停止）
    LaunchedEffect(ptzDir) {
        val dir = ptzDir
        if (dir.isEmpty()) return@LaunchedEffect
        val (h, v) = ptzVector(dir)
        val interval = ptzHeartbeatMs(device.platform)
        while (true) {
            if (ptzDir != dir) break
            sendPtzAsync(h, v)
            delay(interval)
        }
    }

    // 云台停止后短暂显示“已停止”再回到待机
    LaunchedEffect(ptzStopped, ptzDir) {
        if (ptzStopped && ptzDir.isEmpty()) {
            delay(1100)
            if (ptzDir.isEmpty()) ptzStopped = false
        }
    }

    // 对讲计时/波形推进与 12 秒开启超时兜底
    LaunchedEffect(talkState) {
        // 只要处于对讲模式（开启中/对讲中）就保持控制栏可见
        if (talkState != "idle") controlsVisible = true
        when (talkState) {
            "starting" -> {
                delay(12000)
                if (talkState == "starting") {
                    resetTalkState()
                    val adapter = AggMonitorStore.adapter(device.platform)
                    liveCleanupScope.launch { runCatching { adapter.stopTalk(device.deviceId) } }
                    Toast.makeText(context, "对讲开启超时（命令可能未被设备受理），请重试", Toast.LENGTH_LONG).show()
                    DiagLog.w(TAG, "云对讲开启超时 12 秒，已复位（${device.platform.label} $title）")
                }
            }
            "talking" -> {
                while (talkState == "talking") {
                    talkElapsed = ((SystemClock.elapsedRealtime() - talkT0) / 1000L).toInt().coerceAtLeast(0)
                    wavePhase += 0.55f
                    delay(80)
                }
            }
            else -> {}
        }
    }

    // 直播断开/出错时自动结束对讲与云台，避免残留上行/面板悬挂
    LaunchedEffect(connected, error) {
        if (!connected || error != null) {
            if (ptzOpen || ptzDir.isNotEmpty()) {
                closePtzPanel("直播断开或错误")
                if (ptzDir.isNotEmpty()) stopPtzDir("直播断开或错误")
            }
            if (talkState != "idle") {
                resetTalkState()
                val adapter = AggMonitorStore.adapter(device.platform)
                liveCleanupScope.launch { runCatching { adapter.stopTalk(device.deviceId) } }
                DiagLog.w(TAG, "直播断开或错误，自动结束云对讲（${device.platform.label} $title）")
            }
        }
    }

    // 返回键/左上角返回：云台面板打开先收起 → 横屏先退回竖屏 → 放大时复位缩放 → 竖屏需窗口内双击才关闭播放器
    fun handleBackAction() {
        if (ptzOpen || ptzDir.isNotEmpty()) {
            closePtzPanel("返回键")
            return
        }
        if (isLandscape) {
            DiagLog.i(TAG, "横屏返回：先切回竖屏（${device.platform.label} $title）")
            toggleLandscape()
            return
        }
        if (scale > MIN_SCALE + 0.01f) {
            resetTransform()
            DiagLog.i(TAG, "返回：复位画面缩放（${device.platform.label} $title）")
        }
        val window = BackPressPrefs.homeWindowMs(context)
        val now = System.currentTimeMillis()
        if (now - lastBackAt < window) {
            lastBackAt = 0L
            DiagLog.i(TAG, "竖屏双击返回：关闭直播返回设备列表（${device.platform.label} $title）")
            onClose()
        } else {
            lastBackAt = now
            Toast.makeText(context, "再按一次返回设备列表", Toast.LENGTH_SHORT).show()
            DiagLog.i(TAG, "竖屏返回第一次：提示再按一次返回设备列表（${device.platform.label} $title）")
        }
    }
    BackHandler { handleBackAction() }

    // 释放播放器与适配器直播会话（GST 本地 TS 转发需显式停止 relay/编码器）
    DisposableEffect(Unit) {
        DiagLog.i(TAG, "聚合直播页面打开：${device.platform.label} $title（${device.deviceId}，型号=${device.model}）")
        onDispose {
            // 关键：stopLive 可能等待 LiveManager 锁/网络/ICE（最长数十秒），必须放后台线程执行，
            // 否则返回/桌面时主线程阻塞会触发 ANR 崩溃（历史“加载中返回崩溃”根因）
            val plat = device.platform
            val did = device.deviceId
            val wasRecording = recording
            liveCleanupScope.launch {
                // 录像中退出：自动结束并保存已录内容
                if (wasRecording) {
                    val saved = runCatching { AggMonitorStore.adapter(plat).stopRecord(context, did) }.getOrNull()
                    DiagLog.i(TAG, "退出直播自动结束录像：${saved ?: "无有效文件"}")
                    if (saved != null) {
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            Toast.makeText(context, "录像已保存：$saved", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                // 先停对讲（发出结束包），再关直播会话
                runCatching { AggMonitorStore.adapter(plat).stopTalk(did) }
                runCatching { AggMonitorStore.adapter(plat).stopLive(did) }
            }
            runCatching { exoPlayer.release() }
            DiagLog.i(TAG, "聚合直播已释放：${plat.label} $title")
        }
    }

    // 播放事件监听
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val stateName = when (playbackState) {
                    Player.STATE_IDLE -> "IDLE"
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> "READY"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "UNKNOWN($playbackState)"
                }
                DiagLog.i(TAG, "聚合直播状态 $stateName：${device.platform.label} $title")
                when (playbackState) {
                    Player.STATE_BUFFERING -> if (error == null) status = "正在缓冲…"
                    Player.STATE_READY -> {
                        connected = true
                        status = "已连接"
                    }
                    Player.STATE_ENDED -> {
                        connected = false
                        status = "连接已断开"
                        error = "连接已断开，请重试"
                    }
                    else -> {}
                }
            }

            override fun onRenderedFirstFrame() {
                connected = true
                status = "已连接"
                DiagLog.i(TAG, "聚合直播首帧已渲染：${device.platform.label} $title")
                // 首帧后稍作延迟再抓取纹理画面（等画面真正上屏），保存为设备封面
                scope.launch {
                    delay(180)
                    val tv = playerView?.videoSurfaceView as? android.view.TextureView
                    val bmp = runCatching { tv?.bitmap }.getOrNull() ?: return@launch
                    val saved = withContext(Dispatchers.IO) {
                        runCatching {
                            val file = AggPrefs.coverFile(context, device.platform, device.deviceId)
                            file.parentFile?.mkdirs()
                            FileOutputStream(file).use { out ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                            }
                        }.getOrDefault(false)
                    }
                    if (saved) {
                        AggMonitorStore.onCoverSaved()
                        DiagLog.i(TAG, "聚合直播首帧已保存为封面：${device.platform.label} $title")
                    }
                }
            }

            override fun onPlayerError(err: PlaybackException) {
                connected = false
                error = err.message ?: "播放失败"
                status = "播放失败"
                DiagLog.e(TAG, "聚合直播错误（${device.platform.label} $title）：${err.errorCodeName} ${err.message}", err)
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // 取播放地址并装载媒体源（retryKey 变化 = 重新取址重连）
    LaunchedEffect(retryKey) {
        error = null
        connected = false
        status = "正在获取云端播放地址…"
        val adapter = AggMonitorStore.adapter(device.platform)
        try {
            DiagLog.i(TAG, "聚合直播开始取址：${device.platform.label} $title（${device.deviceId}）")
            // 重试前先停掉可能残留的旧直播会话
            withContext(Dispatchers.IO) { runCatching { adapter.stopLive(device.deviceId) } }
            val src = withContext(Dispatchers.IO) { adapter.liveSource(context, device) }
                ?: throw IllegalStateException("${device.platform.label} 实时观看将在后续阶段接入")
            if (src.url.isBlank()) throw IllegalStateException("播放地址为空")
            status = "正在连接设备…"
            val host = runCatching { java.net.URI(src.url).host ?: "" }.getOrDefault("")
            DiagLog.i(TAG, "聚合直播取址成功：${device.platform.label} $title（类型=${src.kind} 主机=$host 地址长度=${src.url.length}）")
            val source = when (src.kind) {
                AggLiveKind.RTSP -> RtspMediaSource.Factory()
                    .setForceUseRtpTcp(true)
                    .apply {
                        // 千里眼 relay SDP 的 a=range:npt=61.61 缺尾部 '-'，Media3 严格校验会报 Source error
                        if (device.platform == AggPlatform.QLY) setSocketFactory(QlySdpFixSocketFactory())
                    }
                    .createMediaSource(MediaItem.fromUri(src.url))
                AggLiveKind.MPEG_TS -> {
                    // 和家亲直播券为 HTTP MPEG-TS 流；云接口证书校验关闭，沿用信任客户端
                    val dsFactory = OkHttpDataSource.Factory(AggHttp.trustAllClient)
                        .setUserAgent("Mozilla/5.0")
                    val extractors = DefaultExtractorsFactory()
                    // 不强制 MIME：Extractor 会按流内容自动识别 MPEG-TS/FLV
                    val item = MediaItem.fromUri(src.url)
                    ProgressiveMediaSource.Factory(dsFactory, extractors).createMediaSource(item)
                }
            }
            exoPlayer.setMediaSource(source)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (e: CancellationException) {
            // 返回/离开组合导致取址协程取消：静默退出，不当作错误
            throw e
        } catch (e: Exception) {
            error = e.message ?: "获取播放地址失败"
            status = "连接失败"
            DiagLog.e(TAG, "聚合直播取址失败（${device.platform.label} $title）：${e.message}", e)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { playerSize = it },
    ) {
        // 视频画面（TextureView 便于首帧抓取位图存封面），支持数字缩放/平移
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { viewSize = it }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            factory = { ctx ->
                // XML 里已配置 surface_type=texture_view / use_controller=false（PlayerView 无公开 setter）
                (LayoutInflater.from(ctx).inflate(R.layout.agg_player_view, null) as PlayerView).apply {
                    keepScreenOn = true
                    playerView = this
                    player = exoPlayer
                }
            },
            update = { pv ->
                pv.player = exoPlayer
                playerView = pv
            },
        )
        // 透明手势覆盖层：单指点屏显隐控制栏、双击 1x/2x 切换、双指捏合缩放、放大后单指拖动平移
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                        offset = if (newScale > MIN_SCALE) {
                            val raw = offset + pan +
                                (centroid - Offset(size.width / 2f, size.height / 2f)) *
                                (newScale / scale - 1f)
                            clampOffset(raw, newScale, size.width, size.height)
                        } else {
                            Offset.Zero
                        }
                        scale = newScale
                        controlsTick++
                    }
                }
                .pointerInput(Unit) {
                    // 记录按下时是否落在顶部/底部控制栏区域：避免点隐藏按钮等控制操作
                    // 透传到画面手势层后延迟触发 onTap，造成“控制栏刚隐藏又立刻显示”
                    var pressOnControls = false
                    detectTapGestures(
                        onPress = { pos ->
                            val onPtzPanel = ptzOpen && !ptzPosX.isNaN() && !ptzPosY.isNaN() &&
                                ptzPanelSize.width > 0 &&
                                pos.x >= ptzPosX && pos.x <= ptzPosX + ptzPanelSize.width &&
                                pos.y >= ptzPosY && pos.y <= ptzPosY + ptzPanelSize.height
                            pressOnControls = onPtzPanel || (controlsVisible && (
                                pos.y <= topBarBottom ||
                                    (connected && error == null && pos.y >= bottomPanelTop)
                                ))
                        },
                        onTap = {
                            if (!pressOnControls) {
                                if (talkState != "idle" || ptzOpen || recording) {
                                    // 对讲/录像中/云台面板打开时禁止隐藏：点屏只保持显示
                                    controlsVisible = true
                                    controlsTick++
                                } else {
                                    controlsVisible = !controlsVisible
                                    controlsTick++
                                    DiagLog.i(
                                        TAG,
                                        "点屏切换控制栏：${if (controlsVisible) "显示" else "隐藏"}（${device.platform.label} $title）",
                                    )
                                }
                            }
                        },
                        onDoubleTap = {
                            if (!pressOnControls) {
                                if (scale > MIN_SCALE + 0.01f) {
                                    resetTransform()
                                    DiagLog.i(TAG, "双击复位画面缩放（${device.platform.label} $title）")
                                } else {
                                    applyZoom(2f)
                                    DiagLog.i(TAG, "双击放大画面至 2.0x（${device.platform.label} $title）")
                                }
                            }
                        },
                    )
                },
        )
        // 顶部栏：返回 + 设备名 + 音频增强设置 + 平台角标（随控制栏显隐）
        if (controlsVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .onGloballyPositioned { topBarBottom = it.boundsInParent().bottom }
                    .background(Color(0x66000000))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { handleBackAction() }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                    )
                }
                Text(
                    title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { captureScreenshot() },
                    enabled = connected && error == null,
                ) {
                    Icon(
                        Icons.Filled.PhotoCamera,
                        contentDescription = "截图",
                        tint = if (connected && error == null) Color.White else Color(0x66FFFFFF),
                    )
                }
                if (AggMonitorStore.adapter(device.platform).supportsRecord(device)) {
                    IconButton(
                        onClick = { toggleRecord() },
                        enabled = (connected && error == null) || recording,
                    ) {
                        Icon(
                            if (recording) Icons.Filled.StopCircle else Icons.Filled.Videocam,
                            contentDescription = if (recording) "结束录像" else "录像",
                            tint = if (recording) {
                                Color(0xFFFF453A)
                            } else if (connected && error == null) {
                                Color.White
                            } else {
                                Color(0x66FFFFFF)
                            },
                        )
                    }
                }
                IconButton(onClick = { showAudioSettings = true }) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "音频增强设置",
                        tint = Color.White,
                    )
                }
                if (recording) {
                    // 录像中顶部栏读秒标识（与 Python 客户端“录像中 m:ss”对齐）
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(Color(0x33FF453A), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(Color(0xFFFF453A), CircleShape),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            String.format(Locale.US, "录像中 %d:%02d", recordElapsed / 60, recordElapsed % 60),
                            color = Color(0xFFFFB4AE),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    Text(
                        device.platform.label,
                        color = Color.White,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .background(device.platform.color, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
            }
        }
        // 对讲中常驻横幅：红点脉冲 + 计时 + 实时波形 + 结束（控制栏隐藏时仍常驻）
        if (talkState == "talking") {
            val dotAlpha = (0.55f + 0.45f * sin(wavePhase * 2.4f)).coerceIn(0.25f, 1f)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = if (isLandscape) 48.dp else 56.dp)
                    .background(Color(0xE0080E16), RoundedCornerShape(14.dp))
                    .border(1.dp, Color(0x8C34C77B), RoundedCornerShape(14.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(Color(0xFFFF453A).copy(alpha = dotAlpha), CircleShape),
                )
                Spacer(Modifier.width(6.dp))
                Text("对讲中", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text(
                    String.format(Locale.US, "%02d:%02d", talkElapsed / 60, talkElapsed % 60),
                    color = Color(0xFFB9F3D1),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val amp = talkLevel.coerceIn(0f, 1f)
                    repeat(10) { i ->
                        val wave = (sin(wavePhase + i * 0.85f) * 0.5f + 0.5f)
                        val h = (4f + wave * (6f + 14f * amp)).coerceIn(4f, 20f)
                        Box(
                            Modifier
                                .width(3.dp)
                                .height(h.dp)
                                .background(Color(0xFF6FE3A1), RoundedCornerShape(2.dp)),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "结束",
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .background(Color(0x26FFFFFF), RoundedCornerShape(13.dp))
                        .border(1.dp, Color(0x59FFFFFF), RoundedCornerShape(13.dp))
                        .clickable { stopTalkFromUi("横幅点击结束") }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        // 放大倍率提示（替代固定缩放按钮与文字，仅放大后显示）
        if (scale > MIN_SCALE + 0.01f) {
            Text(
                String.format(Locale.US, "%.1fx", scale),
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (talkState == "talking") 108.dp else 56.dp)
                    .background(Color(0x8C000000), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        val err = error
        // 底部控制栏：复位 / 隐藏 / 横屏 / 静音 / 云台 / 对讲 + 音量滑块（连接成功且控制栏显示时出现）
        if (controlsVisible && connected && err == null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onGloballyPositioned { bottomPanelTop = it.boundsInParent().top }
                    .background(Color(0xAA000000))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerToolButton(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Filled.CenterFocusStrong,
                        label = "复位",
                        active = scale > MIN_SCALE + 0.01f,
                    ) {
                        resetTransform()
                        DiagLog.i(TAG, "点击复位画面缩放（${device.platform.label} $title）")
                    }
                    PlayerToolButton(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Filled.VisibilityOff,
                        label = "隐藏",
                        enabled = talkState == "idle" && !ptzOpen && !recording,
                    ) {
                        if (talkState == "idle" && !ptzOpen && !recording) {
                            controlsVisible = false
                            DiagLog.i(TAG, "点击隐藏按钮：主动收起控制栏（${device.platform.label} $title）")
                        }
                    }
                    PlayerToolButton(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Filled.ScreenRotation,
                        label = if (isLandscape) "竖屏" else "横屏",
                        active = isLandscape,
                    ) {
                        toggleLandscape()
                    }
                    val muted = volume <= 0.001f
                    PlayerToolButton(
                        modifier = Modifier.weight(1f),
                        icon = if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        label = if (muted) "取消静音" else "静音",
                        danger = muted,
                    ) {
                        if (muted) {
                            volume = lastVolume.coerceAtLeast(0.5f)
                        } else {
                            lastVolume = volume
                            volume = 0f
                        }
                        AggPrefs.savePlayerVolume(context, device.platform, device.deviceId, volume)
                        controlsTick++
                        DiagLog.i(
                            TAG,
                            "音量切换：${if (volume <= 0.001f) "静音" else "有声"}（${device.platform.label} $title，已按摄像头记忆 ${(volume * 100).roundToInt()}%）",
                        )
                    }
                    // 云台按钮：可用平台展开/收起面板；不可用平台保留入口置灰，点击 Toast 说明原因
                    PlayerToolButton(
                        modifier = Modifier
                            .weight(1f)
                            .alpha(if (ptzReason != null) 0.45f else 1f),
                        icon = Icons.Filled.OpenWith,
                        label = "云台",
                        active = ptzOpen && ptzReason == null,
                    ) {
                        handlePtzButton()
                    }
                    val talkReason = talkUnsupportedReason(device)
                    PlayerToolButton(
                        modifier = Modifier
                            .weight(1f)
                            .alpha(if (talkReason != null) 0.45f else 1f),
                        icon = if (talkState == "talking") Icons.Filled.MicOff else Icons.Filled.Mic,
                        label = when (talkState) {
                            "starting" -> "开启中…"
                            "talking" -> "结束对讲"
                            else -> "对讲"
                        },
                        success = talkState == "talking",
                        warning = talkState == "starting",
                    ) {
                        handleTalkButton()
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("音量", color = Color(0xFFCCCCCC), fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    Slider(
                        value = volume,
                        onValueChange = {
                            volume = it
                            if (it > 0.001f) lastVolume = it
                            controlsTick++
                        },
                        onValueChangeFinished = {
                            AggPrefs.savePlayerVolume(context, device.platform, device.deviceId, volume)
                            DiagLog.i(
                                TAG,
                                "调整音量：${(volume * 100).roundToInt()}%（${device.platform.label} $title，已按摄像头记忆）",
                            )
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${(volume * 100).roundToInt()}%",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.width(40.dp),
                    )
                }
            }
        }
        // 云台控制浮层面板：可按标题栏自由拖动，位置按摄像头+横竖屏记忆；打开时锁定控制栏
        if (ptzOpen && ptzReason == null && err == null) {
            val ptzWidth = if (isLandscape) {
                252.dp
            } else {
                ((configuration.screenWidthDp - 24).coerceIn(240, 304)).dp
            }
            val headerDragModifier = Modifier.pointerInput(ptzPanelSize, playerSize) {
                detectDragGestures(
                    onDragEnd = { persistPtzPanelPos() },
                    onDragCancel = { persistPtzPanelPos() },
                ) { change, dragAmount ->
                    change.consume()
                    if (!ptzPosX.isNaN() && !ptzPosY.isNaN()) {
                        val c = clampPtzPos(ptzPosX + dragAmount.x, ptzPosY + dragAmount.y)
                        ptzPosX = c.first
                        ptzPosY = c.second
                    }
                }
            }
            AggPtzPanel(
                device = device,
                title = title,
                isLandscape = isLandscape,
                activeDir = ptzDir,
                stopped = ptzStopped,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        IntOffset(
                            if (ptzPosX.isFinite()) ptzPosX.roundToInt() else -20000,
                            if (ptzPosY.isFinite()) ptzPosY.roundToInt() else -20000,
                        )
                    }
                    .width(ptzWidth)
                    .onSizeChanged { ptzPanelSize = it }
                    .background(Color(0xDC0A1018), RoundedCornerShape(18.dp))
                    .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(18.dp))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { if (!it.isConsumed) it.consume() }
                            }
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                headerDragModifier = headerDragModifier,
                onClose = { closePtzPanel("点击收起") },
                onPressDir = { dir -> startPtzDir(dir) },
                onReleaseDir = { dir -> if (ptzDir == dir) stopPtzDir("松开方向键") },
            )
        }
        // 中央状态 / 错误提示
        if (err != null) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { retryKey += 1 }) { Text("重试") }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onClose) { Text("返回设备列表", color = Color(0xFFCCD3DD)) }
            }
        } else if (!connected) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.height(10.dp))
                Text(status, color = Color.White, fontSize = 13.sp)
            }
        } else if (!controlsVisible) {
            Text(
                status,
                color = Color(0xCCFFFFFF),
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            )
        }
    }

    // 音频增强设置弹窗（播放中调整立即生效）
    if (showAudioSettings) {
        AudioEnhanceSettingsDialog(context) { showAudioSettings = false }
    }
}

/**
 * 云台控制浮层面板（对齐已确认原型）：深色磨砂卡片 + 浅色圆形云台盘 + 四向蓝色箭头。
 *
 * 圆盘按住方向键转动（界面按平台节拍心跳重发），松手即停；标题栏可拖动（位置记忆由外层处理）。
 */
@Composable
private fun AggPtzPanel(
    device: AggDevice,
    title: String,
    isLandscape: Boolean,
    activeDir: String,
    stopped: Boolean,
    modifier: Modifier = Modifier,
    headerDragModifier: Modifier = Modifier,
    onClose: () -> Unit,
    onPressDir: (String) -> Unit,
    onReleaseDir: (String) -> Unit,
) {
    val padSize = if (isLandscape) 126.dp else 138.dp
    val explicit = ptzStopExplicit(device.platform)
    val heartbeat = ptzHeartbeatMs(device.platform)
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().then(headerDragModifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("⠿", color = Color(0xFF7F93A8), fontSize = 13.sp)
            Spacer(Modifier.width(4.dp))
            Text("云台控制", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text(
                "${device.platform.label} · $title",
                color = Color(0xFF8EA2B8),
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "收起",
                color = Color(0xFFD6E0EC),
                fontSize = 10.sp,
                modifier = Modifier
                    .background(Color(0x1AFFFFFF), RoundedCornerShape(8.dp))
                    .clickable { onClose() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 浅色圆形云台盘（参考官方 App 白色大圆盘 + 四向蓝色箭头）
            Box(
                modifier = Modifier
                    .size(padSize)
                    .shadow(8.dp, CircleShape, clip = false)
                    .background(
                        Brush.radialGradient(
                            listOf(Color.White, Color(0xFFF5F9FE), Color(0xFFDFE8F4)),
                        ),
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                PtzDirButton(
                    dir = "up",
                    active = activeDir == "up",
                    onPress = { onPressDir("up") },
                    onRelease = { onReleaseDir("up") },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 7.dp),
                )
                PtzDirButton(
                    dir = "down",
                    active = activeDir == "down",
                    onPress = { onPressDir("down") },
                    onRelease = { onReleaseDir("down") },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp),
                )
                PtzDirButton(
                    dir = "left",
                    active = activeDir == "left",
                    onPress = { onPressDir("left") },
                    onRelease = { onReleaseDir("left") },
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 7.dp),
                )
                PtzDirButton(
                    dir = "right",
                    active = activeDir == "right",
                    onPress = { onPressDir("right") },
                    onRelease = { onReleaseDir("right") },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 7.dp),
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(Color(0xFFE7EEF8), CircleShape)
                        .border(1.dp, Color(0x292F7DF6), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(8.dp).background(Color(0xFFB6CBE8), CircleShape))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .background(Color(0x14FFFFFF), RoundedCornerShape(9.dp))
                        .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(9.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(7.dp).background(
                            if (activeDir.isNotEmpty()) Color(0xFF34C77B) else Color(0xFF6B7D92),
                            CircleShape,
                        ),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        when {
                            activeDir.isNotEmpty() -> "${ptzDirLabel(activeDir)}转动…"
                            stopped -> "已停止"
                            else -> "待机"
                        },
                        color = Color(0xFFDFE8F4),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "按住方向键转动\n松开即停",
                    color = Color(0xFFB9C7D8),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
                Text(
                    if (explicit) {
                        "松手：发送显式停止命令\n心跳：按住每 ${heartbeat}ms 重发"
                    } else {
                        "松手：停发命令，设备自动停转\n心跳：按住每 ${heartbeat}ms 重发"
                    },
                    color = Color(0xFF7F93A8),
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                )
            }
        }
    }
}

/** 云台盘方向键：按住开始/持续转动，松手结束（方向键本体 40dp 圆形热区）。 */
@Composable
private fun PtzDirButton(
    dir: String,
    active: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotation = when (dir) {
        "up" -> 0f
        "right" -> 90f
        "down" -> 180f
        else -> 270f
    }
    val desc = when (dir) {
        "up" -> "向上转动"
        "down" -> "向下转动"
        "left" -> "向左转动"
        else -> "向右转动"
    }
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (active) Color(0x382F7DF6) else Color.Transparent)
            .pointerInput(dir) {
                detectTapGestures(
                    onPress = {
                        onPress()
                        try {
                            tryAwaitRelease()
                        } finally {
                            onRelease()
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.KeyboardArrowUp,
            contentDescription = desc,
            tint = if (active) Color(0xFF1A6EE8) else Color(0xFF2F7DF6),
            modifier = Modifier.size(24.dp).rotate(rotation),
        )
    }
}

/**
 * 播放器底部工具按钮（复位 / 隐藏 / 横屏 / 静音 / 云台 / 对讲）：竖排图标在上、文字在下，
 * 六位等分更省横向空间；生效态蓝色高亮、静音红色、对讲中绿色、开启中琥珀色。
 */
@Composable
private fun PlayerToolButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    danger: Boolean = false,
    success: Boolean = false,
    warning: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        danger -> Color(0xE0E5484D)
        success -> Color(0xE02F9E6E)
        warning -> Color(0xE0D98A1F)
        active -> Color(0xE01A6EE8)
        else -> Color(0x1AFFFFFF)
    }
    Column(
        modifier = modifier
            .height(50.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(bg, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 2.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            color = Color.White,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 单台设备封面刷新器（卡片左上角刷新按钮触发，对齐参考项目 refresh_one_cover）。
 *
 * 透明覆盖层：后台起与直播相同的 ExoPlayer 会话，用 1% 透明度 TextureView 接收首帧，
 * 首帧渲染后抓取位图写入设备封面并通知列表刷新；完成后回调 onDone 关闭覆盖层。
 */
@Composable
fun AggCoverRefresher(device: AggDevice, title: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("正在截取「$title」封面…") }
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    var finished by remember { mutableStateOf(false) }
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply { playWhenReady = true }
    }

    // 完成收尾（幂等）
    fun finish() {
        if (!finished) {
            finished = true
            onDone()
        }
    }

    // 释放播放器与直播会话
    DisposableEffect(Unit) {
        onDispose {
            val plat = device.platform
            val did = device.deviceId
            liveCleanupScope.launch {
                runCatching { AggMonitorStore.adapter(plat).stopLive(did) }
            }
            runCatching { exoPlayer.release() }
        }
    }

    // 首帧渲染即抓图保存封面
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                scope.launch {
                    delay(200)
                    val tv = textureView
                    val bmp = runCatching { tv?.bitmap }.getOrNull()
                    if (bmp != null) {
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                val file = AggPrefs.coverFile(context, device.platform, device.deviceId)
                                file.parentFile?.mkdirs()
                                FileOutputStream(file).use { out ->
                                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                                }
                            }.getOrDefault(false)
                        }
                        if (saved) {
                            AggMonitorStore.onCoverSaved()
                            DiagLog.i(TAG, "刷新封面成功：${device.platform.label} $title（${bmp.width}x${bmp.height}）")
                        } else {
                            DiagLog.w(TAG, "刷新封面保存失败：${device.platform.label} $title")
                            status = "封面保存失败"
                            delay(1200)
                        }
                    } else {
                        DiagLog.w(TAG, "刷新封面抓帧为空：${device.platform.label} $title")
                        status = "封面截取失败"
                        delay(1200)
                    }
                    finish()
                }
            }

            override fun onPlayerError(err: PlaybackException) {
                DiagLog.e(TAG, "刷新封面播放错误（${device.platform.label} $title）：${err.message}", err)
                scope.launch {
                    status = "刷新封面失败：${err.message ?: "播放失败"}"
                    delay(1800)
                    finish()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // 取播放地址并启动隐藏播放器
    LaunchedEffect(Unit) {
        try {
            DiagLog.i(TAG, "开始刷新单台封面：${device.platform.label} $title（${device.deviceId}）")
            val adapter = AggMonitorStore.adapter(device.platform)
            withContext(Dispatchers.IO) { runCatching { adapter.stopLive(device.deviceId) } }
            val src = withContext(Dispatchers.IO) { adapter.liveSource(context, device) }
                ?: throw IllegalStateException("该平台暂不支持实时观看")
            val source = when (src.kind) {
                AggLiveKind.RTSP -> RtspMediaSource.Factory()
                    .setForceUseRtpTcp(true)
                    .apply {
                        if (device.platform == AggPlatform.QLY) setSocketFactory(QlySdpFixSocketFactory())
                    }
                    .createMediaSource(MediaItem.fromUri(src.url))
                AggLiveKind.MPEG_TS -> {
                    val dsFactory = OkHttpDataSource.Factory(AggHttp.trustAllClient)
                        .setUserAgent("Mozilla/5.0")
                    ProgressiveMediaSource.Factory(dsFactory, DefaultExtractorsFactory())
                        .createMediaSource(MediaItem.fromUri(src.url))
                }
            }
            exoPlayer.setMediaSource(source)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagLog.e(TAG, "刷新封面取址失败（${device.platform.label} $title）：${e.message}", e)
            status = "刷新封面失败：${e.message ?: "获取播放地址失败"}"
            delay(1800)
            finish()
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // 隐藏 TextureView（1% 透明度保留解码绘制，不遮挡页面）
        AndroidView(
            modifier = Modifier
                .size(320.dp, 180.dp)
                .align(Alignment.BottomEnd)
                .alpha(0.01f),
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        var surface: Surface? = null
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            surface = Surface(st)
                            exoPlayer.setVideoSurface(surface)
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            exoPlayer.clearVideoSurface()
                            runCatching { surface?.release() }
                            surface = null
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                    textureView = this
                }
            },
        )
        // 底部提示胶囊（避开顶部标题栏与页面 Tab）
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp)
                .background(Color(0xCC000000), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(status, color = Color.White, fontSize = 12.sp)
        }
    }
}
