package my.bridge.com.radio

import androidx.compose.runtime.Immutable

/**
 * 收音机频段与通用常量。
 *
 * 与定档原型保持一致：全部 / FM 调频 / AM 中波 / 频道（无频率台）。
 */
object RadioBands {
    /** 全部频段。 */
    const val ALL = "all"

    /** FM 调频。 */
    const val FM = "FM"

    /** AM 中波。 */
    const val AM = "AM"

    /** 频道（无频率台，按出现顺序编号）。 */
    const val CHANNEL = "channel"
}

/**
 * 收音机底部三标签。
 */
enum class RadioTab {
    /** 选台（地区/类别/频段筛选与搜索）。 */
    TUNE,

    /** 唱片架（收藏）。 */
    FAV,

    /** 最近收听。 */
    RECENT,
}

/**
 * 选台范围：精选 / 全部。
 */
enum class RadioScope {
    /** 编辑精选。 */
    FEATURED,

    /** 全部电台。 */
    ALL,
}

/**
 * 播放状态（对应原型 hero 的 data-status）。
 */
enum class RadioStatus {
    /** 待机（按播放键开机）。 */
    IDLE,

    /** 正在调谐（连接/起播中）。 */
    CONNECTING,

    /** 正在收听。 */
    PLAYING,

    /** 已暂停。 */
    PAUSED,

    /** 已停止。 */
    STOPPED,
}

/**
 * 电台频率项。
 *
 * @param band 频段（FM / AM）
 * @param value 频率数值（FM 为 MHz，AM 为 kHz）
 */
@Immutable
data class RadioFreq(
    val band: String,
    val value: Double,
)

/**
 * 电台流源。
 *
 * @param label 流源名称
 * @param format 流格式（HLS / MP3 等）
 * @param bitrate 码率（kbps，0 表示未知）
 * @param url 播放地址
 * @param tag 角色标记（主源 / 备用）
 */
@Immutable
data class RadioSource(
    val label: String,
    val format: String,
    val bitrate: Int,
    val url: String,
    val tag: String,
)

/**
 * 电台条目（内置目录解析后的完整模型）。
 *
 * @param id 电台唯一标识
 * @param name 电台名称
 * @param freqs 频率列表（无频率台为空）
 * @param region 地区
 * @param city 城市
 * @param category 类别
 * @param curated 是否编辑精选
 * @param sources 流源列表（第一个为主源）
 * @param order 原始目录顺序（排序兜底键）
 * @param channel 无频率台的两位序号（有频率台为空串）
 */
@Immutable
data class RadioStation(
    val id: String,
    val name: String,
    val freqs: List<RadioFreq>,
    val region: String,
    val city: String,
    val category: String,
    val curated: Boolean,
    val sources: List<RadioSource>,
    val order: Int,
    val channel: String,
    val pinyin: String = "",
    val pyInit: String = "",
    val origin: String = "builtin",
) {
    /** 是否无频率（频道）电台。 */
    val isChannel: Boolean get() = freqs.isEmpty()

    /** 是否为用户自定义电台。 */
    val isCustom: Boolean get() = origin == "custom"
}

/**
 * 单个流源的测速结果。
 *
 * @param url 流源地址
 * @param probing 是否正在测速
 * @param ok 是否连通
 * @param latencyMs 首字节延迟（毫秒），未知为 -1
 * @param message 结果说明
 */
@Immutable
data class RadioProbeResult(
    val url: String,
    val probing: Boolean,
    val ok: Boolean,
    val latencyMs: Int,
    val message: String,
)

/**
 * 最近收听记录。
 *
 * @param id 电台标识
 * @param at 收听时间戳（毫秒）
 */
@Immutable
data class RadioRecentEntry(
    val id: String,
    val at: Long,
)

/**
 * 目录初始状态（收藏与最近收听预置）。
 *
 * @param selected 默认选中电台标识
 * @param favorites 默认收藏列表
 * @param recent 默认最近收听列表
 */
@Immutable
data class RadioInit(
    val selected: String,
    val favorites: List<String>,
    val recent: List<String>,
)

/**
 * 电台目录全量数据。
 *
 * @param updatedAt 目录更新时间
 * @param regionOrder 地区固定顺序
 * @param categories 类别顺序
 * @param init 初始状态
 * @param stations 全量电台
 */
@Immutable
data class RadioCatalogData(
    val updatedAt: String,
    val regionOrder: List<String>,
    val categories: List<String>,
    val init: RadioInit,
    val stations: List<RadioStation>,
)

/**
 * 频率徽章展示模型（主卡片与列表统一使用）。
 *
 * @param unit 显示单位（FM / AM / 频道）
 * @param value 显示数值（已按原型格式化）
 * @param alt 副频（双频台在部分频段档下显示）
 */
@Immutable
data class RadioFreqBadge(
    val unit: String,
    val value: String,
    val alt: RadioFreq?,
)

/**
 * 轻提示事件（带自增令牌，保证同文案重复触发也能重新展示）。
 *
 * @param message 提示文案
 * @param nonce 自增令牌
 */
@Immutable
data class RadioToast(
    val message: String,
    val nonce: Long,
)

/**
 * 收音机页面状态（与定档原型 state 一一对应）。
 *
 * @param catalogReady 目录是否已加载完成
 * @param selectedId 当前选中电台标识
 * @param status 播放状态
 * @param volume 音量（0~100）
 * @param tab 当前标签页
 * @param scope 选台范围
 * @param band 当前频段档
 * @param region 当前地区筛选（全部 / 地区名）
 * @param category 当前类别筛选（全部 / 类别名）
 * @param keyword 搜索关键词
 * @param listLimit 列表分页渲染数量
 * @param favorites 收藏电台标识列表（最新在前）
 * @param recent 最近收听列表（最新在前）
 * @param sourceIndex 各电台选中的流源下标
 * @param sleepMinutes 睡眠定时分钟数（0 表示关闭）
 * @param sleepEndAt 睡眠定时结束时间戳（毫秒，null 表示未开启）
 * @param sleepRemainingMs 睡眠定时剩余毫秒数（每秒刷新）
 * @param currentTrackTitle 当前 ICY 曲名（不可用时为 null）
 * @param catalogUpdatedAt 当前目录更新时间
 * @param catalogCount 当前目录电台总数
 * @param catalogSource 当前目录来源（内置 / 已更新）
 * @param catalogChecking 是否正在检查目录更新
 * @param catalogMessage 目录检查结果提示（管理面板展示）
 * @param customCount 自定义电台数量
 * @param loudnessEnabled 是否开启响度统一
 * @param searchHistory 搜索历史（最新在前，最多 10 条）
 * @param sourceProbes 流源测速结果（URL → 结果）
 * @param sourceSortByLatency 流源管理是否按测速延迟排序
 */
@Immutable
data class RadioState(
    val catalogReady: Boolean = false,
    val selectedId: String = "",
    val status: RadioStatus = RadioStatus.IDLE,
    val volume: Int = 80,
    val tab: RadioTab = RadioTab.TUNE,
    val scope: RadioScope = RadioScope.FEATURED,
    val band: String = RadioBands.ALL,
    val region: String = "全部",
    val category: String = "全部",
    val keyword: String = "",
    val listLimit: Int = 60,
    val favorites: List<String> = emptyList(),
    val recent: List<RadioRecentEntry> = emptyList(),
    val sourceIndex: Map<String, Int> = emptyMap(),
    val sleepMinutes: Int = 0,
    val sleepEndAt: Long? = null,
    val sleepRemainingMs: Long = 0L,
    val currentTrackTitle: String? = null,
    val catalogUpdatedAt: String = "",
    val catalogCount: Int = 0,
    val catalogSource: String = "内置",
    val catalogChecking: Boolean = false,
    val catalogMessage: String = "",
    val customCount: Int = 0,
    val loudnessEnabled: Boolean = true,
    val searchHistory: List<String> = emptyList(),
    val sourceProbes: Map<String, RadioProbeResult> = emptyMap(),
    val sourceSortByLatency: Boolean = false,
)
