package my.bridge.com.game.gomoku

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import my.bridge.com.game.GameOrientation
import my.bridge.com.game.GameUiState

/**
 * 五子棋页面内可打开的弹窗类型。
 */
private enum class GomokuDialog {
    /** 规则说明弹窗。 */
    RULES,

    /** 设置弹窗。 */
    SETTINGS,

    /** 认输确认弹窗。 */
    RESIGN,

    /** 重新开局确认弹窗。 */
    RESTART,
}

// 渲染五子棋对局页面
/**
 * 五子棋对局页面（游戏中心「五子棋」进入的全屏覆盖层）。
 *
 * 页面只负责渲染与交互分发，对局状态、AI 调度、计时与持久化均由
 * [GomokuController] 管理；进入页面自动开始/恢复会话，退出时取消 AI 并清理。
 */
@Composable
fun GomokuPage() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        GomokuController.enter(context)
        onDispose { GomokuController.onPageDispose() }
    }
    val state by GomokuController.state.collectAsStateWithLifecycle()
    val activity = remember(context) { context.findActivity() }
    var dialog by remember { mutableStateOf<GomokuDialog?>(null) }
    var dismissedResultVersion by remember { mutableIntStateOf(-1) }
    var showResetStatsConfirm by remember { mutableStateOf(false) }

    // 离开五子棋页（返回游戏中心或工具页）时恢复进入前的屏幕方向
    DisposableEffect(activity) {
        val originalOrientation = activity?.requestedOrientation
        onDispose {
            if (activity != null && originalOrientation != null) {
                runCatching { activity.requestedOrientation = originalOrientation }
            }
        }
    }

    // 屏幕方向仅对当前五子棋页有效：跟随系统 / 竖屏 / 横屏
    val orientation = GameUiState.orientation
    LaunchedEffect(orientation) {
        val act = activity ?: return@LaunchedEffect
        val target = when (orientation) {
            GameOrientation.SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            GameOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            GameOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        if (act.requestedOrientation != target) {
            runCatching { act.requestedOrientation = target }
        }
    }

    // 返回键：结束会话并返回游戏中心
    BackHandler {
        GomokuController.leavePage()
        GameUiState.closeGomoku()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GomokuBg),
    ) {
        // 顶部标题栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    GomokuController.leavePage()
                    GameUiState.closeGomoku()
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回游戏中心",
                    tint = GomokuTextPrimary,
                )
            }
            Text(
                text = "五子棋",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = GomokuTextPrimary,
            )
            Spacer(Modifier.size(8.dp))
            // 难度胶囊：点击打开设置
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFFEAF1FB),
                modifier = Modifier.clickable { dialog = GomokuDialog.SETTINGS },
            ) {
                Text(
                    text = "难度 · ${state.difficulty.label}",
                    fontSize = 11.sp,
                    color = GomokuPrimary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { dialog = GomokuDialog.RULES }) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "游戏规则",
                    tint = GomokuTextPrimary,
                )
            }
        }

        // 手数与最后落点信息
        val lastMoveInfo = state.lastMove?.let { move ->
            "第 ${state.moves.size} 手 · 最后落点 ${formatGomokuPoint(move.r, move.c)}"
        } ?: "第 0 手 · 点击棋盘交叉点落子"
        val onNewGameClick: () -> Unit = {
            if (state.phase != GomokuPhase.FINISHED && state.moves.isNotEmpty()) {
                dialog = GomokuDialog.RESTART
            } else {
                GomokuController.startNewGame()
            }
        }
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

        if (isLandscape) {
            // 横屏布局：左侧棋盘占满剩余高度，右侧信息与操作栏纵向排列
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
            ) {
                GomokuBoardArea(
                    state = state,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier
                        .width(220.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 4.dp, bottom = 12.dp),
                ) {
                    GomokuPlayerCard(
                        name = "电脑 · 执${state.aiPlayer.label}",
                        player = state.aiPlayer,
                        status = aiStatusText(state),
                        timeText = state.aiTimeText,
                        active = state.phase == GomokuPhase.AI_THINKING,
                        isAi = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    GomokuPlayerCard(
                        name = "你 · 执${state.humanPlayer.label}",
                        player = state.humanPlayer,
                        status = humanStatusText(state),
                        timeText = state.humanTimeText,
                        active = state.isHumanTurn,
                        isAi = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = lastMoveInfo,
                        fontSize = 12.sp,
                        color = GomokuTextSecondary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GomokuActionButton(
                            label = "悔棋",
                            enabled = state.canUndo,
                            onClick = { GomokuController.undo() },
                            modifier = Modifier.weight(1f),
                        )
                        GomokuActionButton(
                            label = "认输",
                            enabled = state.canResign,
                            danger = true,
                            onClick = { dialog = GomokuDialog.RESIGN },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GomokuActionButton(
                            label = "新局",
                            enabled = true,
                            primary = true,
                            icon = Icons.Rounded.Refresh,
                            onClick = onNewGameClick,
                            modifier = Modifier.weight(1f),
                        )
                        GomokuActionButton(
                            label = "设置",
                            enabled = true,
                            icon = Icons.Rounded.Settings,
                            onClick = { dialog = GomokuDialog.SETTINGS },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        } else {
            // 竖屏布局
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
            ) {
                Spacer(Modifier.height(4.dp))

                // 双方信息卡
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GomokuPlayerCard(
                        name = "电脑 · 执${state.aiPlayer.label}",
                        player = state.aiPlayer,
                        status = aiStatusText(state),
                        timeText = state.aiTimeText,
                        active = state.phase == GomokuPhase.AI_THINKING,
                        isAi = true,
                        modifier = Modifier.weight(1f),
                    )
                    GomokuPlayerCard(
                        name = "你 · 执${state.humanPlayer.label}",
                        player = state.humanPlayer,
                        status = humanStatusText(state),
                        timeText = state.humanTimeText,
                        active = state.isHumanTurn,
                        isAi = false,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(8.dp))

                Text(
                    text = lastMoveInfo,
                    fontSize = 12.sp,
                    color = GomokuTextSecondary,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )

                // 棋盘区域：按可用空间取正方形边长，居中显示
                GomokuBoardArea(
                    state = state,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                )

                // 底部操作栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GomokuActionButton(
                        label = "悔棋",
                        enabled = state.canUndo,
                        onClick = { GomokuController.undo() },
                        modifier = Modifier.weight(1f),
                    )
                    GomokuActionButton(
                        label = "认输",
                        enabled = state.canResign,
                        danger = true,
                        onClick = { dialog = GomokuDialog.RESIGN },
                        modifier = Modifier.weight(1f),
                    )
                    GomokuActionButton(
                        label = "新局",
                        enabled = true,
                        primary = true,
                        icon = Icons.Rounded.Refresh,
                        onClick = onNewGameClick,
                        modifier = Modifier.weight(1f),
                    )
                    GomokuActionButton(
                        label = "设置",
                        enabled = true,
                        icon = Icons.Rounded.Settings,
                        onClick = { dialog = GomokuDialog.SETTINGS },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    // 规则弹窗
    if (dialog == GomokuDialog.RULES) {
        GomokuRulesDialog(onDismiss = { dialog = null })
    }

    // 设置弹窗
    if (dialog == GomokuDialog.SETTINGS) {
        GomokuSettingsDialog(
            state = state,
            orientation = GameUiState.orientation,
            onDifficultyChange = { GomokuController.changeDifficulty(it) },
            onColorChange = {
                dialog = null
                GomokuController.changeHumanPlayer(it)
            },
            onOrientationChange = { option ->
                GameUiState.orientation = option
            },
            onToggleSound = { GomokuController.toggleSound() },
            onResetStats = { showResetStatsConfirm = true },
            onDismiss = { dialog = null },
        )
    }

    // 重置战绩二次确认
    if (showResetStatsConfirm) {
        GomokuConfirmDialog(
            title = "重置战绩？",
            message = "将清空本机累计的胜 / 负 / 和战绩，且无法恢复。",
            confirmText = "重置",
            dismissText = "取消",
            danger = true,
            onConfirm = {
                showResetStatsConfirm = false
                GomokuController.clearStats()
            },
            onDismiss = { showResetStatsConfirm = false },
        )
    }

    // 认输确认弹窗
    if (dialog == GomokuDialog.RESIGN) {
        GomokuConfirmDialog(
            title = "确定认输？",
            message = "认输后本局判负并计入战绩，可以随时再开新局。",
            confirmText = "认输",
            dismissText = "再想想",
            danger = true,
            onConfirm = {
                dialog = null
                GomokuController.resign()
            },
            onDismiss = { dialog = null },
        )
    }

    // 重新开局确认弹窗
    if (dialog == GomokuDialog.RESTART) {
        GomokuConfirmDialog(
            title = "重新开局？",
            message = "当前对局进度将清空，中途重开不计入战绩。",
            confirmText = "重新开局",
            dismissText = "继续下棋",
            onConfirm = {
                dialog = null
                GomokuController.startNewGame()
            },
            onDismiss = { dialog = null },
        )
    }

    // 对局结果弹窗（每个棋盘版本只弹一次，点「看看棋盘」后可查看终局棋盘）
    if (state.result != GomokuResult.NONE && dismissedResultVersion != state.boardVersion) {
        GomokuResultDialog(
            state = state,
            onDismiss = { dismissedResultVersion = state.boardVersion },
            onRestart = {
                dismissedResultVersion = state.boardVersion
                GomokuController.startNewGame()
            },
        )
    }
}

// 渲染棋盘自适应区域
/**
 * 五子棋棋盘自适应区域：在给定约束内取正方形边长并居中显示棋盘
 *
 * @param state 当前界面状态
 * @param modifier 区域布局修饰符（通常带 weight 占据剩余空间）
 */
@Composable
private fun GomokuBoardArea(state: GomokuUiState, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val side = minOf(maxWidth, maxHeight)
        Box(modifier = Modifier.size(side)) {
            GomokuBoardView(
                board = state.board,
                lastMove = state.lastMove,
                winLine = state.winLine,
                enabled = state.isHumanTurn,
                onCellTap = { r, c -> GomokuController.onCellTapped(r, c) },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// 查找宿主 Activity
/**
 * 从 Context 链中查找宿主 Activity
 *
 * @return 宿主 Activity；上下文链中没有 Activity 时返回 null
 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// 生成电脑侧状态文案
/**
 * 生成电脑侧对局状态文案
 *
 * @param state 当前界面状态
 * @return 中文状态文本
 */
private fun aiStatusText(state: GomokuUiState): String = when {
    state.result == GomokuResult.AI_WIN -> "胜"
    state.result == GomokuResult.HUMAN_WIN -> "负"
    state.result == GomokuResult.DRAW -> "和"
    state.phase == GomokuPhase.AI_THINKING -> "思考中…"
    else -> "等待对手"
}

// 生成玩家侧状态文案
/**
 * 生成玩家侧对局状态文案
 *
 * @param state 当前界面状态
 * @return 中文状态文本
 */
private fun humanStatusText(state: GomokuUiState): String = when {
    state.result == GomokuResult.HUMAN_WIN -> "胜"
    state.result == GomokuResult.AI_WIN -> "负"
    state.result == GomokuResult.DRAW -> "和"
    state.isHumanTurn -> "轮到你落子"
    state.phase == GomokuPhase.AI_THINKING -> "等待对手"
    else -> "等待对手"
}
