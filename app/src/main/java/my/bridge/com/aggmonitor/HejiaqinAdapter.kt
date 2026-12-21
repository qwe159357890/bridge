package my.bridge.com.aggmonitor

import android.content.Context
import android.util.Base64
import my.bridge.com.core.common.DiagLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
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

    /** 每设备区域名称缓存（SN -> regionName，设备信息展示用）。 */
    private val jwtRegionNames = mutableMapOf<String, String>()

    /** andlink 原始条目缓存（SN -> JSONObject，设备信息与共享信息展示用）。 */
    private val devEntries = mutableMapOf<String, JSONObject>()

    /** 每设备最近一次判定的真实型号（SN -> 型号）。 */
    private val models = mutableMapOf<String, String>()

    /** 每设备云栈标识（SN -> gst/cm2p，按型号/类型库/fullInfo 判定）。 */
    private val stacks = mutableMapOf<String, String>()

    /** 每设备最近一次设备名缓存（SN -> 名称，告警兜底取名用）。 */
    private val devNames = mutableMapOf<String, String>()

    /** DCS fullInfo / macCap 查询缓存（成功 10 分钟，失败 2 分钟）。 */
    private val fullInfoCache = mutableMapOf<String, DcsCache>()
    private val macCapCache = mutableMapOf<String, DcsCache>()

    /** DCS 查询缓存条目。 */
    private class DcsCache(val tsMs: Long, val data: JSONObject?, val error: String)

    /** 会话快照（自动重登失败时回滚，避免破坏现有登录态）。 */
    private class SessionSnapshot(
        val jsessionid: String,
        val passId: String,
        val videoToken: String,
        val userId: String,
        val username: String,
        val videoTokenExpired: String,
        val jwtCache: Map<String, Pair<String, String>>,
        val jwtRegionNames: Map<String, String>,
        val fullInfoCache: Map<String, DcsCache>,
        val macCapCache: Map<String, DcsCache>,
    )

    /** 最近一次登录换取的 videoToken 到期时间（展示用，不展示令牌明文）。 */
    @Volatile
    private var videoTokenExpired: String = ""

    /** 应用上下文（按需恢复持久化的设备识别结果）。 */
    @Volatile
    private var appCtx: Context? = null

    @Volatile
    private var metaLoaded = false

    private val lock = Any()

    /** 自动重登互斥锁（并发 1014 只重登一次）。 */
    private val reloginLock = Any()

    /** 上次自动重登尝试时间（毫秒，5 秒节流）。 */
    @Volatile
    private var lastReloginMs: Long = 0L

    /** 上次自动重登是否成功（并发请求复用结果）。 */
    @Volatile
    private var lastReloginOk: Boolean = false

    /** 内存中保存的登录密码（不落盘，自动重登用）。 */
    @Volatile
    private var loginPassword: String = ""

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

    /** 退出登录：丢弃会话、JWT 缓存、设备识别元数据与 GST nhe 缓存（保留账号密码供下次自动登录）。 */
    override fun logout(context: Context) {
        GstLiveManager.stop()
        HejiaqinOldLiveManager.stop()
        HejiaqinTalkManager.stop()
        AggPrefs.clearGstNheCache(context)
        AggPrefs.clearHejiaqinDeviceMeta(context)
        GstCloud.clearGstRegistry()
        synchronized(lock) {
            jsessionid = ""
            passId = ""
            videoToken = ""
            userId = ""
            videoTokenExpired = ""
            loginPassword = ""
            lastReloginMs = 0L
            lastReloginOk = false
            jwtCache.clear()
            jwtRegionNames.clear()
            devEntries.clear()
            models.clear()
            stacks.clear()
            devNames.clear()
            fullInfoCache.clear()
            macCapCache.clear()
            metaLoaded = true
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
        appCtx = context.applicationContext
        ensureMetaLoaded()
        if (videoToken.isNotBlank() && jsessionid.isNotBlank()) return
        val cred = AggPrefs.loadCred(context, platform)
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        if (user.isBlank() || pwd.isBlank()) throw IllegalStateException("和家亲未配置账号密码")
        doLoginChain(context, user, pwd)
    }

    /** 判断云端响应是否表示登录态失效（1011 token 失效 / 1014 需重登）。 */
    private fun needsRelogin(result: JSONObject): Boolean {
        /** 判断和家亲接口响应是否为登录态失效
         *
         * @param result 接口 JSON 响应
         * @return true 表示需要自动重新登录（1011/1014 或登录态失效提示）
         */
        val code = result.optString("code")
        val msg = result.optString("msg").ifBlank { result.optString("message") }
        return code == "1011" || code == "1014" ||
            msg.contains("USER_NEED_RE_LOGIN") || msg.contains("TOKEN_AUTH_ERROR")
    }

    /** 用已保存账号密码自动重走全链登录，修复 1011/1014 会话失效。 */
    private fun relogin(context: Context): Boolean {
        /** 自动重新登录并刷新 JSESSIONID/videoToken/区域 JWT
         *
         * 并发调用通过互斥锁 + 5 秒节流只重登一次，其余线程复用结果；
         * 重登失败时恢复旧会话快照，避免后续调用因空会话报错。
         *
         * @param context 应用上下文
         * @return 是否重登成功
         */
        val cred = AggPrefs.loadCred(context, platform)
        val user = synchronized(lock) { username }.ifBlank { cred["username"].orEmpty() }.trim()
        val pwd = cred["password"].orEmpty().ifBlank { loginPassword }.trim()
        if (user.isBlank() || pwd.isBlank()) {
            DiagLog.w(TAG, "[和家亲] 自动重登失败：缺少账号密码")
            return false
        }
        synchronized(reloginLock) {
            val now = System.currentTimeMillis()
            if (now - lastReloginMs < 5000L) return lastReloginOk
            lastReloginMs = now
            val snapshot = synchronized(lock) {
                SessionSnapshot(
                    jsessionid = jsessionid,
                    passId = passId,
                    videoToken = videoToken,
                    userId = userId,
                    username = username,
                    videoTokenExpired = videoTokenExpired,
                    jwtCache = HashMap(jwtCache),
                    jwtRegionNames = HashMap(jwtRegionNames),
                    fullInfoCache = HashMap(fullInfoCache),
                    macCapCache = HashMap(macCapCache),
                )
            }
            try {
                DiagLog.i(TAG, "[和家亲] 检测到登录态失效（1011/1014），正在自动重新登录…")
                doLoginChain(context, user, pwd)
                lastReloginOk = true
                DiagLog.i(TAG, "[和家亲] 自动重新登录成功，登录态已刷新")
                return true
            } catch (e: Exception) {
                synchronized(lock) {
                    jsessionid = snapshot.jsessionid
                    passId = snapshot.passId
                    videoToken = snapshot.videoToken
                    userId = snapshot.userId
                    username = snapshot.username
                    videoTokenExpired = snapshot.videoTokenExpired
                    jwtCache.clear()
                    jwtCache.putAll(snapshot.jwtCache)
                    jwtRegionNames.clear()
                    jwtRegionNames.putAll(snapshot.jwtRegionNames)
                    fullInfoCache.clear()
                    fullInfoCache.putAll(snapshot.fullInfoCache)
                    macCapCache.clear()
                    macCapCache.putAll(snapshot.macCapCache)
                }
                lastReloginOk = false
                DiagLog.w(TAG, "[和家亲] 自动重新登录失败：${e.message}")
                return false
            }
        }
    }

    /** 内部：执行完整登录链（密码登录 → video token）。 */
    private fun doLoginChain(context: Context, user: String, pwd: String) {
        appCtx = context.applicationContext
        DiagLog.i(TAG, "[和家亲] 登录链开始：${AggPrefs.maskedUser(user)}")
        loginPassword = pwd
        synchronized(lock) {
            username = user
            jwtCache.clear()
            jwtRegionNames.clear()
            fullInfoCache.clear()
            macCapCache.clear()
            jsessionid = ""
            passId = ""
            videoToken = ""
            userId = ""
            videoTokenExpired = ""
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
        if (videoTokenExpired.isNotBlank()) old["videoTokenExpired"] = videoTokenExpired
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
        videoTokenExpired = data.optString("expired")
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

    /** 按型号判定所属云栈（GST / CM2P，未知返回空串）。 */
    private fun modelStack(model: String): String {
        val m = model.uppercase(Locale.ROOT)
        if (m.contains("GST")) return "gst"
        if (m.contains("CM2P")) return "cm2p"
        return ""
    }

    /** 云栈标识转中文展示名（杜绝“未知云栈”）。 */
    private fun stackLabel(stack: String): String = when (stack) {
        "gst" -> "GST 云栈（nhe/relay）"
        "cm2p" -> "CM2P 云栈（komect 云直播）"
        else -> "未知云栈"
    }

    /** 取第一个非空字符串。 */
    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }.orEmpty()

    /** 恢复持久化的设备识别元数据（重启后消息页等场景在设备列表刷新前也能正确判定 GST）。 */
    fun restoreMeta(context: Context) {
        appCtx = context.applicationContext
        ensureMetaLoaded()
    }

    /** 内部：按需从 SharedPreferences 恢复设备识别结果并同步 GST 登记。 */
    private fun ensureMetaLoaded() {
        if (metaLoaded) return
        val ctx = appCtx ?: return
        val meta = AggPrefs.hejiaqinDeviceMeta(ctx)
        if (meta == null) {
            metaLoaded = true
            return
        }
        synchronized(lock) {
            val keys = meta.keys()
            while (keys.hasNext()) {
                val sn = keys.next()
                val o = meta.optJSONObject(sn) ?: continue
                if (!models.containsKey(sn)) {
                    val m = o.optString("model")
                    if (m.isNotBlank()) models[sn] = m
                }
                if (!stacks.containsKey(sn)) {
                    val st = o.optString("stack")
                    if (st.isNotBlank()) stacks[sn] = st
                }
                if (!devEntries.containsKey(sn)) {
                    o.optJSONObject("entry")?.let { devEntries[sn] = it }
                }
                if (!devNames.containsKey(sn)) {
                    val nm = o.optString("name")
                    if (nm.isNotBlank()) devNames[sn] = nm
                }
            }
            stacks.forEach { (sn, st) -> GstCloud.registerGstSn(sn, st == "gst") }
        }
        metaLoaded = true
    }

    /** 内部：持久化设备识别元数据（型号/云栈/名称/andlink 原始条目）。 */
    private fun saveMeta(context: Context) {
        val obj = JSONObject()
        synchronized(lock) {
            val sns = (models.keys + stacks.keys + devEntries.keys + devNames.keys).toSet()
            for (sn in sns) {
                val item = JSONObject()
                item.put("model", models[sn].orEmpty())
                item.put("stack", stacks[sn].orEmpty())
                item.put("name", devNames[sn].orEmpty())
                devEntries[sn]?.let { item.put("entry", it) }
                obj.put(sn, item)
            }
        }
        AggPrefs.saveHejiaqinDeviceMeta(context.applicationContext, obj)
    }

    /** 判断设备 SN 是否属于 GST 云栈（供适配器内部、消息页、直播页共用）。 */
    fun isGstDeviceId(deviceId: String): Boolean {
        val sn = deviceId.trim()
        if (sn.isEmpty()) return false
        ensureMetaLoaded()
        synchronized(lock) {
            stacks[sn]?.let { return it == "gst" }
            models[sn]?.let { return modelStack(it) == "gst" }
        }
        return sn == GST_SN
    }

    /**
     * 取设备的 andlink 完整条目 ID（形如 cmcc-<typeId>-<SN>）。
     *
     * 对讲虚拟号接口加密的是 App 的 SmartHomeDevice.getId()，必须传 andlink ID 而非纯 SN；
     * 未取到条目时返回空串，由调用方回退纯 SN。
     *
     * @param deviceId 设备 SN
     * @return andlink 条目 ID 或空串
     */
    fun andlinkId(deviceId: String): String {
        val sn = deviceId.trim()
        ensureMetaLoaded()
        return synchronized(lock) { devEntries[sn]?.optString("id") }.orEmpty().trim()
    }

    /** 判断设备是否属于 GST 云栈（型号前缀 GST 或已识别登记）。 */
    private fun isGstDevice(device: AggDevice): Boolean =
        isGstDeviceId(device.deviceId) || device.model.startsWith("GST", ignoreCase = true)

    /** 内部：记录 andlink 原始条目并解析真实型号/云栈（官方类型库 + DCS fullInfo 实测）。 */
    private fun rememberEntry(context: Context, d: JSONObject, sn: String): String {
        val entry = JSONObject(d.toString())
        val typeId = d.optString("type").trim()
        var model = ANDLINK_TYPE_MODEL[typeId].orEmpty()
        if (model.isBlank() && typeId.isNotBlank()) {
            val libName = runCatching { HejiaqinTypeLibrary.lookupName(context, typeId) }.getOrDefault("")
            if (libName.isNotBlank()) {
                model = when {
                    libName.contains("GST", ignoreCase = true) -> libName
                    libName.contains("CM2P", ignoreCase = true) -> MODEL_CM2P
                    else -> libName
                }
            }
        }
        var stack = modelStack(model)
        if (stack != "gst") {
            val (data, err) = fetchFullInfo(context, sn, force = false)
            if (data != null) {
                val real = firstNonBlank(
                    data.optString("mac_model"),
                    data.optString("mac_type"),
                    data.optString("prefixMacModel"),
                )
                if (real.isNotBlank()) model = real
                // DCS 区域 JWT + fullInfo 成功返回即实证归属 komect/CM2P 云栈
                stack = modelStack(model).ifBlank { "cm2p" }
            } else if (err.isNotBlank()) {
                DiagLog.i(TAG, "[和家亲] 设备 $sn fullInfo 未取到型号（$err），按非 GST 路由归入 CM2P 云栈")
            }
        }
        if (stack.isBlank()) stack = "cm2p"
        synchronized(lock) {
            devEntries[sn] = entry
            models[sn] = model
            stacks[sn] = stack
        }
        GstCloud.registerGstSn(sn, stack == "gst")
        DiagLog.i(
            TAG,
            "[和家亲] 设备识别：SN=$sn 类型ID=${typeId.ifBlank { "-" }} 型号=${model.ifBlank { "-" }} 云栈=${stackLabel(stack)}",
        )
        return model
    }

    /** 拉取设备列表：andlink 换 key → devices（真实名称、在线状态、官方类型库 + fullInfo 真实型号）。 */
    override fun listDevices(context: Context): List<AggDevice> {
        appCtx = context.applicationContext
        ensureMetaLoaded()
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
                val typeId = d.optString("type").trim().ifBlank { did.split("-").getOrNull(1).orEmpty() }
                synchronized(lock) { devNames[sn] = name }
                val model = rememberEntry(context, d, sn)
                out.add(
                    AggDevice(
                        platform = platform,
                        deviceId = sn,
                        name = name,
                        online = online,
                        model = model,
                    )
                )
                DiagLog.i(
                    TAG,
                    "[和家亲] 设备：$name（SN=$sn，id=$did，type=$typeId，在线=$online，型号=${model.ifBlank { "未知" }}）",
                )
            }
            if (out.isNotEmpty()) saveMeta(context)
        } catch (e: Exception) {
            DiagLog.e(TAG, "[和家亲] andlink 设备查询失败：${e.message}", e)
        }
        if (out.isEmpty()) {
            // 回退凭据里的默认单设备（如用户已配置 deviceSn）
            // 注意：andlink 查询失败时在线状态未知，不能写死 online=true（历史问题：
            // CM2P-S 实际已离线但 andlink 异常时回退成“在线”）；按离线展示并打日志，
            // 下次刷新/重进页面拿到真实 connected 字段后自动恢复。
            val cred = AggPrefs.loadCred(context, platform)
            val credSn = cred["deviceSn"].orEmpty()
            if (credSn.isNotBlank()) {
                var model = synchronized(lock) { models[credSn] }.orEmpty()
                if (model.isBlank()) {
                    val (data, _) = fetchFullInfo(context, credSn, force = false)
                    if (data != null) {
                        model = firstNonBlank(data.optString("mac_model"), data.optString("mac_type"))
                    }
                }
                val stack = modelStack(model).ifBlank { "cm2p" }
                val nm = cred["nickname"].orEmpty().ifBlank { "和家亲摄像头" }
                synchronized(lock) {
                    if (model.isNotBlank()) models[credSn] = model
                    stacks[credSn] = stack
                    devNames[credSn] = nm
                }
                GstCloud.registerGstSn(credSn, stack == "gst")
                saveMeta(context)
                DiagLog.w(
                    TAG,
                    "[和家亲] 设备在线状态未知（andlink 不可用），回退默认设备按离线展示：SN=$credSn 型号=${model.ifBlank { "未知" }} 云栈=${stackLabel(stack)}",
                )
                out.add(
                    AggDevice(
                        platform = platform,
                        deviceId = credSn,
                        name = nm,
                        online = false,
                        model = model,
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
        var resp: JSONObject? = null
        var respText = ""
        for (attempt in 0..1) {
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
            respText = AggHttp.postBody(
                url, "macId=${urlEnc(mac)}",
                headers = headers,
                httpClient = AggHttp.trustAllClient,
                contentType = "application/x-www-form-urlencoded",
            )
            resp = JSONObject(respText)
            if (resp.optInt("code", -1) == 0) break
            // 现签 JWT 遇登录态失效（1011/1014）先自动重登，再重签一次
            if (attempt == 0 && needsRelogin(resp) && relogin(context)) continue
            break
        }
        val d = resp
        if (d == null || d.optInt("code", -1) != 0) {
            val errText = "getCameraRegionInfo 失败：code=${d?.optString("code").orEmpty()} " +
                "msg=${d?.optString("msg").orEmpty()} SN=$mac 响应=${respText.take(200)}"
            DiagLog.w(TAG, "[和家亲] $errText")
            throw IllegalStateException(errText)
        }
        val data = d.optJSONObject("data") ?: throw IllegalStateException("和家亲区域信息为空")
        val jwt = data.optString("jwtToken")
        if (jwt.isBlank()) throw IllegalStateException("和家亲 JWT 为空")
        val dcs = data.optString("outerDcsUrl").ifBlank { DCS_BASE }
        val pair = jwt to dcs
        val regionName = data.optString("regionName")
        synchronized(lock) {
            jwtCache[mac] = pair
            jwtRegionNames[mac] = regionName
        }
        DiagLog.i(TAG, "[和家亲] 区域 JWT 签发成功：SN=$mac dcs=$dcs 区域=$regionName")
        return pair
    }

    /** 解码 JWT 载荷中的到期时间（仅展示用途，不校验签名）。 */
    private fun jwtExp(jwt: String): Long {
        return try {
            val part = jwt.split(".").getOrNull(1).orEmpty()
            if (part.isEmpty()) return 0L
            val bytes = Base64.decode(part, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            JSONObject(String(bytes, Charsets.UTF_8)).optLong("exp", 0L)
        } catch (e: Exception) {
            0L
        }
    }

    /**
     * 查看某设备已签发区域 JWT 的摘要（不返回明文令牌）。
     *
     * @param sn 设备 SN
     * @return 含 issued/expire_at/dcs/region 的 JSON
     */
    fun jwtStatus(sn: String): JSONObject {
        val rec = synchronized(lock) { jwtCache[sn] }
        if (rec == null) {
            return JSONObject().apply {
                put("issued", false)
                put("expire_at", 0L)
                put("dcs", "")
                put("region", "")
            }
        }
        return JSONObject().apply {
            put("issued", true)
            put("expire_at", jwtExp(rec.first))
            put("dcs", rec.second)
            put("region", synchronized(lock) { jwtRegionNames[sn] }.orEmpty())
        }
    }

    /**
     * 调用 DCS 设备控制域 GET 接口并按设备携带其区域 JWT。
     *
     * @param context 应用上下文
     * @param path 接口路径（如 /dcs/device/fullInfo）
     * @param sn 设备 SN
     * @return 响应 data 字段
     */
    private fun dcsGet(context: Context, path: String, sn: String): JSONObject {
        ensureSession(context)
        val (jwt, dcs) = jwtFor(context, sn)
        val url = "${dcs.trimEnd('/')}$path?macId=${urlEnc(sn)}"
        val headers = linkedMapOf(
            "AuthorizationJwtoken" to jwt,
            "macId" to sn,
            "User-Agent" to "okhttp/4.11.0",
        )
        val text = AggHttp.get(url, headers, AggHttp.trustAllClient)
        val j = JSONObject(text)
        val code = j.optString("code")
        if (code != "0" && code != "200") {
            throw IllegalStateException(j.optString("message").ifBlank { j.optString("msg").ifBlank { code } })
        }
        return j.optJSONObject("data") ?: JSONObject()
    }

    /**
     * 查询并缓存设备完整信息（DCS fullInfo，取真实型号/固件/网络等）。
     *
     * @param context 应用上下文
     * @param sn 设备 SN
     * @param force true 忽略缓存强制刷新
     * @return (data 或 null, 错误说明)
     */
    private fun fetchFullInfo(context: Context, sn: String, force: Boolean): Pair<JSONObject?, String> {
        appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        synchronized(lock) {
            fullInfoCache[sn]?.let { rec ->
                val ttl = if (rec.data != null) FULL_INFO_TTL_MS else FULL_INFO_FAIL_TTL_MS
                if (!force && now - rec.tsMs < ttl) return rec.data to rec.error
            }
        }
        return try {
            val data = dcsGet(context, "/dcs/device/fullInfo", sn)
            synchronized(lock) { fullInfoCache[sn] = DcsCache(now, data, "") }
            data to ""
        } catch (e: Exception) {
            val err = e.message ?: "查询失败"
            synchronized(lock) { fullInfoCache[sn] = DcsCache(now, null, err) }
            DiagLog.i(TAG, "[和家亲] 设备 $sn fullInfo 查询失败：$err")
            null to err
        }
    }

    /**
     * 查询并缓存设备能力集（DCS macCap）。
     *
     * @param context 应用上下文
     * @param sn 设备 SN
     * @param force true 忽略缓存强制刷新
     * @return (data 或 null, 错误说明)
     */
    private fun fetchMacCap(context: Context, sn: String, force: Boolean): Pair<JSONObject?, String> {
        appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        synchronized(lock) {
            macCapCache[sn]?.let { rec ->
                val ttl = if (rec.data != null) FULL_INFO_TTL_MS else FULL_INFO_FAIL_TTL_MS
                if (!force && now - rec.tsMs < ttl) return rec.data to rec.error
            }
        }
        return try {
            val data = dcsGet(context, "/dcs/device/macCap", sn)
            synchronized(lock) { macCapCache[sn] = DcsCache(now, data, "") }
            data to ""
        } catch (e: Exception) {
            val err = e.message ?: "查询失败"
            synchronized(lock) { macCapCache[sn] = DcsCache(now, null, err) }
            DiagLog.i(TAG, "[和家亲] 设备 $sn macCap 查询失败：$err")
            null to err
        }
    }

    /** 把秒/毫秒时间戳或 ISO 时间串格式化为可读时间（对齐参考项目 fmt_ts）。 */
    private fun fmtTs(v: Any?): String {
        if (v == null || v == JSONObject.NULL) return ""
        val s = v.toString().trim()
        if (s.isEmpty() || s == "0") return ""
        val num = s.toDoubleOrNull()
        if (num != null) {
            if (num <= 0) return ""
            val sec = if (num > 1e12) (num / 1000.0).toLong() else num.toLong()
            return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(sec * 1000))
        }
        if (s.length >= 19 && s[4] == '-' && s[7] == '-' && (s[10] == 'T' || s[10] == ' ')) {
            return s.substring(0, 10) + " " + s.substring(11, 19)
        }
        return s
    }

    /** 把 JSON 值转成可读文本（数组用逗号拼接，空值返回空串）。 */
    private fun jsonValueText(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is JSONArray -> (0 until v.length()).joinToString(",") { v.opt(it)?.toString().orEmpty() }
        else -> v.toString()
    }

    /**
     * 汇总一台和家亲设备的身份、云端硬件、能力集、凭证与共享信息（右键设备信息弹窗数据源）。
     *
     * 数据来源：andlink 设备条目、官方类型库、DCS fullInfo/macCap、本地会话与 nhe 缓存；
     * 凭证只展示状态与到期时间，不展示令牌明文。
     *
     * @param context 应用上下文
     * @param deviceId 设备 SN
     * @return 分组信息列表（基本信息 / 共享与绑定 / 设备信息 / 能力集 / 接入与凭证）
     */
    fun deviceInfo(context: Context, deviceId: String): List<AggInfoSection> {
        appCtx = context.applicationContext
        ensureMetaLoaded()
        val sn = deviceId.trim()
        var entry = synchronized(lock) { devEntries[sn] }
        if (entry == null) {
            runCatching { listDevices(context) }
            entry = synchronized(lock) { devEntries[sn] }
        }
        val e = entry ?: JSONObject()
        val name = e.optString("desc").ifBlank {
            synchronized(lock) { devNames[sn] }.orEmpty()
        }.ifBlank {
            AggPrefs.loadCred(context, platform)["nickname"].orEmpty()
        }.ifBlank { "和家亲摄像头" }
        var model = synchronized(lock) { models[sn] }.orEmpty()
        var stack = synchronized(lock) { stacks[sn] }.orEmpty().ifBlank { modelStack(model) }
        var fullData: JSONObject? = null
        var fullErr = ""
        var capData: JSONObject? = null
        var capErr = ""
        if (stack != "gst") {
            val r = fetchFullInfo(context, sn, force = true)
            fullData = r.first
            fullErr = r.second
            if (fullData != null) {
                val real = firstNonBlank(
                    fullData.optString("mac_model"),
                    fullData.optString("mac_type"),
                    fullData.optString("prefixMacModel"),
                )
                if (real.isNotBlank()) {
                    model = real
                    synchronized(lock) { models[sn] = model }
                }
                stack = modelStack(model).ifBlank { "cm2p" }
                synchronized(lock) { stacks[sn] = stack }
                GstCloud.registerGstSn(sn, stack == "gst")
                saveMeta(context)
            }
            val r2 = fetchMacCap(context, sn, force = true)
            capData = r2.first
            capErr = r2.second
        }
        if (stack != "gst" && stack != "cm2p") stack = "cm2p"
        val sections = mutableListOf<AggInfoSection>()
        // 基本信息
        val basic = mutableListOf(
            "平台" to platform.label,
            "登录账号" to (synchronized(lock) { username }.ifBlank { savedUsername(context) }
                .let { AggPrefs.maskedUser(it) }.ifBlank { "（未配置）" }),
            "设备 SN" to sn,
            "实际名称" to name,
            "自定义昵称" to AggPrefs.nickname(context, platform, sn).ifBlank { "（未设置）" },
            "设备型号" to model.ifBlank { "（未查询到）" },
            "设备类型 ID" to e.optString("type").ifBlank { "（未知）" },
            "andlink 条目" to e.optString("id").ifBlank { "（未知）" },
            "接入云栈" to stackLabel(stack),
            "在线状态" to if (e.length() > 0) (if (e.optBoolean("connected")) "在线" else "离线") else "未知",
        )
        sections.add(AggInfoSection("基本信息", basic))
        // 共享与绑定
        if (e.length() > 0) {
            val share = mutableListOf("是否共享" to (if (e.optBoolean("isShared")) "是" else "否"))
            if (e.optBoolean("isNewShared")) share.add("新共享设备" to "是")
            val shareFrom = jsonValueText(e.opt("shareFrom"))
            if (shareFrom.isNotBlank()) share.add("分享来源" to shareFrom)
            val startDate = e.opt("startDate")
            if (startDate != null && startDate != JSONObject.NULL && startDate.toString().isNotBlank()) {
                share.add("绑定/加入时间" to fmtTs(startDate))
            }
            val privacy = jsonValueText(e.opt("privacy"))
            if (privacy.isNotBlank()) share.add("隐私属性" to privacy)
            val sensitive = jsonValueText(e.opt("sensitive"))
            if (sensitive.isNotBlank()) share.add("敏感设备标记" to sensitive)
            sections.add(AggInfoSection("共享与绑定", share))
        }
        // 云端设备信息 / 能力集（GST 不适用 DCS）
        if (stack != "gst") {
            val fullRows = mutableListOf<Pair<String, String>>()
            if (fullData != null) {
                for ((key, label) in FULLINFO_LABELS) {
                    if (!fullData.has(key)) continue
                    val raw = fullData.opt(key)
                    val text = jsonValueText(raw)
                    if (text.isBlank()) continue
                    if (key in FULLINFO_ZERO_HIDE && (text == "0" || text == "0.0")) continue
                    fullRows.add(label to text)
                }
            } else {
                fullRows.add("查询结果" to "失败：${fullErr.ifBlank { "无返回" }}")
            }
            sections.add(AggInfoSection("设备信息（云端 fullInfo）", fullRows))
            val capRows = mutableListOf<Pair<String, String>>()
            if (capData != null) {
                for ((key, label) in MACCAP_BOOL_LABELS) {
                    if (capData.has(key)) {
                        capRows.add(label to if (capData.optBoolean(key, false)) "支持" else "不支持")
                    }
                }
                val alarms = capData.optJSONObject("alarms")
                if (alarms != null) {
                    val on = MACCAP_ALARM_LABELS.filter { alarms.optBoolean(it.first, false) }.map { it.second }
                    capRows.add("告警能力" to if (on.isEmpty()) "无" else on.joinToString("、"))
                }
                val ai = capData.optJSONObject("AI")
                if (ai != null) {
                    val aiOn = ai.keys().asSequence().filter { ai.optBoolean(it, false) }.toList()
                    if (aiOn.isNotEmpty()) capRows.add("AI 检测能力" to aiOn.joinToString("、"))
                }
                for ((key, label) in listOf(
                    "video_formats_supportlists" to "视频编码支持",
                    "video_quality" to "清晰度档位",
                    "media_protocol" to "媒体协议",
                    "talk_protocol" to "对讲协议",
                )) {
                    val text = jsonValueText(capData.opt(key))
                    if (text.isNotBlank()) capRows.add(label to text)
                }
            } else {
                capRows.add("查询结果" to "失败：${capErr.ifBlank { "无返回" }}")
            }
            sections.add(AggInfoSection("能力集（云端 macCap）", capRows))
        } else {
            sections.add(
                AggInfoSection(
                    "云栈说明",
                    listOf("接入方式" to "GST nhe/relay 云栈（DCS fullInfo 不适用）"),
                )
            )
        }
        // 接入与凭证（只展示状态/到期时间，不展示令牌明文）
        val credRows = mutableListOf<Pair<String, String>>()
        if (stack == "gst") {
            val st = GstCloud.tokenStatus(context)
            if (st.optBoolean("cached")) {
                credRows.add("nhe 令牌" to "已缓存（到期 ${fmtTs(st.optLong("expireAt", 0L)).ifBlank { "未知" }}）")
                credRows.add("续期令牌" to if (st.optBoolean("refreshCached")) "已缓存" else "未缓存")
                val uid = st.optString("uid")
                if (uid.isNotBlank()) credRows.add("nhe uid" to uid)
                val did = st.optString("did")
                if (did.isNotBlank()) credRows.add("nhe did" to did)
                val unified = st.optString("unifiedId")
                if (unified.isNotBlank()) credRows.add("unifiedId" to unified)
                credRows.add("productKey" to st.optString("clientId"))
            } else {
                credRows.add("nhe 令牌" to "未缓存（首次告警/回放时自动登录换取）")
            }
            credRows.add("直播接入" to "nhe relay（SSL 50921 + TCPBuffer）")
            credRows.add("事件接口" to "vrs /lecam/v1/event/recently/list")
            credRows.add("回放方式" to "SD 卡远程回放（relay 会话）")
        } else {
            val cred = AggPrefs.loadCred(context, platform)
            val vt = synchronized(lock) { videoToken }
            val vtExp = videoTokenExpired.ifBlank { cred["videoTokenExpired"].orEmpty() }
            when {
                vt.isNotBlank() -> credRows.add("videoToken" to "已缓存（到期 ${fmtTs(vtExp).ifBlank { "未知" }}）")
                cred["videoToken"].orEmpty().isNotBlank() -> credRows.add("videoToken" to "已缓存（凭据文件）")
                else -> credRows.add("videoToken" to "未缓存")
            }
            val js = synchronized(lock) { jsessionid }.ifBlank { cred["jsessionid"].orEmpty() }
            credRows.add("登录会话" to if (js.isNotBlank()) "已缓存" else "未缓存")
            val jst = jwtStatus(sn)
            if (jst.optBoolean("issued")) {
                credRows.add("区域 JWT" to "已签发（到期 ${fmtTs(jst.optLong("expire_at", 0L)).ifBlank { "未知" }}）")
            } else {
                credRows.add("区域 JWT" to "未签发（首次取流/告警时现签）")
            }
            val region = jst.optString("region")
            if (region.isNotBlank()) credRows.add("所属区域" to region)
            val dcs = jst.optString("dcs")
            if (dcs.isNotBlank()) credRows.add("DCS 入口" to dcs)
            credRows.add("直播接入" to "komect 云直播券（MPEG-TS 中转）")
            credRows.add("告警接口" to "video.komect.com /alarm/alarms/getAlarmList")
            credRows.add("回放方式" to "SD 卡事件剪辑（云端接口）")
        }
        sections.add(AggInfoSection("接入与凭证", credRows))
        return sections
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
        appCtx = context.applicationContext
        ensureMetaLoaded()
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
            devs = listOf(
                found ?: AggDevice(
                    platform = platform,
                    deviceId = onlyDeviceId,
                    name = synchronized(lock) { devNames[onlyDeviceId] }.orEmpty().ifBlank { "和家亲摄像头" },
                    online = true,
                    model = synchronized(lock) { models[onlyDeviceId] }.orEmpty().ifBlank {
                        if (isGstDeviceId(onlyDeviceId)) MODEL_GST else "和家亲摄像头"
                    },
                )
            )
        }
        if (devs.isEmpty()) return 0
        val needCloud = devs.any { !isGstDeviceId(it.deviceId) }
        if (needCloud) ensureSession(context)
        var totalAdded = 0
        val nowSec = System.currentTimeMillis() / 1000
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val timeFmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        for (dev in devs) {
            val last = anchor(dev.deviceId)
            val lastTs = last?.second ?: 0L
            if (isGstDeviceId(dev.deviceId)) {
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
                var resp: JSONObject? = null
                for (attempt in 0..1) {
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
                        val d0 = JSONObject(text)
                        resp = d0
                        // 登录态失效（1011/1014）自动重登并重试当前单日请求一次
                        if (attempt == 0 && needsRelogin(d0) && relogin(context)) continue
                        break
                    } catch (e: Exception) {
                        DiagLog.w(TAG, "[和家亲] 告警拉取异常（$day）：${e.message}")
                        break
                    }
                }
                val d = resp
                if (d != null && d.optInt("code", -1) == 0) {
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
                } else if (d != null) {
                    DiagLog.w(
                        TAG,
                        "[和家亲] getAlarmList 失败（$day，设备 ${dev.deviceId}）：" +
                            d.optString("msg").ifBlank { d.optString("code") }
                    )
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
        appCtx = context.applicationContext
        ensureMetaLoaded()
        if (message.platform != platform || !isGstDeviceId(message.deviceId)) return null
        DiagLog.i(TAG, "[和家亲] GST 告警缩略图生成：event=${message.msgId}（${message.startTime}）")
        val bytes = GstSdThumbnail.fetch(context, message)
        DiagLog.i(TAG, "[和家亲] GST 告警缩略图已生成：event=${message.msgId} 大小=${bytes.size}B")
        return bytes
    }

    /** 清除 GST 事件缩略图负缓存（手动重新下载时强制重拉）。 */
    override fun invalidateMessageThumbnail(context: Context, message: AggMessage) {
        if (isGstDeviceId(message.deviceId)) {
            GstSdThumbnail.invalidate(message.msgId)
            DiagLog.i(TAG, "[和家亲] 已清除 GST 缩略图负缓存：${message.msgId}")
        }
    }

    /** 事件录像可看性：GST 任意事件可尝试 SD 回放；老款 CM2P-S 需消息自带事件起止时段。 */
    override fun eventClipReady(message: AggMessage): Boolean {
        if (message.platform != platform) return false
        if (isGstDeviceId(message.deviceId)) return true
        return message.vStart > 0 && message.vEnd > message.vStart
    }

    /** 拉取事件录像：GST 走 relay SD 回放；老款 CM2P-S 走区域 DCS 卡回放链路（本地 TS 播放）。 */
    override fun fetchEventClip(
        context: Context,
        message: AggMessage,
        progress: ((Double, Double) -> Unit)?,
    ): Pair<java.io.File?, String> {
        appCtx = context.applicationContext
        ensureMetaLoaded()
        if (!eventClipReady(message)) return null to "该告警缺少可回放的录像时段信息"
        if (isGstDeviceId(message.deviceId)) return GstClipRecorder.fetch(context, message, progress)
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
        private const val MODEL_CM2P = "CM2P-S"
        private const val MODEL_GST = "GST-G360-CM"
        private const val FULL_INFO_TTL_MS = 600_000L
        private const val FULL_INFO_FAIL_TTL_MS = 120_000L

        /** andlink 设备类型 ID → 标准型号（来源：移动爱家官方设备类型库，仅列已确认摄像头型号）。 */
        private val ANDLINK_TYPE_MODEL = mapOf(
            "232019" to MODEL_CM2P,
            "2320379" to MODEL_CM2P,
            "2320834" to MODEL_CM2P,
            "232346" to MODEL_GST,
            "232347" to "GST-G460-CM",
            "232348" to "GST-P310-CM",
            "232794" to "GST-P468-CM",
            "232795" to "GST-G468-CM",
            "232797" to "GST-B468-CM",
        )

        /** fullInfo 返回字段 → 中文标签（仅展示有值字段，数值型空值隐藏）。 */
        private val FULLINFO_LABELS = listOf(
            "mac_model" to "设备上报型号",
            "mac_type" to "设备型号标识",
            "prefixMacModel" to "前缀型号",
            "firmware_model" to "固件版本",
            "current_version" to "当前版本",
            "ip_address" to "IP 地址",
            "mac_addr" to "MAC 地址",
            "wifi_name" to "WiFi 名称",
            "wifi_strength" to "WiFi 信号",
            "electricity_value" to "电量",
            "cpuLoad" to "CPU 负载",
            "memoryAvailable" to "可用内存",
            "memoryTotal" to "总内存",
            "up_bandwidth" to "上行带宽",
            "down_bandwidth" to "下行带宽",
            "mac_status" to "设备状态",
            "alarm_status" to "告警状态",
            "cloud_status" to "云状态",
        )

        /** 值为 0 时通常代表“未上报”，展示时跳过。 */
        private val FULLINFO_ZERO_HIDE = setOf(
            "wifi_strength", "electricity_value", "cpuLoad",
            "memoryAvailable", "memoryTotal",
            "up_bandwidth", "down_bandwidth",
        )

        /** macCap 布尔能力位 → 中文标签。 */
        private val MACCAP_BOOL_LABELS = listOf(
            "ptz" to "云台控制",
            "support_ptz_preset" to "云台预置位",
            "zoomcontrol" to "变焦控制",
            "focuscontrol" to "聚焦控制",
            "voice_out" to "语音输出",
            "audio_out" to "对讲音频",
            "SD" to "SD 卡",
            "cloud_record" to "云存储录像",
            "battery" to "电池供电",
            "support_4G" to "4G 支持",
            "led" to "指示灯控制",
            "auto_reboot" to "自动重启",
            "support_set_color_nightvision_mode" to "彩色夜视",
            "support_set_normal_nightvision_mode" to "红外夜视",
            "video_encrypt" to "视频加密",
        )

        /** macCap alarms 子项 → 中文标签。 */
        private val MACCAP_ALARM_LABELS = listOf(
            "motion" to "移动侦测",
            "voice" to "声音侦测",
            "body" to "人形侦测",
            "face" to "人脸侦测",
            "pir" to "PIR 侦测",
            "cry" to "哭声侦测",
            "alertarea" to "区域入侵",
            "cross" to "越线侦测",
            "io" to "开关量告警",
            "lossLock" to "防拆告警",
        )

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
