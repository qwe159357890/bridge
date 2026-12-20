package my.bridge.com.aggmonitor

import android.content.Context
import java.io.File

/**
 * 聚合监控平台适配器协议（对齐参考项目 client/accounts.py 的 PlatformAdapter）。
 *
 * 实现约定：
 * - 阻塞网络方法由调用方统一切到 IO 线程执行；
 * - 状态字段 state/message 供 UI 快照读取，适配器内部负责维护；
 * - 告警拉取（fetchMessages）由适配器完成落库与锚点更新，并通过 onDevice 逐设备即时回调。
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

    /** 是否支持实时观看。 */
    val supportsLive: Boolean
        get() = false

    /** 取直播播放源（类型 + 地址；未支持返回 null；阻塞调用，需在 IO 线程执行）。 */
    fun liveSource(context: Context, device: AggDevice): AggLiveSource? = null

    /** 停止某设备的直播会话（GST 本地 TS 转发等有状态会话需释放资源；默认无操作）。 */
    fun stopLive(deviceId: String) {}

    /** 该设备是否支持直播录像（当前仅千里眼双协议栈）。 */
    fun supportsRecord(device: AggDevice): Boolean = false

    /**
     * 开始直播录像（阻塞调用，需在 IO 线程执行）。
     *
     * @return 录像文件路径；平台不支持或未成功开始返回 null（失败抛异常）
     */
    fun startRecord(context: Context, device: AggDevice): String? = null

    /**
     * 结束直播录像（幂等），并按设置页选择的目录发布文件。
     *
     * @param context 应用上下文
     * @param deviceId 设备 ID
     * @return 最终录像文件展示路径；未在录像返回 null
     */
    fun stopRecord(context: Context, deviceId: String): String? = null

    /** 该设备是否支持云对讲（默认不支持）。 */
    fun supportsTalk(context: Context, device: AggDevice): Boolean = false

    /**
     * 开始云对讲：采集本机麦克风，降噪后发送给摄像头播放。
     *
     * 状态经 onEvent 异步通知：成功 (true, "")；失败或结束 (false, 原因)。
     * 返回 false 表示本次请求未被受理（同时会通过 onEvent 给出原因）。
     */
    fun startTalk(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean = false

    /** 结束云对讲（幂等，默认无操作）。 */
    fun stopTalk(deviceId: String) {}

    /** 该设备是否支持云台控制（默认不支持）。 */
    fun supportsPtz(context: Context, device: AggDevice): Boolean = false

    /**
     * 发送云台方向命令（h>0 右 / h<0 左，v>0 上 / v<0 下，(0,0) 停止）。
     *
     * 语义与参考端 PtzPad 一致：按住期间由界面按平台节拍心跳重发，松手由适配器决定
     * 是否发送显式停止命令（乔安/小翼）或停发即自动停转（Wosee）。
     * 返回是否已受理（未连接直播会话或平台不支持返回 false）。
     */
    fun sendPtz(deviceId: String, h: Int, v: Int): Boolean = false

    /**
     * 拉取告警消息（阻塞调用，需在 IO 线程执行）。
     *
     * 适配器内部负责：逐页/逐天/逐台拉取 → 幂等落库（AggMessageStore.addItems）→
     * 每批有内容即回调 onDevice(platform, deviceId, batch) → 完整拉取自然结束后更新锚点
     * （AggMessageStore.setLastComplete）。
     *
     * @param context 应用上下文
     * @param devices 当前平台设备列表（平台可按自身需要改用消息体系设备 ID）
     * @param anchor 读取某设备完整拉取锚点 (msg_id, start_ts)；null 表示首次拉取
     * @param onDevice 每设备/每批拿到消息后的即时回调（在调用线程执行）
     * @param onlyDeviceId 指定只拉某台设备（消息页选中单设备筛选时传）
     * @return 本次实际新增落库的消息条数
     */
    fun fetchMessages(
        context: Context,
        devices: List<AggDevice>,
        anchor: (String) -> Pair<String, Long>?,
        onDevice: (String, List<AggMessage>) -> Unit,
        onlyDeviceId: String? = null,
    ): Int = 0

    /**
     * 按平台特殊逻辑取告警图片字节（乔安 AES-CTR 解密 / GST SD 回放截帧等）。
     *
     * 返回 null 表示平台无特殊逻辑或本次获取失败（直链平台由调用方按 URL 下载）。
     *
     * @param context 应用上下文
     * @param message 告警消息
     * @param big 是否取原图档（true=原图，false=列表缩略图）
     * @return JPEG 字节或 null
     */
    fun fetchMessageThumbnailBytes(context: Context, message: AggMessage, big: Boolean = false): ByteArray? = null

    /**
     * 媒体重签：签名过期时重查该消息，取新的图片直链并原位更新本地存储。
     *
     * @param context 应用上下文
     * @param message 告警消息
     * @return 更新后的消息；失败返回 null
     */
    fun refreshMessageMedia(context: Context, message: AggMessage): AggMessage? = null

    /** 清除平台级媒体负缓存（GST 缩略图等；手动重新下载前调用）。 */
    fun invalidateMessageThumbnail(context: Context, message: AggMessage) {}

    /** 判断某条消息是否可拉取事件录像（和家亲 GST 任意事件可尝试 SD 回放，老款需事件时段）。 */
    fun eventClipReady(message: AggMessage): Boolean = false

    /**
     * 拉取某条告警的事件录像到本地缓存文件（阻塞调用，需在 IO 线程执行）。
     *
     * @param context 应用上下文
     * @param message 告警消息
     * @param progress 进度回调 (已拉秒数, 需拉秒数)
     * @return (缓存文件或 null, 失败说明；成功为空串)
     */
    fun fetchEventClip(
        context: Context,
        message: AggMessage,
        progress: ((Double, Double) -> Unit)? = null,
    ): Pair<File?, String> = null to "该平台暂不支持事件录像"

    /**
     * 该平台消息体系设备列表 (deviceId, 显示原名)，供消息页设备筛选下拉（含暂无消息设备）。
     *
     * 默认直接取已缓存设备列表；Wosee等消息设备 ID 与普通设备 ID 不同的平台需覆写。
     */
    fun messageDevices(context: Context, devices: List<AggDevice>): List<Pair<String, String>> =
        devices.map { it.deviceId to it.name }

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
