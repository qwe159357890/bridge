package my.bridge.com.whitenoise

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import kotlinx.coroutines.delay

/**
 * 白噪音混音台页面（「声境」全屏覆盖层）。
 *
 * 布局自上而下：顶栏（返回/标题/清空/分享）→ 声场主视图（光球拖拽 + 中心播放钮）→
 * 底部控制栏（静音/总音量/漂移/定时）→ 声音库与场景面板（场景卡片 / 16 声音分组网格）。
 * 返回键或顶栏返回仅关闭页面，播放中的声音由前台服务在后台继续；首次进入 Android 13+
 * 请求一次通知权限；轻提示统一走页面底部胶囊。
 */
@Composable
fun WhiteNoisePage() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        WhiteNoiseController.enter(context.applicationContext)
        onDispose { WhiteNoiseController.leave() }
    }
    val state by WhiteNoiseController.state.collectAsStateWithLifecycle()
    val levels by WhiteNoiseController.levels.collectAsStateWithLifecycle()
    val toastEvent by WhiteNoiseController.toast.collectAsStateWithLifecycle()

    var libraryTab by remember { mutableIntStateOf(0) }
    var panelExpanded by remember { mutableStateOf(true) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }
    var toastMessage by remember { mutableStateOf("") }
    var toastVisible by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            runCatching {
                Toast.makeText(context, "通知权限未开启，后台播放将无法在通知栏控制", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && !WhiteNoisePrefs.loadNotifyPermissionAsked(context)) {
                WhiteNoisePrefs.saveNotifyPermissionAsked(context)
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(toastEvent?.nonce) {
        val event = toastEvent ?: return@LaunchedEffect
        toastMessage = event.message
        toastVisible = true
        delay(1900L)
        toastVisible = false
    }

    val closePage: () -> Unit = {
        WhiteNoiseUiState.showPage = false
        if (WhiteNoiseController.state.value.playing) {
            runCatching {
                Toast.makeText(context, "白噪音已在后台播放，可在通知栏控制", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler {
        when {
            pendingDeleteId != null -> pendingDeleteId = null
            showSaveDialog -> showSaveDialog = false
            showTimerDialog -> showTimerDialog = false
            else -> closePage()
        }
    }

    val sceneColor = remember(state.items, state.sceneId) {
        val colorValue = state.items.firstOrNull()
            ?.let { WhiteNoiseModels.sound(it.id)?.color }
            ?.toInt()
        if (colorValue != null) Color(colorValue) else WhiteNoiseAccent
    }
    val sceneName = WhiteNoiseController.findSceneName(state.sceneId)
    val subtitle = when {
        state.playing && sceneName.isNotBlank() -> "正在聆听 · $sceneName"
        state.playing -> "正在聆听 · ${state.items.size} 路声音"
        sceneName.isNotBlank() -> sceneName
        else -> "白噪音混音台"
    }
    val hasTimer = state.timerEndAt != null && state.timerRemainingMs > 0L

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A1024), WhiteNoiseBg, Color(0xFF05060F)),
                ),
            ),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            WhiteNoiseTopBar(
                subtitle = subtitle,
                hasSounds = state.items.isNotEmpty(),
                showStop = state.playing || hasTimer || state.sessionActive,
                onStop = { WhiteNoiseController.stop() },
                onClear = { WhiteNoiseController.clearAll() },
                onShare = { WhiteNoiseController.shareMix() },
                onBack = closePage,
            )
            WhiteNoiseFieldView(
                items = state.items,
                levels = levels,
                playing = state.playing,
                sceneColor = sceneColor,
                onTogglePlay = { WhiteNoiseController.togglePlay() },
                onDragStart = { id -> WhiteNoiseController.setDragging(id) },
                onDrag = { id, x, y -> WhiteNoiseController.updatePosition(id, x, y) },
                onDragEnd = { WhiteNoiseController.setDragging(null) },
                onLongPressSound = { id ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    pendingDeleteId = id
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            WhiteNoiseControlBar(
                volume = state.masterVolume,
                muted = state.muted,
                drift = state.drift,
                timerRemainingMs = state.timerRemainingMs,
                hasTimer = hasTimer,
                onVolumeChange = { WhiteNoiseController.setMasterVolume(it) },
                onToggleMute = { WhiteNoiseController.toggleMute() },
                onToggleDrift = { WhiteNoiseController.toggleDrift() },
                onTimerClick = { showTimerDialog = true },
                onCancelTimer = { WhiteNoiseController.cancelTimer() },
            )
            WhiteNoiseLibraryPanel(
                state = state,
                tab = libraryTab,
                expanded = panelExpanded,
                accent = sceneColor,
                onTabChange = { libraryTab = it },
                onToggleExpanded = { panelExpanded = !panelExpanded },
                onSceneClick = { id ->
                    if (id.isNotBlank()) WhiteNoiseController.applyScene(id)
                },
                onDeleteScene = { id -> WhiteNoiseController.deleteScene(id) },
                onSoundClick = { id ->
                    val exists = WhiteNoiseController.state.value.items.any { it.id == id }
                    if (exists) WhiteNoiseController.removeSound(id) else WhiteNoiseController.addSound(id)
                },
                onRandom = { WhiteNoiseController.applyRandom() },
                onSaveScene = { showSaveDialog = true },
            )
        }
        AnimatedVisibility(
            visible = toastVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            WhiteNoiseToastPill(message = toastMessage)
        }
        if (showTimerDialog) {
            WhiteNoiseTimerDialog(
                hasTimer = hasTimer,
                accent = sceneColor,
                onSelect = { minutes ->
                    WhiteNoiseController.setTimerMinutes(minutes)
                    showTimerDialog = false
                },
                onCancelTimer = {
                    WhiteNoiseController.cancelTimer()
                    showTimerDialog = false
                },
                onDismiss = { showTimerDialog = false },
            )
        }
        if (showSaveDialog) {
            WhiteNoiseSaveSceneDialog(
                accent = sceneColor,
                onConfirm = { name ->
                    if (WhiteNoiseController.saveCurrentScene(name)) showSaveDialog = false
                },
                onDismiss = { showSaveDialog = false },
            )
        }
        val deleteId = pendingDeleteId
        if (deleteId != null) {
            val deleteSound = WhiteNoiseModels.sound(deleteId)
            if (deleteSound != null) {
                WhiteNoiseDeleteConfirmDialog(
                    soundName = deleteSound.name,
                    emoji = deleteSound.emoji,
                    accent = sceneColor,
                    onConfirm = {
                        WhiteNoiseController.removeSound(deleteId)
                        pendingDeleteId = null
                    },
                    onDismiss = { pendingDeleteId = null },
                )
            }
        }
    }
}
