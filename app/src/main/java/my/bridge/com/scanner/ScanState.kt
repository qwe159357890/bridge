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
        // 排序规则：按会话创建日期 date（yyyy-MM-dd）倒序（今日在前），同日多条再按 createdAt
        // （创建时刻 epoch ms）倒序。date 经 ScanStore.ensureLoaded 逐条 sanitize 已保证非 null
        // 非空（null 会话丢弃、空串兜底 todayKey），故可直接比较；runCatching 仍作最终兜底，
        // 排序失败保留原序、绝不崩。
        // ★ v0.3.023 曾误用 key（id ?: date）作主键：v0.3.021 起 id 是全局 UUID 随机串，
        //   按 UUID 倒序 = 乱序，破坏「今日在前」。v0.3.024 改回 date。
        val ordered = runCatching {
            sessions.sortedWith(
                compareByDescending<ScanSession> { it.date }.thenByDescending { it.createdAt }
            )
        }.getOrDefault(sessions)
        _state = ScanUiState(
            sessions = ordered,
            seenCount = seenCount,
        )
    }
}
