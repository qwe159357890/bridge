package my.bridge.com.aggmonitor

import androidx.compose.ui.graphics.Color

/**
 * 聚合监控支持的六个摄像头平台（顺序与参考项目 client/accounts.py 的 PLATFORMS 对齐）。
 *
 * 说明：
 * - id 与参考项目平台标识一致，用于凭据键、偏好键与日志；
 * - color 用于设备卡片/筛选芯片/账号面板的平台区分色（对齐参考项目 PLATFORM_COLORS）；
 * - hasAlarm 表示该平台是否有免费告警消息通道（千里眼按免费原则不接入告警）。
 */
enum class AggPlatform(
    val id: String,
    val label: String,
    val color: Color,
    val hasAlarm: Boolean,
) {
    WOSEE("wosee", "爱国者", Color(0xFF2F9BFF), true),
    DAHUA("dahua", "大华云联", Color(0xFFE8833A), true),
    XIAOYI("xiaoyi", "小翼管家", Color(0xFF34C77B), true),
    QIAOAN("qiaoan", "乔安智联", Color(0xFF8B6BF2), true),
    HEJIAQIN("hejiaqin", "和家亲", Color(0xFF00BCD4), true),
    QLY("qly", "千里眼", Color(0xFFE85A8A), false);

    companion object {
        /** 按平台标识取枚举（未知返回 null）。 */
        fun fromId(id: String): AggPlatform? = entries.firstOrNull { it.id == id }
    }
}

/** 平台账号状态（对齐参考项目 accounts.py 的四态）。 */
enum class AggAccountState {
    /** 未配置或未登录。 */
    NONE,

    /** 登录态有效。 */
    ONLINE,

    /** 有凭据但登录态失效。 */
    OFFLINE,

    /** 登录/拉取出错。 */
    ERROR,
}

/** 平台账号状态快照（供账号面板与设备分组抬头展示）。 */
data class AggAccountSnapshot(
    val platform: AggPlatform,
    val state: AggAccountState = AggAccountState.NONE,
    val message: String = "未登录",
    val username: String = "",
)

/** 聚合监控统一设备模型（各平台适配器输出同一结构，UI 无需感知平台差异）。 */
data class AggDevice(
    val platform: AggPlatform,
    val deviceId: String,
    val name: String,
    val online: Boolean,
    val model: String = "",
    val deviceToken: String = "",
    /** 最后离线时间（"MM-dd HH:mm"，无该字段的平台为空串）。 */
    val offlineTime: String = "",
    /** 乔安 P2P 密码（仅乔安使用，其它平台为空）。 */
    val p2pPwd: String = "",
    /** 乔安 P2P 类型：0=TUTK 老款，1=OVT/JaRTC 新款。 */
    val p2pType: Int = 0,
)

/** 统一告警消息模型（六平台共用同一结构，字段对齐参考项目消息页）。 */
data class AggMessage(
    val platform: AggPlatform,
    val deviceId: String,
    val msgId: String,
    val startTs: Long,
    val startTime: String,
    val tag: String,
    val tagName: String,
    val thumbnail: String = "",
    val nickname: String = "",
)

/** 直播播放类型。 */
enum class AggLiveKind {
    /** 云 relay RTSP（千里眼等）。 */
    RTSP,

    /** HTTP MPEG-TS 流（和家亲等）。 */
    MPEG_TS,
}

/** 平台适配器返回的直播播放源。 */
data class AggLiveSource(
    val kind: AggLiveKind,
    val url: String,
)
