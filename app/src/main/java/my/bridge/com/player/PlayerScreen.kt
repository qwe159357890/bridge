package my.bridge.com.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.graphics.Color as AndroidColor
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import my.bridge.com.core.common.DiagLog

/**
 * 手势/进度提示条类型。
 */
private sealed class PlayerGestureHud {
    data class Brightness(val percent: Int) : PlayerGestureHud()
    data class Volume(val percent: Int) : PlayerGestureHud()
    data class Seek(val targetMs: Long, val deltaMs: Long, val durationMs: Long) : PlayerGestureHud()
    data object Speed : PlayerGestureHud()
}

/**
 * 全屏播放页。
 *
 * 交互与视觉全面借鉴 MyPurePlayer：
 * - 顶部：返回、标题、倍速/字幕/队列/更多；
 * - 底部：时间、可拖动进度条（点击右侧时长切换剩余时间）、上一集/播放/下一集、
 *   旋转横竖屏、静音；
 * - 手势：单击显隐控制栏、双击暂停/继续、横向滑动快进快退（满屏 120 秒）、
 *   左侧上下滑调亮度、右侧上下滑调音量、长按临时 2 倍速；
 * - 面板：字幕/音轨、播放队列、倍速、更多、视频信息，横屏从右侧滑入、竖屏从底部滑入；
 * - 锁定：右侧锁定按钮防止误触，锁定后返回需 3 秒内连按两次。
 *
 * @param onExit 退出播放页回调（回到媒体库或关闭外部播放 Activity）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val state by PlayerPlayback.state.collectAsState()
    val settings by PlayerStore.settings.collectAsState()
    val queue by PlayerPlayback.queueFlow.collectAsState()
    val subtitleTracks by PlayerPlayback.subtitleTracks.collectAsState()
    val audioTracks by PlayerPlayback.audioTracks.collectAsState()
    val notice by PlayerPlayback.notice.collectAsState()
    val item = state.item

    // 沉浸式播放：状态栏常隐；系统导航栏与底部控制栏同步显隐（由下方 LaunchedEffect 控制）。
    // 退出时恢复系统栏并暂停保存进度；隐藏导航栏时保留从屏幕边缘手势返回。
    DisposableEffect(Unit) {
        val window = activity?.window
        if (window == null) {
            onDispose { PlayerPlayback.onScreenLeave() }
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.show(WindowInsetsCompat.Type.navigationBars())
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            runCatching { window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            onDispose {
                controller.show(WindowInsetsCompat.Type.systemBars())
                runCatching { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
                PlayerPlayback.onScreenLeave()
            }
        }
    }

    // 应用退到后台（按 Home 或切到其它 Activity）时暂停并保存进度，避免没有通知栏媒体控制时继续发声
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                PlayerPlayback.onScreenLeave()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 屏幕方向：手动旋转按钮 > 设置页的屏幕方向（自动随视频/跟随系统/竖屏/横屏）> 视频宽高
    val knownWidth = state.videoWidth.takeIf { it > 0 } ?: item?.width ?: 0
    val knownHeight = state.videoHeight.takeIf { it > 0 } ?: item?.height ?: 0
    val videoLandscape = if (knownWidth > 0 && knownHeight > 0 && knownWidth != knownHeight) {
        knownWidth > knownHeight
    } else {
        configuration.screenWidthDp > configuration.screenHeightDp
    }
    val targetDesired = when (state.orientationLock) {
        1 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        2 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else -> when (settings.orientationMode) {
            PlayerOrientModes.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            PlayerOrientModes.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            PlayerOrientModes.SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else -> when {
                knownWidth > 0 && knownHeight > 0 && knownWidth != knownHeight ->
                    if (knownWidth > knownHeight) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    LaunchedEffect(targetDesired) {
        val act = activity ?: return@LaunchedEffect
        if (act.requestedOrientation != targetDesired) {
            runCatching { act.requestedOrientation = targetDesired }
        }
    }
    val landscape = when (state.orientationLock) {
        1 -> true
        2 -> false
        else -> when (settings.orientationMode) {
            PlayerOrientModes.LANDSCAPE -> true
            PlayerOrientModes.PORTRAIT -> false
            PlayerOrientModes.SYSTEM -> configuration.screenWidthDp > configuration.screenHeightDp
            else -> videoLandscape
        }
    }
    val barLandscape = configuration.screenWidthDp > configuration.screenHeightDp

    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val subtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val name = queryDisplayName(context, uri) ?: "外挂字幕"
            // 统一按文件扩展名映射 MIME，避免部分文件选择器把 .srt/.ass 标成
            // application/octet-stream 后 Media3 不识别字幕格式
            val mime = PlayerFormats.subtitleMimeOf(name)
            PlayerPlayback.setExternalSubtitle(uri, name, mime)
        }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var controlsTick by remember { mutableIntStateOf(0) }
    var locked by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val hudState = remember { mutableStateOf<PlayerGestureHud?>(null) }
    var pressing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var longHeld by remember { mutableStateOf(false) }
    val rateBeforeHold = remember { mutableFloatStateOf(1f) }
    val lastTapAt = remember { longArrayOf(0L) }
    var tapToken by remember { mutableIntStateOf(0) }
    var doubleTapFired by remember { mutableStateOf(false) }
    var lastLockedBackAt by remember { mutableLongStateOf(0L) }
    var spinnerVisible by remember { mutableStateOf(false) }

    val modalOpen = showTracks || showQueue || showSpeed || showMore || showInfo
    val anyOverlay = modalOpen

    // 系统导航栏只在底部控制栏可见时显示，与底部控制栏一起自动隐藏/点击显隐；
    // 隐藏时用 BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE 保留边缘手势返回，控制栏未显示时
    // 侧滑返回仍由 BackHandler 正常退出播放页；三键导航则点一下屏幕唤出导航栏后再按返回。
    val systemNavVisible = controlsVisible && !locked && !modalOpen
    LaunchedEffect(activity, systemNavVisible) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (systemNavVisible) {
            controller.show(WindowInsetsCompat.Type.navigationBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.navigationBars())
        }
    }

    val exitPlayer = {
        controlsTick++
        PlayerPlayback.onScreenLeave()
        onExit()
    }

    // 顶部提示（续播位置、字幕加载结果等）
    LaunchedEffect(notice) {
        val text = notice ?: return@LaunchedEffect
        hint = text
        PlayerPlayback.consumeNotice()
    }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(1_500L)
            hint = null
        }
    }
    LaunchedEffect(hudState.value, dragging) {
        val value = hudState.value ?: return@LaunchedEffect
        if (!dragging && value !is PlayerGestureHud.Speed) {
            delay(700L)
            if (hudState.value === value) hudState.value = null
        }
    }
    // 播放中控制栏自动隐藏；暂停/结束时自动展开
    LaunchedEffect(controlsVisible, state.playing, locked, controlsTick, modalOpen) {
        if (controlsVisible && state.playing && !locked && !modalOpen) {
            delay(4_000L)
            controlsVisible = false
        }
    }
    LaunchedEffect(state.playing, state.ended, locked, modalOpen) {
        if (!state.playing && !locked && !modalOpen) {
            controlsVisible = true
        }
    }
    // 单击 / 双击判定：两次抬手间隔不超过 300ms 视为双击
    LaunchedEffect(tapToken) {
        if (tapToken == 0) return@LaunchedEffect
        delay(300L)
        if (!doubleTapFired) controlsVisible = !controlsVisible
        doubleTapFired = false
    }
    // 长按 2 倍速，松手恢复
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    LaunchedEffect(pressing, dragging, locked) {
        if (pressing && !dragging && !locked) {
            delay(longPressTimeout + 12L)
            if (pressing && !dragging) {
                rateBeforeHold.floatValue = state.playbackRate
                longHeld = true
                PlayerPlayback.setRate(2f)
                hudState.value = PlayerGestureHud.Speed
            }
        } else if (!pressing && longHeld) {
            PlayerPlayback.setRate(rateBeforeHold.floatValue)
            longHeld = false
            hudState.value = null
        }
    }
    // 起播/缓冲加载圈：延迟显示，避免本地视频一闪而过
    val waiting = (state.preparing || state.buffering) && state.error == null
    LaunchedEffect(waiting) {
        if (waiting) {
            delay(if (item?.source == PlayerSource.LOCAL) 650L else 260L)
            spinnerVisible = true
        } else {
            if (spinnerVisible) delay(180L)
            spinnerVisible = false
        }
    }
    LaunchedEffect(state.error) {
        if (state.error != null) {
            DiagLog.w("播放页", "播放异常：${state.error}")
        }
    }

    // 返回键优先级：先关面板；锁定态两次确认；最后退出播放页
    BackHandler(enabled = anyOverlay) {
        when {
            showTracks -> showTracks = false
            showQueue -> showQueue = false
            showSpeed -> showSpeed = false
            showMore -> showMore = false
            showInfo -> showInfo = false
        }
    }
    BackHandler(enabled = !anyOverlay && !locked) {
        exitPlayer()
    }
    BackHandler(enabled = locked && !anyOverlay) {
        val now = SystemClock.uptimeMillis()
        if (now - lastLockedBackAt < 3_000L) {
            exitPlayer()
        } else {
            lastLockedBackAt = now
            hint = "已锁定：再按一次返回退出播放"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 画面宿主：PlayerView 关闭自带控件，只输出画面，控制层全部由 Compose 自绘
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    keepScreenOn = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = PlayerPlayback.exoPlayer()
                }
            },
            update = { view ->
                val current = PlayerPlayback.exoPlayer()
                if (view.player !== current) view.player = current
                view.resizeMode = when (state.resizeMode) {
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
        )

        // 手势层：覆盖整屏，处理单击/双击/横滑/竖滑/长按
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(locked) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        pressing = true
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val height = size.height.toFloat().coerceAtLeast(1f)
                        val startX = down.position.x
                        val startY = down.position.y
                        var mode = 0 // 0 未定性 / 1 亮度 / 2 音量 / 3 快进快退
                        var baseDy = 0f
                        var baseBrightness = 0f
                        var baseVolume = 0
                        var maxVolume = 1
                        var basePosition = 0L
                        var seekTarget = 0L
                        var seekValid = false
                        var handedToSystem = false
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.size > 1) {
                                seekValid = false
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.position.x - startX
                            val dy = change.position.y - startY
                            if (mode == 0) {
                                val slop = viewConfiguration.touchSlop
                                if (locked) {
                                    val backEdge = 64.dp.toPx()
                                    // 锁定态也不能吞掉系统边缘返回手势：控制栏隐藏时侧滑返回仍需可用
                                    if (abs(dx) >= abs(dy) &&
                                        (startX < backEdge || startX > width - backEdge) &&
                                        (abs(dx) > slop || abs(dy) > slop)
                                    ) {
                                        handedToSystem = true
                                        break
                                    }
                                    if (abs(dx) > slop * 2 || abs(dy) > slop * 2) change.consume()
                                } else if (abs(dx) > slop || abs(dy) > slop) {
                                    val backEdge = 64.dp.toPx()
                                    if (abs(dx) >= abs(dy) && (startX < backEdge || startX > width - backEdge)) {
                                        handedToSystem = true
                                        break
                                    }
                                    dragging = true
                                    moved = true
                                    mode = when {
                                        abs(dx) >= abs(dy) -> 3
                                        startX < width * 0.42f -> 1
                                        startX > width * 0.58f -> 2
                                        else -> 0
                                    }
                                    baseDy = dy
                                    when (mode) {
                                        1 -> baseBrightness = activity.currentBrightness()
                                        2 -> {
                                            maxVolume = (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15)
                                                .coerceAtLeast(1)
                                            baseVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                                        }

                                        3 -> basePosition = PlayerPlayback.positionMs.value
                                    }
                                    change.consume()
                                }
                            }
                            if (mode != 0) {
                                change.consume()
                                when (mode) {
                                    1 -> {
                                        val delta = (baseDy - dy) / height
                                        val value = (baseBrightness + delta).coerceIn(0.02f, 1f)
                                        activity.applyBrightness(value)
                                        hudState.value = PlayerGestureHud.Brightness((value * 100).roundToInt())
                                    }

                                    2 -> {
                                        val travel = (baseDy - dy) / height
                                        val value = (baseVolume.toFloat() / maxVolume + travel).coerceIn(0f, 1f)
                                        val volume = (value * maxVolume).roundToInt()
                                        runCatching {
                                            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                                        }
                                        hudState.value = PlayerGestureHud.Volume((value * 100).roundToInt())
                                    }

                                    3 -> {
                                        val duration = PlayerPlayback.state.value.durationMs
                                        if (duration > 0L) {
                                            val deltaMs = (dx / width * SEEK_SPAN_MS).toLong()
                                            seekTarget = (basePosition + deltaMs).coerceIn(0L, duration)
                                            seekValid = true
                                            hudState.value = PlayerGestureHud.Seek(seekTarget, deltaMs, duration)
                                        }
                                    }
                                }
                            }
                        }
                        pressing = false
                        dragging = false
                        if (mode == 3 && seekValid) {
                            PlayerPlayback.seekTo(seekTarget)
                            hudState.value = null
                        }
                        if (!handedToSystem && !moved && mode == 0 && !longHeld && !locked) {
                            val now = SystemClock.uptimeMillis()
                            if (now - lastTapAt[0] in 1..300) {
                                lastTapAt[0] = 0
                                doubleTapFired = true
                                PlayerPlayback.togglePlay()
                            } else {
                                lastTapAt[0] = now
                                tapToken++
                            }
                        }
                    }
                },
        )

        // 加载等待圈：居中白色弧线，透明背景不遮画面
        AnimatedVisibility(
            visible = spinnerVisible && state.error == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 4.dp,
                    modifier = Modifier.size(54.dp),
                )
            }
        }

        // 暂停态中央播放键
        val seeking = hudState.value is PlayerGestureHud.Seek
        val centerPlayVisible = !state.playing && state.error == null && !state.preparing &&
            !state.buffering && !seeking && hudState.value == null && controlsVisible &&
            !locked && !modalOpen
        AnimatedVisibility(
            visible = centerPlayVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(Color.Black.copy(alpha = 0.42f), CircleShape)
                        .clip(CircleShape)
                        .clickable {
                            controlsTick++
                            PlayerPlayback.togglePlay()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "继续播放",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
            }
        }

        // 播放错误提示与重试
        state.error?.let { message ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = message,
                    color = Color.White,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { PlayerPlayback.retry() }) {
                    Text("重试", color = Color.White, fontSize = 14.sp)
                }
            }
        }

        // 手势/系统提示气泡
        if (!modalOpen) {
            hint?.let { text ->
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text(text, color = Color.White, fontSize = 14.sp)
                }
            }
        }

        // 手势 HUD：亮度 / 音量 / 快进快退 / 长按倍速
        hudState.value?.let { hud ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                GestureHudContent(hud)
            }
        }

        // 右侧锁定按钮：未锁定时只在控制栏可见时显示；锁定后常驻
        if ((!locked && controlsVisible && !modalOpen) || locked) {
            IconButton(
                onClick = {
                    if (locked) {
                        locked = false
                        controlsVisible = true
                    } else {
                        locked = true
                        controlsVisible = false
                        hint = "控制已锁定，点击右侧按钮解锁"
                    }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 8.dp)
                    .size(48.dp),
            ) {
                Icon(
                    imageVector = if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = if (locked) "解锁控制" else "锁定屏幕",
                    tint = Color.White,
                )
            }
        }

        // 顶部控制栏
        AnimatedVisibility(
            visible = controlsVisible && !locked && !modalOpen,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent),
                        ),
                    )
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { exitPlayer() }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item?.title ?: "未在播放",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item?.source == PlayerSource.STREAM) {
                        Text(
                            text = "串流播放",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 10.sp,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // 倍速：直接显示当前倍速文案，比纯图标更直观
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { controlsTick++; showSpeed = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = formatRate(state.playbackRate),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    PlayerControlIcon(Icons.Rounded.Subtitles, "字幕与音轨") {
                        controlsTick++
                        showTracks = true
                    }
                    PlayerControlIcon(Icons.AutoMirrored.Rounded.List, "播放队列") {
                        controlsTick++
                        showQueue = true
                    }
                    PlayerControlIcon(Icons.Rounded.MoreVert, "更多") {
                        controlsTick++
                        showMore = true
                    }
                }
            }
        }

        // 底部控制栏：进度单独收集在子组件里，避免 250ms 的进度刷新牵动整页重组
        AnimatedVisibility(
            visible = controlsVisible && !locked && !modalOpen,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            PlayerBottomBar(
                state = state,
                landscape = landscape,
                barLandscape = barLandscape,
                onInteraction = { controlsTick++ },
                onRotate = {
                    val nextLock = if (landscape) 2 else 1
                    PlayerPlayback.setOrientationLock(
                        if (state.orientationLock == nextLock) 0 else nextLock,
                    )
                },
                onInfo = { showInfo = true },
            )
        }
    }

    // ------------------------------------------------------------ 字幕与音轨面板
    if (showTracks) {
        PlayerGlassPanel(
            title = "字幕与音轨",
            subtitle = if (state.subtitleEnabled) {
                state.subtitleName.ifBlank { "已开启字幕" }
            } else {
                "字幕已关闭"
            },
            landscape = landscape,
            onClose = { showTracks = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                PanelRow(
                    title = "关闭字幕",
                    selected = !state.subtitleEnabled,
                ) {
                    PlayerPlayback.disableSubtitles()
                    showTracks = false
                }
                subtitleTracks.forEach { option ->
                    PanelRow(
                        title = option.label,
                        selected = state.subtitleEnabled && option.selected,
                    ) {
                        PlayerPlayback.selectSubtitleTrack(option)
                    }
                }
                if (audioTracks.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    PanelSectionLabel("音轨")
                    audioTracks.forEach { option ->
                        PanelRow(
                            title = option.label,
                            selected = option.selected,
                        ) {
                            PlayerPlayback.selectAudioTrack(option)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(PlayerPalette.PrimarySoft.copy(alpha = 0.65f))
                        .clickable {
                            showTracks = false
                            subtitleLauncher.launch(arrayOf("*/*"))
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = "选择本地字幕文件（SRT / ASS / SSA / VTT）",
                        fontSize = 13.sp,
                        color = PlayerPalette.Primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (subtitleTracks.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "当前视频没有内嵌字幕轨道；可以手动选择本地字幕文件，或把同名字幕放在视频旁边。",
                        fontSize = 11.sp,
                        color = PlayerPalette.TextSecondary,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------ 倍速面板
    if (showSpeed) {
        PlayerGlassPanel(
            title = "播放速度",
            subtitle = "当前 ${formatRate(state.playbackRate)}",
            landscape = landscape,
            onClose = { showSpeed = false },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f).forEach { rate ->
                    PanelRow(
                        title = formatRate(rate),
                        selected = abs(state.playbackRate - rate) < 0.001f,
                    ) {
                        PlayerPlayback.setRate(rate)
                        showSpeed = false
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ 播放队列面板
    if (showQueue) {
        PlayerGlassPanel(
            title = "播放队列",
            subtitle = "共 ${queue.size} 个视频",
            landscape = landscape,
            onClose = { showQueue = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                queue.forEachIndexed { index, queued ->
                    PanelRow(
                        title = queued.title,
                        subtitle = buildString {
                            if (index == state.queueIndex) append("正在播放 · ")
                            append(PlayerFormats.formatDuration(queued.durationMs))
                        },
                        selected = index == state.queueIndex,
                    ) {
                        PlayerPlayback.playAt(index, fromUser = true)
                        showQueue = false
                    }
                }
                if (queue.isEmpty()) {
                    Text(
                        text = "队列是空的",
                        fontSize = 12.sp,
                        color = PlayerPalette.TextSecondary,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------ 更多面板
    if (showMore) {
        PlayerGlassPanel(
            title = "更多",
            subtitle = "画面、声音与视频信息",
            landscape = landscape,
            onClose = { showMore = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                PanelRow(
                    title = "播放顺序",
                    subtitle = "当前：${PlayerPlayModes.label(state.playMode)}",
                ) {
                    PlayerPlayback.setPlayMode((state.playMode + 1) % 4)
                }
                PanelRow(
                    title = "屏幕方向",
                    subtitle = "当前：${PlayerOrientModes.label(settings.orientationMode)}（点击切换）",
                ) {
                    // 切换全局方向设置时同时清掉当前视频的手动旋转临时锁定，让新设置立刻生效
                    PlayerPlayback.setOrientationLock(0)
                    PlayerStore.updateSettings {
                        it.copy(orientationMode = (it.orientationMode + 1) % 4)
                    }
                }
                PanelRow(
                    title = "画面比例",
                    subtitle = "当前：${resizeModeLabel(state.resizeMode)}",
                ) {
                    PlayerPlayback.setResizeMode((state.resizeMode + 1) % 3)
                }
                PanelRow(
                    title = if (state.muted) "取消静音" else "静音",
                    subtitle = if (state.muted) "当前已静音" else "关闭播放器声音，不改系统音量",
                ) {
                    PlayerPlayback.toggleMute()
                    showMore = false
                }
                PanelRow(
                    title = "锁定屏幕",
                    subtitle = "隐藏控制栏并防止误触",
                ) {
                    showMore = false
                    locked = true
                    controlsVisible = false
                    hint = "控制已锁定，点击右侧按钮解锁"
                }
                PanelRow(
                    title = "重新加载",
                    subtitle = "遇到画面卡住或加载失败时重试",
                ) {
                    showMore = false
                    PlayerPlayback.retry()
                }
                PanelRow(
                    title = "视频信息",
                    subtitle = "标题、地址、分辨率与时长",
                ) {
                    showMore = false
                    showInfo = true
                }
            }
        }
    }

    // ------------------------------------------------------------ 视频信息面板
    if (showInfo) {
        PlayerGlassPanel(
            title = "视频信息",
            subtitle = item?.title ?: "未在播放",
            landscape = landscape,
            onClose = { showInfo = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                val current = item
                if (current == null) {
                    Text("没有正在播放的视频", fontSize = 12.sp, color = PlayerPalette.TextSecondary)
                } else {
                    InfoRow("标题", current.title)
                    InfoRow("来源", if (current.source == PlayerSource.STREAM) "网络串流" else "本地视频")
                    InfoRow("地址", current.uri)
                    InfoRow(
                        "分辨率",
                        if (state.videoWidth > 0 && state.videoHeight > 0) {
                            "${state.videoWidth} × ${state.videoHeight}"
                        } else if (current.width > 0 && current.height > 0) {
                            "${current.width} × ${current.height}"
                        } else {
                            "未知"
                        },
                    )
                    val infoDuration = state.durationMs.takeIf { it > 0L } ?: current.durationMs
                    InfoRow(
                        "时长",
                        if (infoDuration > 0L) PlayerFormats.formatDuration(infoDuration) else "未知",
                    )
                    if (current.sizeBytes > 0L) InfoRow("大小", PlayerFormats.formatSize(current.sizeBytes))
                    if (current.folderName.isNotBlank()) InfoRow("文件夹", current.folderName)
                    if (current.source == PlayerSource.LOCAL && current.localPath != null) {
                        InfoRow("路径", current.localPath)
                    }
                    InfoRow("倍速", formatRate(state.playbackRate))
                    InfoRow("字幕", state.subtitleName.ifBlank { if (state.subtitleEnabled) "无" else "已关闭" })
                }
            }
        }
    }
}

/**
 * 播放页底部控制栏。
 *
 * 时间、进度条与播放按钮全部在这里自绘；进度状态在本组件内部订阅，
 * 使 250ms 的进度刷新只重组这一小块，不会牵动画面宿主与整页。
 *
 * @param state 当前播放状态
 * @param landscape 目标布局朝向（按视频宽高/手动旋转推算）
 * @param barLandscape 窗口实际朝向（控制栏排布专用）
 * @param onInteraction 任意按钮点击后延长控制栏显示时间
 * @param onRotate 切换横竖屏回调
 * @param onInfo 打开视频信息回调
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerBottomBar(
    state: PlayerPlaybackState,
    landscape: Boolean,
    barLandscape: Boolean,
    onInteraction: () -> Unit,
    onRotate: () -> Unit,
    onInfo: () -> Unit,
) {
    val currentPosition by PlayerPlayback.positionMs.collectAsState()
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var showRemaining by remember { mutableStateOf(false) }
    val durationMs = state.durationMs.takeIf { it > 0L } ?: state.item?.durationMs ?: 0L
    val durationReady = durationMs > 0L
    val liveFraction = if (durationReady) currentPosition.toFloat() / durationMs else 0f
    val fraction = scrubbing ?: liveFraction
    val shownPosition = scrubbing?.let { (it * durationMs).toLong() } ?: currentPosition

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = if (barLandscape) 0.82f else 0.74f),
                    ),
                ),
            )
            // 控制栏与系统导航栏同步显隐：导航栏显示时控制栏整体抬到导航栏之上，
            // 导航栏隐藏时 padding 归零、控制栏贴近屏幕底边，避免遮挡与跳动
            .navigationBarsPadding()
            .padding(top = 8.dp),
    ) {
        // 时间 + 进度条：点击右侧时长在「总时长 / 剩余时间」之间切换
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = PlayerFormats.formatDuration(shownPosition),
                color = Color.White,
                fontSize = if (barLandscape) 11.sp else 12.sp,
                modifier = Modifier.width(52.dp),
                textAlign = TextAlign.Center,
            )
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                val travel = (maxWidth - 12.dp).coerceAtLeast(0.dp)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp),
                ) {
                    val radius = CornerRadius(size.height / 2f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.24f),
                        cornerRadius = radius,
                        size = size,
                    )
                    val progressWidth = size.width * fraction.coerceIn(0f, 1f)
                    if (progressWidth > 0.6f) {
                        drawRoundRect(
                            color = PlayerPalette.Primary.copy(alpha = 0.95f),
                            cornerRadius = radius,
                            size = Size(progressWidth, size.height),
                        )
                    }
                }
                if (durationReady) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset(x = travel * fraction.coerceIn(0f, 1f))
                            .size(12.dp)
                            .background(Color.White, CircleShape),
                    )
                }
                Slider(
                    value = fraction.coerceIn(0f, 1f),
                    onValueChange = { scrubbing = it },
                    onValueChangeFinished = {
                        scrubbing?.let {
                            if (durationReady) PlayerPlayback.seekTo((it * durationMs).toLong())
                        }
                        scrubbing = null
                    },
                    enabled = durationReady,
                    thumb = {},
                    colors = SliderDefaults.colors(
                        thumbColor = Color.Transparent,
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent,
                    ),
                    modifier = Modifier.matchParentSize(),
                )
            }
            Text(
                text = when {
                    !durationReady -> "--:--"
                    showRemaining -> "-" + PlayerFormats.formatDuration((durationMs - shownPosition).coerceAtLeast(0L))
                    else -> PlayerFormats.formatDuration(durationMs)
                },
                color = if (durationReady) Color.White else Color.White.copy(alpha = 0.6f),
                fontSize = if (barLandscape) 11.sp else 12.sp,
                modifier = Modifier
                    .width(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (durationReady) showRemaining = !showRemaining
                    },
                textAlign = TextAlign.Center,
            )
        }
        // 播放控制组 + 工具按钮
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
        ) {
            val narrow = maxWidth < 500.dp
            Box(Modifier.fillMaxWidth().height(56.dp)) {
                val mode = state.playMode
                val hasPrev = state.queueIndex > 0 || mode == PlayerPlayModes.REPEAT_ALL
                val hasNext = when (mode) {
                    PlayerPlayModes.REPEAT_ALL, PlayerPlayModes.SHUFFLE -> state.queueSize > 1
                    PlayerPlayModes.REPEAT_ONE -> true
                    else -> state.queueIndex in 0 until state.queueSize - 1
                }
                Row(
                    modifier = Modifier.align(if (barLandscape) Alignment.Center else Alignment.CenterStart),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { onInteraction(); PlayerPlayback.previous() },
                        enabled = hasPrev,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "上一个",
                            tint = if (hasPrev) Color.White else Color.White.copy(alpha = 0.32f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(
                        onClick = { onInteraction(); PlayerPlayback.togglePlay() },
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(if (narrow) 48.dp else 52.dp),
                    ) {
                        Icon(
                            imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.playing) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(if (narrow) 30.dp else 32.dp),
                        )
                    }
                    IconButton(
                        onClick = { onInteraction(); PlayerPlayback.next() },
                        enabled = hasNext,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "下一个",
                            tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.32f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PlayerControlIcon(Icons.Rounded.ScreenRotation, "切换横竖屏") {
                        onInteraction()
                        onRotate()
                    }
                    PlayerControlIcon(
                        icon = if (state.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        description = if (state.muted) "取消静音" else "静音",
                    ) {
                        onInteraction()
                        PlayerPlayback.toggleMute()
                    }
                    PlayerControlIcon(Icons.Rounded.Info, "视频信息") {
                        onInteraction()
                        onInfo()
                    }
                }
            }
        }
    }
}

/**
 * 手势 HUD 内容。
 *
 * @param hud 当前手势提示类型
 */
@Composable
private fun GestureHudContent(hud: PlayerGestureHud) {
    when (hud) {
        is PlayerGestureHud.Brightness -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Brightness6, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(6.dp))
                Text("亮度 ${hud.percent}%", color = Color.White, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                HudBar(hud.percent / 100f)
            }
        }

        is PlayerGestureHud.Volume -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (hud.percent <= 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text("音量 ${hud.percent}%", color = Color.White, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                HudBar(hud.percent / 100f)
            }
        }

        is PlayerGestureHud.Seek -> {
            val sign = if (hud.deltaMs >= 0) "+" else "-"
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${PlayerFormats.formatDuration(hud.targetMs)} / ${PlayerFormats.formatDuration(hud.durationMs)}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$sign${PlayerFormats.formatDuration(abs(hud.deltaMs))}",
                    color = PlayerPalette.PrimarySoft,
                    fontSize = 12.sp,
                )
            }
        }

        PlayerGestureHud.Speed -> {
            Text(
                text = "2.0× 倍速播放中",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/**
 * 手势 HUD 内的细进度条。
 *
 * @param fraction 0f~1f 的比例
 */
@Composable
private fun HudBar(fraction: Float) {
    Box(
        modifier = Modifier
            .width(130.dp)
            .height(4.dp)
            .background(Color.White.copy(alpha = 0.24f), RoundedCornerShape(2.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .background(PlayerPalette.Primary, RoundedCornerShape(2.dp)),
        )
    }
}

/**
 * 播放器白色图标控制按钮。
 *
 * @param icon 图标
 * @param description 无障碍描述
 * @param onClick 点击回调
 */
@Composable
private fun PlayerControlIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Color.White,
            modifier = Modifier.size(23.dp),
        )
    }
}

/**
 * 面板内可选行。
 *
 * @param title 主标题
 * @param subtitle 副标题
 * @param selected 是否当前选中
 * @param onClick 点击回调
 */
@Composable
private fun PanelRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) PlayerPalette.PrimarySoft.copy(alpha = 0.85f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                color = if (selected) PlayerPalette.Primary else PlayerPalette.TextPrimary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = PlayerPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = PlayerPalette.Primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 面板内小分组标题。
 *
 * @param text 标题文字
 */
@Composable
private fun PanelSectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = PlayerPalette.TextSecondary,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/**
 * 信息面板单行键值。
 *
 * @param label 字段名
 * @param value 字段值
 */
@Composable
private fun InfoRow(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = PlayerPalette.TextSecondary,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            color = PlayerPalette.TextPrimary,
        )
    }
}

/**
 * 格式化播放倍速。
 *
 * @param rate 倍速值
 * @return 形如 `1.0×` 的文案
 */
private fun formatRate(rate: Float): String {
    val text = if (abs(rate - rate.roundToInt()) < 0.001f) {
        "${rate.roundToInt()}.0"
    } else {
        rate.toString().trimEnd('0').trimEnd('.')
    }
    return "${text}×"
}

/**
 * 画面比例模式中文名。
 *
 * @param mode 模式编号
 * @return 中文名
 */
private fun resizeModeLabel(mode: Int): String = when (mode) {
    1 -> "填充"
    2 -> "裁剪"
    else -> "适应"
}

/**
 * 查询 content:// 文件的展示名。
 *
 * @param context 上下文
 * @param uri 文档 URI
 * @return 展示名，失败返回 null
 */
private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
    }
}.getOrNull()

/**
 * 从 Context 向上查找宿主 Activity。
 *
 * @return 宿主 Activity，找不到返回 null
 */
private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * 读取当前窗口亮度（0f~1f）。
 *
 * 窗口未单独设置亮度时回退读取系统亮度并换算到 0f~1f。
 *
 * @return 当前亮度
 */
private fun Activity?.currentBrightness(): Float {
    val act = this ?: return 0.5f
    val attr = act.window.attributes.screenBrightness
    if (attr >= 0f) return attr.coerceIn(0.02f, 1f)
    val system = runCatching {
        Settings.System.getInt(act.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    }.getOrDefault(128)
    return (system / 255f).coerceIn(0.02f, 1f)
}

/**
 * 设置当前窗口亮度。
 *
 * 只改当前 Activity 的窗口亮度，不写系统设置，退出页面自动失效。
 *
 * @param value 0f~1f 的亮度值
 */
private fun Activity?.applyBrightness(value: Float) {
    val act = this ?: return
    runCatching {
        val params = act.window.attributes
        params.screenBrightness = value.coerceIn(0.02f, 1f)
        act.window.attributes = params
    }
}

/** 横向滑动满屏对应的跳转跨度：120 秒。 */
private const val SEEK_SPAN_MS = 120_000L
