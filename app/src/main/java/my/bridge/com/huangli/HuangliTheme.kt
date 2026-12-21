package my.bridge.com.huangli

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * 黄历页主题配色（参考黄历查查 0.7.0 的 10 套宣纸色系，统一为明亮浅底风格）。
 *
 * 每套配色包含主墨色、浅底色、描边线、纸底色与卡片色，派生色（深墨、柔和字色、金线等）
 * 由主色与纸底色按比例混合得到，保证任意主题下文字对比度与层次一致。
 */
data class HuangliPalette(
    val key: String,
    val label: String,
    val ink: Color,
    val tint: Color,
    val line: Color,
    val paper: Color,
    val cardTint: Color,
) {
    /** 深墨色：用于标题强调与渐变深端。 */
    val inkDeep: Color get() = lerp(ink, Color.Black, 0.30f)

    /** 浅墨色：用于次级文字与装饰线条。 */
    val inkSoft: Color get() = lerp(ink, paper, 0.55f)

    /** 柔和说明文字色。 */
    val muted: Color get() = lerp(ink, paper, 0.60f)

    /** 卡片底色（暖白）。 */
    val card: Color get() = lerp(Color.White, paper, 0.35f)

    /** 金线点缀色。 */
    val gold: Color get() = Color(0xFFC39A55)

    /** 宜（吉）主色。 */
    val good: Color get() = Color(0xFF2F7D55)

    /** 忌（凶）主色。 */
    val bad: Color get() = Color(0xFFBA423C)

    /** 深色底上的浅色文字。 */
    val onInk: Color get() = Color(0xFFFFFBF0)

    /** 宜背景浅绿。 */
    val goodTint: Color get() = Color(0xFFEAF6EE)

    /** 忌背景浅红。 */
    val badTint: Color get() = Color(0xFFFBECEA)
}

/** 黄历主题集合（10 套参考配色 + 随节气自动切换）。 */
object HuangliThemes {

    val teal = HuangliPalette(
        key = "teal", label = "青绿",
        ink = Color(0xFF126D71), tint = Color(0xFFEFF8F8), line = Color(0xFFDCE9E8),
        paper = Color(0xFFFCFCF7), cardTint = Color(0xFFE7F2EC),
    )

    val gold = HuangliPalette(
        key = "gold", label = "暖金",
        ink = Color(0xFF805714), tint = Color(0xFFFAF4E7), line = Color(0xFFECE3D2),
        paper = Color(0xFFFDFAF2), cardTint = Color(0xFFF5EAD3),
    )

    val navy = HuangliPalette(
        key = "navy", label = "墨蓝",
        ink = Color(0xFF345978), tint = Color(0xFFEFF4FA), line = Color(0xFFDCE5EF),
        paper = Color(0xFFF9FBFD), cardTint = Color(0xFFE5EDF6),
    )

    val cinnabar = HuangliPalette(
        key = "cinnabar", label = "朱砂",
        ink = Color(0xFF943B34), tint = Color(0xFFFBF1F0), line = Color(0xFFEEDBD9),
        paper = Color(0xFFFFFAF9), cardTint = Color(0xFFF6E4E2),
    )

    val indigo = HuangliPalette(
        key = "indigo", label = "黛紫",
        ink = Color(0xFF5C4578), tint = Color(0xFFF4F1F9), line = Color(0xFFE4DDEF),
        paper = Color(0xFFFCFAFF), cardTint = Color(0xFFECE5F5),
    )

    val tea = HuangliPalette(
        key = "tea", label = "茶褐",
        ink = Color(0xFF6D5239), tint = Color(0xFFF7F3EE), line = Color(0xFFE8DFD5),
        paper = Color(0xFFFDFBF7), cardTint = Color(0xFFEFE6DA),
    )

    val spring = HuangliPalette(
        key = "spring", label = "春芽",
        ink = Color(0xFF3D6D45), tint = Color(0xFFEFF7ED), line = Color(0xFFDCE8D6),
        paper = Color(0xFFFBFCF6), cardTint = Color(0xFFE9F2E3),
    )

    val summer = HuangliPalette(
        key = "summer", label = "夏荷",
        ink = Color(0xFF186960), tint = Color(0xFFEAF7F2), line = Color(0xFFD5E8E0),
        paper = Color(0xFFF7FCF9), cardTint = Color(0xFFDEF0E8),
    )

    val autumn = HuangliPalette(
        key = "autumn", label = "秋枫",
        ink = Color(0xFF8A501F), tint = Color(0xFFFBF1E7), line = Color(0xFFEDDFCE),
        paper = Color(0xFFFFFAF4), cardTint = Color(0xFFF5E5D0),
    )

    val winter = HuangliPalette(
        key = "winter", label = "冬雪",
        ink = Color(0xFF4C6083), tint = Color(0xFFEDF3FB), line = Color(0xFFDCE5F1),
        paper = Color(0xFFF9FBFF), cardTint = Color(0xFFE5EDF7),
    )

    /** 可选主题列表（顺序与参考应用一致）。 */
    val all: List<HuangliPalette> = listOf(
        teal, gold, navy, cinnabar, indigo, tea, spring, summer, autumn, winter,
    )

    /** 按 key 查找主题，未命中回退青绿。 */
    fun byKey(key: String): HuangliPalette = all.firstOrNull { it.key == key } ?: teal

    /** 按季节返回随节气主题（春芽/夏荷/秋枫/冬雪）。 */
    fun bySeason(season: String): HuangliPalette = when (season) {
        "spring" -> spring
        "summer" -> summer
        "autumn" -> autumn
        else -> winter
    }
}

/** 黄历页配色 CompositionLocal，页面内所有组件共享当前主题。 */
val LocalHuangliPalette = staticCompositionLocalOf { HuangliThemes.teal }
