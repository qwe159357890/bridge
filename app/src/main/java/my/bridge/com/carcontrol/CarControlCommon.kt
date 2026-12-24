package my.bridge.com.carcontrol

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas

/**
 * 车控助手通用配色（与定档 HTML 原型逐值对齐）。
 */
internal object CcColors {
    val Ink = Color(0xFF3E2F38)
    val TextDark = Color(0xFF2E2228)
    val TextBody = Color(0xFF4A3B44)
    val TextGrey = Color(0xFF8A7C84)
    val Pink = Color(0xFFE4517D)
    val PinkLight = Color(0xFFF9839E)
}

// 通用按压缩放点击（还原原型 :active scale 效果，且不显示系统水波纹）
@Composable
internal fun Modifier.pressClickable(
    scale: Float = 0.95f,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val currentScale by animateFloatAsState(
        targetValue = if (pressed && enabled) scale else 1f,
        animationSpec = tween(120),
        label = "ccPressScale",
    )
    return this
        .graphicsLayer {
            scaleX = currentScale
            scaleY = currentScale
        }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

// 绘制椭圆形柔光光斑（模拟 CSS radial-gradient 椭圆光晕）
internal fun DrawScope.softGlow(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    color: Color,
    alpha: Float,
) {
    if (rx <= 0f || ry <= 0f || alpha <= 0f) return
    scale(scaleX = 1f, scaleY = ry / rx, pivot = Offset(cx, cy)) {
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to color.copy(alpha = alpha),
                    0.45f to color.copy(alpha = alpha * 0.55f),
                    0.72f to Color.Transparent,
                    1f to Color.Transparent,
                ),
                center = Offset(cx, cy),
                radius = rx,
            ),
            radius = rx,
            center = Offset(cx, cy),
        )
    }
}

// 车控助手三页背景（与原型 CSS 渐变光斑逐一对应）
@Composable
internal fun CarControlBackground(page: CarControlTab) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        when (page) {
            CarControlTab.Home -> {
                // 首页：粉→紫粉→白粉渐变 + 云朵白光斑
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color(0xFFF5D3DE),
                            0.40f to Color(0xFFEBD7E8),
                            0.58f to Color(0xFFE3D2EC),
                            1f to Color(0xFFFBF3F6),
                        ),
                    ),
                )
                softGlow(w * 0.10f, h * 0.24f, 70.dp.toPx(), 36.dp.toPx(), Color.White, 0.75f)
                softGlow(w * 0.86f, h * 0.16f, 90.dp.toPx(), 44.dp.toPx(), Color.White, 0.60f)
                softGlow(w * 0.78f, h * 0.44f, 60.dp.toPx(), 34.dp.toPx(), Color.White, 0.50f)
                softGlow(w * 0.16f, h * 0.52f, 46.dp.toPx(), 26.dp.toPx(), Color.White, 0.45f)
            }
            CarControlTab.Vehicle -> {
                // 车辆状态页：粉米渐变 + 柔光斑
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color(0xFFF6D9DC),
                            0.34f to Color(0xFFF8E5E0),
                            0.68f to Color(0xFFF9EAE4),
                            1f to Color(0xFFFAF0EA),
                        ),
                    ),
                )
                softGlow(w * 0.88f, h * 0.05f, 220.dp.toPx(), 150.dp.toPx(), Color.White, 0.80f)
                softGlow(w * 0.04f, h * 0.18f, 190.dp.toPx(), 130.dp.toPx(), Color.White, 0.55f)
                softGlow(w * 0.94f, h * 0.40f, 230.dp.toPx(), 160.dp.toPx(), Color(0xFFFFF5F0), 0.65f)
                softGlow(w * 0.06f, h * 0.58f, 200.dp.toPx(), 140.dp.toPx(), Color(0xFFFFF8F3), 0.60f)
                softGlow(w * 0.82f, h * 0.82f, 230.dp.toPx(), 160.dp.toPx(), Color(0xFFFFF4EE), 0.60f)
            }
            CarControlTab.Settings -> {
                // 设置页：粉色 bokeh 光斑
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color(0xFFF7E5E9),
                            0.48f to Color(0xFFF4DCE3),
                            1f to Color(0xFFF2D8E0),
                        ),
                    ),
                )
                softGlow(w * 0.88f, h * 0.04f, 280.dp.toPx(), 200.dp.toPx(), Color(0xFFF7B7CF), 0.75f)
                softGlow(w * 0.04f, h * 0.18f, 230.dp.toPx(), 170.dp.toPx(), Color(0xFFFCD6E4), 0.65f)
                softGlow(w * 0.94f, h * 0.42f, 260.dp.toPx(), 200.dp.toPx(), Color(0xFFF8C4D9), 0.62f)
                softGlow(w * 0.08f, h * 0.66f, 240.dp.toPx(), 200.dp.toPx(), Color(0xFFF6BED5), 0.55f)
                softGlow(w * 0.72f, h * 0.90f, 240.dp.toPx(), 180.dp.toPx(), Color(0xFFFAD6E4), 0.50f)
            }
        }
    }
}

// 车控助手 Toast（底部悬浮胶囊，自动消失由调用方控制）
@Composable
internal fun CarControlToast(
    visible: Boolean,
    message: String,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(250)) + slideInVertically(tween(250)) { it / 2 },
        exit = fadeOut(tween(250)) + slideOutVertically(tween(250)) { it / 2 },
    ) {
        Box(
            modifier = Modifier
                .shadow(10.dp, RoundedCornerShape(999.dp))
                .background(Color(0xE64A3D4C), RoundedCornerShape(999.dp))
                .padding(horizontal = 22.dp, vertical = 10.dp),
        ) {
            Text(
                text = message,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
            )
        }
    }
}
