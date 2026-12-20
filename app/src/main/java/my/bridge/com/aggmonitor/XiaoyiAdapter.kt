package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private const val TAG = "聚合监控"

/**
 * 小翼管家平台适配器（移植自参考项目 scripts/xiaoyi_test/xiaoyi_api.py、
 * vpaas_client.py 与 client/platforms/xiaoyi_adapter.py）。
 *
 * 登录：通道 B 手机号明文直换 accessToken（phoneToToken，绕过 tyCode）；
 * 设备：通道 B 加密信封（AES-128-ECB 零填充 + RSA-PKCS1 + HMAC-SHA256）调用
 *       deviceIndexList / getDeviceInfo；
 * 告警：ehome vpaas 自签网关（AES-CBC params + HMAC-SHA256）按天拉取
 *       getAlarmMessageListByAbility（imageUrl 依赖云存储，免费原则不接）；
 * 实时观看：路线 B 纯协议 ICE/TURN 直拉（XiaoyiLive.kt：自签注册→6213→TURN→6422/6424→ICE→5010 解密→本地 MPEG-TS）。
 */
class XiaoyiAdapter : AggAdapter {

    override val platform: AggPlatform = AggPlatform.XIAOYI

    @Volatile
    override var state: AggAccountState = AggAccountState.NONE

    @Volatile
    override var message: String = "未登录"

    @Volatile
    private var tyToken: String = ""

    @Volatile
    private var phone: String = ""

    private val lock = Any()

    /** 读取已保存手机号。 */
    override fun savedUsername(context: Context): String =
        AggPrefs.loadCred(context, platform)["username"].orEmpty()

    /** 账号密码登录：保存凭据并用手机号换 accessToken（密码保存用于预填与凭据完整）。 */
    override fun login(context: Context, usernameIn: String, password: String, remember: Boolean) {
        if (usernameIn.isBlank() || password.isBlank()) {
            throw IllegalStateException("请输入小翼管家账号和密码")
        }
        val cred = linkedMapOf("username" to usernameIn)
        if (remember && password.isNotEmpty()) cred["password"] = password
        AggPrefs.saveCred(context, platform, cred)
        try {
            val token = phoneToToken(usernameIn)
            synchronized(lock) {
                phone = usernameIn
                tyToken = token
            }
            val updated = AggPrefs.loadCred(context, platform).toMutableMap()
            updated["tyToken"] = token
            AggPrefs.saveCred(context, platform, updated)
            // 账号密码登录成功：顺手用 189 账密链路刷新 ehomeToken（失败则走自动续期/静态兜底）
            val gotEhome = runCatching {
                XiaoyiAuth.loginWithPasswordAndSave(context, usernameIn, password)
            }.getOrDefault(false)
            if (!gotEhome) {
                runCatching { XiaoyiAuth.ensureToken(context) }
                    .onFailure { DiagLog.w(TAG, "[小翼认证] 登录后获取 ehomeToken 失败：${it.message}") }
            }
            DiagLog.i(
                TAG,
                "[小翼认证] 登录后 ehomeToken=${if (XiaoyiAuth.currentToken(context).isNotBlank()) "就绪" else "缺失"} " +
                    "到期=${XiaoyiAuth.expireAt(context)}（账密直登=${if (gotEhome) "成功" else "失败"}）",
            )
            state = AggAccountState.ONLINE
            message = "在线"
            DiagLog.i(TAG, "[小翼管家] 登录成功：${AggPrefs.maskedUser(usernameIn)}")
        } catch (e: Exception) {
            state = AggAccountState.ERROR
            message = e.message ?: "登录失败"
            DiagLog.w(TAG, "[小翼管家] 登录失败：${e.message}")
            throw e
        }
    }

    /** 静默自动登录：账号密码齐全时重新 phoneToToken（小翼管家同样按账号密码登录）。 */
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
            val token = phoneToToken(user)
            synchronized(lock) {
                phone = user
                tyToken = token
            }
            val updated = AggPrefs.loadCred(context, platform).toMutableMap()
            updated["tyToken"] = token
            AggPrefs.saveCred(context, platform, updated)
            // 自动登录时检查/续期 ehomeToken（临期不足 3 天才触发网络刷新）
            runCatching { XiaoyiAuth.ensureToken(context) }
                .onFailure { DiagLog.w(TAG, "[小翼认证] 自动登录后获取 ehomeToken 失败：${it.message}") }
            state = AggAccountState.ONLINE
            message = "在线"
            true
        } catch (e: Exception) {
            state = AggAccountState.OFFLINE
            message = "登录态失效：${e.message ?: "未知错误"}"
            DiagLog.w(TAG, "[小翼管家] 自动登录失败：${e.message}")
            false
        }
    }

    /** 退出登录：清内存 token（保留账号名与缓存 token 供下次快登）。 */
    override fun logout(context: Context) {
        XiaoyiLiveManager.stop()
        synchronized(lock) {
            tyToken = ""
            phone = ""
        }
        state = AggAccountState.NONE
        message = "未登录"
    }

    /** 小翼管家支持实时观看（纯协议 ICE/TURN 直拉）。 */
    override val supportsLive: Boolean = true

    /** 获取直播播放源：启动自建小翼会话并返回本地 MPEG-TS URL。 */
    override fun liveSource(context: Context, device: AggDevice): AggLiveSource? {
        DiagLog.i(TAG, "[小翼管家] 启动实时观看：${device.name}（SN=${device.deviceId}）")
        val url = XiaoyiLiveManager.start(context, device)
        DiagLog.i(TAG, "[小翼管家] 本地直播地址已就绪：$url")
        return AggLiveSource(AggLiveKind.MPEG_TS, url)
    }

    /** 停止小翼直播会话。 */
    override fun stopLive(deviceId: String) {
        DiagLog.i(TAG, "[小翼管家] 请求停止直播会话：$deviceId")
        XiaoyiLiveManager.stop()
    }

    /** 小翼管家支持直播录像（本地 TS 字节旁路写文件，收尾转 MP4）。 */
    override fun supportsRecord(device: AggDevice): Boolean = true

    /** 开始小翼录像：生成路径并在当前直播会话上开启旁路录像。 */
    override fun startRecord(context: Context, device: AggDevice): String? {
        val path = LiveRecorder.newPath(context, device)
        return if (XiaoyiLiveManager.startRecord(path)) path else null
    }

    /** 结束小翼录像：停止旁路录像并收尾发布到设置页所选目录。 */
    override fun stopRecord(context: Context, deviceId: String): String? {
        val raw = XiaoyiLiveManager.stopRecord() ?: return null
        return LiveRecorder.finalizeAndPublish(context, raw)
    }

    /** 小翼支持云台控制（参考端 3428 协议已定案，本轮 Android 移植）。 */
    override fun supportsPtz(context: Context, device: AggDevice): Boolean = true

    /** 发送小翼云台方向命令（3428 加密帧，复用直播会话 TURN 通道）。 */
    override fun sendPtz(deviceId: String, h: Int, v: Int): Boolean {
        val ok = XiaoyiLiveManager.sendPtz(deviceId, h, v)
        DiagLog.i(TAG, "[小翼管家] 云台命令（$deviceId）：h=$h v=$v 结果=$ok")
        return ok
    }

    /** 内部：确保有可用 accessToken（没有则按保存手机号重取）。 */
    private fun ensureToken(context: Context): String {
        synchronized(lock) { tyToken }.takeIf { it.isNotBlank() }?.let { return it }
        val user = savedUsername(context).ifBlank { throw IllegalStateException("小翼管家未配置账号") }
        val token = phoneToToken(user)
        synchronized(lock) {
            phone = user
            tyToken = token
        }
        val updated = AggPrefs.loadCred(context, platform).toMutableMap()
        updated["tyToken"] = token
        AggPrefs.saveCred(context, platform, updated)
        return token
    }

    /** 通道 B 明文 phoneToToken：手机号直换 accessToken。 */
    private fun phoneToToken(user: String): String {
        DiagLog.i(TAG, "[小翼管家] phoneToToken 开始：${AggPrefs.maskedUser(user)}")
        val headers = linkedMapOf(
            "X-SL-AppKey" to APP_KEY_B,
            "X-Secrect-Code" to SECRET_CODE_B,
            "X-ClientType" to "1",
            "reqId" to UUID.randomUUID().toString().uppercase(),
            "User-Agent" to UA_B,
            "Accept" to "application/json, text/plain, */*",
            "Content-Type" to "application/json",
            "Origin" to BASE_URL,
            "Referer" to "$BASE_URL/",
        )
        val text = AggHttp.postBody(
            "$BASE_URL/open/auth/phoneToToken",
            JSONObject().put("phone", user).toString(),
            headers = headers,
            httpClient = AggHttp.client,
        )
        val result = JSONObject(text)
        val token = result.optJSONObject("data")?.optString("accessToken").orEmpty()
        if (result.optInt("code", -1) != CODE_OK || token.isBlank()) {
            DiagLog.w(TAG, "[小翼管家] phoneToToken 失败：code=${result.optInt("code", -1)} msg=${result.optString("msg")}")
            throw IllegalStateException("小翼 phoneToToken 失败：${result.optString("msg").ifBlank { result.optString("code") }}")
        }
        DiagLog.i(TAG, "[小翼管家] phoneToToken 成功（token 长度=${token.length}）")
        return token
    }

    /** 通道 B 加密信封请求（AES-128-ECB 零填充 + RSA-PKCS1 + HMAC-SHA256）。 */
    private fun requestB(context: Context, path: String, params: Map<String, Any?>): JSONObject {
        val token = ensureToken(context)
        val h = AggCrypto.randomString(16, "0123456789ABCDEF")
        val paramsJson = compactJson(params)
        val paramsHex = AggCrypto.aesEcbZeroHex(paramsJson, h)
        val h5encKey = AggCrypto.hex(AggCrypto.rsaPkcs1Encrypt(C0_PUBKEY_B64, h))
        val action = path.trimEnd('/').substringAfterLast('/')
        val nonce = AggCrypto.randomString(16, "0123456789ABCDEF")
        val ts = System.currentTimeMillis()
        val m = token + action + APP_ID_B.toString() + h5encKey + H5KEY_ID + nonce + paramsHex + ts + VERSION
        val signature = AggCrypto.hmacSha256Hex(h, m)
        val body = JSONObject().apply {
            put("accessToken", token)
            put("action", action)
            put("appId", APP_ID_B)
            put("h5encKey", h5encKey)
            put("h5keyId", H5KEY_ID)
            put("nonce", nonce)
            put("params", paramsHex)
            put("timestamp", ts)
            put("version", VERSION)
            put("signature", signature)
        }.toString()
        val headers = linkedMapOf(
            "Accept" to "application/json, text/plain, */*",
            "Content-Type" to "application/json;charset=UTF-8",
            "Origin" to BASE_URL,
            "Referer" to "$BASE_URL/",
            "X-SL-AppKey" to APP_KEY_B,
            "X-Secrect-Code" to SECRET_CODE_B,
            "X-ClientType" to "1",
            "X-AccessToken" to token.ifBlank { "null" },
            "reqId" to UUID.randomUUID().toString().uppercase(),
            "User-Agent" to UA_B,
        )
        val text = AggHttp.postBody("$BASE_URL$path", body, headers, AggHttp.client)
        val json = JSONObject(text)
        DiagLog.i(TAG, "[小翼管家] 通道B $path -> code=${json.optInt("code", -1)} msg=${json.optString("msg")}")
        return json
    }

    /** 极简紧凑 JSON（保证字段顺序与分隔符与 Python json.dumps(separators=(',', ':')) 一致）。 */
    private fun compactJson(value: Any?): String = when (value) {
        null -> "null"
        is String -> JSONObject.quote(value)
        is Number, is Boolean -> value.toString()
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (k, v) ->
            JSONObject.quote(k.toString()) + ":" + compactJson(v)
        }
        is Iterable<*> -> value.joinToString(",", "[", "]") { compactJson(it) }
        else -> JSONObject.quote(value.toString())
    }

    /** 拉取设备列表（deviceIndexList + 逐台 getDeviceInfo 取昵称）。 */
    override fun listDevices(context: Context): List<AggDevice> {
        ensureToken(context)
        val idx = requestB(context, "/open/device/deviceIndexList", linkedMapOf("source" to "", "option" to 1))
        val items = idx.optJSONArray("data") ?: JSONArray()
        val out = mutableListOf<AggDevice>()
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i) ?: continue
            val sn = it.optString("deviceCode")
            if (sn.isBlank()) continue
            var name = it.optString("deviceName").ifBlank { sn }
            try {
                val di = requestB(context, "/open/device/getDeviceInfo", linkedMapOf("deviceSn" to sn))
                val nick = di.optJSONObject("data")?.optString("cameraNickname").orEmpty()
                if (nick.isNotBlank()) name = nick
            } catch (e: Exception) {
                DiagLog.w(TAG, "[小翼管家] getDeviceInfo 失败（$sn）：${e.message}")
            }
            out.add(
                AggDevice(
                    platform = platform,
                    deviceId = sn,
                    name = name,
                    online = it.optInt("deviceStatus", 0) == 1,
                    model = it.optString("materialKey"),
                )
            )
        }
        DiagLog.i(
            TAG,
            "[小翼管家] 设备列表 ${out.size} 台（在线 ${out.count { it.online }}）：" +
                out.joinToString("、") { "${it.name}(${it.deviceId})${if (it.online) "在线" else "离线"}" },
        )
        return out
    }

    /** vpaas 自签网关调用（AES-CBC params + HMAC-SHA256）。 */
    private fun vpaasCall(context: Context, method: String, data: Map<String, Any?>): JSONObject {
        val token = ensureToken(context)
        val dataJson = compactJson(data)
        val plain = "accessToken=$token&data=$dataJson"
        val params = AggCrypto.aesCbcPkcs7Hex(plain, VPAAS_SECRET, VPAAS_SECRET.copyOfRange(16, 32))
        val nonce = AggCrypto.randomString(16, "0123456789")
        val ts = (System.currentTimeMillis() / 1000).toString()
        val raw = "appKey" + VPAAS_APP_KEY + "clientType" + VPAAS_CLIENT_TYPE + "method" + method +
            "nonce" + nonce + "params" + params + "timestamp" + ts + "version" + VPAAS_VERSION
        val sig = AggCrypto.hmacSha256Hex(VPAAS_SECRET, raw)
        val body = "clientType=$VPAAS_CLIENT_TYPE&method=$method&signature=$sig" +
            "&appKey=$VPAAS_APP_KEY&params=$params&version=$VPAAS_VERSION&nonce=$nonce&timestamp=$ts"
        val path = VPAAS_PATHS[method] ?: "/gw/ehome/public/vpaas/gatewayUniCall"
        val text = AggHttp.postBody(
            VPAAS_BASE + path,
            body,
            headers = linkedMapOf(
                "Content-Type" to "application/x-www-form-urlencoded",
                "User-Agent" to "okhttp/3.12.2",
            ),
            httpClient = AggHttp.client,
        )
        return JSONObject(text.ifBlank { "{}" })
    }

    /**
     * 拉取小翼告警：按天从今天往回最多 7 天，锚点水位线增量过滤。
     *
     * 对齐参考项目 xiaoyi_adapter.alarm_messages：
     * - 每设备独立锚点 last_ts；只保留比水位线新的消息；
     * - 本天最早一条 <= 水位线即停（更早的天必已完整存储）；
     * - 每天有新增即时落库并回调 onDevice，完整拉取结束后更新锚点。
     */
    override fun fetchMessages(
        context: Context,
        devices: List<AggDevice>,
        anchor: (String) -> Pair<String, Long>?,
        onDevice: (String, List<AggMessage>) -> Unit,
        onlyDeviceId: String?,
    ): Int {
        ensureToken(context)
        var devs = devices
        if (devs.isEmpty()) {
            devs = try {
                listDevices(context)
            } catch (e: Exception) {
                DiagLog.w(TAG, "[小翼管家] 告警拉取：设备列表失败 ${e.message}")
                emptyList()
            }
        }
        if (!onlyDeviceId.isNullOrBlank()) {
            val found = devs.firstOrNull { it.deviceId == onlyDeviceId }
                ?: AggDevice(platform, onlyDeviceId, onlyDeviceId, true)
            devs = listOf(found)
        }
        if (devs.isEmpty()) return 0
        var totalAdded = 0
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val fullFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        for (dev in devs) {
            val last = anchor(dev.deviceId)
            val lastTs = last?.second ?: 0L
            val name = dev.name.ifBlank { dev.deviceId }
            var deviceTop: AggMessage? = null
            for (d in 0 until 7) {
                val day = today.minusDays(d.toLong())
                val dayStr = day.format(fmt)
                val js = try {
                    vpaasCall(
                        context, "getAlarmMessageListByAbility",
                        linkedMapOf(
                            "deviceCode" to dev.deviceId,
                            "date" to dayStr,
                            "alarmType" to "99",
                            "isSdk" to "3",
                            "deviceType" to 1,
                        ),
                    )
                } catch (e: Exception) {
                    DiagLog.w(TAG, "[小翼管家] 告警拉取异常（${dev.deviceId} $dayStr）：${e.message}")
                    continue
                }
                val rows = js.optJSONArray("DATA") ?: js.optJSONArray("data") ?: JSONArray()
                if (rows.length() == 0) continue
                val conv = mutableListOf<AggMessage>()
                var oldest = Long.MAX_VALUE
                for (i in 0 until rows.length()) {
                    val r = rows.optJSONObject(i) ?: continue
                    val tsMs = r.optLong("alarmTime", 0L)
                    if (tsMs <= 0) continue
                    val ts = tsMs / 1000
                    if (ts < oldest) oldest = ts
                    if (lastTs > 0 && ts <= lastTs) continue
                    val etype = r.opt("eventType")?.toString().orEmpty()
                    val tag = if (etype == "2") "motion" else "xiaoyi_$etype"
                    conv.add(
                        AggMessage(
                            platform = platform,
                            deviceId = dev.deviceId,
                            msgId = "xiaoyi_$tsMs",
                            startTs = ts,
                            startTime = java.time.Instant.ofEpochSecond(ts).atZone(zone).toLocalDateTime().format(fullFmt),
                            tag = tag,
                            tagName = r.optString("content").ifBlank { "告警" },
                            thumbnail = r.optString("coverUrl"),
                            nickname = name,
                            imagePath = r.optString("imageUrl"),
                            messageId = "xiaoyi_$tsMs",
                        )
                    )
                }
                if (conv.isNotEmpty()) {
                    val ordered = conv.sortedWith(compareByDescending<AggMessage> { it.startTs }.thenBy { it.msgId })
                    totalAdded += AggMessageStore.addItems(context, platform, dev.deviceId, ordered)
                    onDevice(dev.deviceId, ordered)
                    val top = ordered.first()
                    if (deviceTop == null || top.startTs > deviceTop!!.startTs) deviceTop = top
                }
                if (lastTs > 0 && oldest != Long.MAX_VALUE && oldest <= lastTs) break
            }
            val top = deviceTop
            if (top != null && (lastTs <= 0 || top.startTs >= lastTs)) {
                AggMessageStore.setLastComplete(context, platform, dev.deviceId, top.msgId, top.startTs)
                DiagLog.i(TAG, "[小翼管家] 锚点更新：设备=${dev.deviceId} msg=${top.msgId} ts=${top.startTs}")
            }
        }
        DiagLog.i(TAG, "[小翼管家] 告警拉取完成：新增 $totalAdded 条")
        return totalAdded
    }

    /** 媒体重签：按消息日期重查当天列表，回填最新 coverUrl/imageUrl 并更新存储。 */
    override fun refreshMessageMedia(context: Context, message: AggMessage): AggMessage? {
        val st = message.startTime
        val day = if (st.length >= 10) st.substring(0, 10) else ""
        val did = message.deviceId
        if (day.isBlank() || did.isBlank()) return null
        return try {
            ensureToken(context)
            val js = vpaasCall(
                context, "getAlarmMessageListByAbility",
                linkedMapOf(
                    "deviceCode" to did,
                    "date" to day,
                    "alarmType" to "99",
                    "isSdk" to "3",
                    "deviceType" to 1,
                ),
            )
            val rows = js.optJSONArray("DATA") ?: js.optJSONArray("data") ?: JSONArray()
            var found: AggMessage? = null
            for (i in 0 until rows.length()) {
                val r = rows.optJSONObject(i) ?: continue
                val tsMs = r.optLong("alarmTime", 0L)
                if ("xiaoyi_$tsMs" != message.msgId) continue
                val freshThumb = r.optString("coverUrl")
                val freshPath = r.optString("imageUrl")
                if (freshThumb.isBlank() && freshPath.isBlank()) break
                AggMessageStore.updateItem(
                    context, platform, did, message.msgId,
                    mapOf("thumbnail" to freshThumb, "image_path" to freshPath),
                )
                found = message.copy(thumbnail = freshThumb, imagePath = freshPath)
                break
            }
            found
        } catch (e: Exception) {
            DiagLog.w(TAG, "[小翼管家] 媒体重查失败：${message.msgId} ${e.message}")
            null
        }
    }

    companion object {
        private const val BASE_URL = "https://vnet-ai-aibp.ctseelink.cn"
        private const val APP_KEY_B = "9aa18268ed1fff24"
        private const val SECRET_CODE_B =
            "1C1B57B222D05DFD91D17456906D62955552347FCF63A0A5C3C213F97FFE48A1"
        private const val APP_ID_B = 8236451150L
        private const val H5KEY_ID = "100"
        private const val VERSION = "v1.0"
        private const val CODE_OK = 100000

        private const val C0_PUBKEY_B64 =
            "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDRAN2K2UdZIXxNcpgT+P/ik8fS2tqA4h+aVF/23DGVos7p12QYpjh4g" +
                "Gr6DQmo1kTY9Yi8xJI6447YHgsuipv91SgwLP8vsCBOSXljeK4iLH0hitSEgkwEakCwdA3FS11cacWRNjW5T4S5QZ0H4c" +
                "Jy7WGwAssPsbqfNW7rheNGAwIDAQAB"

        private const val UA_B =
            "Mozilla/5.0 (Linux; Android 14; 25102RKBEC Build/UQ1A.240205.11251443; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/146.0.7680.119 " +
                "Mobile Safari/537.36 esmarthome/6.13.1 Android/34 clientId/esmarthome " +
                "clientModel/25102RKBEC clientChannelId/com.yueme.itv proVersion/1.0.0 H5APP/1.0.0"

        private const val VPAAS_BASE = "https://ehome.21cn.com"
        private const val VPAAS_APP_KEY = "xy_guanjia"
        private const val VPAAS_CLIENT_TYPE = "1005"
        private const val VPAAS_VERSION = "1.0"
        private val VPAAS_SECRET = "aa689479bcc510ebb46037aa0cb34b53".toByteArray(Charsets.UTF_8)

        private val VPAAS_PATHS = mapOf(
            "gatewayUniCall" to "/gw/ehome/public/vpaas/gatewayUniCall",
            "getAlarmMessageListByAbility" to "/app2/ehome/device/alarmMessage/getAlarmMessageListByAbility",
            "e_getAlarmMessageTypeByDeviceCode" to "/app2/ehome/device/alarmMessage/e_getAlarmMessageTypeByDeviceCode",
            "e_getDeviceList" to "/app2/ehome/device/e_getDeviceList",
            "e_getFileList" to "/app2/ehome/device/alarmMessage/e_getFileList",
        )
    }
}
