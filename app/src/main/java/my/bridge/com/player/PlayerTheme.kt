package my.bridge.com.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * 播放器工具专用配色。
 *
 * 视觉语言完整借鉴 MyPurePlayer：冰蓝浅色底、半透明玻璃卡片、白色高光描边、
 * 靛蓝强调色与柔和的蓝灰次级文字。播放器工具自成一套页面，不跟随 Bridge 主色，
 * 保证与参考项目的观感一致；用户偏好明亮主题，因此这里固定为浅色方案。
 */
object PlayerPalette {
    val Primary = Color(0xFF2F6BFF)
    val PrimaryDeep = Color(0xFF1B56E8)
    val PrimarySoft = Color(0xFFE8F0FF)
    val PrimarySoftStrong = Color(0xFFDCE8FF)
    val BackgroundTop = Color(0xFFF8FAFF)
    val BackgroundMid = Color(0xFFF2F6FF)
    val BackgroundBottom = Color(0xFFE9F1FF)
    val CardTop = Color(0xF2FFFFFF)
    val CardBottom = Color(0xD9EAF2FF)
    val CardBorder = Color(0xE6FFFFFF)
    val TextPrimary = Color(0xFF172033)
    val TextSecondary = Color(0xFF6C7A90)
    val TextHint = Color(0xFF94A0B4)
    val Divider = Color(0x1A2F6BFF)
    val Danger = Color(0xFFE5484D)
    val Success = Color(0xFF2E9E5B)
    val IconTile = Color(0xFF3B7BFF)
    val IconTileSoft = Color(0xFFE6EFFF)
    val Scrim = Color(0x66000000)
}

/**
 * 播放器工具主题包装。
 *
 * 通过 MaterialTheme 下发浅色配色，使内部 Text / Icon / Switch / Slider 默认颜色
 * 与参考项目一致；背景渐变由 [PlayerBackdrop] 负责。
 *
 * @param content 页面内容
 */
@Composable
fun PlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = PlayerPalette.Primary,
            onPrimary = Color.White,
            primaryContainer = PlayerPalette.PrimarySoft,
            onPrimaryContainer = PlayerPalette.PrimaryDeep,
            secondary = PlayerPalette.PrimaryDeep,
            onSecondary = Color.White,
            secondaryContainer = PlayerPalette.PrimarySoft,
            onSecondaryContainer = PlayerPalette.TextPrimary,
            background = PlayerPalette.BackgroundMid,
            onBackground = PlayerPalette.TextPrimary,
            surface = PlayerPalette.BackgroundMid,
            onSurface = PlayerPalette.TextPrimary,
            surfaceVariant = PlayerPalette.PrimarySoft,
            onSurfaceVariant = PlayerPalette.TextSecondary,
            outline = PlayerPalette.TextSecondary,
            outlineVariant = PlayerPalette.Divider,
            error = PlayerPalette.Danger,
            onError = Color.White,
        ),
        content = content,
    )
}

/**
 * 播放器页面统一背景。
 *
 * 上部接近纯白、下部渐变为淡冰蓝，再叠一层顶部柔和白色高光，
 * 复刻参考项目「白色玻璃漂在浅蓝渐变上」的层次。
 *
 * @param modifier 外部修饰符
 * @param content 页面内容
 */
@Composable
fun PlayerBackdrop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        PlayerPalette.BackgroundTop,
                        PlayerPalette.BackgroundMid,
                        PlayerPalette.BackgroundBottom,
                    ),
                ),
            ),
    ) {
        // 顶部高光层：让标题区像叠了一层很淡的磨砂玻璃，不额外遮挡内容触摸
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xB3FFFFFF), Color(0x00FFFFFF)),
                    ),
                ),
        )
        content()
    }
}

/**
 * 玻璃卡片背景修饰符。
 *
 * 上方近白、下方浅蓝的半透明渐变 + 1dp 白色高光描边 + 柔和蓝色投影，
 * 与 MyPurePlayer 的卡片视觉保持一致。
 *
 * @param shape 卡片圆角形状
 * @return 叠加玻璃样式的修饰符
 */
fun Modifier.playerGlassCard(shape: Shape = RoundedCornerShape(22.dp)): Modifier =
    this
        .shadow(
            elevation = 8.dp,
            shape = shape,
            clip = false,
            ambientColor = Color(0x142F6BFF),
            spotColor = Color(0x1F2F6BFF),
        )
        .background(
            brush = Brush.verticalGradient(listOf(PlayerPalette.CardTop, PlayerPalette.CardBottom)),
            shape = shape,
        )
        .border(1.dp, PlayerPalette.CardBorder, shape)

/**
 * 玻璃分组卡片容器。
 *
 * @param modifier 外部修饰符
 * @param content 卡片内容
 */
@Composable
fun PlayerGlassCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier = modifier.playerGlassCard()) { content() }
}
