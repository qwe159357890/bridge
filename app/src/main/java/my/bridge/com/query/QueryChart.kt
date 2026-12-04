package my.bridge.com.query

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// 共享折线 / 阶梯线图表（Canvas 自绘，供金价/金价趋势/油价复用）
// ---------------------------------------------------------------------------
// 中国惯例配色：涨红、跌绿（与金融工具一致，相反于欧美）。
// 文字用 drawIntoCanvas + nativeCanvas 绘制（系统 Paint 天然支持中文，无字体坑）。
// 交互：① 手指点选节点 → 顶部信息条显示数值 + 图上竖线高亮；
//       ② 双指捏合缩放 / 单指拖动平移（仅横向时间轴）/ 双击复位。
// ---------------------------------------------------------------------------

/** 涨（红）。 */
val UpRed = Color(0xFFE24B4A)

/** 跌（绿）。 */
val DownGreen = Color(0xFF1D9E75)

/** 图表中性色（网格、坐标轴标签）。 */
private val AxisGray = Color(0xFF8A919F)
private val GridLine = Color(0xFFEDEFF2)
private val SelLine = Color(0xFFB3BCCB)

/** 单个数据点（label 为 X 轴标签，value 为数值）。 */
data class ChartPoint(val label: String, val value: Float)

/** 单条数据序列（多序列叠加显示）。 */
data class ChartSeries(val name: String, val color: Color, val points: List<ChartPoint>)

/**
 * 通用走势图（折线或阶梯线）。
 *
 * :param seriesList: 数据序列列表（>=1），各序列首尾按宽度归一化对齐
 * :param stepLine: true 画阶梯线（油价分段调价），false 画折线（金价日 K）
 * :param modifier: 外层修饰符
 */
@Composable
fun TrendChart(
    seriesList: List<ChartSeries>,
    modifier: Modifier = Modifier,
    stepLine: Boolean = false,
) {
    val dense = seriesList.maxByOrNull { it.points.size }
    var selected by remember(seriesList) { mutableStateOf(-1) }
    // 横向缩放：scale=1 显示全量，>1 放大（窗口宽 = 1/scale）；offset 为窗口左端（0~1）。
    var scale by remember(seriesList) { mutableStateOf(1f) }
    var offset by remember(seriesList) { mutableStateOf(0f) }

    Column(modifier) {
        // 图例（多序列时显示）
        if (seriesList.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                seriesList.forEachIndexed { i, s ->
                    if (i > 0) Spacer(Modifier.width(16.dp))
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(s.color, RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(s.name, fontSize = 12.sp, color = AxisGray)
                }
            }
        }

        // 点选信息条（固定高度，避免选中/未选中布局跳动）
        ChartInfoBar(seriesList, dense, selected)

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .pointerInput(seriesList) {
                    detectTapGestures(
                        onTap = { tap ->
                            val d = dense
                            if (d == null || d.points.size < 2) return@detectTapGestures
                            val leftPad = 50.dp.toPx()
                            val rightPad = 12.dp.toPx()
                            val plotW = size.width - leftPad - rightPad
                            if (plotW <= 0f) return@detectTapGestures
                            val n = d.points.size
                            val win = 1f / scale
                            val norm = (tap.x - leftPad) / plotW // 窗口内 0~1
                            val dataNorm = (offset + norm * win).coerceIn(0f, 1f)
                            val idx = (dataNorm * (n - 1)).roundToInt().coerceIn(0, n - 1)
                            selected = idx
                        },
                        onDoubleTap = {
                            // 双击复位缩放/平移/选中
                            scale = 1f
                            offset = 0f
                            selected = -1
                        },
                    )
                }
                .pointerInput(seriesList) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 20f)
                        val win = 1f / newScale
                        val maxOffset = (1f - win).coerceAtLeast(0f)
                        val panNorm = pan.x / size.width.toFloat() * win
                        offset = (offset - panNorm).coerceIn(0f, maxOffset)
                        scale = newScale
                    }
                },
        ) {
            val win = 1f / scale
            val visLo = offset
            val visHi = offset + win

            // Y 轴范围取可视窗口内的数据（缩放后跟随窗口，曲线不被压扁）
            val visValues = seriesList.flatMap { s ->
                s.points.mapIndexedNotNull { i, p ->
                    val norm = i.toFloat() / (s.points.size - 1).coerceAtLeast(1)
                    if (norm in visLo..visHi) p.value else null
                }
            }
            if (visValues.isEmpty()) return@Canvas
            val minV = visValues.minOrNull()!!
            val maxV = visValues.maxOrNull()!!
            val span = (maxV - minV).takeIf { it > 0 } ?: 1f
            // 上下各留 6% 余量，避免折线贴边
            val padSpan = span * 0.06f
            val lo = minV - padSpan
            val hi = maxV + padSpan
            val range = hi - lo

            val leftPad = 50.dp.toPx()
            val rightPad = 12.dp.toPx()
            val topPad = 8.dp.toPx()
            val bottomPad = 26.dp.toPx()
            val plotW = size.width - leftPad - rightPad
            val plotH = size.height - topPad - bottomPad

            val textPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.parseColor("#8A919F")
                textSize = 10.sp.toPx()
                isAntiAlias = true
            }

            fun yAt(v: Float) = topPad + plotH * (1f - (v - lo) / range)
            // 数据归一化位置（0~1）→ 窗口内位置 → canvas x 坐标
            fun xAt(norm: Float) = leftPad + plotW * ((norm - offset) * scale)

            // 横向网格线 + Y 轴数值标签（4 段）
            val gridCount = 4
            for (g in 0..gridCount) {
                val frac = g.toFloat() / gridCount
                val y = topPad + plotH * (1f - frac)
                val v = lo + range * frac
                drawLine(GridLine, Offset(leftPad, y), Offset(size.width - rightPad, y), 1f)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawText(
                        formatAxis(v), 0f, y + textPaint.textSize / 3f, textPaint,
                    )
                }
            }

            // X 轴标签（可视窗口内稀疏 5 个刻度）
            val d = dense ?: return@Canvas
            val n = d.points.size
            val tickCount = minOf(5, n)
            for (t in 0 until tickCount) {
                val frac = if (tickCount == 1) 0f else t.toFloat() / (tickCount - 1)
                val dataNorm = (offset + win * frac).coerceIn(0f, 1f)
                val idx = (dataNorm * (n - 1)).roundToInt().coerceIn(0, n - 1)
                val label = d.points[idx].label.replace(Regex("^\\d{4}[-/.]"), "")
                val x = xAt(dataNorm)
                drawIntoCanvas { canvas ->
                    val tw = textPaint.measureText(label)
                    canvas.nativeCanvas.drawText(
                        label, x - tw / 2f, size.height - 6.dp.toPx(), textPaint,
                    )
                }
            }

            // 选中竖线（先画，避免覆盖数据点）
            if (selected in d.points.indices && n >= 2) {
                val selNorm = selected.toFloat() / (n - 1)
                val sx = xAt(selNorm)
                drawLine(SelLine, Offset(sx, topPad), Offset(sx, size.height - bottomPad), 1f)
            }

            // 各序列折线 / 阶梯线 + 数据点（超出窗口的部分由 Canvas 自动裁剪）
            seriesList.forEach { s ->
                if (s.points.size < 2) return@forEach
                val xs = s.points.mapIndexed { i, _ ->
                    xAt(i.toFloat() / (s.points.size - 1).coerceAtLeast(1))
                }
                val ys = s.points.map { yAt(it.value) }
                val path = Path()
                if (stepLine) {
                    for (i in 0 until s.points.size - 1) {
                        path.moveTo(xs[i], ys[i])
                        path.lineTo(xs[i + 1], ys[i])
                        path.lineTo(xs[i + 1], ys[i + 1])
                    }
                } else {
                    path.moveTo(xs[0], ys[0])
                    for (i in 1 until s.points.size) path.lineTo(xs[i], ys[i])
                }
                drawPath(
                    path, color = s.color,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
                s.points.forEachIndexed { i, _ ->
                    val isSel = selected >= 0 && i == mapIndex(selected, d.points.size, s.points.size)
                    drawCircle(s.color, if (isSel) 5.dp.toPx() else 3.dp.toPx(), Offset(xs[i], ys[i]))
                    if (isSel) drawCircle(Color.White, 2.dp.toPx(), Offset(xs[i], ys[i]))
                }
            }
        }
    }
}

/** 点选信息条：未选中显示提示，选中显示该日期各序列具体数值。 */
@Composable
private fun ChartInfoBar(seriesList: List<ChartSeries>, dense: ChartSeries?, selected: Int) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (dense != null && selected in dense.points.indices) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${dense.points[selected].label}  ", fontSize = 11.sp, color = AxisGray)
                seriesList.forEach { s ->
                    val si = mapIndex(selected, dense.points.size, s.points.size)
                    val p = s.points.getOrNull(si) ?: return@forEach
                    Text("${s.name} ", fontSize = 11.sp, color = AxisGray)
                    Text(
                        "%.2f".format(p.value),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = s.color,
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }
        } else {
            Text("点选看数值 · 双指缩放 · 双击复位", fontSize = 11.sp, color = AxisGray)
        }
    }
}

/** 将 dense 序列的 index 映射到目标序列的 index（按比例）。 */
private fun mapIndex(selected: Int, denseSize: Int, size: Int): Int =
    if (size == denseSize) selected
    else (selected.toFloat() / (denseSize - 1).coerceAtLeast(1) * (size - 1))
        .roundToInt()
        .coerceIn(0, size - 1)

/** Y 轴数值标签格式化：大数取整、中数一位小数、小数两位小数。 */
private fun formatAxis(v: Float): String = when {
    kotlin.math.abs(v) >= 1000f -> "%.0f".format(v)
    kotlin.math.abs(v) >= 10f -> "%.1f".format(v)
    else -> "%.2f".format(v)
}
