package my.bridge.com.calculator

/**
 * 计算器历史记录条目。
 *
 * @property id 唯一标识（用于列表 key 与单条删除）
 * @property expression 计算时的完整算式文本
 * @property result 格式化后的结果文本
 * @property timestamp 计算完成时间戳（毫秒）
 */
data class CalcEntry(
    val id: Long,
    val expression: String,
    val result: String,
    val timestamp: Long,
)

/**
 * 计算器当前输入状态。
 *
 * @property expression 当前输入的算式（如 `(12+8)×3-5`）
 * @property resultText 结果区显示文本（输入中为预览结果，按等号后为最终结果）
 * @property justEvaluated 是否刚按过等号（决定下一次按键是开始新算式还是沿用结果）
 * @property error 当前中文错误提示（空串表示无错误）
 */
data class CalcInputState(
    val expression: String = "",
    val resultText: String = "0",
    val justEvaluated: Boolean = false,
    val error: String = "",
)
