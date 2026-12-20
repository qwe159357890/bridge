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
    WOSEE("wosee", "Wosee", Color(0xFF2F9BFF), true),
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
    /** 千里眼设备协议栈（playParams.videoPlatform：10=closeli，20=vnsp；其它平台为 0）。 */
    val videoPlatform: Int = 0,
    /** 千里眼 closeli 设备 productKey（playParams.productKey，其它平台为空）。 */
    val productKey: String = "",
)

/**
 * 统一告警消息模型（六平台共用同一结构，字段对齐参考项目消息页）。
 *
 * 除展示字段外保留各平台私有字段（message_id / _salt / _efile / v_start / v_end 等），
 * 落库时整体序列化为 JSON，保证媒体重签、解密与事件录像所需信息不丢失。
 */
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
    /** 原图直链（Wosee image_path / 大华 _0.jpg / 乔安同 thumbnail 等）。 */
    val imagePath: String = "",
    /** 媒体重签用消息 ID（大华 messageId / 小翼 message_id）。 */
    val messageId: String = "",
    /** 类型图标直链（可选）。 */
    val tagIcon: String = "",
    /** 通道名（大华 channelName）。 */
    val channel: String = "",
    /** 处理状态文字（大华 statusStr）。 */
    val statusStr: String = "",
    /** 乔安解密盐（devicePwd / p2pPwd，内部字段不展示）。 */
    val salt: String = "",
    /** 乔安 event_file 文件名（内部字段，判断 _enc 与取报警 Unix 秒）。 */
    val efile: String = "",
    /** 和家亲事件录像起止毫秒（老款来自告警条目，GST 来自事件起止）。 */
    val vStart: Long = 0L,
    val vEnd: Long = 0L,
) {

    /** 是否携带可尝试下载的图片线索（直链或平台特殊媒体）。 */
    val hasMediaHint: Boolean
        get() = thumbnail.isNotBlank() || imagePath.isNotBlank() ||
            (platform == AggPlatform.QIAOAN && (salt.isNotBlank() || efile.isNotBlank())) ||
            (platform == AggPlatform.HEJIAQIN && deviceId == GstCloud.GST_SN)

    /** 序列化为完整 JSON（字段名与参考项目消息字典保持一致，便于落库恢复）。 */
    fun toJson(): String = org.json.JSONObject().apply {
        put("platform", platform.id)
        put("device_id", deviceId)
        put("msg_id", msgId)
        put("start_ts", startTs)
        put("start_time", startTime)
        put("tag", tag)
        put("tag_name", tagName)
        put("thumbnail", thumbnail)
        put("nickname", nickname)
        put("image_path", imagePath)
        put("message_id", messageId)
        put("tag_icon", tagIcon)
        put("channel", channel)
        put("status_str", statusStr)
        put("_salt", salt)
        put("_efile", efile)
        put("v_start", vStart)
        put("v_end", vEnd)
    }.toString()

    companion object {
        /** 从落库 JSON 还原消息（解析失败返回 null，由调用方跳过坏行）。 */
        fun fromJson(
            platform: AggPlatform,
            deviceIdFallback: String,
            msgIdFallback: String,
            startTsFallback: Long,
            json: String,
        ): AggMessage? = runCatching {
            val o = org.json.JSONObject(json)
            AggMessage(
                platform = AggPlatform.fromId(o.optString("platform")) ?: platform,
                deviceId = o.optString("device_id").ifBlank { deviceIdFallback },
                msgId = o.optString("msg_id").ifBlank { msgIdFallback },
                startTs = o.optLong("start_ts", startTsFallback),
                startTime = o.optString("start_time"),
                tag = o.optString("tag"),
                tagName = o.optString("tag_name"),
                thumbnail = o.optString("thumbnail"),
                nickname = o.optString("nickname"),
                imagePath = o.optString("image_path"),
                messageId = o.optString("message_id"),
                tagIcon = o.optString("tag_icon"),
                channel = o.optString("channel"),
                statusStr = o.optString("status_str"),
                salt = o.optString("_salt"),
                efile = o.optString("_efile"),
                vStart = o.optLong("v_start", 0L),
                vEnd = o.optLong("v_end", 0L),
            )
        }.getOrNull()
    }
}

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
