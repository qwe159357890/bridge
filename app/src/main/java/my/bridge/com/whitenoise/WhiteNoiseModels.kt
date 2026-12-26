package my.bridge.com.whitenoise

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** 声音分组（声音库分组展示顺序：自然 / 居家 / 冥想 / 噪声）。 */
enum class WhiteNoiseGroup(val label: String) {
    /** 自然类声音。 */
    NATURE("自然"),

    /** 居家类声音。 */
    HOME("居家"),

    /** 冥想类声音。 */
    MEDITATION("冥想"),

    /** 纯噪声类声音。 */
    NOISE("噪声"),
}

/**
 * 单个白噪音声音元数据。
 *
 * level 为参考站点的响度平衡系数（混音时乘入轨道增益），color 为光球主题色（ARGB）。
 */
data class WhiteNoiseSound(
    /** 声音标识（对应资产文件名前缀）。 */
    val id: String,
    /** 中文名称。 */
    val name: String,
    /** 光球内展示的 emoji 图标。 */
    val emoji: String,
    /** 所属分组。 */
    val group: WhiteNoiseGroup,
    /** 主题色（ARGB）。 */
    val color: Long,
    /** 响度平衡系数。 */
    val level: Float,
    /** 预烘焙混响湿声比例（仅作元数据记录，运行时无需处理）。 */
    val wet: Float,
)

/** 声场中的一路声音：声音标识 + 归一化坐标（x/y ∈ [-1,1]，半径 ≤ 1）。 */
data class MixItem(
    /** 声音标识。 */
    val id: String,
    /** 声场归一化横坐标（-1~1，决定声像）。 */
    val x: Float,
    /** 声场归一化纵坐标（-1~1，与 x 合成半径决定音量）。 */
    val y: Float,
)

/** 场景（预设场景或用户自定义场景）。 */
data class WhiteNoiseScene(
    /** 场景标识。 */
    val id: String,
    /** 场景名称。 */
    val name: String,
    /** 场景副标题文案（声音列表摘要）。 */
    val subtitle: String,
    /** 场景包含的声音与位置列表。 */
    val items: List<MixItem>,
    /** 是否内置预设场景。 */
    val builtIn: Boolean,
    /** 是否安眠场景（自动开启 45 分钟定时）。 */
    val sleep: Boolean = false,
    /** 场景图标 emoji。 */
    val emoji: String = "🎧",
)

/** 白噪音界面状态快照。 */
data class WhiteNoiseState(
    /** 是否已完成初始化（加载本地持久化）。 */
    val initialized: Boolean = false,
    /** 当前声场声音列表。 */
    val items: List<MixItem> = emptyList(),
    /** 是否正在播放。 */
    val playing: Boolean = false,
    /** 总音量（0~1）。 */
    val masterVolume: Float = 0.8f,
    /** 是否静音。 */
    val muted: Boolean = false,
    /** 是否开启漂移。 */
    val drift: Boolean = false,
    /** 当前选中的场景标识（空串表示自定义混音）。 */
    val sceneId: String = "",
    /** 自定义场景列表（最多 12 个）。 */
    val myScenes: List<WhiteNoiseScene> = emptyList(),
    /** 定时结束时间戳（毫秒，null 表示未设置）。 */
    val timerEndAt: Long? = null,
    /** 定时剩余毫秒数。 */
    val timerRemainingMs: Long = 0L,
    /** 定时分钟数（0 表示未设置）。 */
    val timerMinutes: Int = 0,
    /** 当前定时是否由安眠场景自动设置。 */
    val timerAuto: Boolean = false,
    /** 是否保持媒体会话/暂停通知（播放中或用户暂停未退出时为 true；停止/离开后为 false）。 */
    val sessionActive: Boolean = false,
)

/** 白噪音轻提示事件（带自增令牌，保证重复文案可再次展示）。 */
data class WhiteNoiseToast(
    /** 提示文案。 */
    val message: String,
    /** 事件令牌。 */
    val nonce: Long,
)

/** 声场实时电平（用于光球呼吸与背景律动，由音频线程回调驱动）。 */
data class WhiteNoiseLevels(
    /** 主输出均方根电平（0~1）。 */
    val master: Float = 0f,
    /** 各声音轨道均方根电平（声音标识 → 0~1）。 */
    val tracks: Map<String, Float> = emptyMap(),
)

/**
 * 白噪音静态数据与纯函数集合。
 *
 * 包含 16 种声音元数据、4 个预设场景、声场位置与音量/声像映射公式、
 * 漂移角速度、随机组合生成、场景重复判定等纯逻辑。
 */
object WhiteNoiseModels {

    /** 最大同时播放声音数。 */
    const val MAX_TRACKS = 16

    /** 自定义场景数量上限。 */
    const val MAX_MY_SCENES = 12

    /** 自定义场景名称最大长度。 */
    const val MAX_SCENE_NAME = 16

    /** 总音量默认值。 */
    const val DEFAULT_VOLUME = 0.8f

    /** 定时可选分钟档位。 */
    val TIMER_OPTIONS = listOf(15, 30, 45, 60, 90)

    /** 安眠场景自动定时分钟数。 */
    const val SLEEP_TIMER_MINUTES = 45

    /** 16 种声音元数据（按参考站点声音库顺序）。 */
    val sounds: List<WhiteNoiseSound> = listOf(
        WhiteNoiseSound("rain", "雨", "🌧", WhiteNoiseGroup.NATURE, 0xFF5AA9FF, 1.58f, 0.12f),
        WhiteNoiseSound("thunder", "雷", "⛈", WhiteNoiseGroup.NATURE, 0xFFB48CFF, 2.20f, 0.35f),
        WhiteNoiseSound("wind", "风", "🌬", WhiteNoiseGroup.NATURE, 0xFF9FD8E8, 1.15f, 0.15f),
        WhiteNoiseSound("ocean", "海浪", "🌊", WhiteNoiseGroup.NATURE, 0xFF2FC4D6, 1.16f, 0.10f),
        WhiteNoiseSound("stream", "溪流", "💧", WhiteNoiseGroup.NATURE, 0xFF5FD3A8, 1.66f, 0.10f),
        WhiteNoiseSound("birds", "鸟鸣", "🐦", WhiteNoiseGroup.NATURE, 0xFFA6E36B, 2.34f, 0.40f),
        WhiteNoiseSound("crickets", "虫鸣", "🦗", WhiteNoiseGroup.NATURE, 0xFFD8F060, 3.20f, 0.30f),
        WhiteNoiseSound("fire", "篝火", "🔥", WhiteNoiseGroup.HOME, 0xFFFF8A3D, 1.24f, 0.08f),
        WhiteNoiseSound("clock", "时钟", "🕰", WhiteNoiseGroup.HOME, 0xFFE8C48A, 3.20f, 0.25f),
        WhiteNoiseSound("train", "夜行列车", "🚆", WhiteNoiseGroup.HOME, 0xFFFFB86B, 0.94f, 0.08f),
        WhiteNoiseSound("keyboard", "键盘", "⌨", WhiteNoiseGroup.HOME, 0xFFA9B4FF, 3.50f, 0.12f),
        WhiteNoiseSound("bowl", "颂钵", "🥣", WhiteNoiseGroup.MEDITATION, 0xFFF5C76A, 2.34f, 0.45f),
        WhiteNoiseSound("chimes", "风铃", "🎐", WhiteNoiseGroup.MEDITATION, 0xFFC6E6FF, 2.34f, 0.40f),
        WhiteNoiseSound("white", "白噪音", "⚪", WhiteNoiseGroup.NOISE, 0xFFCFD8FF, 0.18f, 0f),
        WhiteNoiseSound("pink", "粉噪音", "🌸", WhiteNoiseGroup.NOISE, 0xFFFF8FB1, 0.61f, 0f),
        WhiteNoiseSound("brown", "棕噪音", "🟤", WhiteNoiseGroup.NOISE, 0xFFC08A5A, 0.75f, 0f),
    )

    private val soundMap: Map<String, WhiteNoiseSound> = sounds.associateBy { it.id }

    /** 4 个内置预设场景（角度按数学极坐标换算落点）。 */
    val presets: List<WhiteNoiseScene> = listOf(
        WhiteNoiseScene(
            id = "sleep",
            name = "安眠",
            subtitle = "鸟鸣 · 虫鸣 · 溪流",
            items = listOf(
                polarItem("birds", 285.0, 0.982),
                polarItem("crickets", 4.4, 0.782),
                polarItem("stream", 235.0, 1.0),
            ),
            builtIn = true,
            sleep = true,
            emoji = "🌙",
        ),
        WhiteNoiseScene(
            id = "read",
            name = "静读",
            subtitle = "雨 · 时钟 · 篝火 · 雷",
            items = listOf(
                polarItem("rain", 150.0, 1.0),
                polarItem("clock", 20.0, 0.62),
                polarItem("fire", 290.0, 0.7),
                polarItem("thunder", 60.0, 0.95),
            ),
            builtIn = true,
            emoji = "📖",
        ),
        WhiteNoiseScene(
            id = "focus",
            name = "专注",
            subtitle = "棕噪音 · 雨",
            items = listOf(
                polarItem("brown", 270.0, 0.2),
                polarItem("rain", 60.0, 1.0),
            ),
            builtIn = true,
            emoji = "🎯",
        ),
        WhiteNoiseScene(
            id = "idle",
            name = "闲坐",
            subtitle = "鸟鸣 · 虫鸣 · 时钟 · 风铃",
            items = listOf(
                polarItem("birds", 45.0, 0.438),
                polarItem("crickets", 180.0, 0.46),
                polarItem("clock", 291.0, 0.256),
                polarItem("chimes", 6.0, 0.453),
            ),
            builtIn = true,
            emoji = "🍵",
        ),
    )

    /** 默认场景标识（无声音时点击播放自动应用）。 */
    const val DEFAULT_SCENE_ID = "focus"

    /** 随机组合主底噪池。 */
    private val randomMainPool = listOf("rain", "ocean", "stream", "fire", "train", "brown", "pink")

    /** 随机组合点缀池（雷仅在主底噪为雨时出现）。 */
    private val randomAccentPool = listOf("birds", "crickets", "bowl", "chimes", "clock", "keyboard", "wind")

    // 按标识获取声音元数据
    /**
     * 按声音标识获取元数据
     *
     * @param id 声音标识
     * @return 声音元数据；未知标识返回 null
     */
    fun sound(id: String): WhiteNoiseSound? = soundMap[id]

    // 判断声音标识是否有效
    /**
     * 判断声音标识是否为内置 16 种之一
     *
     * @param id 声音标识
     * @return 有效返回 true
     */
    fun isValidSound(id: String): Boolean = soundMap.containsKey(id)

    // 计算声场归一化半径
    /**
     * 计算声场位置归一化半径（限制在 0~1）
     *
     * @param x 归一化横坐标
     * @param y 归一化纵坐标
     * @return 半径（0~1）
     */
    fun fieldRadius(x: Float, y: Float): Float = min(1f, hypot(x, y))

    // 计算声场音量系数
    /**
     * 按声场位置计算音量系数（越靠近中心越响，边缘仍保留 6% 音量）
     *
     * 公式：`gain = 0.06 + 0.94 * (1 - r)^1.5`，r 为归一化半径。
     *
     * @param x 归一化横坐标
     * @param y 归一化纵坐标
     * @return 音量系数（0.06~1）
     */
    fun fieldGain(x: Float, y: Float): Float {
        val r = fieldRadius(x, y)
        val remaining = (1f - r).coerceIn(0f, 1f)
        return 0.06f + 0.94f * remaining.pow(1.5f)
    }

    // 计算声场声像
    /**
     * 按声场横坐标计算声像（-0.9~0.9，负数偏左、正数偏右）
     *
     * @param x 归一化横坐标（-1~1）
     * @return 声像值（-0.9~0.9）
     */
    fun fieldPan(x: Float): Float = x.coerceIn(-1f, 1f) * 0.9f

    // 计算音量百分比显示值
    /**
     * 按声场位置计算界面显示的整数音量百分比（0~100）
     *
     * @param x 归一化横坐标
     * @param y 归一化纵坐标
     * @return 音量百分比
     */
    fun fieldPercent(x: Float, y: Float): Int = (fieldGain(x, y) * 100f).toInt().coerceIn(0, 100)

    // 裁剪坐标到声场圆内
    /**
     * 将坐标限制在单位圆内（半径超过 1 时按比例缩回边界）
     *
     * @param x 原始横坐标
     * @param y 原始纵坐标
     * @return 裁剪后的 (x, y)
     */
    fun clampToField(x: Float, y: Float): Pair<Float, Float> {
        if (!x.isFinite() || !y.isFinite()) return 0f to 0f
        val r = hypot(x, y)
        if (r <= 1f) return x to y
        if (r < 1e-6f) return 0f to 0f
        return (x / r) to (y / r)
    }

    // 按极坐标生成声场条目
    /**
     * 按极坐标（角度、半径）生成声场条目
     *
     * @param id 声音标识
     * @param angleDeg 角度（度）
     * @param radius 半径（0~1）
     * @return 声场条目
     */
    fun polarItem(id: String, angleDeg: Double, radius: Double): MixItem {
        val rad = Math.toRadians(angleDeg)
        return MixItem(id, (cos(rad) * radius).toFloat(), (sin(rad) * radius).toFloat())
    }

    // 计算漂移角速度
    /**
     * 按声音标识哈希计算漂移角速度（带正负方向，约 2.4~5.2 分钟一圈）
     *
     * @param id 声音标识
     * @return 角速度（弧度/秒，带符号）
     */
    fun driftOmega(id: String): Float {
        val hash = id.hashCode()
        val magnitude = 0.02f + (abs(hash) % 7) * 0.004f
        return if ((abs(hash) / 7) % 2 == 0) magnitude else -magnitude
    }

    // 获取场景的声音名称摘要
    /**
     * 生成场景声音名称摘要（最多取前 4 个，用「 · 」连接）
     *
     * @param items 声场条目列表
     * @return 摘要文案
     */
    fun summarizeItems(items: List<MixItem>): String {
        if (items.isEmpty()) return "尚未选择声音"
        return items.take(4).mapNotNull { sound(it.id)?.name }.joinToString(" · ")
    }

    // 生成随机组合场景
    /**
     * 按参考规则生成随机组合场景（主底噪 1 个 + 点缀 1~2 个，绕圆随机分布）
     *
     * @return 随机场景（非内置，标识为 random）
     */
    fun buildRandomScene(): WhiteNoiseScene {
        val mainId = randomMainPool.random()
        val accents = randomAccentPool.shuffled().take(1 + kotlin.random.Random.nextInt(2)).toMutableList()
        if (mainId == "rain" && kotlin.random.Random.nextInt(100) < 60) {
            accents.add("thunder")
        }
        val items = ArrayList<MixItem>()
        val mainAngle = kotlin.random.Random.nextDouble(0.0, 360.0)
        items.add(polarItem(mainId, mainAngle, kotlin.random.Random.nextDouble(0.22, 0.37)))
        val accentTotal = accents.size.coerceAtLeast(1)
        accents.forEachIndexed { index, id ->
            val angle = mainAngle + 180.0 + (index * 360.0 / accentTotal) + kotlin.random.Random.nextDouble(-35.0, 35.0)
            val radius = kotlin.random.Random.nextDouble(0.5, 0.85)
            items.add(polarItem(id, angle, radius))
        }
        return WhiteNoiseScene(
            id = "random",
            name = "随机组合",
            subtitle = summarizeItems(items),
            items = items,
            builtIn = false,
            emoji = "🎲",
        )
    }

    // 判断两个场景是否重复
    /**
     * 判断两个声场组合是否重复（声音集合相同且每个声音位置欧氏距离 < 0.05）
     *
     * @param a 组合 A
     * @param b 组合 B
     * @return 重复返回 true
     */
    fun isSameMix(a: List<MixItem>, b: List<MixItem>): Boolean {
        if (a.size != b.size) return false
        val mapB = b.associateBy { it.id }
        for (item in a) {
            val other = mapB[item.id] ?: return false
            if (hypot(item.x - other.x, item.y - other.y) >= 0.05f) return false
        }
        return true
    }
}
