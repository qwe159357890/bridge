package my.bridge.com.game.gomoku

import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize

/** 棋盘底色（浅木色，符合明亮主题）。 */
private val BoardWood = Color(0xFFE9CE9E)

/** 棋盘边框颜色。 */
private val BoardBorder = Color(0xFFB98D55)

/** 网格线颜色。 */
private val BoardGrid = Color(0xFF7A5A38)

/** 黑棋高光与主体颜色。 */
private val BlackStoneLight = Color(0xFF666666)
private val BlackStoneDark = Color(0xFF0A0A0A)

/** 白棋主体与阴影颜色。 */
private val WhiteStoneLight = Color(0xFFFFFFFF)
private val WhiteStoneDark = Color(0xFFC9C9C9)

/** 最后一手标记颜色。 */
private val LastMoveRed = Color(0xFFD23A2A)

/** 获胜连线高亮颜色。 */
private val WinLineGold = Color(0xFFF2C54B)

/**
 * 棋盘绘制几何参数。
 *
 * @param width 画布宽度（像素）
 * @param height 画布高度（像素）
 */
private class BoardGeometry(width: Float, height: Float) {

    /** 棋盘正方形边长。 */
    val side: Float = min(width, height)

    /** 棋盘左上角 X 坐标（居中留白）。 */
    val originX: Float = (width - side) / 2f

    /** 棋盘左上角 Y 坐标（居中留白）。 */
    val originY: Float = (height - side) / 2f

    /** 棋盘边缘留白（像素）。 */
    val margin: Float = side * 0.062f

    /** 网格格距（像素）。 */
    val cell: Float = (side - margin * 2f) / (GomokuConstants.SIZE - 1)

    // 计算指定交叉点的像素坐标
    /**
     * 计算指定交叉点的像素坐标
     *
     * @param r 行
     * @param c 列
     * @return 像素坐标
     */
    fun pointX(c: Int): Float = originX + margin + c * cell

    // 计算交叉点 X 坐标
    /**
     * 计算指定行的像素 Y 坐标
     *
     * @param r 行
     * @return 像素 Y 坐标
     */
    fun pointY(r: Int): Float = originY + margin + r * cell
}

// 渲染五子棋棋盘
/**
 * 五子棋棋盘 Canvas 视图。
 *
 * 负责棋盘网格、星位、棋子、最后一手标记、获胜连线绘制，
 * 以及触摸坐标到最近交叉点的映射（带阈值防止误触）。
 *
 * @param board 225 个交叉点的不可变棋盘快照（0 空 / 1 黑 / 2 白）
 * @param lastMove 最后一手（用于落子缩放动画与标记）
 * @param winLine 获胜连线坐标列表
 * @param enabled 是否允许玩家点击落子
 * @param onCellTap 落子回调（r, c）
 * @param modifier 布局修饰符（由外部传入固定正方形尺寸）
 */
@Composable
fun GomokuBoardView(
    board: List<Int>,
    lastMove: GomokuMove?,
    winLine: List<GomokuPoint>,
    enabled: Boolean,
    onCellTap: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestOnTap by rememberUpdatedState(onCellTap)
    val latestEnabled by rememberUpdatedState(enabled)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // 最后一手落子缩放动画
    val lastAnim = remember(lastMove) { Animatable(1f) }
    LaunchedEffect(lastMove) {
        if (lastMove != null) {
            lastAnim.snapTo(0.62f)
            lastAnim.animateTo(1f, animationSpec = tween(durationMillis = 150))
        }
    }
    val lastScale = lastAnim.value

    Canvas(
        modifier = modifier
            .semantics { contentDescription = "五子棋棋盘" }
            .onSizeChanged { canvasSize = it }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (!latestEnabled) return@detectTapGestures
                    val width = canvasSize.width.toFloat()
                    val height = canvasSize.height.toFloat()
                    if (width <= 0f || height <= 0f) return@detectTapGestures
                    val geom = BoardGeometry(width, height)
                    val c = ((offset.x - geom.originX - geom.margin) / geom.cell).roundToInt()
                    val r = ((offset.y - geom.originY - geom.margin) / geom.cell).roundToInt()
                    if (r !in 0 until GomokuConstants.SIZE || c !in 0 until GomokuConstants.SIZE) {
                        return@detectTapGestures
                    }
                    val ix = geom.pointX(c)
                    val iy = geom.pointY(r)
                    val distance = hypot(offset.x - ix, offset.y - iy)
                    if (distance <= geom.cell * 0.48f) {
                        latestOnTap(r, c)
                    }
                }
            },
    ) {
        val geom = BoardGeometry(size.width, size.height)
        val side = geom.side
        val cell = geom.cell
        val stoneRadius = cell * 0.44f

        // 棋盘底板阴影
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.10f),
            topLeft = Offset(geom.originX + cell * 0.08f, geom.originY + cell * 0.14f),
            size = Size(side, side),
            cornerRadius = CornerRadius(cell * 0.32f, cell * 0.32f),
        )
        // 棋盘底板
        drawRoundRect(
            color = BoardWood,
            topLeft = Offset(geom.originX, geom.originY),
            size = Size(side, side),
            cornerRadius = CornerRadius(cell * 0.30f, cell * 0.30f),
        )
        // 棋盘外框
        drawRoundRect(
            color = BoardBorder,
            topLeft = Offset(geom.originX, geom.originY),
            size = Size(side, side),
            cornerRadius = CornerRadius(cell * 0.30f, cell * 0.30f),
            style = Stroke(width = cell * 0.08f),
        )

        // 网格线
        val gridWidth = maxOf(1.2f, cell * 0.032f)
        val startX = geom.pointX(0)
        val startY = geom.pointY(0)
        val endX = geom.pointX(GomokuConstants.SIZE - 1)
        val endY = geom.pointY(GomokuConstants.SIZE - 1)
        for (i in 0 until GomokuConstants.SIZE) {
            val x = geom.pointX(i)
            val y = geom.pointY(i)
            drawLine(
                color = BoardGrid.copy(alpha = 0.72f),
                start = Offset(x, startY),
                end = Offset(x, endY),
                strokeWidth = gridWidth,
            )
            drawLine(
                color = BoardGrid.copy(alpha = 0.72f),
                start = Offset(startX, y),
                end = Offset(endX, y),
                strokeWidth = gridWidth,
            )
        }
        // 外框加深描边
        val outerWidth = maxOf(2.0f, cell * 0.06f)
        drawLine(BoardGrid, Offset(startX, startY), Offset(endX, startY), outerWidth)
        drawLine(BoardGrid, Offset(startX, endY), Offset(endX, endY), outerWidth)
        drawLine(BoardGrid, Offset(startX, startY), Offset(startX, endY), outerWidth)
        drawLine(BoardGrid, Offset(endX, startY), Offset(endX, endY), outerWidth)

        // 星位点（天元 + 四角星位）
        val starPoints = arrayOf(
            intArrayOf(3, 3), intArrayOf(3, 11),
            intArrayOf(7, 7),
            intArrayOf(11, 3), intArrayOf(11, 11),
        )
        for (sp in starPoints) {
            drawCircle(
                color = BoardGrid,
                radius = cell * 0.075f,
                center = Offset(geom.pointX(sp[1]), geom.pointY(sp[0])),
            )
        }

        // 绘制全部棋子
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val value = board.getOrNull(idx) ?: GomokuConstants.EMPTY
            if (value == GomokuConstants.EMPTY) continue
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            val center = Offset(geom.pointX(c), geom.pointY(r))
            val isLast = lastMove != null && lastMove.r == r && lastMove.c == c
            val radius = if (isLast) stoneRadius * lastScale else stoneRadius
            drawOneStone(center, radius, cell, value == GomokuConstants.BLACK)
        }

        // 获胜连线高亮（金色连线 + 连线棋子金色描边）
        if (winLine.size >= 2) {
            val first = winLine.first()
            val last = winLine.last()
            val start = Offset(geom.pointX(first.c), geom.pointY(first.r))
            val end = Offset(geom.pointX(last.c), geom.pointY(last.r))
            drawLine(
                color = WinLineGold.copy(alpha = 0.35f),
                start = start,
                end = end,
                strokeWidth = cell * 0.34f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = WinLineGold,
                start = start,
                end = end,
                strokeWidth = cell * 0.13f,
                cap = StrokeCap.Round,
            )
            for (p in winLine) {
                val center = Offset(geom.pointX(p.c), geom.pointY(p.r))
                drawCircle(
                    color = WinLineGold,
                    radius = stoneRadius * 1.04f,
                    center = center,
                    style = Stroke(width = cell * 0.075f),
                )
            }
        }

        // 最后一手标记（红点）
        if (lastMove != null) {
            val center = Offset(geom.pointX(lastMove.c), geom.pointY(lastMove.r))
            drawCircle(
                color = LastMoveRed,
                radius = cell * 0.085f,
                center = center,
            )
        }
    }
}

// 绘制单个棋子
/**
 * 绘制一枚带渐变、阴影与高光的棋子
 *
 * @param center 棋子中心坐标
 * @param radius 棋子半径
 * @param cell 格距（用于阴影/描边比例）
 * @param isBlack 是否为黑棋
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawOneStone(
    center: Offset,
    radius: Float,
    cell: Float,
    isBlack: Boolean,
) {
    // 阴影
    drawCircle(
        color = Color.Black.copy(alpha = 0.20f),
        radius = radius,
        center = Offset(center.x + radius * 0.10f, center.y + radius * 0.14f),
    )
    // 棋子主体渐变
    val brush = if (isBlack) {
        Brush.radialGradient(
            colors = listOf(BlackStoneLight, BlackStoneDark),
            center = Offset(center.x - radius * 0.30f, center.y - radius * 0.32f),
            radius = radius * 1.6f,
        )
    } else {
        Brush.radialGradient(
            colors = listOf(WhiteStoneLight, WhiteStoneDark),
            center = Offset(center.x - radius * 0.30f, center.y - radius * 0.32f),
            radius = radius * 1.6f,
        )
    }
    drawCircle(
        brush = brush,
        radius = radius,
        center = center,
    )
    // 描边
    drawCircle(
        color = if (isBlack) Color.Black.copy(alpha = 0.35f) else Color(0xFF9E9E9E).copy(alpha = 0.55f),
        radius = radius,
        center = center,
        style = Stroke(width = maxOf(1f, cell * 0.025f)),
    )
    // 高光
    drawCircle(
        color = Color.White.copy(alpha = if (isBlack) 0.20f else 0.70f),
        radius = radius * 0.22f,
        center = Offset(center.x - radius * 0.34f, center.y - radius * 0.38f),
    )
}
