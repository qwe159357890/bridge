package my.bridge.com.scanner

/**
 * 快递扫码数据模型（v0.3.021 起多端同步，服务端权威 + 本地缓存）。
 *
 * 命名区分：本包 scanner/ = 快递扫码，switch/ = ESP32 继电器，relay/ = 音频中继。
 *
 * 相对 v1 纯本地闭环的关键改造：
 * - [ScanRecord.id] 由本地自增 Long 改为**全局 UUID 字符串**（跨设备唯一，避免 A/B 撞 id）；
 * - [ScanRecord] 新增上传状态机字段（[uploadState]/[result]/[receiver]/[town]）+ [updatedAt]（LWW 依据）；
 * - [ScanSession] 新增 [updatedAt]（LWW 依据）。
 */

/** 上传状态机（需求 3：回写 + 待重传标记）。 */
object UploadState {
    /** 未上传（新记录默认；上传开关关闭、未触发上传时停留在此）。 */
    const val PENDING = "PENDING"

    /** 已发待回执（瞬时态，通常很快收敛为终态或 FAILED）。 */
    const val SENDING = "SENDING"

    /** 命中（PC 回 hit，退货单首次签收）。 */
    const val HIT = "HIT"

    /** 重复（PC 回 duplicate，已签收过）。 */
    const val DUPLICATE = "DUPLICATE"

    /** 未匹配（PC 回 miss，无对应退货单）。 */
    const val MISS = "MISS"

    /** 失败待重传（PC 离线 / 发送异常 / 超时无回执）。 */
    const val FAILED = "FAILED"

    /** 终态集合（有确定结果，不再需要重传）。 */
    val TERMINAL: Set<String> = setOf(HIT, DUPLICATE, MISS)

    /** 由 PC 回执 result 字符串（hit/duplicate/miss）映射到终态。 */
    fun fromResult(result: String): String = when (result) {
        "hit" -> HIT
        "duplicate" -> DUPLICATE
        else -> MISS
    }

    /** 是否已收敛为终态（有确定结果）。 */
    fun isTerminal(state: String): Boolean = state in TERMINAL
}

/** 一条扫码记录。 */
data class ScanRecord(
    /** 记录唯一键。v0.3.021 起为全局 UUID 字符串（旧档 Long 由 ScanStore 迁移时重生成）。 */
    val id: String,
    val value: String,
    /** 码制名（CODE_128 / QR_CODE / MANUAL…），与 ScanPrefs 支持的码制名一致。 */
    val format: String,
    val timestamp: Long,
    /** true = 手动输入（非相机识别）。 */
    val manual: Boolean = false,
    /** 上传状态（[UploadState] 枚举名大写），服务端 scan_records.upload_state 对齐。 */
    val uploadState: String = UploadState.PENDING,
    /** PC 回执原始 result（hit/duplicate/miss，无回执为空串）。 */
    val result: String = "",
    /** PC 回执命中地址（hit 时有效）。 */
    val receiver: String = "",
    /** PC 回执命中乡镇（hit 时有效）。 */
    val town: String = "",
    /** 最后修改时刻 epoch ms（LWW 依据）。 */
    val updatedAt: Long = 0L,
    /** 墓碑标记（服务端增量合并 / 待上行墓碑构造用；本地缓存恒存 false）。 */
    val deleted: Boolean = false,
)

/**
 * 一个扫描会话。
 *
 * v0.1.95 起会话支持自由增删改（用户拍板放开「每天一个」限制）：
 * - [id] = 一等键（UUID），旧数据迁移时用 [date] 兜底；
 * - [date] = 创建日期（yyyy-MM-dd），用于分组展示与「今日会话」判定；
 * - [name] = 可编辑名称（创建时默认「10月30日」这类日期文本）。
 * - v0.3.021 起 [updatedAt] 为多端同步 LWW 依据。
 */
data class ScanSession(
    /** 会话唯一键。v0.1.94 旧档缺失时由 ScanStore 迁移为 date。 */
    val id: String? = null,
    /** 创建日期 yyyy-MM-dd。 */
    val date: String,
    val name: String,
    val createdAt: Long,
    val records: List<ScanRecord>,
    /** 最后修改时刻 epoch ms（LWW 依据）。 */
    val updatedAt: Long = 0L,
    /** 墓碑标记（服务端增量合并 / 待上行墓碑构造用；本地缓存恒存 false）。 */
    val deleted: Boolean = false,
)

/** 会话一等键（id 缺失时退回 date，兼容旧档反序列化中间态）。 */
val ScanSession.key: String get() = id ?: date

/** 去重策略（§6.6 五种；ADJACENT 为默认）。 */
enum class DedupStrategy {
    /** 相邻去重：只忽略与上一条相同的值。 */
    ADJACENT,
    /** 询问：弹窗 接受/丢弃。 */
    ASK,
    /** 总是接受。 */
    ALWAYS_ACCEPT,
    /** 会话内全去重：今日会话出现过即忽略。 */
    SESSION_ALL,
    /** 全局去重：所有历史会话出现过即忽略（Bridge 自研）。 */
    GLOBAL_ALL;

    val label: String
        get() = when (this) {
            ADJACENT -> "相邻去重（推荐）"
            ASK -> "询问我"
            ALWAYS_ACCEPT -> "总是接受"
            SESSION_ALL -> "会话内全去重"
            GLOBAL_ALL -> "全局去重"
        }
}

/** 支持的码制白名单（ML Kit 格式名），默认全选。 */
object ScanFormats {
    const val CODE_128 = "CODE_128"
    const val CODE_39 = "CODE_39"
    const val ITF = "ITF"
    const val QR_CODE = "QR_CODE"
    const val DATA_MATRIX = "DATA_MATRIX"
    const val PDF417 = "PDF417"

    val ALL: List<String> = listOf(CODE_128, CODE_39, ITF, QR_CODE, DATA_MATRIX, PDF417)

    /** UI 显示名。 */
    fun display(format: String): String = when (format) {
        MANUAL -> "手动"
        else -> format.replace('_', '-')
    }

    const val MANUAL = "MANUAL"
}
