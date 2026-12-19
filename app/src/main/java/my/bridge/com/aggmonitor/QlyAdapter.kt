package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject

private const val TAG = "聚合监控"

/**
 * 千里眼平台适配器（移植自参考项目 client/platforms/qly_adapter.py）。
 *
 * 凭据：agg_monitor_prefs 的 cred_qly（username / password / device_tokens）；
 * 登录态：账密双登会话（无长期 token，失效即重登）；
 * 设备：device-list 接口，显示名退化为「型号·SN 尾号」（参考项目定案：Web API 无用户别名）；
 * 取流：vnplayer BFF live/url（urlType=3）→ relay RTSP；
 * 告警：按免费原则不接入。
 */
class QlyAdapter : AggAdapter {

    override val platform: AggPlatform = AggPlatform.QLY

    @Volatile
    override var state: AggAccountState = AggAccountState.NONE

    @Volatile
    override var message: String = "未登录"

    /** 当前会话（null = 未登录/已退出）。 */
    @Volatile
    private var client: QlyClient? = null

    private val lock = Any()

    /** 读取已保存的登录账号（密码不参与展示）。 */
    override fun savedUsername(context: Context): String =
        AggPrefs.loadCred(context, platform)["username"].orEmpty()

    /** 账号密码登录：保存凭据并建立新会话（设备列表由 Store 随后拉取验证）。 */
    override fun login(context: Context, username: String, password: String, remember: Boolean) {
        val cred = linkedMapOf("username" to username)
        if (remember && password.isNotEmpty()) cred["password"] = password
        // 保留旧的 device_tokens 映射（登录成功后列表刷新会覆盖）
        AggPrefs.loadCred(context, platform)["device_tokens"]?.let { if (it.isNotBlank()) cred["device_tokens"] = it }
        AggPrefs.saveCred(context, platform, cred)
        try {
            val c = QlyClient().login(username, password)
            synchronized(lock) { client = c }
            state = AggAccountState.ONLINE
            message = "在线"
            DiagLog.i(TAG, "[千里眼] 登录成功：${AggPrefs.maskedUser(username)}")
        } catch (e: Exception) {
            synchronized(lock) { client = null }
            state = AggAccountState.ERROR
            message = e.message ?: "登录失败"
            throw e
        }
    }

    /** 用已保存凭据重新账密双登（无长期登录态，直接重登最快）。 */
    override fun autoLogin(context: Context): Boolean {
        val cred = AggPrefs.loadCred(context, platform)
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        if (user.isBlank() || pwd.isBlank()) {
            state = AggAccountState.NONE
            message = "未配置账号"
            return false
        }
        return try {
            val c = QlyClient().login(user, pwd)
            synchronized(lock) { client = c }
            state = AggAccountState.ONLINE
            message = "在线"
            true
        } catch (e: Exception) {
            synchronized(lock) { client = null }
            state = AggAccountState.OFFLINE
            message = "登录态失效：${e.message ?: "未知错误"}"
            DiagLog.w(TAG, "[千里眼] 自动登录失败：${e.message}")
            false
        }
    }

    /** 退出登录：丢弃会话（保留账号名与密码供下次自动登录，与参考实现一致）。 */
    override fun logout(context: Context) {
        QlyTalkManager.stop()
        synchronized(lock) { client = null }
        state = AggAccountState.NONE
        message = "未登录"
    }

    /** 内部：确保有可用会话（无则按保存凭据重登；无凭据直接报错）。 */
    private fun ensureClient(context: Context): QlyClient {
        synchronized(lock) { client }?.let { return it }
        val cred = AggPrefs.loadCred(context, platform)
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        if (user.isBlank() || pwd.isBlank()) throw QlyClient.QlyException("千里眼未配置账号密码")
        val c = QlyClient().login(user, pwd)
        synchronized(lock) {
            client = c
            state = AggAccountState.ONLINE
            message = "在线"
        }
        return c
    }

    /** 拉取设备列表，并把 deviceToken 映射写回凭据（供取址/对讲兜底）。 */
    override fun listDevices(context: Context): List<AggDevice> {
        val c = ensureClient(context)
        val rows = c.deviceList()
        val tokens = rows.filter { it.deviceToken.isNotBlank() }
            .associate { it.deviceId to it.deviceToken }
        if (tokens.isNotEmpty()) {
            val old = AggPrefs.loadCred(context, platform).toMutableMap()
            old["device_tokens"] = JSONObject(tokens as Map<*, *>).toString()
            AggPrefs.saveCred(context, platform, old)
        }
        val out = rows.map { row ->
            val name = if (row.model.isNotBlank()) {
                "${row.model}·${row.deviceId.takeLast(4)}"
            } else {
                row.deviceId
            }
            AggDevice(
                platform = platform,
                deviceId = row.deviceId,
                name = name,
                online = row.online,
                model = row.model,
                deviceToken = row.deviceToken,
            )
        }
        DiagLog.i(TAG, "[千里眼] 设备列表 ${out.size} 台")
        return out
    }

    /** 千里眼支持 relay RTSP 实时观看。 */
    override val supportsLive: Boolean = true

    /** 取直播源（RTSP）。 */
    override fun liveSource(context: Context, device: AggDevice): AggLiveSource? =
        liveUrl(context, device)?.let { AggLiveSource(AggLiveKind.RTSP, it) }

    /** 千里眼支持云对讲（vnsp WSS mini-FLV G.711A，对齐参考端）。 */
    override fun supportsTalk(context: Context, device: AggDevice): Boolean = true

    /** 开始千里眼云对讲：取设备 token 后启动 WSS 对讲会话。 */
    override fun startTalk(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        DiagLog.i(TAG, "[千里眼] 请求开始云对讲：${device.name}（SN=${device.deviceId}）")
        var token = device.deviceToken
        if (token.isBlank()) {
            val raw = AggPrefs.loadCred(context, platform)["device_tokens"].orEmpty()
            token = runCatching { JSONObject(raw).optString(device.deviceId) }.getOrDefault("")
        }
        if (token.isBlank()) {
            onEvent(false, "设备 token 缺失，请刷新设备列表")
            return false
        }
        return QlyTalkManager.start(context, device.deviceId, token, onEvent, onLevel)
    }

    /** 结束千里眼云对讲。 */
    override fun stopTalk(deviceId: String) {
        DiagLog.i(TAG, "[千里眼] 请求结束云对讲：$deviceId")
        QlyTalkManager.stop()
    }

    /** 取设备直播地址：优先用设备对象携带的 token，缺失时回退凭据里的 device_tokens 映射。 */
    override fun liveUrl(context: Context, device: AggDevice): String? {
        DiagLog.i(TAG, "[千里眼] 取直播地址：${device.name}（SN=${device.deviceId}）")
        var token = device.deviceToken
        if (token.isBlank()) {
            val raw = AggPrefs.loadCred(context, platform)["device_tokens"].orEmpty()
            token = runCatching { JSONObject(raw).optString(device.deviceId) }.getOrDefault("")
        }
        if (token.isBlank()) {
            DiagLog.w(TAG, "[千里眼] 设备 token 缺失，请刷新设备列表（SN=${device.deviceId}）")
            throw QlyClient.QlyException("设备 token 缺失，请刷新设备列表")
        }
        val c = ensureClient(context)
        return c.getRelayUrl(device.deviceId, token)
    }
}
