package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject

private const val TAG = "聚合监控"

/**
 * 千里眼平台适配器（移植自参考项目 client/platforms/qly_adapter.py）。
 *
 * 凭据：agg_monitor_prefs 的 cred_qly（username / password / device_tokens / device_product_keys）；
 * 登录态：账密双登会话（无长期 token，失效即重登）；
 * 设备：device-list 接口，显示名退化为「型号·SN 尾号」（参考项目定案：Web API 无用户别名），
 *   解析 playParams 的 token / productKey / videoPlatform，并对缓存离线设备调官方在线状态同步；
 * 取流：vnsp 栈（videoPlatform=20）走 vnplayer BFF live/url urlType=3 → relay RTSP；
 *   closeli 栈（videoPlatform=10，如 IPC-CMCC-E437）走 WSS + 自定义 FLV 转本地 MPEG-TS；
 * 对讲：vnsp 走独立 WSS mini-FLV G.711A；closeli 复用直播 WS 发 PCM16LE；
 * 回放：vnsp 走 record/list + record/address/time + WSS cflv；closeli 走 [100] 时间轴 + 回放 WS；
 * 录像：closeli 旁路直播流写 TS；vnsp 另取 urlType=6 WSS 直播流写 TS（收尾尝试转 MP4）；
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
        QlyVnspRecorderManager.stopAll()
        QlyCloseliLiveManager.stopAll()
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

    /** 拉取设备列表，并把 deviceToken / productKey 映射写回凭据（供取址/对讲/回放兜底）。 */
    override fun listDevices(context: Context): List<AggDevice> {
        val c = ensureClient(context)
        var rows = c.deviceList()
        // 千里眼 device-list 的 onlineStatus 是服务端缓存值（E437 实测在线却返回 0），
        // 对齐官方客户端：对缓存显示离线的设备先调 online/status/sync 刷新，再重取一次列表
        val stale = rows.filter { !it.online }.map { it.deviceId }
        if (stale.isNotEmpty()) {
            var synced = false
            for (sn in stale) {
                runCatching { c.syncOnlineStatus(sn) }
                    .onSuccess { synced = true }
                    .onFailure { DiagLog.w(TAG, "[千里眼] 刷新设备在线状态失败 $sn：${it.message}") }
            }
            if (synced) {
                DiagLog.i(TAG, "[千里眼] 已触发在线状态同步（${stale.size} 台），重新拉取设备列表")
                rows = c.deviceList()
            }
        }
        val tokens = rows.filter { it.deviceToken.isNotBlank() }
            .associate { it.deviceId to it.deviceToken }
        val productKeys = rows.filter { it.productKey.isNotBlank() }
            .associate { it.deviceId to it.productKey }
        if (tokens.isNotEmpty() || productKeys.isNotEmpty()) {
            val old = AggPrefs.loadCred(context, platform).toMutableMap()
            if (tokens.isNotEmpty()) old["device_tokens"] = JSONObject(tokens as Map<*, *>).toString()
            if (productKeys.isNotEmpty()) {
                old["device_product_keys"] = JSONObject(productKeys as Map<*, *>).toString()
            }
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
                videoPlatform = row.videoPlatform,
                productKey = row.productKey,
            )
        }
        DiagLog.i(
            TAG,
            "[千里眼] 设备列表 ${out.size} 台（closeli ${out.count { it.videoPlatform == 10 }} 台，vnsp ${out.count { it.videoPlatform != 10 }} 台）",
        )
        return out
    }

    /** 解析设备 token（优先设备对象，缺失回退凭据 device_tokens 映射）。 */
    private fun resolveToken(context: Context, device: AggDevice): String {
        if (device.deviceToken.isNotBlank()) return device.deviceToken
        val raw = AggPrefs.loadCred(context, platform)["device_tokens"].orEmpty()
        return runCatching { JSONObject(raw).optString(device.deviceId) }.getOrDefault("")
    }

    /** 解析 closeli 设备 productKey（优先设备对象，缺失回退凭据 device_product_keys 映射）。 */
    private fun resolveProductKey(context: Context, device: AggDevice): String {
        if (device.productKey.isNotBlank()) return device.productKey
        val raw = AggPrefs.loadCred(context, platform)["device_product_keys"].orEmpty()
        return runCatching { JSONObject(raw).optString(device.deviceId) }.getOrDefault("")
    }

    /** 千里眼支持实时观看（vnsp 走 relay RTSP；closeli 走 WSS + 自定义 FLV 转本地 TS）。 */
    override val supportsLive: Boolean = true

    /** 取直播源：closeli 栈返回本地 TS 地址，vnsp 栈返回 relay RTSP 地址。 */
    override fun liveSource(context: Context, device: AggDevice): AggLiveSource? {
        if (device.videoPlatform == 10) {
            val token = resolveToken(context, device)
            val pk = resolveProductKey(context, device)
            if (token.isBlank()) throw QlyClient.QlyException("设备 token 缺失，请刷新设备列表")
            if (pk.isBlank()) throw QlyClient.QlyException("设备 productKey 缺失，请刷新设备列表")
            DiagLog.i(TAG, "[千里眼] closeli 直播取址：${device.name}（SN=${device.deviceId}）")
            val url = QlyCloseliLiveManager.start(context, device, token, pk)
            return AggLiveSource(AggLiveKind.MPEG_TS, url)
        }
        return liveUrl(context, device)?.let { AggLiveSource(AggLiveKind.RTSP, it) }
    }

    /** 停止直播会话（closeli 需要关闭 WebSocket 与本地 TS 服务）。 */
    override fun stopLive(deviceId: String) {
        QlyCloseliLiveManager.stop(deviceId)
    }

    /** 千里眼双协议栈均支持直播录像（closeli 旁路直播流；vnsp 另取 WSS 直播流）。 */
    override fun supportsRecord(device: AggDevice): Boolean = true

    /** 开始直播录像：closeli 复用直播会话旁路写 TS，vnsp 另起 WSS cflv 拉流写 TS。 */
    override fun startRecord(context: Context, device: AggDevice): String? {
        if (device.videoPlatform == 10) {
            val path = LiveRecorder.newPath(context, device)
            return if (QlyCloseliLiveManager.startRecord(device.deviceId, path)) path else null
        }
        val token = resolveToken(context, device)
        if (token.isBlank()) throw QlyClient.QlyException("设备 token 缺失，请刷新设备列表")
        return QlyVnspRecorderManager.start(context, device, token)
    }

    /** 结束直播录像，发布到设置页所选目录并返回最终文件路径（未在录像返回 null）。 */
    override fun stopRecord(context: Context, deviceId: String): String? {
        QlyCloseliLiveManager.stopRecord(deviceId)?.let { return MediaStorage.publishRecord(context, it) }
        QlyVnspRecorderManager.stop(deviceId)?.let { return MediaStorage.publishRecord(context, it) }
        return null
    }

    /** 千里眼支持云对讲（vnsp WSS mini-FLV G.711A / closeli 直播 WS PCM16LE，对齐参考端）。 */
    override fun supportsTalk(context: Context, device: AggDevice): Boolean = true

    /** 开始千里眼云对讲：按协议栈分流（closeli 复用直播 WS，vnsp 走独立 WSS 长链）。 */
    override fun startTalk(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        DiagLog.i(TAG, "[千里眼] 请求开始云对讲：${device.name}（SN=${device.deviceId}，协议栈=${device.videoPlatform}）")
        if (device.videoPlatform == 10) {
            return QlyCloseliLiveManager.startTalk(device.deviceId, onEvent, onLevel)
        }
        val token = resolveToken(context, device)
        if (token.isBlank()) {
            onEvent(false, "设备 token 缺失，请刷新设备列表")
            return false
        }
        return QlyTalkManager.start(context, device.deviceId, token, onEvent, onLevel)
    }

    /** 结束千里眼云对讲（closeli 结束直播 WS 上行，vnsp 关闭独立长链）。 */
    override fun stopTalk(deviceId: String) {
        DiagLog.i(TAG, "[千里眼] 请求结束云对讲：$deviceId")
        if (QlyCloseliLiveManager.stopTalk(deviceId)) return
        QlyTalkManager.stop()
    }

    /** 取设备直播地址（仅 vnsp 栈有 relay RTSP 地址；closeli 设备直接报错提示无 RTSP）。 */
    override fun liveUrl(context: Context, device: AggDevice): String? {
        DiagLog.i(TAG, "[千里眼] 取直播地址：${device.name}（SN=${device.deviceId}）")
        if (device.videoPlatform == 10) {
            throw QlyClient.QlyException("该设备为 closeli 协议栈，无 RTSP 地址")
        }
        val token = resolveToken(context, device)
        if (token.isBlank()) {
            DiagLog.w(TAG, "[千里眼] 设备 token 缺失，请刷新设备列表（SN=${device.deviceId}）")
            throw QlyClient.QlyException("设备 token 缺失，请刷新设备列表")
        }
        val c = ensureClient(context)
        return c.getRelayUrl(device.deviceId, token)
    }

    /** 查询设备指定时间范围的 SD 卡录像分段（按协议栈分流 vnsp / closeli）。 */
    fun listSdSegments(
        context: Context,
        device: AggDevice,
        startMs: Long,
        endMs: Long,
    ): List<QlyRecordSegment> {
        val token = resolveToken(context, device)
        if (token.isBlank()) throw QlyClient.QlyException("设备 token 缺失，请刷新设备列表")
        if (device.videoPlatform == 10) {
            val pk = resolveProductKey(context, device)
            if (pk.isBlank()) throw QlyClient.QlyException("设备 productKey 缺失，请刷新设备列表")
            return QlyCloseli.querySdSections(token, pk, device.deviceId, startMs, endMs, device.name)
        }
        val c = ensureClient(context)
        return c.listRecordSegments(device.deviceId, startMs, endMs, token)
    }

    /** 取 vnsp 栈设备的 SD 回放地址（record/address/time）。 */
    fun vnspPlaybackTarget(
        context: Context,
        device: AggDevice,
        startMs: Long,
        endMs: Long,
    ): QlyPlaybackTarget {
        val token = resolveToken(context, device)
        if (token.isBlank()) throw QlyClient.QlyException("设备 token 缺失，请刷新设备列表")
        val c = ensureClient(context)
        return c.getVnspPlaybackTarget(device.deviceId, startMs, endMs, token)
    }

    /** 构造 closeli 栈设备的 SD 回放 WebSocket 目标。 */
    fun closeliPlaybackTarget(
        context: Context,
        device: AggDevice,
        startMs: Long,
        endMs: Long,
    ): QlyCloseli.CloseliTarget {
        val token = resolveToken(context, device)
        val pk = resolveProductKey(context, device)
        if (token.isBlank()) throw QlyClient.QlyException("设备 token 缺失，请刷新设备列表")
        if (pk.isBlank()) throw QlyClient.QlyException("设备 productKey 缺失，请刷新设备列表")
        return QlyCloseli.buildPlaybackTarget(token, pk, device.deviceId, startMs, endMs, device.name)
    }
}
