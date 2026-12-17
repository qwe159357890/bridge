package my.bridge.com.aggmonitor

import android.content.Context

/**
 * 聚合监控平台适配器协议（对齐参考项目 client/accounts.py 的 PlatformAdapter）。
 *
 * 实现约定：
 * - 阻塞网络方法由调用方（AggMonitorStore）统一切到 IO 线程执行；
 * - 状态字段 state/message 供 UI 快照读取，适配器内部负责维护。
 */
interface AggAdapter {

    /** 平台标识。 */
    val platform: AggPlatform

    /** 是否为尚未接入的占位适配器（UI 显示「待接入」并禁用登录）。 */
    val isPlaceholder: Boolean
        get() = false

    /** 当前账号状态。 */
    var state: AggAccountState

    /** 当前状态文字（在线/未配置账号/登录态失效原因等）。 */
    var message: String

    /** 读取已保存的账号名（用于脱敏展示与登录框预填）。 */
    fun savedUsername(context: Context): String

    /** 账号密码登录（阻塞调用，失败抛异常）。 */
    fun login(context: Context, username: String, password: String, remember: Boolean)

    /** 用已保存凭据静默自动登录（阻塞调用，返回是否登录成功）。 */
    fun autoLogin(context: Context): Boolean

    /** 退出登录（清除登录态）。 */
    fun logout(context: Context)

    /** 拉取当前账号下设备列表（阻塞调用，失败抛异常）。 */
    fun listDevices(context: Context): List<AggDevice>

    /** 取某设备实时播放地址（阻塞调用；平台未实现时返回 null）。 */
    fun liveUrl(context: Context, device: AggDevice): String? = null

    /** 是否支持实时观看（P1 起：千里眼；后续阶段逐平台接入）。 */
    val supportsLive: Boolean
        get() = false

    /** 取直播播放源（类型 + 地址；未支持返回 null；阻塞调用，需在 IO 线程执行）。 */
    fun liveSource(context: Context, device: AggDevice): AggLiveSource? = null

    /** 停止某设备的直播会话（GST 本地 TS 转发等有状态会话需释放资源；默认无操作）。 */
    fun stopLive(deviceId: String) {}

    /**
     * 拉取/生成某条告警的缩略图字节（平台特殊逻辑，如 GST 需走 SD 回放截帧）。
     *
     * 返回 null 表示该平台无特殊逻辑，UI 沿用消息里的 thumbnail URL 下载。
     */
    fun fetchMessageThumbnail(context: Context, message: AggMessage): ByteArray? = null

    /**
     * 拉取告警消息（阻塞调用，需在 IO 线程执行）。
     *
     * @param devices 当前平台设备列表（平台可按自身需要改用消息体系设备 ID）
     * @param sinceTs 按设备 ID 返回增量水位线（秒级时间戳）
     * @return 本次拉取到的消息（可包含与本地重复的条目，由存储层幂等去重）
     */
    fun fetchMessages(
        context: Context,
        devices: List<AggDevice>,
        sinceTs: (String) -> Long,
    ): List<AggMessage> = emptyList()

    /** 生成供 UI 展示的账号状态快照（无网络请求）。 */
    fun snapshot(context: Context): AggAccountSnapshot = AggAccountSnapshot(
        platform = platform,
        state = state,
        message = message,
        username = AggPrefs.maskedUser(savedUsername(context)),
    )
}

/**
 * 占位适配器：用于尚未接入的阶段平台。
 *
 * 不做任何网络请求，账号面板显示「后续阶段接入」并禁用登录。
 */
class PlaceholderAdapter(override val platform: AggPlatform) : AggAdapter {

    override val isPlaceholder: Boolean = true

    override var state: AggAccountState = AggAccountState.NONE

    override var message: String = "待接入"

    /** 占位平台无已保存账号。 */
    override fun savedUsername(context: Context): String = ""

    /** 占位平台不支持登录。 */
    override fun login(context: Context, username: String, password: String, remember: Boolean) {
        throw IllegalStateException("${platform.label} 平台将在后续阶段接入")
    }

    /** 占位平台永远不在线。 */
    override fun autoLogin(context: Context): Boolean = false

    /** 占位平台仅重置状态文字。 */
    override fun logout(context: Context) {
        state = AggAccountState.NONE
        message = "待接入"
    }

    /** 占位平台没有设备。 */
    override fun listDevices(context: Context): List<AggDevice> = emptyList()
}
