package my.bridge.com.whitenoise

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

import android.graphics.Color as AndroidColor
import android.graphics.Paint

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 光球直径（dp）。 */
private val OrbSize = 56.dp

/** 光球半径（dp）。 */
private val OrbRadius = OrbSize / 2

/** 声场圆环与画布边缘的安全间距（dp）。 */
private val FieldPadding = 6.dp

/** 中心播放按钮直径（dp）。 */
private val CenterButtonSize = 60.dp

/**
 * 声场主视图：深色沉浸背景 + 声场圆环 + 漂浮粒子 + 光球拖拽 + 中心播放按钮。
 *
 * - 光球位置 = 画布中心 + 归一化坐标 × 声场半径，半径按画面短边自适应；
 * - 拖动光球时把像素位置转换回归一化坐标并裁剪到单位圆内，由页面回调控制器；
 * - 背景光晕颜色取当前场景主题色，亮度受主输出电平与静止呼吸轻度驱动；
 * - 光球外侧光晕随该轨实时 RMS 电平呼吸；
 * - 中心按钮点击播放/暂停；无声音与暂停时在按钮下方给出轻提示。
 *
 * @param items 当前声场声音列表
 * @param levels 实时电平
 * @param playing 是否正在播放
 * @param sceneColor 当前场景主题色
 * @param onTogglePlay 点击中心按钮回调
 * @param onDragStart 开始拖动光球回调（参数为声音标识）
 * @param onDrag 拖动光球回调（声音标识、归一化 x、归一化 y）
 * @param onDragEnd 拖动结束回调
 * @param onLongPressSound 长按光球回调（参数为声音标识，用于弹出移除确认）
 * @param modifier 外部修饰符
 */
@Composable
fun WhiteNoiseFieldView(
    items: List<MixItem>,
    levels: WhiteNoiseLevels,
    playing: Boolean,
    sceneColor: Color,
    onTogglePlay: () -> Unit,
    onDragStart: (String) -> Unit,
    onDrag: (String, Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onLongPressSound: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val orbRadiusPx = with(density) { OrbRadius.toPx() }
    val paddingPx = with(density) { FieldPadding.toPx() }
    val itemsState = rememberUpdatedState(items)
    val longPressState = rememberUpdatedState(onLongPressSound)
    var activeId by remember { mutableStateOf<String?>(null) }

    val transition = rememberInfiniteTransition(label = "声场律动")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 16000, easing = LinearEasing)),
        label = "相位",
    )

    val emojiPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    val percentPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { position ->
                        val hitId = hitTestOrb(
                            itemsState.value,
                            position,
                            size.width,
                            size.height,
                            orbRadiusPx,
                            paddingPx,
                        )
                        if (hitId != null) {
                            longPressState.value(hitId)
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { down ->
                        val hitId = hitTestOrb(
                            itemsState.value,
                            down,
                            size.width,
                            size.height,
                            orbRadiusPx,
                            paddingPx,
                        )
                        if (hitId != null) {
                            activeId = hitId
                            onDragStart(hitId)
                        }
                    },
                    onDrag = { change, _ ->
                        val id = activeId ?: return@detectDragGestures
                        change.consume()
                        val fieldRadius = (min(size.width, size.height) / 2f) - orbRadiusPx - paddingPx
                        if (fieldRadius <= 1f) return@detectDragGestures
                        val centerX = size.width / 2f
                        val centerY = size.height / 2f
                        val x = (change.position.x - centerX) / fieldRadius
                        val y = (change.position.y - centerY) / fieldRadius
                        onDrag(id, x, y)
                    },
                    onDragEnd = {
                        if (activeId != null) {
                            activeId = null
                            onDragEnd()
                        }
                    },
                    onDragCancel = {
                        if (activeId != null) {
                            activeId = null
                            onDragEnd()
                        }
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val fieldRadius = (min(size.width, size.height) / 2f) - orbRadiusPx - paddingPx
            if (fieldRadius <= 1f) return@Canvas
            val master = levels.master
            val strokeWidth = 1.dp.toPx()
            // 背景主题光晕
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        sceneColor.copy(alpha = (0.18f + master * 0.12f).coerceIn(0f, 0.45f)),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = fieldRadius * 1.6f,
                ),
                radius = fieldRadius * 1.6f,
                center = center,
            )
            // 三层同心圆环
            drawCircle(
                color = Color.White.copy(alpha = 0.09f),
                radius = fieldRadius,
                center = center,
                style = Stroke(width = strokeWidth),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = fieldRadius * 0.66f,
                center = center,
                style = Stroke(width = strokeWidth),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.045f),
                radius = fieldRadius * 0.33f,
                center = center,
                style = Stroke(width = strokeWidth),
            )
            // 环绕漂浮粒子
            for (index in 0 until 26) {
                val baseAngle = ((index * 47) % 360) / 360f * (2f * PI.toFloat())
                val direction = if (index % 2 == 0) 0.06f else -0.04f
                val angle = baseAngle + phase * (2f * PI.toFloat()) * direction
                val radiusRatio = 0.25f + ((index * 29) % 70) / 100f
                val px = center.x + cos(angle) * fieldRadius * radiusRatio
                val py = center.y + sin(angle) * fieldRadius * radiusRatio
                val twinkle = (0.35f + 0.35f * sin(phase * (2f * PI.toFloat()) * 2f + index)).coerceIn(0f, 1f)
                drawCircle(
                    color = sceneColor.copy(alpha = 0.32f * twinkle),
                    radius = 1.6.dp.toPx(),
                    center = Offset(px, py),
                )
            }
            // 中心呼吸环
            val pulseRadius = 46.dp.toPx() + 3.dp.toPx() * sin(phase * (2f * PI.toFloat()))
            drawCircle(
                color = Color.White.copy(alpha = (0.08f + master * 0.14f).coerceIn(0f, 0.3f)),
                radius = pulseRadius,
                center = center,
                style = Stroke(width = strokeWidth),
            )
            // 声场光球
            for (item in items) {
                val sound = WhiteNoiseModels.sound(item.id) ?: continue
                val color = Color(sound.color.toInt())
                val level = (levels.tracks[item.id] ?: 0f).coerceIn(0f, 1f)
                val ox = center.x + item.x * fieldRadius
                val oy = center.y + item.y * fieldRadius
                val orbCenter = Offset(ox, oy)
                // 外圈呼吸光晕
                val haloRadius = orbRadiusPx * (1.55f + 0.3f * level)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = (0.40f + 0.25f * level).coerceIn(0f, 0.8f)),
                            color.copy(alpha = 0f),
                        ),
                        center = orbCenter,
                        radius = haloRadius,
                    ),
                    radius = haloRadius,
                    center = orbCenter,
                )
                // 光球主体
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = 0.96f),
                            color.copy(alpha = 0.62f),
                        ),
                        center = Offset(ox - orbRadiusPx * 0.3f, oy - orbRadiusPx * 0.35f),
                        radius = orbRadiusPx * 1.45f,
                    ),
                    radius = orbRadiusPx,
                    center = orbCenter,
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.38f),
                    radius = orbRadiusPx - 0.5.dp.toPx(),
                    center = orbCenter,
                    style = Stroke(width = strokeWidth),
                )
                if (activeId == item.id) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.8f),
                        radius = orbRadiusPx + 3.dp.toPx(),
                        center = orbCenter,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
                // 图标与音量百分比
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    emojiPaint.textSize = 20.sp.toPx()
                    emojiPaint.color = AndroidColor.WHITE
                    native.drawText(sound.emoji, ox, oy + emojiPaint.textSize * 0.36f, emojiPaint)
                    percentPaint.textSize = 10.sp.toPx()
                    percentPaint.color = AndroidColor.WHITE
                    percentPaint.alpha = 210
                    val percent = "${WhiteNoiseModels.fieldPercent(item.x, item.y)}%"
                    native.drawText(percent, ox, oy + orbRadiusPx + 13.dp.toPx(), percentPaint)
                }
            }
        }
        // 中心播放/暂停按钮
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(CenterButtonSize)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
                .border(1.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                .clickable(onClick = onTogglePlay),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(24.dp)) {
                if (playing) {
                    val barWidth = size.width * 0.2f
                    val barHeight = size.height * 0.62f
                    val top = (size.height - barHeight) / 2f
                    val leftX = size.width * 0.28f
                    val rightX = size.width * 0.52f
                    drawLine(
                        color = Color.White,
                        start = Offset(leftX, top),
                        end = Offset(leftX, top + barHeight),
                        strokeWidth = barWidth,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(rightX, top),
                        end = Offset(rightX, top + barHeight),
                        strokeWidth = barWidth,
                        cap = StrokeCap.Round,
                    )
                } else {
                    val path = Path().apply {
                        moveTo(size.width * 0.30f, size.height * 0.18f)
                        lineTo(size.width * 0.82f, size.height * 0.50f)
                        lineTo(size.width * 0.30f, size.height * 0.82f)
                        close()
                    }
                    drawPath(path = path, color = Color.White.copy(alpha = 0.95f))
                }
            }
        }
        // 提示文案（无声音 / 已暂停）
        if (items.isEmpty() || !playing) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = if (items.isEmpty()) "轻点中心，马上开始" else "轻点中心，开始聆听",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

// 命中检测光球
/**
 * 按触点位置查找命中的光球（优先最近者，命中半径放宽到 1.7 倍便于手指操作）
 *
 * @param items 当前声场声音列表
 * @param position 触点位置（像素）
 * @param width 声场区域宽度（像素）
 * @param height 声场区域高度（像素）
 * @param orbRadiusPx 光球半径（像素）
 * @param paddingPx 声场边距（像素）
 * @return 命中的声音标识；未命中返回 null
 */
private fun hitTestOrb(
    items: List<MixItem>,
    position: Offset,
    width: Int,
    height: Int,
    orbRadiusPx: Float,
    paddingPx: Float,
): String? {
    if (items.isEmpty()) return null
    val fieldRadius = (min(width, height) / 2f) - orbRadiusPx - paddingPx
    if (fieldRadius <= 1f) return null
    val centerX = width / 2f
    val centerY = height / 2f
    var bestId: String? = null
    var bestDistance = Float.MAX_VALUE
    for (item in items) {
        val ox = centerX + item.x * fieldRadius
        val oy = centerY + item.y * fieldRadius
        val distance = hypot(position.x - ox, position.y - oy)
        if (distance <= orbRadiusPx * 1.7f && distance < bestDistance) {
            bestDistance = distance
            bestId = item.id
        }
    }
    return bestId
}
