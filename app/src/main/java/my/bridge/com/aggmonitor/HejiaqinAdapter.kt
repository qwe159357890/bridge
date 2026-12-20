package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneId
import java.util.TreeMap
import java.util.concurrent.TimeUnit

private const val TAG = "聚合监控"

/**
 * 和家亲平台适配器（移植自参考项目 scripts/hejiaqin_test/pc_full_chain.py、
 * client/hejiaqin/cloud.py、client/platforms/hejiaqin_adapter.py）。
 *
 * 登录链：passwdLogin（JSESSIONID）→ loginByHJQToken（video token，3 天）→
 *         按设备 getCameraRegionInfo（vss HMAC 签名，24h JWT）→ accessxy getLiveAddress（TS 券）。
 * 设备：andlink loginByKey → devices，desc 为设备名、connected 为真实在线状态。
 * 告警：/alarm/alarms/getAlarmList（按天索引，逐日拉取，worthcloud MD5 签名）。
 * 直播：HTTP MPEG-TS 流（ExoPlayer 渐进式播放）。
 *
 * 参考实现中这些云接口均关闭证书校验（verify=False），本适配器使用信任全部证书的客户端。
 */
class HejiaqinAdapter : AggAdapter {

    override val platform: AggPlatform = AggPlatform.HEJIAQIN

    @Volatile
    override var state: AggAccountState = AggAccountState.NONE

    @Volatile
    override var message: String = "未登录"

    @Volatile
    private var jsessionid: String = ""

    @Volatile
    private var passId: String = ""

    @Volatile
    private var videoToken: String = ""

    @Volatile
    private var userId: String = ""

    @Volatile
    private var username: String = ""

    /** 每设备区域 JWT 缓存：SN -> (jwt, dcsUrl)。 */
    private val jwtCache = mutableMapOf<String, Pair<String, String>>()

    private val lock = Any()

    /** 读取已保存账号名。 */
    override fun savedUsername(context: Context): String =
        AggPrefs.loadCred(context, platform)["username"].orEmpty()

    /** 账号密码登录：保存凭据并走完整云链（登录即验证）。 */
    override fun login(context: Context, usernameIn: String, password: String, remember: Boolean) {
        val cred = linkedMapOf("username" to usernameIn)
        if (remember && password.isNotEmpty()) cred["password"] = password
        AggPrefs.saveCred(context, platform, cred)
        try {
            doLoginChain(context, usernameIn, password)
            state = AggAccountState.ONLINE
            message = "在线"
            DiagLog.i(TAG, "[和家亲] 登录成功：${AggPrefs.maskedUser(usernameIn)}")
        } catch (e: Exception) {
            state = AggAccountState.ERROR
            message = e.message ?: "登录失败"
            DiagLog.w(TAG, "[和家亲] 登录失败：${e.message}")
            throw e
        }
    }

    /** 静默自动登录：凭据齐全时重走全链（无长效 token）。 */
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
            doLoginChain(context, user, pwd)
            state = AggAccountState.ONLINE
            message = "在线"
            true
        } catch (e: Exception) {
            state = AggAccountState.OFFLINE
            message = "登录态失效：${e.message ?: "未知错误"}"
            DiagLog.w(TAG, "[和家亲] 自动登录失败：${e.message}")
            false
        }
    }

    /** 退出登录：丢弃会话、JWT 缓存与 GST nhe 缓存（保留账号密码供下次自动登录）。 */
    override fun logout(context: Context) {
        GstLiveManager.stop()
        HejiaqinOldLiveManager.stop()
        HejiaqinTalkManager.stop()
        AggPrefs.clearGstNheCache(context)
        synchronized(lock) {
            jsessionid = ""
            passId = ""
            videoToken = ""
            userId = ""
            jwtCache.clear()
        }
        state = AggAccountState.NONE
        message = "未登录"
    }

    /**
     * 供 GST 云端/relay 链路获取当前和家亲账号与 videoToken。
     *
     * @param forceRelogin true 时强制重走密码登录链（用于 videoToken 过期重试）
     */
    fun gstAuth(context: Context, forceRelogin: Boolean = false): Pair<String, String> {
        if (forceRelogin) {
            val cred = AggPrefs.loadCred(context, platform)
            val user = cred["username"].orEmpty()
            val pwd = cred["password"].orEmpty()
            if (user.isBlank() || pwd.isBlank()) throw IllegalStateException("和家亲未配置账号密码")
            doLoginChain(context, user, pwd)
        } else {
            ensureSession(context)
        }
        synchronized(lock) {
            return username.ifBlank { savedUsername(context) } to videoToken
        }
    }

    /** 内部：确保云链会话就绪（缺失时按凭据重登）。 */
    private fun ensureSession(context: Context) {
        if (videoToken.isNotBlank() && jsessionid.isNotBlank()) return
        val cred = AggPrefs.loadCred(context, platform)
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        if (user.isBlank() || pwd.isBlank()) throw IllegalStateException("和家亲未配置账号密码")
        doLoginChain(context, user, pwd)
    }

    /** 内部：执行完整登录链（密码登录 → video token）。 */
    private fun doLoginChain(context: Context, user: String, pwd: String) {
        DiagLog.i(TAG, "[和家亲] 登录链开始：${AggPrefs.maskedUser(user)}")
        synchronized(lock) {
            username = user
            jwtCache.clear()
            jsessionid = ""
            passId = ""
            videoToken = ""
            userId = ""
        }
        val sid = stepLogin(user, pwd)
        DiagLog.i(TAG, "[和家亲] 步骤1 passwdLogin 成功（JSESSIONID=${sid.take(8)}…）")
        val pid = synchronized(lock) { passId }
        val token = stepVideoToken(user, sid, pid)
        DiagLog.i(TAG, "[和家亲] 步骤2 loginByHJQToken 成功（videoToken 长度=${token.length}）")
        userId = user
        synchronized(lock) {
            jsessionid = sid
            videoToken = token
        }
        // 把会话写入凭据（供下次快速复用；password 是否保留由保存阶段决定）
        val old = AggPrefs.loadCred(context, platform).toMutableMap()
        old["jsessionid"] = sid
        old["videoToken"] = token
        AggPrefs.saveCred(context, platform, old)
    }

    /** 第一步：密码登录获取 JSESSIONID 与 passId。 */
    private fun stepLogin(user: String, pwd: String): String {
        val body = JSONObject().apply {
            put("devMac", "26:B3:FE:88:26:1F")
            put("deviceUuid", "864457040909498")
            put("wifiMac", "00:0e:1f:fb:a9:27")
            put("deviceflag", "xiaolajiao")
            put("imei", "864457040909498")
            put("phoneID", "864457040909498")
            put("imsi", "460023659618621")
            put("wifiSsid", "CMCC-A924")
            put("phoneType", "XLJ11")
            put("os", "android")
            put("appid", "01010811")
            put("channelId", "4")
            put("image", JSONObject().put("path", "token"))
            put("timestamp", System.currentTimeMillis().toString())
            put("phoneNumber", user)
            put("userAccount", user)
            put("isWifi", true)
            put("authType", "10")
            put("authdata", AggCrypto.sha1Hex("fetion.com.cn:$pwd"))
            put("virtualAuthdata", AggCrypto.md5Hex(pwd))
        }.toString()
        val req = Request.Builder().url(BASE_LOGIN + PATH_LOGIN)
            .post(body.toRequestBody("application/json;charset=UTF-8".toMediaType()))
            .apply { LOGIN_HEADERS.forEach { (k, v) -> header(k, v) } }
            .build()
        AggHttp.trustAllClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw IllegalStateException("和家亲登录 HTTP ${resp.code}")
            val result = JSONObject(text)
            if (result.optString("code") != "1000000") {
                throw IllegalStateException("和家亲登录失败：${result.optString("msg").ifBlank { result.optString("code") }}")
            }
            val setCookie = resp.headers.values("Set-Cookie").joinToString(" ")
            val sid = Regex("JSESSIONID=([^;\\s]+)").find(setCookie)?.groupValues?.get(1)
                ?: throw IllegalStateException("和家亲登录响应缺少 JSESSIONID")
            passId = result.optJSONObject("data")?.optString("passId") ?: ""
            return sid
        }
    }

    /** 第二步：用 JSESSIONID 换取 32 位 video token。 */
    private fun stepVideoToken(user: String, sid: String, passIdIn: String): String {
        val ts = System.currentTimeMillis().toString()
        val nonce = ts + AggCrypto.randomString(5, "abcdefghijklmnopqrstuvwxyz0123456789")
        val params = linkedMapOf(
            "HJQToken" to sid,
            "passId" to passIdIn.ifBlank { "49381394378816" },
            "userId" to user,
            "nonce" to nonce,
            "time" to ts,
        )
        val sign = wcSign(params, PATH_HJQ_TOKEN)
        val query = (params.entries.map { "${urlEnc(it.key)}=${urlEnc(it.value)}" } + "sign=${urlEnc(sign)}")
            .joinToString("&")
        val headers = videoHeaders(user) + ("Cookie" to "JSESSIONID=$sid")
        val url = BASE_VIDEO + PATH_HJQ_TOKEN + "?" + query
        val text = AggHttp.postBody(
            url, "",
            headers = headers,
            httpClient = AggHttp.trustAllClient,
            contentType = "application/x-www-form-urlencoded",
        )
        val result = JSONObject(text)
        if (result.optInt("code", -1) != 0) {
            throw IllegalStateException("和家亲换 video token 失败：${result.optString("msg").ifBlank { result.optString("code") }}")
        }
        val data = result.optJSONObject("data") ?: throw IllegalStateException("和家亲 video token 响应为空")
        return data.optString("token").also {
            if (it.isBlank()) throw IllegalStateException("和家亲 video token 为空")
        }
    }

    /** worthcloud MD5 签名：sorted(k+v) + 纯路径 + 密钥。 */
    private fun wcSign(params: Map<String, String>, path: String): String {
        val sorted = TreeMap<String, String>()
        sorted.putAll(params)
        val s = StringBuilder()
        sorted.forEach { (k, v) -> s.append(k).append(v) }
        s.append(path).append(SECRET_WC)
        return AggCrypto.md5Hex(s.toString())
    }

    /** video 栈全量请求头（与参考实现一致，账号相关字段用当前手机号）。 */
    private fun videoHeaders(user: String): LinkedHashMap<String, String> = linkedMapOf(
        "AppName" to "hejiaqin",
        "DeviceId" to "d09554858e03bd4c",
        "Version" to "6.11.1",
        "DeviceType" to "ANDROID",
        "appVersion" to "10.13.0",
        "PhoneModel" to "XLJ11",
        "provinceCode" to "46",
        "provCode" to "46",
        "cityCode" to "371300",
        "userSelectedProvCode" to "46",
        "userSelectedCityCode" to "371300",
        "HjqAppCategory" to "Phone",
        "PhoneNum" to user,
        "xup_id" to "103132535405069708798",
        "OsType" to "7.1.1",
        "phoneNumber" to user,
        "User-Agent" to "okhttp/4.11.0",
    )

    /** 拉取设备列表：andlink 换 key → devices（真实名称与 connected 在线状态）。 */
    override fun listDevices(context: Context): List<AggDevice> {
        ensureSession(context)
        val user = synchronized(lock) { username }.ifBlank { savedUsername(context) }
        val sid = synchronized(lock) { jsessionid }
        val out = mutableListOf<AggDevice>()
        try {
            DiagLog.i(TAG, "[和家亲] andlink 换 key 开始")
            val key = andlinkLoginByKey(user, sid)
            DiagLog.i(TAG, "[和家亲] andlink 换 key 成功（key 长度=${key.length}）")
            val devs = andlinkDevices(key)
            DiagLog.i(TAG, "[和家亲] andlink 设备原始条目 ${devs.length()} 条")
            for (i in 0 until devs.length()) {
                val d = devs.optJSONObject(i) ?: continue
                val did = d.optString("id")
                val sn = if (did.contains("-")) did.substringAfterLast("-") else ""
                if (sn.isEmpty() || !sn.all { it.isDigit() }) {
                    DiagLog.i(TAG, "[和家亲] 跳过非摄像头条目：id=$did desc=${d.optString("desc")}")
                    continue
                }
                val name = d.optString("desc").ifBlank { "和家亲摄像头" }
                val online = d.optBoolean("connected", false)
                val typeSeg = did.split("-").getOrNull(1).orEmpty()
                val model = if (sn == GST_SN || typeSeg == "232346") "GST-G360-CM" else "CM2P-S"
                out.add(
                    AggDevice(
                        platform = platform,
                        deviceId = sn,
                        name = name,
                        online = online,
                        model = model,
                    )
                )
                DiagLog.i(TAG, "[和家亲] 设备：$name（SN=$sn，id=$did，type=$typeSeg，在线=$online，型号=$model）")
            }
        } catch (e: Exception) {
            DiagLog.e(TAG, "[和家亲] andlink 设备查询失败：${e.message}", e)
        }
        if (out.isEmpty()) {
            // 回退凭据里的默认单设备（如用户已配置 deviceSn）
            // 注意：andlink 查询失败时在线状态未知，不能写死 online=true（历史问题：
            // CM2P-S 实际已离线但 andlink 异常时回退成“在线”）；按离线展示并打日志，
            // 下次刷新/重进页面拿到真实 connected 字段后自动恢复。
            val credSn = AggPrefs.loadCred(context, platform)["deviceSn"].orEmpty()
            if (credSn.isNotBlank()) {
                DiagLog.w(TAG, "[和家亲] 设备在线状态未知（andlink 不可用），回退默认设备按离线展示：SN=$credSn")
                out.add(
                    AggDevice(
                        platform = platform,
                        deviceId = credSn,
                        name = AggPrefs.loadCred(context, platform)["nickname"].orEmpty().ifBlank { "和家亲摄像头" },
                        online = false,
                        model = if (credSn == GST_SN) "GST-G360-CM" else "CM2P-S",
                    )
                )
            }
        }
        DiagLog.i(TAG, "[和家亲] 设备列表 ${out.size} 台")
        return out
    }

    /** andlink：JSESSIONID 换长效 API key。 */
    private fun andlinkLoginByKey(user: String, sid: String): String {
        val seqId = "HJQA_${user}_${10000000 + java.util.Random().nextInt(90000000)}"
        val headers = linkedMapOf(
            "Content-Type" to "application/json;charset=UTF-8",
            "User-Agent" to "okhttp/3.12.1",
            "seqId" to seqId,
            "API_KEY" to "$sid:010108:15",
        )
        val url = "https://andlink.komect.com/espapi/cloud/json/loginByKey?cloudName=CMCC&keyType=0"
        val text = AggHttp.get(url, headers, AggHttp.trustAllClient)
        val d = JSONObject(text)
        if (d.optInt("resultCode", -1) != 0) {
            throw IllegalStateException("andlink loginByKey 失败：${d.optInt("resultCode", -1)}")
        }
        val key = d.optString("key")
        if (key.isBlank()) throw IllegalStateException("andlink loginByKey 未返回 key")
        return key
    }

    /** andlink：用 API key 拉取账号下全部设备。 */
    private fun andlinkDevices(key: String): JSONArray {
        val seqId = "HJQA_${username}_${10000000 + java.util.Random().nextInt(90000000)}"
        val headers = linkedMapOf(
            "Content-Type" to "application/json;charset=UTF-8",
            "User-Agent" to "okhttp/3.12.1",
            "seqId" to seqId,
            "API_KEY" to key,
        )
        val url = "https://andlink.komect.com/espapi/cloud/json/devices" +
            "?checkPersistent=true&getAndMuCamera=true&getHyRouter=true&getShared=true&isDescOrder=true"
        val text = AggHttp.get(url, headers, AggHttp.trustAllClient)
        return JSONObject(text).optJSONArray("devices") ?: JSONArray()
    }

    /** 和家亲支持 HTTP TS 实时观看。 */
    override val supportsLive: Boolean = true

    /** 判断是否和家亲新款 GST-G360-CM（改用独立 relay 取流，komect 区域签发会报 BIND_RELATION_IS_NOT_EXIST）。 */
    private fun isGstDevice(device: AggDevice): Boolean =
        device.model == "GST-G360-CM" || device.deviceId == GST_SN

    /** 获取直播播放源：GST 走独立 relay + 自研 MPEG-TS 本地转发；老款走 komect 直播券。 */
    override fun liveSource(context: Context, device: AggDevice): AggLiveSource? {
        if (isGstDevice(device)) {
            DiagLog.i(TAG, "[和家亲] GST 直播启动：${device.name}（SN=${device.deviceId}）")
            val url = GstLiveManager.start(context, device)
            DiagLog.i(TAG, "[和家亲] GST 直播本地播放地址已就绪：$url")
            return AggLiveSource(AggLiveKind.MPEG_TS, url)
        }
        ensureSession(context)
        DiagLog.i(TAG, "[和家亲] 开始签直播券：${device.name}（SN=${device.deviceId}）")
        val (jwt, dcs) = jwtFor(context, device.deviceId)
        val mac = device.deviceId
        val ts = System.currentTimeMillis().toString()
        val url = "$dcs/dcs/device/getLiveAddress?macId=${urlEnc(mac)}&requestTime=$ts&globalEdge=1&container=whep"
        val headers = linkedMapOf(
            "AuthorizationJwtoken" to jwt,
            "macId" to mac,
            "User-Agent" to "okhttp/4.11.0",
        )
        val text = AggHttp.get(url, headers, AggHttp.trustAllClient)
        val d = JSONObject(text)
        if (d.optInt("code", -1) != 0) {
            throw IllegalStateException("和家亲签直播券失败：${d.optString("msg").ifBlank { d.optString("code") }}")
        }
        val data = d.optJSONObject("data") ?: throw IllegalStateException("和家亲直播券响应为空")
        val flv = data.optString("flv").takeIf { it.isNotBlank() }
            ?: data.optString("url").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("和家亲直播地址为空")
        DiagLog.i(TAG, "[和家亲] 直播券已签发：${device.name}")
        val local = HejiaqinOldLiveManager.start(context, device, flv)
        DiagLog.i(TAG, "[和家亲] 老款直播本地中转地址已就绪：$local")
        return AggLiveSource(AggLiveKind.MPEG_TS, local)
    }

    /** 停止直播会话：GST 本地 TS 转发与老款本地中转均需显式关闭。 */
    override fun stopLive(deviceId: String) {
        DiagLog.i(TAG, "[和家亲] 请求停止直播会话：$deviceId")
        GstLiveManager.stop()
        HejiaqinOldLiveManager.stop()
    }

    /** 和家亲支持直播录像（GST 与老款 CM2P-S 均旁路本地中转 TS 字节写文件）。 */
    override fun supportsRecord(device: AggDevice): Boolean = true

    /** 开始和家亲录像：按 GST/老款 CM2P-S 分流。 */
    override fun startRecord(context: Context, device: AggDevice): String? {
        val path = LiveRecorder.newPath(context, device)
        if (isGstDevice(device)) {
            return if (GstLiveManager.startRecord(path)) path else null
        }
        return if (HejiaqinOldLiveManager.startRecord(path)) path else null
    }

    /** 结束和家亲录像：优先收尾 GST 旁路，其次收尾老款中转旁路，并发布到设置页所选目录。 */
    override fun stopRecord(context: Context, deviceId: String): String? {
        GstLiveManager.stopRecord()?.let { raw -> return LiveRecorder.finalizeAndPublish(context, raw) }
        HejiaqinOldLiveManager.stopRecord()?.let { raw -> return LiveRecorder.finalizeAndPublish(context, raw) }
        return null
    }

    /** 和家亲支持云对讲（GST 走 relay 对讲，老款 CM2P-S 走 8887 喊话）。 */
    override fun supportsTalk(context: Context, device: AggDevice): Boolean = true

    /** 开始和家亲云对讲：按设备型号分发。 */
    override fun startTalk(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        DiagLog.i(TAG, "[和家亲] 请求开始云对讲：${device.name}（${device.deviceId}）")
        return if (isGstDevice(device)) {
            HejiaqinTalkManager.startGst(context, device, onEvent, onLevel)
        } else {
            HejiaqinTalkManager.startCmcc(context, device, onEvent, onLevel)
        }
    }

    /** 结束和家亲云对讲。 */
    override fun stopTalk(deviceId: String) {
        DiagLog.i(TAG, "[和家亲] 请求结束云对讲：$deviceId")
        HejiaqinTalkManager.stop()
    }

    /** 按设备取区域 JWT 与 DCS 入口（24 小时缓存）。 */
    private fun jwtFor(context: Context, mac: String): Pair<String, String> {
        synchronized(lock) { jwtCache[mac] }?.let {
            DiagLog.i(TAG, "[和家亲] 命中区域 JWT 缓存：SN=$mac")
            return it
        }
        DiagLog.i(TAG, "[和家亲] 开始签发区域 JWT：SN=$mac")
        val token = synchronized(lock) { videoToken }
        val user = synchronized(lock) { username }.ifBlank { savedUsername(context) }
        val ts = System.currentTimeMillis().toString()
        val nonce = ts + AggCrypto.randomString(6, "abcdefghijklmnopqrstuvwxyz0123456789")
        val signParams = linkedMapOf(
            "tenantCode" to TENANT,
            "appKey" to APP_KEY_VSS,
            "deviceId" to CLIENT_ID,
            "deviceType" to "ANDROID",
            "authorizationToken" to token,
            "timestamp" to ts,
            "nonce" to nonce,
            "macId" to mac,
        )
        val sig = vssSign("POST", signParams)
        val headers = linkedMapOf(
            "appVersion" to "10.13.0",
            "appKey" to "hejiaqin",
            "AppName" to "hejiaqin",
            "appType" to "ANDROID",
            "osVersion" to "7.1.1",
            "userLanguageType" to "0",
            "operator" to user,
            "osType" to "XLJ11",
            "clientId" to CLIENT_ID,
            "provCode" to "46",
            "cityCode" to "371300",
            "userSelectedProvCode" to "46",
            "userSelectedCityCode" to "371300",
            "VSS-Tenant-Code" to TENANT,
            "VSS-App-Key" to APP_KEY_VSS,
            "VSS-Device-Id" to CLIENT_ID,
            "VSS-Device-Type" to "ANDROID",
            "VSS-Authorization-Token" to token,
            "VSS-Timestamp" to ts,
            "VSS-Nonce" to nonce,
            "User-Agent" to "okhttp/4.11.0",
            "Content-Type" to "application/x-www-form-urlencoded",
        )
        val url = BASE_VIDEO + PATH_REGION + "?sign=" + urlEnc(sig)
        val text = AggHttp.postBody(
            url, "macId=${urlEnc(mac)}",
            headers = headers,
            httpClient = AggHttp.trustAllClient,
            contentType = "application/x-www-form-urlencoded",
        )
        val d = JSONObject(text)
        if (d.optInt("code", -1) != 0) {
            val errText = "getCameraRegionInfo 失败：code=${d.optString("code")} msg=${d.optString("msg")} SN=$mac 响应=${text.take(200)}"
            DiagLog.w(TAG, "[和家亲] $errText")
            throw IllegalStateException(errText)
        }
        val data = d.optJSONObject("data") ?: throw IllegalStateException("和家亲区域信息为空")
        val jwt = data.optString("jwtToken")
        if (jwt.isBlank()) throw IllegalStateException("和家亲 JWT 为空")
        val dcs = data.optString("outerDcsUrl").ifBlank { DCS_BASE }
        val pair = jwt to dcs
        synchronized(lock) { jwtCache[mac] = pair }
        DiagLog.i(TAG, "[和家亲] 区域 JWT 签发成功：SN=$mac dcs=$dcs 区域=${data.optString("regionName")}")
        return pair
    }

    /** vss HMAC-SHA256 签名（stringToSign = METHOD&%2F&enc(sorted k=v)）。 */
    private fun vssSign(method: String, params: Map<String, String>): String {
        val sorted = TreeMap<String, String>()
        sorted.putAll(params)
        val qs = sorted.entries.joinToString("&") { "${AggCrypto.encRfc3986(it.key)}=${AggCrypto.encRfc3986(it.value)}" }
        val stringToSign = "$method&${AggCrypto.encRfc3986("/")}&${AggCrypto.encRfc3986(qs)}"
        val key = (SECRET_VSS + "&").toByteArray(Charsets.UTF_8)
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA256"))
        return AggCrypto.b64(mac.doFinal(stringToSign.toByteArray(Charsets.UTF_8)))
    }

    /**
     * 拉取和家亲告警：老款按天逐日调用 getAlarmList，GST 走 nhe 云端事件接口。
     *
     * 对齐参考项目 hejiaqin_adapter.alarm_messages：每设备独立锚点 last_ts（首次近 7 天），
     * 只保留比水位线新的消息，批次有内容即落库/回调并更新锚点。
     */
    override fun fetchMessages(
        context: Context,
        devices: List<AggDevice>,
        anchor: (String) -> Pair<String, Long>?,
        onDevice: (String, List<AggMessage>) -> Unit,
        onlyDeviceId: String?,
    ): Int {
        var devs = devices
        if (devs.isEmpty()) {
            devs = try {
                listDevices(context)
            } catch (e: Exception) {
                DiagLog.w(TAG, "[和家亲] 告警拉取：设备列表失败 ${e.message}")
                emptyList()
            }
        }
        if (!onlyDeviceId.isNullOrBlank()) {
            val found = devs.firstOrNull { it.deviceId == onlyDeviceId }
            devs = listOf(found ?: AggDevice(platform, onlyDeviceId, if (GstCloud.isGstSn(onlyDeviceId)) "GST-G360-CM" else "和家亲摄像头", true))
        }
        if (devs.isEmpty()) return 0
        val needCloud = devs.any { !GstCloud.isGstSn(it.deviceId) }
        if (needCloud) ensureSession(context)
        var totalAdded = 0
        val nowSec = System.currentTimeMillis() / 1000
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val timeFmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        for (dev in devs) {
            val last = anchor(dev.deviceId)
            val lastTs = last?.second ?: 0L
            if (GstCloud.isGstSn(dev.deviceId)) {
                DiagLog.i(TAG, "[和家亲] GST 设备告警走 nhe 事件接口：${dev.name}（SN=${dev.deviceId}）水位线=$lastTs")
                val gstMsgs = try {
                    GstCloud.fetchGstAlarms(context, dev.deviceId, dev.name, lastTs)
                } catch (e: Exception) {
                    DiagLog.e(TAG, "[和家亲] GST 告警拉取失败（${dev.name}）：${e.message}", e)
                    emptyList()
                }
                if (gstMsgs.isNotEmpty()) {
                    val ordered = gstMsgs.sortedWith(compareByDescending<AggMessage> { it.startTs }.thenBy { it.msgId })
                    totalAdded += AggMessageStore.addItems(context, platform, dev.deviceId, ordered)
                    onDevice(dev.deviceId, ordered)
                    val top = ordered.first()
                    if (lastTs <= 0 || top.startTs >= lastTs) {
                        AggMessageStore.setLastComplete(context, platform, dev.deviceId, top.msgId, top.startTs)
                        DiagLog.i(TAG, "[和家亲] GST 锚点更新：设备=${dev.deviceId} msg=${top.msgId} ts=${top.startTs}")
                    }
                }
                continue
            }
            val anchorTs = if (lastTs > 0) lastTs else nowSec - 7 * 86400
            DiagLog.i(TAG, "[和家亲] 开始拉取告警：${dev.name}（SN=${dev.deviceId}）水位线=$lastTs 起始=$anchorTs")
            val batch = mutableListOf<AggMessage>()
            var day = java.time.Instant.ofEpochSecond(anchorTs).atZone(zone).toLocalDate()
            while (!day.isAfter(today)) {
                val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
                val to = from + 86400000L - 1
                val ts = System.currentTimeMillis().toString()
                val nonce = ts + AggCrypto.randomString(5, "abcdefghijklmnopqrstuvwxyz0123456789")
                val params = linkedMapOf(
                    "alarmType" to "",
                    "devSn" to dev.deviceId,
                    "endTime" to to.toString(),
                    "lastId" to "",
                    "nonce" to nonce,
                    "number" to "300",
                    "startTime" to from.toString(),
                    "time" to ts,
                    "userId" to synchronized(lock) { userId },
                )
                val sign = wcSign(params, ALARM_PATH)
                val query = (params.entries.map { "${urlEnc(it.key)}=${urlEnc(it.value)}" } + "sign=${urlEnc(sign)}")
                    .joinToString("&")
                val headers = videoHeaders(synchronized(lock) { username }) +
                    ("AuthorizationToken" to synchronized(lock) { videoToken })
                try {
                    val text = AggHttp.get(BASE_VIDEO + ALARM_PATH + "?" + query, headers, AggHttp.trustAllClient)
                    val d = JSONObject(text)
                    if (d.optInt("code", -1) == 0) {
                        val arr = d.optJSONArray("data") ?: JSONArray()
                        for (i in 0 until arr.length()) {
                            val a = arr.optJSONObject(i) ?: continue
                            val tsSec = a.optLong("alarmTime", 0L) / 1000
                            if (tsSec <= 0) continue
                            if (lastTs > 0 && tsSec <= lastTs) continue
                            val alarmId = a.optString("alarmId")
                            val atype = a.optString("alarmType")
                            val (tag, tagName) = when (atype) {
                                "MoveDetection" -> "motion" to "移动侦测"
                                "VOICE" -> "sound" to "声音侦测"
                                else -> "hejiaqin_${atype.ifBlank { "other" }}" to atype.ifBlank { "告警" }
                            }
                            batch.add(
                                AggMessage(
                                    platform = platform,
                                    deviceId = dev.deviceId,
                                    msgId = alarmId.ifBlank { "hjq_${tsSec}" },
                                    startTs = tsSec,
                                    startTime = java.time.Instant.ofEpochSecond(tsSec).atZone(zone).toLocalDateTime().format(timeFmt),
                                    tag = tag,
                                    tagName = tagName,
                                    thumbnail = a.optString("imageUrl"),
                                    nickname = dev.name,
                                    messageId = alarmId,
                                    vStart = a.optLong("vStartTime", 0L),
                                    vEnd = a.optLong("vEndTime", 0L),
                                )
                            )
                        }
                    } else {
                        DiagLog.w(TAG, "[和家亲] getAlarmList 失败：${d.optString("msg").ifBlank { d.optString("code") }}")
                    }
                } catch (e: Exception) {
                    DiagLog.w(TAG, "[和家亲] 告警拉取异常（$day）：${e.message}")
                }
                day = day.plusDays(1)
            }
            if (batch.isNotEmpty()) {
                val ordered = batch.sortedWith(compareByDescending<AggMessage> { it.startTs }.thenBy { it.msgId })
                totalAdded += AggMessageStore.addItems(context, platform, dev.deviceId, ordered)
                onDevice(dev.deviceId, ordered)
                val top = ordered.first()
                if (lastTs <= 0 || top.startTs >= lastTs) {
                    AggMessageStore.setLastComplete(context, platform, dev.deviceId, top.msgId, top.startTs)
                    DiagLog.i(TAG, "[和家亲] 锚点更新：设备=${dev.deviceId} msg=${top.msgId} ts=${top.startTs}")
                }
            }
        }
        DiagLog.i(TAG, "[和家亲] 告警拉取完成：新增 $totalAdded 条")
        return totalAdded
    }

    /** 平台特殊媒体：GST 走 SD 卡远程回放截帧（云端缩略图接口持续 38054），老款返回 null 走直链。 */
    override fun fetchMessageThumbnailBytes(context: Context, message: AggMessage, big: Boolean): ByteArray? {
        if (message.platform != platform || !GstCloud.isGstSn(message.deviceId)) return null
        DiagLog.i(TAG, "[和家亲] GST 告警缩略图生成：event=${message.msgId}（${message.startTime}）")
        val bytes = GstSdThumbnail.fetch(context, message)
        DiagLog.i(TAG, "[和家亲] GST 告警缩略图已生成：event=${message.msgId} 大小=${bytes.size}B")
        return bytes
    }

    /** 清除 GST 事件缩略图负缓存（手动重新下载时强制重拉）。 */
    override fun invalidateMessageThumbnail(context: Context, message: AggMessage) {
        if (GstCloud.isGstSn(message.deviceId)) {
            GstSdThumbnail.invalidate(message.msgId)
            DiagLog.i(TAG, "[和家亲] 已清除 GST 缩略图负缓存：${message.msgId}")
        }
    }

    /** 事件录像可看性：GST 任意事件可尝试 SD 回放；老款 CM2P-S 需消息自带事件起止时段。 */
    override fun eventClipReady(message: AggMessage): Boolean {
        if (message.platform != platform) return false
        if (GstCloud.isGstSn(message.deviceId)) return true
        return message.vStart > 0 && message.vEnd > message.vStart
    }

    /** 拉取事件录像：GST 走 relay SD 回放；老款 CM2P-S 走区域 DCS 卡回放链路（本地 TS 播放）。 */
    override fun fetchEventClip(
        context: Context,
        message: AggMessage,
        progress: ((Double, Double) -> Unit)?,
    ): Pair<java.io.File?, String> {
        if (!eventClipReady(message)) return null to "该告警缺少可回放的录像时段信息"
        if (GstCloud.isGstSn(message.deviceId)) return GstClipRecorder.fetch(context, message, progress)
        return try {
            ensureSession(context)
            val user = synchronized(lock) { username }.ifBlank { savedUsername(context) }
            val (jwt, dcs) = jwtFor(context, message.deviceId)
            HejiaqinOldClipRecorder.fetch(context, jwt, dcs, message.deviceId, user, message, progress)
        } catch (e: Exception) {
            DiagLog.w(TAG, "[和家亲] 老款事件录像鉴权失败：${e.message}")
            null to "拉取事件录像失败：${e.message}"
        }
    }

    /** 媒体重签：老款直链长期有效无需重签；GST 由文件缓存失效后走 SD 回放重拉。 */
    override fun refreshMessageMedia(context: Context, message: AggMessage): AggMessage? = null

    companion object {
        private const val BASE_LOGIN = "https://base.hjq.komect.com"
        private const val BASE_VIDEO = "https://video.komect.com"
        private const val PATH_LOGIN = "/base/user/passwdLogin"
        private const val PATH_HJQ_TOKEN = "/user/login/loginByHJQToken"
        private const val PATH_REGION = "/vss/biz/gateway/camera/appapi/device/getCameraRegionInfo"
        private const val DCS_BASE = "https://accessxy.region.video.komect.com:2443"
        private const val ALARM_PATH = "/alarm/alarms/getAlarmList"
        private const val SECRET_WC = "r8rw4d1kjwqgqqto9dwsq3ew0ip2np1b"
        private const val SECRET_VSS = "2VLcmqsqI2iRkbuD"
        private const val TENANT = "34994631"
        private const val APP_KEY_VSS = "wJn4yD7dBNln"
        private const val CLIENT_ID = "d09554858e03bd4c"
        private const val GST_SN = "4999050000030783"

        private val LOGIN_HEADERS = linkedMapOf(
            "Cookie" to "",
            "provCode" to "99",
            "userSelectedProvCode" to "99",
            "version" to "5.5.0",
            "OS" to "2",
            "OSVersion" to "7.1.1",
            "language" to "0",
            "phoneType" to "XLJ11",
            "netStatus" to "WiFi",
            "User-Agent" to "UniApp",
            "Content-Type" to "application/json; charset=UTF-8",
        )

        /** URL 编码（空格编码为 %20，便于 query 拼接）。 */
        private fun urlEnc(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
}
