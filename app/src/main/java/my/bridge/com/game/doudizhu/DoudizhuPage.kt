package my.bridge.com.game.doudizhu

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import my.bridge.com.game.GameUiState

/**
 * 斗地主页面内可打开的弹窗类型。
 */
private enum class DdzDialog {
    /** 玩法规则弹窗。 */
    RULES,

    /** 本地战绩弹窗。 */
    STATS,

    /** 记牌器详情弹窗。 */
    COUNTER,

    /** 设置弹窗。 */
    SETTINGS,
}

// 渲染斗地主横屏对局页面
/**
 * 斗地主对局页面（游戏中心「斗地主」进入的全屏覆盖层）。
 *
 * 强制横屏（进入时切 SENSOR_LANDSCAPE，退出恢复原方向），布局与交互严格对齐
 * HTML 原型 `ui-mockup-doudizhu.html`：顶部木纹栏、绒布牌桌、常驻记牌条、
 * 左右 AI 座位、底牌、清晰出牌区、手牌选牌与全部弹窗。
 */
@Composable
fun DoudizhuPage() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        DoudizhuController.enter(context)
        onDispose { DoudizhuController.onPageDispose() }
    }
    val state by DoudizhuController.state.collectAsStateWithLifecycle()
    val activity = remember(context) { context.findActivity() }

    // 强制横屏：点击入口时已提前锁定横屏，这里再兜底锁定一次，离开页面恢复进入前的方向
    DisposableEffect(activity) {
        DdzOrientation.lockLandscape(activity)
        onDispose { DdzOrientation.restore(activity) }
    }

    // 跟随宿主生命周期：回前台恢复背景音乐与 AI，进后台暂停
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> DoudizhuController.onHostStart()
                Lifecycle.Event.ON_STOP -> DoudizhuController.onHostStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var dialog by remember { mutableStateOf<DdzDialog?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }

    BackHandler {
        when {
            showResetConfirm -> showResetConfirm = false
            dialog != null -> dialog = null
            else -> {
                DoudizhuController.leavePage()
                GameUiState.closeDoudizhu()
            }
        }
    }

    val configuration = LocalConfiguration.current
    val compact = configuration.screenHeightDp <= 390
    val remaining = remember(state.hands, state.playedCards) {
        DdzRules.computeRemainingCounts(
            state.hands.firstOrNull() ?: emptyList(),
            state.playedCards,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DdzColors.wood1, Color(0xFF382513), DdzColors.wood2))),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            DdzTopBar(
                state = state,
                onBack = {
                    DoudizhuController.leavePage()
                    GameUiState.closeDoudizhu()
                },
                onNewRound = { DoudizhuController.startRound() },
                onCounter = { dialog = DdzDialog.COUNTER },
                onStats = { dialog = DdzDialog.STATS },
                onRules = { dialog = DdzDialog.RULES },
                onSettings = { dialog = DdzDialog.SETTINGS },
                onSound = { DoudizhuController.toggleSound() },
            )
            DdzTable(
                state = state,
                remaining = remaining,
                compact = compact,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            DdzBottom(
                state = state,
                compact = compact,
            )
        }

        // 轻提示（底部居中，1.5 秒自动消失）
        val toast = state.toast
        if (toast != null) {
            val toastShape = RoundedCornerShape(11.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (compact) 102.dp else 116.dp)
                    .clip(toastShape)
                    .background(Color(0xF01E1308))
                    .border(1.dp, Color(0x8CD6B770), toastShape)
                    .padding(horizontal = 13.dp, vertical = 6.dp),
            ) {
                Text(
                    text = toast.text,
                    color = Color(0xFFF6E4B8),
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }

        // 系统切换横屏的瞬时过渡遮罩（不提示用户手动旋转）
        if (configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            DdzLandscapeLoading()
        }

        when (dialog) {
            DdzDialog.RULES -> DdzRulesDialog(onDismiss = { dialog = null })
            DdzDialog.STATS -> DdzStatsDialog(
                stats = state.stats,
                onResetClick = { showResetConfirm = true },
                onDismiss = { dialog = null },
            )

            DdzDialog.COUNTER -> DdzCounterDialog(
                remaining = remaining,
                ownCount = state.hands.firstOrNull()?.size ?: 0,
                playedCount = state.playedCards.size,
                onDismiss = { dialog = null },
            )

            DdzDialog.SETTINGS -> DdzSettingsDialog(
                state = state,
                onDifficulty = { DoudizhuController.setDifficulty(it) },
                onToggleMusic = { DoudizhuController.toggleMusic() },
                onPreviewSfx = { DoudizhuController.playPreviewSfx(it) },
                onPreviewPack = { DoudizhuController.playPreviewPack(it) },
                onDismiss = { dialog = null },
            )

            null -> Unit
        }

        if (showResetConfirm) {
            DdzResetConfirmDialog(
                onConfirm = {
                    showResetConfirm = false
                    DoudizhuController.resetStats()
                },
                onDismiss = { showResetConfirm = false },
            )
        }

        val result = state.result
        if (result != null) {
            DdzResultDialog(
                result = result,
                onAgain = { DoudizhuController.startRound() },
                onDismissTable = { DoudizhuController.dismissResult() },
            )
        }
    }
}

// 渲染顶部木纹栏
/**
 * 渲染斗地主顶部木纹标题栏（返回、标题、战绩统计与功能按钮）
 *
 * @param state 当前界面状态
 * @param onBack 返回游戏中心回调
 * @param onNewRound 新一局回调
 * @param onCounter 打开记牌器弹窗回调
 * @param onStats 打开战绩弹窗回调
 * @param onRules 打开玩法弹窗回调
 * @param onSettings 打开设置弹窗回调
 * @param onSound 切换音效回调
 */
@Composable
private fun DdzTopBar(
    state: DoudizhuUiState,
    onBack: () -> Unit,
    onNewRound: () -> Unit,
    onCounter: () -> Unit,
    onStats: () -> Unit,
    onRules: () -> Unit,
    onSettings: () -> Unit,
    onSound: () -> Unit,
) {
    val bidText = when {
        state.phase == "play" || state.phase == "over" -> "1 分 · ×${state.multiplier}"
        state.phase != "idle" -> "倍数 ×${state.multiplier}"
        else -> "—"
    }
    val winRate = if (state.stats.total > 0) {
        "${Math.round(state.stats.wins * 100f / state.stats.total)}%"
    } else {
        "—"
    }
    val scoreText = (if (state.stats.score > 0) "+" else "") + state.stats.score
    val narrow = LocalConfiguration.current.screenWidthDp < 760

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF4C3420), Color(0xFF2B1B0E))),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(47.dp)
                .padding(horizontal = if (narrow) 6.dp else 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 5.dp else 8.dp),
        ) {
            // 返回按钮
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF5A3D1F), Color(0xFF362210))))
                    .border(1.dp, DdzColors.gold, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "‹",
                    color = DdzColors.goldHi,
                    fontSize = 19.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            // 标题金匾
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF6E4A22), Color(0xFF3A2611))))
                    .border(1.5.dp, Color(0xFFD6B06A), RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(text = "♠", color = Color(0xFFF7DFA8), fontSize = 12.sp)
                Text(
                    text = "斗地主",
                    color = Color(0xFFFBE7B8),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                )
            }
            // 模式小徽章（窄屏隐藏，与原型 max-width:720px 规则一致）
            if (!narrow) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0x4D000000))
                        .border(1.dp, Color(0x66C9A45B), RoundedCornerShape(7.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "经典玩法",
                        color = Color(0xFFE9D4A2),
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            // 统计条
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(
                    if (narrow) 4.dp else 5.dp,
                    Alignment.CenterHorizontally,
                ),
            ) {
                DdzStatCell("积分", scoreText, Modifier.weight(1f), narrow)
                DdzStatCell("底分 / 倍数", bidText, Modifier.weight(1f), narrow)
                DdzStatCell("总局数", state.stats.total.toString(), Modifier.weight(1f), narrow)
                DdzStatCell("胜率", winRate, Modifier.weight(1f), narrow)
            }
            // 右侧功能按钮
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val newShape = RoundedCornerShape(15.dp)
                Box(
                    modifier = Modifier
                        .height(30.dp)
                        .clip(newShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFF66BC5B), Color(0xFF3E9845))))
                        .border(1.dp, Color(0xFFA9E19D), newShape)
                        .clickable(onClick = onNewRound)
                        .padding(horizontal = if (narrow) 9.dp else 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "新一局",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                val iconSize = if (narrow) 27.dp else 30.dp
                DdzIconButton("📋", onCounter, iconSize)
                DdzIconButton("🏆", onStats, iconSize)
                DdzIconButton("📖", onRules, iconSize)
                DdzIconButton("⚙", onSettings, iconSize)
                DdzIconButton(if (state.soundOn) "🔊" else "🔇", onSound, iconSize)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0x6BC9A45B)),
        )
    }
}

// 渲染顶部统计单元格
/**
 * 渲染顶部栏中的单个统计单元格
 *
 * @param label 统计项名称
 * @param value 统计值
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    narrow: Boolean = false,
) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color(0x7A140C06))
            .border(1.dp, Color(0x52C9A45B), shape)
            .padding(horizontal = if (narrow) 5.dp else 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            color = Color(0xFFD9C08E),
            fontSize = 8.sp,
            lineHeight = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = Color(0xFFFFF4DA),
            fontSize = if (narrow) 10.sp else 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// 渲染顶部圆形图标按钮
/**
 * 渲染顶部栏圆形图标按钮
 *
 * @param emoji 按钮图标表情
 * @param onClick 点击回调
 */
@Composable
private fun DdzIconButton(emoji: String, onClick: () -> Unit, size: Dp = 30.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0xFF5B3D1E), Color(0xFF362210))))
            .border(1.dp, DdzColors.gold, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = emoji, fontSize = 13.sp, lineHeight = 15.sp)
    }
}

// 渲染牌桌区域
/**
 * 渲染绒布牌桌：记牌条、消息、中央大字报牌、底牌、座位、出牌区与自己的座位条
 *
 * @param state 当前界面状态
 * @param remaining 各点数剩余未出张数
 * @param compact 是否矮屏紧凑模式
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzTable(
    state: DoudizhuUiState,
    remaining: Map<Int, Int>,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val tableShape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    val seatTop = if (compact) 23.dp else 28.dp
    val playTop = if (compact) 75.dp else 86.dp
    BoxWithConstraints(
        modifier = modifier
            .clip(tableShape)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF2E8361), Color(0xFF1B6547), Color(0xFF0E4632)),
                ),
            )
            .border(2.dp, DdzColors.gold, tableShape),
    ) {
        // 桌面水印
        Text(
            text = "斗地主",
            color = Color(0x0FFFF4D2),
            fontSize = 48.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 12.sp,
            modifier = Modifier.align(Alignment.Center).offset(y = (-4).dp),
        )
        // 牌桌内描边
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp)
                .border(1.dp, Color(0x57D6B770), RoundedCornerShape(9.dp)),
        )
        // 顶部常驻记牌器条
        val stripWidth = if (compact) maxWidth * 0.54f else maxOf(maxWidth * 0.52f, 0.dp).coerceAtMost(480.dp)
        DdzCounterStrip(
            remaining = remaining,
            width = stripWidth,
            compact = compact,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = if (compact) 2.dp else 4.dp),
        )
        // 底牌
        DdzBottomCards(
            bottom = state.bottom,
            revealed = state.landlord != -1,
            compact = compact,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = if (compact) 21.dp else 25.dp),
        )
        // 左侧 AI 座位（吟游诗人）
        DdzSeat(
            name = "吟游诗人",
            avatarText = "诗",
            avatarBrush = Brush.radialGradient(listOf(Color(0xFFB5A4FF), Color(0xFF6C4FE0))),
            roleText = roleText(state, 2),
            roleLandlord = state.landlord == 2,
            status = seatStatusText(state, 2),
            count = state.hands.getOrNull(2)?.size ?: 0,
            active = state.activeActor == 2,
            isLeft = true,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = seatTop),
        )
        // 右侧 AI 座位（老掌柜）
        DdzSeat(
            name = "老掌柜",
            avatarText = "掌",
            avatarBrush = Brush.radialGradient(listOf(Color(0xFFFFD19B), Color(0xFFE2862E))),
            roleText = roleText(state, 1),
            roleLandlord = state.landlord == 1,
            status = seatStatusText(state, 1),
            count = state.hands.getOrNull(1)?.size ?: 0,
            active = state.activeActor == 1,
            isLeft = false,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = seatTop),
        )
        // AI 气泡
        val leftBubble = state.bubbles.getOrNull(2) ?: ""
        if (leftBubble.isNotEmpty()) {
            DdzBubble(
                text = leftBubble,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 20.dp, top = seatTop + 48.dp),
            )
        }
        val rightBubble = state.bubbles.getOrNull(1) ?: ""
        if (rightBubble.isNotEmpty()) {
            DdzBubble(
                text = rightBubble,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 20.dp, top = seatTop + 48.dp),
            )
        }
        // 牌桌消息
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (compact) 70.dp else 84.dp)
                .widthIn(max = maxWidth * (if (compact) 0.35f else 0.36f))
                .clip(RoundedCornerShape(13.dp))
                .background(Color(0xDB23160A))
                .border(1.dp, Color(0x8CD6B770), RoundedCornerShape(13.dp))
                .padding(horizontal = 9.dp, vertical = 2.dp),
        ) {
            Text(
                text = state.message,
                color = Color(0xFFF6E4B8),
                fontSize = if (compact) 8.8.sp else 9.5.sp,
                lineHeight = if (compact) 12.sp else 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 出牌区（左=吟游诗人，右=老掌柜，下=自己）
        val sideAvail = maxOf(90.dp, maxWidth * 0.33f - 18.dp)
        val selfAvail = maxOf(90.dp, maxWidth * 0.46f - 18.dp)
        DdzPlayZone(
            play = state.lastPlays.getOrNull(2),
            availableWidth = sideAvail,
            compact = compact,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = playTop),
        )
        DdzPlayZone(
            play = state.lastPlays.getOrNull(1),
            availableWidth = sideAvail,
            compact = compact,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = playTop),
        )
        DdzPlayZone(
            play = state.lastPlays.getOrNull(0),
            availableWidth = selfAvail,
            compact = compact,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp),
        )
        // 自己座位条
        DdzSelfSeat(
            roleText = roleText(state, 0),
            roleLandlord = state.landlord == 0,
            count = state.hands.firstOrNull()?.size ?: 0,
            active = state.activeActor == 0,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 8.dp),
        )
        // 中央大字报牌
        DdzTableCallout(
            callout = state.callout,
            compact = compact,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

// 渲染中央大字报牌
/**
 * 渲染中央大字报牌动画（弹出 → 停留 → 上移淡出，1.05 秒）
 *
 * @param callout 报牌信息
 * @param compact 是否矮屏紧凑模式
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzTableCallout(
    callout: DdzCalloutInfo?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    if (callout == null) return
    val progress = remember { Animatable(1f) }
    LaunchedEffect(callout.seq) {
        progress.snapTo(0f)
        progress.animateTo(1f, animationSpec = tween(durationMillis = 1050, easing = LinearEasing))
    }
    val p = progress.value
    val scale = when {
        p < 0.18f -> 0.65f + (1.1f - 0.65f) * (p / 0.18f)
        p < 0.30f -> 1.1f + (1f - 1.1f) * ((p - 0.18f) / 0.12f)
        else -> 1f
    }
    val alpha = when {
        p < 0.18f -> p / 0.18f
        p < 0.72f -> 1f
        else -> (1f - (p - 0.72f) / 0.28f).coerceIn(0f, 1f)
    }
    val rise = if (p > 0.72f) -12f * ((p - 0.72f) / 0.28f) else 0f
    Text(
        text = callout.text,
        color = Color(0xFFFFF4D6),
        fontSize = if (compact) 22.sp else 30.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = if (compact) 2.sp else 3.sp,
        maxLines = 1,
        style = TextStyle(
            shadow = Shadow(
                color = Color(0xFF5A3A12),
                offset = Offset(0f, 2f),
                blurRadius = 2f,
            ),
        ),
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
            translationY = rise.dp.toPx()
        },
    )
}

// 渲染底牌区
/**
 * 渲染底牌区（未定地主为三张牌背，翻开后显示实际底牌）
 *
 * @param bottom 底牌列表
 * @param revealed 是否已翻开
 * @param compact 是否矮屏紧凑模式
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzBottomCards(
    bottom: List<DdzCard>,
    revealed: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(11.dp)
    val cardW = 30.dp
    val cardH = 40.dp
    val step = 19.dp
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color(0x24000000))
            .border(1.dp, Color(0x40D6B770), shape)
            .padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (revealed) "底牌已翻开" else "底牌",
            color = Color(0xFFE4D1A2),
            fontSize = 8.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Box(modifier = Modifier.size(cardW + step * 2, cardH)) {
            if (revealed && bottom.size == 3) {
                bottom.forEachIndexed { index, card ->
                    Box(modifier = Modifier.offset(x = step * index)) {
                        DdzCardFace(
                            card = card,
                            width = cardW,
                            height = cardH,
                            style = DdzCardStyle.MINI,
                        )
                    }
                }
            } else {
                for (index in 0..2) {
                    Box(modifier = Modifier.offset(x = step * index)) {
                        DdzMiniCardBack(cardW, cardH)
                    }
                }
            }
        }
    }
}

// 渲染 AI 座位
/**
 * 渲染左右 AI 玩家座位（木牌金边、头像、身份徽章、状态与剩余牌数）
 *
 * @param name 玩家名称
 * @param avatarText 头像文字
 * @param avatarBrush 头像底色渐变
 * @param roleText 身份文案（null 表示未定地主）
 * @param roleLandlord 是否地主
 * @param status 状态文案
 * @param count 剩余牌数
 * @param active 是否正在行动
 * @param isLeft 是否左侧座位
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzSeat(
    name: String,
    avatarText: String,
    avatarBrush: Brush,
    roleText: String?,
    roleLandlord: Boolean,
    status: String,
    count: Int,
    active: Boolean,
    isLeft: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(15.dp)
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .shadow(
                    elevation = if (active) 8.dp else 3.dp,
                    shape = shape,
                    ambientColor = if (active) Color(0xCCFFDC82) else Color.Black,
                    spotColor = if (active) Color(0xCCFFDC82) else Color.Black,
                )
                .clip(shape)
                .background(
                    Brush.verticalGradient(listOf(Color(0xF0503419), Color(0xF02A1B0C))),
                )
                .border(
                    if (active) 2.dp else 1.5.dp,
                    if (active) Color(0xFFFFDC82) else DdzColors.gold,
                    shape,
                )
                .padding(
                    start = if (isLeft) 6.dp else 38.dp,
                    end = if (isLeft) 38.dp else 6.dp,
                    top = 5.dp,
                    bottom = 5.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isLeft) {
                DdzAvatar(avatarText, avatarBrush, 42.dp, 15.sp)
                Spacer(Modifier.width(7.dp))
                DdzSeatInfo(name, roleText, roleLandlord, status, alignEnd = false)
            } else {
                DdzSeatInfo(name, roleText, roleLandlord, status, alignEnd = true)
                Spacer(Modifier.width(7.dp))
                DdzAvatar(avatarText, avatarBrush, 42.dp, 15.sp)
            }
        }
        // 剩余牌数角标（蓝色小牌背样式）
        DdzCountBadge(
            count = count,
            modifier = Modifier
                .align(if (isLeft) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(start = if (isLeft) 0.dp else 6.dp, end = if (isLeft) 6.dp else 0.dp),
        )
    }
}

// 渲染圆形头像
/**
 * 渲染玩家圆形渐变头像
 *
 * @param text 头像文字
 * @param brush 渐变背景
 * @param size 直径
 * @param fontSize 字号
 */
@Composable
private fun DdzAvatar(text: String, brush: Brush, size: Dp, fontSize: androidx.compose.ui.unit.TextUnit) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(brush)
            .border(2.dp, Color(0xD9FFF0C8), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

// 渲染座位信息
/**
 * 渲染 AI 座位的名称、身份徽章与状态
 *
 * @param name 玩家名称
 * @param roleText 身份文案
 * @param roleLandlord 是否地主
 * @param status 状态文案
 * @param alignEnd 是否右对齐（右侧座位）
 */
@Composable
private fun DdzSeatInfo(
    name: String,
    roleText: String?,
    roleLandlord: Boolean,
    status: String,
    alignEnd: Boolean,
) {
    Column(
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        Text(
            text = name,
            color = Color(0xFFFBE9C0),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (alignEnd) {
                Text(
                    text = status,
                    color = Color(0xFFD8C8A4),
                    fontSize = 10.sp,
                    maxLines = 1,
                )
                if (roleText != null) {
                    Spacer(Modifier.width(4.dp))
                    DdzRoleBadge(text = roleText, landlord = roleLandlord)
                }
            } else {
                if (roleText != null) {
                    DdzRoleBadge(text = roleText, landlord = roleLandlord)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = status,
                    color = Color(0xFFD8C8A4),
                    fontSize = 10.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

// 渲染剩余牌数角标
/**
 * 渲染 AI 座位右侧的剩余牌数角标
 *
 * @param count 剩余牌数
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzCountBadge(count: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = modifier
            .height(33.dp)
            .widthIn(min = 25.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF3D70D8), Color(0xFF25499E))))
            .border(1.5.dp, Color(0xFFEBD9AE), shape)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = count.toString(),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

// 渲染 AI 气泡
/**
 * 渲染 AI 玩家台词/动作气泡
 *
 * @param text 气泡文案
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzBubble(text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .widthIn(max = 220.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFFFFF9EA), Color(0xFFF0DFB9))))
            .border(1.dp, DdzColors.gold, shape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = Color(0xFF5A3612),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// 渲染自己座位条
/**
 * 渲染牌桌左下角的自己座位条（头像、身份、手牌数与行动圆点）
 *
 * @param roleText 身份文案
 * @param roleLandlord 是否地主
 * @param count 剩余手牌数
 * @param active 是否轮到自己
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzSelfSeat(
    roleText: String?,
    roleLandlord: Boolean,
    count: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xF0503419), Color(0xF02A1B0C))))
            .border(
                if (active) 2.dp else 1.5.dp,
                if (active) Color(0xFFFFDC82) else DdzColors.gold,
                shape,
            )
            .padding(start = 5.dp, end = 11.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DdzAvatar(
            text = "你",
            brush = Brush.radialGradient(listOf(Color(0xFF8CC2FF), Color(0xFF1A6EE8))),
            size = 32.dp,
            fontSize = 12.sp,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "你",
            color = Color(0xFFFBE9C0),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
        )
        if (roleText != null) {
            Spacer(Modifier.width(5.dp))
            DdzRoleBadge(text = roleText, landlord = roleLandlord)
        }
        Spacer(Modifier.width(5.dp))
        Text(
            text = "$count 张",
            color = Color(0xFFE0CFA9),
            fontSize = 11.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (active) Color(0xFFFFD46E) else Color(0x47FFFFFF)),
        )
    }
}

// 生成身份文案
/**
 * 生成指定玩家的身份文案（未确定地主时为 null）
 *
 * @param state 当前界面状态
 * @param player 玩家索引
 * @return 地主/农民文案或 null
 */
private fun roleText(state: DoudizhuUiState, player: Int): String? = when {
    state.landlord == -1 -> null
    state.landlord == player -> "地主"
    else -> "农民"
}

// 生成座位状态文案
/**
 * 生成 AI 座位当前状态文案
 *
 * @param state 当前界面状态
 * @param p 玩家索引
 * @return 中文状态文案
 */
private fun seatStatusText(state: DoudizhuUiState, p: Int): String = when {
    state.phase == "call" && state.activeActor == p -> "叫地主中…"
    state.phase == "rob" && state.activeActor == p -> "抢地主中…"
    state.phase == "double" && state.activeActor == p -> "加倍中…"
    state.phase == "play" && state.turn == p -> "出牌中…"
    state.phase == "call" -> "等待叫地主"
    state.phase == "rob" -> "等待抢地主"
    state.phase == "double" -> "等待加倍"
    state.phase == "play" -> if (state.landlord == p) "地主" else "农民"
    state.phase == "over" -> "本局结束"
    else -> "等待开始"
}

// 渲染底部操作栏与手牌
/**
 * 渲染底部区域：操作按钮栏 + 手牌区
 *
 * @param state 当前界面状态
 * @param compact 是否矮屏紧凑模式
 * @param modifier 布局修饰符
 */
@Composable
private fun DdzBottom(
    state: DoudizhuUiState,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF15553C), Color(0xFF0D3A29))))
            .border(2.dp, DdzColors.gold, shape)
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 5.dp),
    ) {
        DdzActionBar(state)
        DdzHandRow(
            state = state,
            compact = compact,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// 渲染操作按钮栏
/**
 * 渲染按阶段变化的操作按钮栏（叫地主/抢地主/加倍/出牌/不要/提示）
 *
 * @param state 当前界面状态
 */
@Composable
private fun DdzActionBar(state: DoudizhuUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .padding(bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
    ) {
        when (state.phase) {
            "call" -> {
                val myTurn = state.activeActor == 0
                DdzActionButton(
                    label = "不叫",
                    onClick = { DoudizhuController.humanCall(false) },
                    enabled = myTurn,
                    minWidth = 76.dp,
                )
                DdzActionButton(
                    label = "叫地主",
                    onClick = { DoudizhuController.humanCall(true) },
                    enabled = myTurn,
                    style = DdzButtonStyle.PRIMARY,
                    minWidth = 76.dp,
                )
            }

            "rob" -> {
                val myTurn = state.activeActor == 0
                DdzActionButton(
                    label = "不抢",
                    onClick = { DoudizhuController.humanRob(false) },
                    enabled = myTurn,
                    minWidth = 76.dp,
                )
                DdzActionButton(
                    label = "抢地主",
                    onClick = { DoudizhuController.humanRob(true) },
                    enabled = myTurn,
                    style = DdzButtonStyle.PRIMARY,
                    minWidth = 76.dp,
                )
            }

            "double" -> {
                val myTurn = state.activeActor == 0
                DdzActionButton(
                    label = "不加倍",
                    onClick = { DoudizhuController.humanDouble(false) },
                    enabled = myTurn,
                    minWidth = 76.dp,
                )
                DdzActionButton(
                    label = "加倍",
                    onClick = { DoudizhuController.humanDouble(true) },
                    enabled = myTurn,
                    style = DdzButtonStyle.PRIMARY,
                    minWidth = 76.dp,
                )
            }

            "play" -> {
                val myTurn = state.turn == 0
                val canPass = myTurn && state.hasLastPlay
                val hintLabel = if (state.hintType.isNotEmpty()) "💡 提示 · ${state.hintType}" else "💡 提示"
                DdzActionButton(
                    label = "不要",
                    onClick = { DoudizhuController.humanPass() },
                    enabled = canPass,
                )
                DdzActionButton(
                    label = hintLabel,
                    onClick = { DoudizhuController.hintMove() },
                    enabled = myTurn,
                    style = DdzButtonStyle.HINT,
                )
                DdzActionButton(
                    label = "▶ 出牌",
                    onClick = { DoudizhuController.playSelected() },
                    enabled = myTurn && state.selected.isNotEmpty(),
                    style = DdzButtonStyle.PRIMARY,
                )
            }

            "over" -> {
                DdzActionButton(
                    label = "再来一局",
                    onClick = { DoudizhuController.startRound() },
                    style = DdzButtonStyle.PRIMARY,
                    minWidth = 110.dp,
                )
            }

            else -> {
                DdzActionButton(
                    label = "开始新一局",
                    onClick = { DoudizhuController.startRound() },
                    style = DdzButtonStyle.PRIMARY,
                    minWidth = 120.dp,
                )
            }
        }
    }
}

// 渲染横屏切换过渡遮罩
/**
 * 渲染系统切换横屏瞬间的过渡加载遮罩（仅展示加载状态，不要求用户手动旋转）
 */
@Composable
private fun DdzLandscapeLoading() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DdzColors.wood1, DdzColors.wood2))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = DdzColors.goldHi,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "正在进入牌桌…",
                color = Color(0xFFF6E4B8),
                fontSize = 13.sp,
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

/**
 * 斗地主强制横屏辅助：记住进入前的屏幕方向，进入时硬锁定横屏，退出时恢复。
 */
internal object DdzOrientation {

    /** 进入斗地主前的原始方向（null 表示尚未记录）。 */
    private var originalOrientation: Int? = null

    // 锁定横屏
    /**
     * 记住进入斗地主前的屏幕方向并强制锁定为横屏（幂等）
     *
     * 使用固定横屏 SCREEN_ORIENTATION_LANDSCAPE，不依赖系统自动旋转开关，
     * 避免用户需要手动横屏或出现竖屏布局。
     *
     * @param activity 宿主 Activity
     */
    fun lockLandscape(activity: Activity?) {
        val act = activity ?: return
        if (originalOrientation == null) {
            originalOrientation = runCatching { act.requestedOrientation }
                .getOrDefault(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }
        runCatching {
            if (act.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
        }
    }

    // 恢复原方向
    /**
     * 退出斗地主时恢复进入前的屏幕方向
     *
     * @param activity 宿主 Activity
     */
    fun restore(activity: Activity?) {
        val act = activity ?: return
        val original = originalOrientation ?: return
        originalOrientation = null
        runCatching { act.requestedOrientation = original }
    }
}
