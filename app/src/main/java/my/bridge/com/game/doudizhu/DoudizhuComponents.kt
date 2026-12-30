package my.bridge.com.game.doudizhu

import kotlin.math.hypot

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 斗地主界面配色（与 HTML 原型 CSS 变量一致）。
 */
internal object DdzColors {
    val wood1 = Color(0xFF4B3320)
    val wood2 = Color(0xFF2A1B0E)
    val gold = Color(0xFFC9A45B)
    val goldHi = Color(0xFFF1D28E)
    val felt1 = Color(0xFF2E8361)
    val felt2 = Color(0xFF1B6547)
    val felt3 = Color(0xFF0E4632)
    val cream = Color(0xFFFFFDF4)
    val brown = Color(0xFF3C2814)
    val brown2 = Color(0xFF2A1B0D)
    val red = Color(0xFFB3261E)
    val ink = Color(0xFF1A2730)
    val blue = Color(0xFF1A6EE8)
    val green = Color(0xFF3D9A45)
    val orange = Color(0xFFE69138)
    val parchmentTop = Color(0xFFFFFDF4)
    val parchmentBottom = Color(0xFFF4E8D0)
    val modalText = Color(0xFF4A3418)
    val modalMuted = Color(0xFF82643A)
    val cellBg = Color(0xFFFBF2DE)
    val cellBorder = Color(0xFFE0C996)
}

/** 扑克牌绘制样式。 */
internal enum class DdzCardStyle {
    /** 手牌（56×74）。 */
    HAND,

    /** 出牌区牌面（44×60）。 */
    PLAYED,

    /** 底牌小牌（30×40）。 */
    MINI,
}

/** 操作按钮样式。 */
internal enum class DdzButtonStyle {
    /** 深木色普通按钮。 */
    NORMAL,

    /** 绿色主按钮。 */
    PRIMARY,

    /** 蓝色提示按钮。 */
    HINT,

    /** 浅色危险操作按钮。 */
    DANGER_GHOST,
}

// 渲染扑克牌牌面
/**
 * 渲染一张扑克牌牌面（手牌 / 出牌区 / 底牌三种尺寸）
 *
 * @param card 卡牌数据
 * @param width 牌宽
 * @param height 牌高
 * @param selected 是否选中（高亮金边）
 * @param style 绘制样式
 */
@Composable
internal fun DdzCardFace(
    card: DdzCard,
    width: Dp,
    height: Dp,
    selected: Boolean = false,
    style: DdzCardStyle = DdzCardStyle.HAND,
) {
    val shape = RoundedCornerShape(if (style == DdzCardStyle.MINI) 5.dp else 8.dp)
    val color = if (card.red) DdzColors.red else DdzColors.ink
    val borderColor = if (selected) Color(0xFFFFE08A) else Color(0xFFBFA56E)
    val borderWidth = if (selected) 1.5.dp else 1.dp
    val elevation = if (selected) 7.dp else 3.dp
    Box(
        modifier = Modifier
            .size(width, height)
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = if (selected) Color(0xFFFFE08A) else Color.Black,
                spotColor = if (selected) Color(0xFFFFE08A) else Color.Black,
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(listOf(Color(0xFFFFFDF5), Color(0xFFF8ECD4))),
            )
            .border(borderWidth, borderColor, shape),
    ) {
        // 牌面内描边
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
                .border(1.dp, Color(0x59AF8E4E), RoundedCornerShape(5.dp)),
        )
        if (style == DdzCardStyle.MINI) {
            MiniCardContent(card, color)
        } else {
            FullCardContent(card, color, style)
        }
    }
}

// 渲染完整牌面内容（角标 + 中心花色/王）
/**
 * 渲染手牌/出牌区的角标与中心花色，或大小王专用排版
 *
 * @param card 卡牌数据
 * @param color 牌面颜色（红/黑）
 * @param style 手牌或出牌区样式
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.FullCardContent(
    card: DdzCard,
    color: Color,
    style: DdzCardStyle,
) {
    val isHand = style == DdzCardStyle.HAND
    val cornerStart = if (isHand) 5.dp else 4.dp
    val cornerTop = if (isHand) 3.dp else 2.dp
    val rankSize: TextUnit = when {
        card.joker && isHand -> 12.sp
        card.joker -> 11.sp
        isHand -> 17.sp
        else -> 15.sp
    }
    val suitSize: TextUnit = when {
        card.joker && isHand -> 10.sp
        card.joker -> 9.sp
        isHand -> 12.sp
        else -> 11.sp
    }
    val centerSize: TextUnit = when {
        card.joker && isHand -> 16.sp
        card.joker -> 14.sp
        isHand -> 26.sp
        else -> 22.sp
    }
    Column(
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(start = cornerStart, top = cornerTop),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (card.joker) card.rank.take(1) else card.rank,
            color = color,
            fontSize = rankSize,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = (rankSize.value * 1.02f).sp,
        )
        Text(
            text = if (card.joker) "王" else card.suit,
            color = color,
            fontSize = suitSize,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = (suitSize.value * 1.02f).sp,
        )
    }
    if (card.joker) {
        Text(
            text = card.rank,
            color = color.copy(alpha = 0.75f),
            fontSize = centerSize,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (isHand) 10.dp else 8.dp),
        )
    } else {
        Text(
            text = card.suit,
            color = color.copy(alpha = if (isHand) 0.58f else 0.64f),
            fontSize = centerSize,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 5.dp, bottom = 3.dp),
        )
    }
}

// 渲染底牌小牌内容
/**
 * 渲染底牌区小牌的居中点数与花色
 *
 * @param card 卡牌数据
 * @param color 牌面颜色（红/黑）
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.MiniCardContent(
    card: DdzCard,
    color: Color,
) {
    Column(
        modifier = Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (card.joker) {
            Text(
                text = card.rank.take(1),
                color = color,
                fontSize = 8.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 9.sp,
            )
            Text(
                text = "王",
                color = color,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 11.sp,
            )
        } else {
            Text(
                text = card.rank,
                color = color,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 11.sp,
            )
            Text(
                text = card.suit,
                color = color,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 11.sp,
            )
        }
    }
}

// 渲染底牌小牌背
/**
 * 渲染未翻开状态的底牌小牌背（蓝色斜纹 + 米色描边）
 *
 * @param width 牌宽
 * @param height 牌高
 */
@Composable
internal fun DdzMiniCardBack(width: Dp, height: Dp) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .size(width, height)
            .shadow(2.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF3766C8), Color(0xFF24479A))))
            .border(1.5.dp, Color(0xFFEFE2C2), shape),
    )
}

// 渲染身份徽章
/**
 * 渲染地主/农民身份徽章
 *
 * @param text 徽章文案（地主/农民）
 * @param landlord 是否地主（决定金色或绿色底）
 */
@Composable
internal fun DdzRoleBadge(text: String, landlord: Boolean) {
    val bg = if (landlord) {
        Brush.verticalGradient(listOf(Color(0xFFFFE9B5), Color(0xFFF0C56E)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFE9F6EE), Color(0xFFCDE9DB)))
    }
    val fg = if (landlord) Color(0xFF7A4508) else Color(0xFF1C6B4B)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, Color(0x80FFFFFF), RoundedCornerShape(7.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 12.sp,
        )
    }
}

// 渲染操作按钮
/**
 * 渲染底部操作栏按钮
 *
 * @param label 按钮文案
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 * @param enabled 是否可用
 * @param style 按钮样式
 * @param minWidth 最小宽度
 */
@Composable
internal fun DdzActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: DdzButtonStyle = DdzButtonStyle.NORMAL,
    minWidth: Dp = 0.dp,
) {
    val shape = RoundedCornerShape(17.dp)
    val background: Brush
    val borderColor: Color
    val textColor: Color
    when (style) {
        DdzButtonStyle.PRIMARY -> {
            background = Brush.verticalGradient(listOf(Color(0xFF66BC5B), Color(0xFF3E9845)))
            borderColor = Color(0xFFA9E19D)
            textColor = Color.White
        }

        DdzButtonStyle.HINT -> {
            background = Brush.verticalGradient(listOf(Color(0xFF3F98E8), Color(0xFF1A6EE8)))
            borderColor = Color(0xFF8BC8FF)
            textColor = Color.White
        }

        DdzButtonStyle.DANGER_GHOST -> {
            background = Brush.verticalGradient(listOf(Color(0xFFFBEAE4), Color(0xFFFBEAE4)))
            borderColor = Color(0xFFE7BFB4)
            textColor = Color(0xFFA23A32)
        }

        DdzButtonStyle.NORMAL -> {
            background = Brush.verticalGradient(listOf(Color(0xFF573B1D), Color(0xFF33200E)))
            borderColor = Color(0xFFB99352)
            textColor = Color(0xFFF7E7C3)
        }
    }
    Box(
        modifier = modifier
            .height(34.dp)
            .widthIn(min = minWidth)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 17.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

// 渲染顶部常驻记牌器条
/**
 * 渲染牌桌顶部 15 档常驻记牌器条（大王 → 3）
 *
 * @param remaining 各点数剩余未出张数
 * @param width 记牌条宽度
 * @param compact 是否矮屏紧凑模式
 */
@Composable
internal fun DdzCounterStrip(
    remaining: Map<Int, Int>,
    width: Dp,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .width(width)
            .clip(shape)
            .background(Color(0x94140C06))
            .border(1.dp, Color(0x6BD6B770), shape)
            .padding(horizontal = 4.dp, vertical = if (compact) 1.dp else 2.dp),
    ) {
        DdzConstants.counterRankOrder.forEach { v ->
            val left = maxOf(0, remaining[v] ?: 0)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = DdzConstants.rankShortLabel(v),
                    color = if (v >= 16) Color(0xFFFFD46E) else Color(0xFFE2CF9E),
                    fontSize = if (compact) 6.5.sp else 7.5.sp,
                    lineHeight = if (compact) 7.sp else 8.sp,
                    maxLines = 1,
                )
                Text(
                    text = left.toString(),
                    color = if (left == 0) Color(0xFF81735A) else Color(0xFFFFF4DA),
                    fontSize = if (compact) 8.5.sp else 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = if (compact) 10.sp else 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

// 渲染不要标签
/**
 * 渲染牌桌出牌区的“不要”胶囊标签
 */
@Composable
internal fun DdzPassPill() {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFFFFF9EA), Color(0xFFEEDDB8))))
            .border(1.dp, DdzColors.gold, shape)
            .padding(horizontal = 11.dp, vertical = 4.dp),
    ) {
        Text(
            text = "不要",
            color = Color(0xFF5A3612),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

// 渲染出牌区
/**
 * 渲染某位玩家的出牌区（清晰牌面按张数自适应重叠，或“不要”标签）
 *
 * @param play 该玩家最近一次操作（null 时不渲染）
 * @param availableWidth 可用于排牌的宽度
 * @param compact 是否矮屏紧凑模式
 * @param modifier 布局修饰符（决定位置）
 */
@Composable
internal fun DdzPlayZone(
    play: DdzPlay?,
    availableWidth: Dp,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    if (play == null) return
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .widthIn(max = availableWidth + 16.dp)
            .clip(shape)
            .background(Color(0x22000000))
            .border(1.dp, Color(0x3DD6B770), shape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (play.pass) {
            DdzPassPill()
        } else {
            val cardW = if (compact) 38.dp else 44.dp
            val cardH = if (compact) 52.dp else 60.dp
            val gap = 3.dp
            val count = play.cards.size
            val natural = cardW * count + gap * maxOf(0, count - 1)
            val overlap = if (count > 1 && natural > availableWidth) {
                ((natural - availableWidth) / (count - 1)).coerceIn(0.dp, cardW - 22.dp)
            } else {
                0.dp
            }
            val step = cardW + gap - overlap
            val totalW = cardW + step * maxOf(0, count - 1)
            Box(modifier = Modifier.size(totalW, cardH)) {
                play.cards.forEachIndexed { index, card ->
                    Box(
                        modifier = Modifier.offset(x = step * index),
                    ) {
                        DdzCardFace(
                            card = card,
                            width = cardW,
                            height = cardH,
                            style = DdzCardStyle.PLAYED,
                        )
                    }
                }
            }
        }
    }
}

// 渲染手牌区
/**
 * 渲染玩家手牌区：动态间距、选中上浮、点击切换与横向拖动连选
 *
 * @param state 当前界面状态
 * @param compact 是否矮屏紧凑模式
 * @param modifier 布局修饰符
 */
@Composable
internal fun DdzHandRow(
    state: DoudizhuUiState,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val cards = state.hands[0]
    val cardW = if (compact) 52.dp else 56.dp
    val cardH = if (compact) 68.dp else 74.dp
    val gap = 4.dp
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(80.dp),
    ) {
        val avail = maxOf(220.dp, maxWidth - 8.dp)
        val natural = cardW * cards.size + gap * maxOf(0, cards.size - 1)
        val overlap = if (cards.size > 1 && natural > avail) {
            ((natural - avail) / (cards.size - 1)).coerceIn(0.dp, cardW - 24.dp)
        } else {
            0.dp
        }
        val step = cardW + gap - overlap
        val totalW = if (cards.isEmpty()) 0.dp else cardW + step * (cards.size - 1)
        val rowStart = maxOf(0.dp, (maxWidth - totalW) / 2)
        val baseY = 80.dp - cardH
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cards, step, rowStart, cardW) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val current = DoudizhuController.state.value
                        if (current.phase != "play") {
                            DoudizhuController.notifyHandLocked()
                            return@awaitEachGesture
                        }
                        val currentCards = current.hands[0]
                        if (currentCards.isEmpty()) return@awaitEachGesture
                        val stepPx = step.toPx()
                        val rowStartPx = rowStart.toPx()
                        val totalPx = cardW.toPx() + stepPx * (currentCards.size - 1)
                        val x = down.position.x
                        if (x < rowStartPx || x > rowStartPx + totalPx) {
                            return@awaitEachGesture
                        }
                        val startIdx = ((x - rowStartPx) / stepPx).toInt()
                            .coerceIn(0, currentCards.lastIndex)
                        val baseSelected = current.selected
                        val startCard = currentCards[startIdx]
                        val selectMode = startCard.id !in baseSelected
                        var moved = false
                        var lastIdx = startIdx

                        // 将起止区间按选择模式套用到基础选中集合
                        fun applyRange(endIdx: Int) {
                            val next = baseSelected.toMutableSet()
                            val from = minOf(startIdx, endIdx)
                            val to = maxOf(startIdx, endIdx)
                            for (i in from..to) {
                                val id = currentCards[i].id
                                if (selectMode) next.add(id) else next.remove(id)
                            }
                            DoudizhuController.updateSelection(next)
                        }

                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!moved) {
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (hypot(dx, dy) >= 10.dp.toPx()) moved = true
                            }
                            if (moved) {
                                val cx = change.position.x
                                if (cx >= rowStartPx && cx <= rowStartPx + totalPx) {
                                    val idx = ((cx - rowStartPx) / stepPx).toInt()
                                        .coerceIn(0, currentCards.lastIndex)
                                    if (idx != lastIdx) {
                                        lastIdx = idx
                                        applyRange(idx)
                                    }
                                }
                                change.consume()
                            }
                            if (!change.pressed) break
                        }
                        if (moved) {
                            applyRange(lastIdx)
                        } else {
                            val latest = DoudizhuController.state.value.selected.toMutableSet()
                            if (startCard.id in latest) latest.remove(startCard.id) else latest.add(startCard.id)
                            DoudizhuController.updateSelection(latest)
                        }
                        DoudizhuController.playSelectSound()
                    }
                },
        ) {
            cards.forEachIndexed { index, card ->
                val selected = card.id in state.selected
                Box(
                    modifier = Modifier.offset(
                        x = rowStart + step * index,
                        y = baseY - if (selected) 12.dp else 0.dp,
                    ),
                ) {
                    DdzCardFace(
                        card = card,
                        width = cardW,
                        height = cardH,
                        selected = selected,
                        style = DdzCardStyle.HAND,
                    )
                }
            }
        }
    }
}

// 渲染通用弹窗骨架
/**
 * 渲染羊皮纸金边弹窗骨架（遮罩 + 标题栏 + 可滚动内容 + 底部按钮区）
 *
 * @param title 弹窗标题
 * @param onDismiss 点击遮罩/关闭按钮的回调
 * @param actions 底部按钮区内容
 * @param content 可滚动内容区
 */
@Composable
internal fun DdzModalFrame(
    title: String,
    onDismiss: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8080604))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        val cardShape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .widthIn(max = 560.dp)
                .heightIn(max = maxHeight * 0.94f)
                .clip(cardShape)
                .background(Brush.verticalGradient(listOf(DdzColors.parchmentTop, DdzColors.parchmentBottom)))
                .border(2.dp, Color(0xFFC7A052), cardShape)
                .clickable(onClick = {})
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = DdzColors.brown,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(0x14000000))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "×",
                        color = Color(0xFF7A5A30),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                content = content,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
    }
}

// 渲染规则说明弹窗
/**
 * 渲染斗地主玩法规则弹窗
 *
 * @param onDismiss 关闭回调
 */
@Composable
internal fun DdzRulesDialog(onDismiss: () -> Unit) {
    DdzModalFrame(
        title = "斗地主玩法",
        onDismiss = onDismiss,
        actions = {
            DdzActionButton(
                label = "知道了",
                onClick = onDismiss,
                style = DdzButtonStyle.PRIMARY,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        RuleSectionTitle("基础流程（经典欢乐斗地主流程）")
        RuleParagraph(
            "三人一副牌共 54 张，每人发 17 张，留 3 张底牌。先进行「叫地主」：可选择「叫地主」或「不叫」，" +
                "有人叫地主后，其余未选择不叫的玩家依次选择「抢地主」或「不抢」，每抢地主一次倍数 ×2；" +
                "若三家都不叫则重新发牌。确定地主后翻开 3 张底牌交给地主（共 20 张）。出牌前每人选择一次" +
                "「加倍」或「不加倍」。地主先出牌，逆时针顺序：你 → 右边老掌柜 → 左边吟游诗人；" +
                "任意一方先出完牌结束：地主先出完则地主胜，任一农民先出完则两名农民共同获胜。",
        )
        RuleSectionTitle("牌型")
        RuleParagraph("单张 · 对子 · 三张 · 三带一 · 三带二 · 顺子（≥5 连，到 A） · 连对（≥3 对，到 A） · 飞机 / 飞机带单 / 飞机带对 · 四带二（两单 / 两对） · 炸弹 · 王炸")
        RuleSectionTitle("大小与压制")
        RuleParagraph(
            "点数从小到大：3 < 4 < … < 10 < J < Q < K < A < 2 < 小王 < 大王，不分花色。" +
                "顺子、连对、飞机中的顺子部分只到 A，2 与大小王不参与。王炸最大；炸弹大于任何非炸弹牌型，" +
                "炸弹之间比点数；其余牌型必须牌型相同且总张数相同才能比较主牌点数（顺子/连对/飞机比最大点数，带牌不影响大小）。",
        )
        RuleSectionTitle("计分与倍数")
        RuleParagraph(
            "底分按 1 分简化。初始倍数 ×1：每抢地主一次 ×2；每打出一次炸弹或王炸 ×2；" +
                "春天（地主胜且两农民一张未出）或反春天（农民胜且地主仅出过第一手）×2；" +
                "每个农民与地主之间按「底分 × 倍数 × 地主是否加倍 × 该农民是否加倍」结算，地主分别与两名农民结算。战绩与积分保存在本机。",
        )
        RuleSectionTitle("操作与说明")
        RuleParagraph(
            "点击手牌可选中/取消；按住手牌横向拖动可连续选中一串牌；选中中间牌时不会挡住相邻牌角标；" +
                "AI 回合也可以先预选下一手牌。出牌区、底牌与手牌均为完整清晰牌面，两张牌并排不叠缩。" +
                "顶部常驻 15 档记牌器条实时显示各点数剩余张数；每次出牌/不要时中央弹出大字报牌，" +
                "并按牌点直接念出牌名（如「对三」「对四」「三个五带一」「顺子」「飞机」「炸弹」「王炸」），" +
                "不要时随机念「不要 / 要不起 / 过」；AI 剩 2 张或 1 张时会语音提醒。炸弹/王炸叠加“嘣”爆炸声、" +
                "飞机叠加喷气引擎声。支持本地自动存档，退出后可恢复未完成对局。",
        )
        RuleParagraph(
            "AI 支持三档难度（右上角 ⚙ 设置）：简单（更保守、容易漏压/乱出）、普通（启发式：算牌型、留炸弹、农民配合）、" +
                "困难（更积极抢地主/加倍、优先一把出完、拆炸惩罚、残局顶牌挡牌）。设置中还可逐个试听全部音效。",
        )
        RuleParagraph(
            "音效说明：叫牌/出牌/牌型/胜负等动作由本地语音播报；炸弹/王炸叠加原创合成“嘣”爆炸声、" +
                "飞机带翅膀叠加喷气引擎飞掠声；发牌与拍牌叠层使用 Kenney《Casino Audio》CC0 1.0 纸牌音效；" +
                "背景音乐与角色台词使用 B 站开放资源 BV1Ksng6bEqK（p1 BGM、p2 语音包已经 Whisper+静音检测 AI 切分为 28 条角色台词），" +
                "当前仅本地个人学习研究、不上传仓库。⚙ 设置内可开关背景音乐、试听 28 条角色台词及全部动作/牌型/爆炸/飞机音效。",
        )
    }
}

// 渲染规则小标题
/**
 * 渲染规则弹窗中的小节标题
 *
 * @param text 标题文案
 */
@Composable
private fun RuleSectionTitle(text: String) {
    Text(
        text = text,
        color = Color(0xFF7A4508),
        fontSize = 12.5.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(top = 9.dp, bottom = 3.dp),
    )
}

// 渲染规则段落
/**
 * 渲染规则弹窗中的说明段落
 *
 * @param text 段落文案
 */
@Composable
private fun RuleParagraph(text: String) {
    Text(
        text = text,
        color = DdzColors.modalText,
        fontSize = 11.5.sp,
        lineHeight = 18.sp,
    )
}

// 渲染战绩弹窗
/**
 * 渲染本地战绩弹窗
 *
 * @param stats 战绩数据
 * @param onResetClick 点击重置战绩回调
 * @param onDismiss 关闭回调
 */
@Composable
internal fun DdzStatsDialog(
    stats: DdzStats,
    onResetClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val winRate = if (stats.total > 0) "${Math.round(stats.wins * 100f / stats.total)}%" else "—"
    DdzModalFrame(
        title = "本地战绩",
        onDismiss = onDismiss,
        actions = {
            DdzActionButton(
                label = "重置战绩",
                onClick = onResetClick,
                style = DdzButtonStyle.DANGER_GHOST,
                modifier = Modifier.weight(1f),
            )
            DdzActionButton(
                label = "知道了",
                onClick = onDismiss,
                style = DdzButtonStyle.PRIMARY,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatCell("总局数", stats.total.toString(), Modifier.weight(1f))
            StatCell("胜率", winRate, Modifier.weight(1f), accent = true)
            StatCell("累计积分", (if (stats.score > 0) "+" else "") + stats.score, Modifier.weight(1f))
            StatCell("当前 / 最高连胜", "${stats.streak} / ${stats.bestStreak}", Modifier.weight(1f))
        }
        Text(
            text = "离线单机：战绩与未完成对局自动保存在手机本地；不联网、不需要账号，不做排行榜。",
            color = DdzColors.modalMuted,
            fontSize = 10.5.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

// 渲染战绩单元格
/**
 * 渲染战绩弹窗中的单个统计单元格
 *
 * @param label 统计项名称
 * @param value 统计值
 * @param modifier 布局修饰符
 * @param accent 是否使用强调色
 */
@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(DdzColors.cellBg)
            .border(1.dp, DdzColors.cellBorder, shape)
            .padding(horizontal = 8.dp, vertical = 9.dp),
    ) {
        Text(text = label, color = Color(0xFF8C6A3D), fontSize = 10.5.sp)
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            color = if (accent) Color(0xFFB8740F) else Color(0xFF4A2E10),
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

// 渲染记牌器弹窗
/**
 * 渲染记牌器详情弹窗（15 档剩余牌统计）
 *
 * @param remaining 各点数剩余未出张数
 * @param ownCount 自己手牌数
 * @param playedCount 已打出张数
 * @param onDismiss 关闭回调
 */
@Composable
internal fun DdzCounterDialog(
    remaining: Map<Int, Int>,
    ownCount: Int,
    playedCount: Int,
    onDismiss: () -> Unit,
) {
    val remainingTotal = DdzConstants.counterRankOrder.sumOf { maxOf(0, remaining[it] ?: 0) }
    DdzModalFrame(
        title = "记牌器",
        onDismiss = onDismiss,
        actions = {
            DdzActionButton(
                label = "知道了",
                onClick = onDismiss,
                style = DdzButtonStyle.PRIMARY,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        Text(
            text = "你手中 $ownCount 张 · 已打出 $playedCount 张 · 其他玩家手中未出牌 $remainingTotal 张",
            color = DdzColors.modalMuted,
            fontSize = 11.5.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        DdzConstants.counterRankOrder.chunked(5).forEach { rowRanks ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                rowRanks.forEach { v ->
                    val left = maxOf(0, remaining[v] ?: 0)
                    CounterCell(v, left, Modifier.weight(1f))
                }
            }
        }
        Text(
            text = "统计未打出的牌（不含你的手牌）：剩余 = 全副牌 − 你的手牌 − 已打出的牌；底牌翻开后地主手中的牌仍计入未出牌。",
            color = DdzColors.modalMuted,
            fontSize = 10.5.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

// 渲染记牌器单元格
/**
 * 渲染记牌器弹窗中的单档点数剩余张数
 *
 * @param rank 点数
 * @param left 剩余张数
 * @param modifier 布局修饰符
 */
@Composable
private fun CounterCell(rank: Int, left: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    val isJoker = rank >= 16
    Column(
        modifier = modifier
            .alpha(if (left == 0) 0.42f else 1f)
            .clip(shape)
            .background(if (isJoker) Color(0xFFFFF4D9) else DdzColors.cellBg)
            .border(1.dp, DdzColors.cellBorder, shape)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = DdzConstants.rankShortLabel(rank),
            color = if (rank == 17) DdzColors.red else Color(0xFF8C6A3D),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = left.toString(),
            color = if (left == 0) Color(0xFFB0A28A) else Color(0xFF4A2E10),
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

// 渲染设置弹窗
/**
 * 渲染设置弹窗（AI 难度、背景音乐、角色语音库与音效试听）
 *
 * @param state 当前界面状态
 * @param onDifficulty 切换难度回调
 * @param onToggleMusic 切换背景音乐回调
 * @param onPreviewSfx 试听动作/牌型音效回调
 * @param onPreviewPack 试听角色台词回调
 * @param onDismiss 关闭回调
 */
@Composable
internal fun DdzSettingsDialog(
    state: DoudizhuUiState,
    onDifficulty: (DdzDifficulty) -> Unit,
    onToggleMusic: () -> Unit,
    onPreviewSfx: (String) -> Unit,
    onPreviewPack: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    DdzModalFrame(
        title = "设置",
        onDismiss = onDismiss,
        actions = {
            DdzActionButton(
                label = "保存并关闭",
                onClick = onDismiss,
                style = DdzButtonStyle.PRIMARY,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        RuleSectionTitle("AI 难度")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFF3E7CF))
                .border(1.dp, Color(0xFFDFC692), RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DdzDifficulty.entries.forEach { diff ->
                val active = diff == state.difficulty
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (active) {
                                Brush.verticalGradient(listOf(Color(0xFFFFFDF4), Color(0xFFF5E8CD)))
                            } else {
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                            },
                        )
                        .border(
                            if (active) 1.dp else 0.dp,
                            if (active) DdzColors.gold else Color.Transparent,
                            RoundedCornerShape(9.dp),
                        )
                        .clickable { onDifficulty(diff) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = diff.label,
                        color = if (active) Color(0xFF4A2E10) else Color(0xFF7A5A30),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Text(
            text = state.difficulty.description,
            color = Color(0xFF7A5A30),
            fontSize = 11.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 6.dp),
        )

        RuleSectionTitle("背景音乐（B站开放 BGM，个人学习研究）")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .background(DdzColors.cellBg)
                .border(1.dp, DdzColors.cellBorder, RoundedCornerShape(11.dp))
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "《欢乐斗地主》BGM 合集",
                    color = DdzColors.modalText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "B站 BV1Ksng6bEqK p1 · 进入牌桌自动循环播放",
                    color = DdzColors.modalMuted,
                    fontSize = 10.sp,
                )
            }
            val musicShape = RoundedCornerShape(9.dp)
            Box(
                modifier = Modifier
                    .clip(musicShape)
                    .background(
                        if (state.musicOn) Color(0xFFE3F4E5) else Color(0xFFF3E7CF),
                    )
                    .border(
                        1.dp,
                        if (state.musicOn) Color(0xFF9CCB9E) else Color(0xFFD9C08C),
                        musicShape,
                    )
                    .clickable(onClick = onToggleMusic)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (state.musicOn) "音乐：开" else "音乐：关",
                    color = if (state.musicOn) Color(0xFF2F6B3A) else Color(0xFF7A5A30),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        RuleSectionTitle("角色语音库（B站语音包 AI 切分 · 28 条，点击试听）")
        DdzPackVoices.toList().chunked(2).forEach { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                pair.forEach { item ->
                    PackVoiceButton(item, Modifier.weight(1f)) { onPreviewPack(item.id) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        RuleSectionTitle("动作/牌型语音与特效试听（真人语音 + CC0 纸牌 + 爆炸/飞机音效）")
        DdzSoundTestItems.chunked(4).forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowItems.forEach { item ->
                    val shape = RoundedCornerShape(9.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(29.dp)
                            .clip(shape)
                            .background(DdzColors.cellBg)
                            .border(1.dp, Color(0xFFD9C08C), shape)
                            .clickable { onPreviewSfx(item.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.label,
                            color = Color(0xFF5A3D1F),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
                repeat(4 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// 渲染角色语音包试听按钮
/**
 * 渲染设置弹窗中的单条角色台词试听按钮
 *
 * @param item 台词条目
 * @param modifier 布局修饰符
 * @param onClick 点击试听回调
 */
@Composable
private fun PackVoiceButton(
    item: DdzPackVoice,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(shape)
            .background(DdzColors.cellBg)
            .border(1.dp, Color(0xFFD9C08C), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = item.group,
            color = Color(0xFF8C6A3D),
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(end = 4.dp),
        )
        Text(
            text = item.text,
            color = Color(0xFF5A3D1F),
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// 渲染结算弹窗
/**
 * 渲染本局结算弹窗
 *
 * @param result 结算信息
 * @param onAgain 再来一局回调
 * @param onDismissTable 看下牌桌回调
 */
@Composable
internal fun DdzResultDialog(
    result: DdzResultInfo,
    onAgain: () -> Unit,
    onDismissTable: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8080604)),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .widthIn(max = 520.dp)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(DdzColors.parchmentTop, DdzColors.parchmentBottom)))
                .border(2.dp, Color(0xFFC7A052), shape)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = result.title,
                color = if (result.deltaPlus) Color(0xFF2F8F46) else Color(0xFFA23A32),
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = result.sub,
                color = Color(0xFF7A5A30),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = result.deltaText,
                color = if (result.deltaPlus) Color(0xFF2F8F46) else Color(0xFFA23A32),
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = result.detail,
                color = Color(0xFF5A3D1F),
                fontSize = 11.5.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DdzActionButton(
                    label = "再来一局",
                    onClick = onAgain,
                    style = DdzButtonStyle.PRIMARY,
                    modifier = Modifier.weight(1f),
                )
                DdzActionButton(
                    label = "看下牌桌",
                    onClick = onDismissTable,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// 渲染重置战绩确认弹窗
/**
 * 渲染重置战绩二次确认弹窗
 *
 * @param onConfirm 确认重置回调
 * @param onDismiss 取消回调
 */
@Composable
internal fun DdzResetConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8080604))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .widthIn(max = 420.dp)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(DdzColors.parchmentTop, DdzColors.parchmentBottom)))
                .border(2.dp, Color(0xFFC7A052), shape)
                .clickable(onClick = {})
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "重置战绩？",
                color = DdzColors.brown,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "将清空本机累计的积分、总局数、胜率与连胜记录，且无法恢复。",
                color = DdzColors.modalMuted,
                fontSize = 11.5.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DdzActionButton(
                    label = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                DdzActionButton(
                    label = "重置",
                    onClick = onConfirm,
                    style = DdzButtonStyle.DANGER_GHOST,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// 占位确保 TextStyle 引用（供未来阴影文字复用）
/**
 * 生成带描边阴影的文字样式
 *
 * @param shadowColor 阴影颜色
 * @return 文字样式
 */
internal fun ddzShadowStyle(shadowColor: Color): TextStyle = TextStyle(
    shadow = androidx.compose.ui.graphics.Shadow(
        color = shadowColor,
        offset = androidx.compose.ui.geometry.Offset(0f, 2f),
        blurRadius = 2f,
    ),
)
