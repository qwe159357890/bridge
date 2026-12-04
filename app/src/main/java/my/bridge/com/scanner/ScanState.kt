package my.bridge.com.scanner

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 快递扫码 UI 状态快照，**不可变**（照 RelaySwitchState 的「单一不可变快照」纪律，
 * 杜绝 LazyVerticalGrid / 列表漏刷）。
 */
data class ScanUiState(
    /** 全部会话，按日期倒序（今日在前）。 */
    val sessions: List<ScanSession> = emptyList(),
    /** 全局已见值数量（全局去重用）。 */
    val seenCount: Int = 0,
)

/**
 * 快递扫码全局状态中心。
 *
 * 状态写入发生在 IO/分析器线程，Compose snapshot 保证线程安全通知 UI；
 * UI 唯一观察点 = [state]。
 */
object ScanState {

    private var _state by mutableStateOf(ScanUiState())

    val state: ScanUiState get() = _state

    /** 统一写入口：产出全新快照对象。 */
    fun replace(sessions: List<ScanSession>, seenCount: Int) {
        // v0.3.022 加固：排序比较器若命中 date 为 null 的反序列化残留会话会 NPE，而 replace
        // 由 publish() 在 UI 主线程调用 → 直接崩溃。改用 key（id ?: date，key 本身可空故
        // `?: ""` 不会被编译器优化掉）比较 + runCatching 双重兜底，排序失败保留原序、绝不崩。
        val ordered = runCatching {
            sessions.sortedWith(
                compareByDescending<ScanSession> { it.key ?: "" }.thenByDescending { it.createdAt }
            )
        }.getOrDefault(sessions)
        _state = ScanUiState(
            sessions = ordered,
            seenCount = seenCount,
        )
    }
}
