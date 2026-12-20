package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val TAG = "聚合监控"

/**
 * Wosee 平台适配器（移植自参考项目 docs/爱国者/wosee_cloud.py 与
 * client/platforms/wosee_adapter.py）。
 *
 * 账号：探鸽开放接口 /v2/user/login → access_token / refresh_token（自动续期/重登）；
 * 设备：/v2/device/list（uuid）+ /v2/device/online（在线状态）；
 * 告警：独立消息云 /app/user/login 换 JWT → /app/user/query/alarm_msg（数字设备 ID）；
 * 实时观看：P1 暂未接入（需 UDP P2P 协议栈移植，后续阶段补齐）。
 */
class WoseeAdapter : AggAdapter {

    override val platform: AggPlatform = AggPlatform.WOSEE

    @Volatile
    override var state: AggAccountState = AggAccountState.NONE

    @Volatile
    override var message: String = "未登录"

    private val lock = Any()

    /** 读取已保存账号。 */
    override fun savedUsername(context: Context): String =
        AggPrefs.loadCred(context, platform)["username"].orEmpty()

    /** 账号密码登录：保存凭据并换取 access_token。 */
    override fun login(context: Context, usernameIn: String, password: String, remember: Boolean) {
        val old = AggPrefs.loadCred(context, platform)
        val cred = linkedMapOf(
            "app_id" to (old["app_id"]?.ifBlank { APP_ID } ?: APP_ID),
            "username" to usernameIn,
        )
        if (remember && password.isNotEmpty()) cred["password"] = password
        old["device_id"]?.let { if (it.isNotBlank()) cred["device_id"] = it }
        AggPrefs.saveCred(context, platform, cred)
        try {
            doLogin(context, usernameIn, password)
            state = AggAccountState.ONLINE
            message = "在线"
            DiagLog.i(TAG, "[Wosee] 登录成功：${AggPrefs.maskedUser(usernameIn)}")
        } catch (e: Exception) {
            // 登录失败不留半截 token
            val clean = AggPrefs.loadCred(context, platform).toMutableMap()
            clean.remove("access_token"); clean.remove("refresh_token"); clean.remove("access_expires_at")
            AggPrefs.saveCred(context, platform, clean)
            state = AggAccountState.ERROR
            message = e.message ?: "登录失败"
            DiagLog.w(TAG, "[Wosee] 登录失败：${e.message}")
            throw e
        }
    }

    /** 静默自动登录：token 未过期直接用，过期先刷新，失败再重登。 */
    override fun autoLogin(context: Context): Boolean {
        val cred = AggPrefs.loadCred(context, platform)
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        val hasToken = cred["access_token"].orEmpty().isNotBlank() || cred["refresh_token"].orEmpty().isNotBlank()
        if (user.isBlank() || (pwd.isBlank() && !hasToken)) {
            state = AggAccountState.NONE
            message = "未配置账号"
            return false
        }
        return try {
            ensureToken(context)
            listDevices(context)          // 验证接口（参考实现同款）
            state = AggAccountState.ONLINE
            message = "在线"
            true
        } catch (e: Exception) {
            state = AggAccountState.OFFLINE
            message = "登录态失效：${e.message ?: "未知错误"}"
            DiagLog.w(TAG, "[Wosee] 自动登录失败：${e.message}")
            false
        }
    }

    /** 退出登录：清除 token、密码与消息 JWT，保留账号名。 */
    override fun logout(context: Context) {
        WoseeLiveManager.stop()
        val cred = AggPrefs.loadCred(context, platform).toMutableMap()
        listOf("access_token", "refresh_token", "access_expires_at", "password", "device_id",
            "msg_jwt", "msg_jwt_saved_at").forEach { cred.remove(it) }
        AggPrefs.saveCred(context, platform, cred)
        state = AggAccountState.NONE
        message = "未登录"
    }

    /** 内部：调用 /v2/user/login。 */
    private fun doLogin(context: Context, username: String, password: String) {
        DiagLog.i(TAG, "[Wosee] 请求开放接口登录：${AggPrefs.maskedUser(username)}")
        val cred = AggPrefs.loadCred(context, platform)
        val appId = cred["app_id"].orEmpty().ifBlank { APP_ID }
        val body = JSONObject().put("username", username).put("pwd", password).toString()
        val obj = openApiCall("/v2/user/login", appId, "", body)
        val d = obj.optJSONObject("data") ?: JSONObject()
        if (obj.optInt("code", -1) != 200 || d.optString("access_token").isBlank()) {
            DiagLog.w(TAG, "[Wosee] 开放接口登录失败：code=${obj.optInt("code", -1)} msg=${obj.optString("msg")}")
            throw IllegalStateException("登录失败：code=${obj.optInt("code", -1)} ${obj.optString("msg")}")
        }
        DiagLog.i(TAG, "[Wosee] 开放接口登录成功，access_token 长度=${d.optString("access_token").length}")
        val expiresIn = d.optLong("expires_in", 3600)
        val updated = cred.toMutableMap()
        updated["access_token"] = d.optString("access_token")
        updated["refresh_token"] = d.optString("refresh_token").ifBlank { cred["refresh_token"].orEmpty() }
        updated["access_expires_at"] = (System.currentTimeMillis() / 1000 + expiresIn - 60).toString()
        AggPrefs.saveCred(context, platform, updated)
    }

    /** 内部：确保 access_token 有效（过期先 refresh，失败再重登）。 */
    private fun ensureToken(context: Context): String {
        val cred = AggPrefs.loadCred(context, platform)
        val tok = cred["access_token"].orEmpty()
        val expire = cred["access_expires_at"].orEmpty().toLongOrNull() ?: 0L
        val now = System.currentTimeMillis() / 1000
        if (tok.isNotBlank() && expire > now) return tok
        val refresh = cred["refresh_token"].orEmpty()
        val appId = cred["app_id"].orEmpty().ifBlank { APP_ID }
        if (refresh.isNotBlank()) {
            val obj = openApiCall("/v2/user/refresh_token", appId, refresh, "{}")
            val d = obj.optJSONObject("data") ?: JSONObject()
            if (obj.optInt("code", -1) == 200 && d.optString("access_token").isNotBlank()) {
                val updated = cred.toMutableMap()
                updated["access_token"] = d.optString("access_token")
                updated["refresh_token"] = d.optString("refresh_token").ifBlank { refresh }
                updated["access_expires_at"] =
                    (now + d.optLong("expires_in", 3600) - 60).toString()
                AggPrefs.saveCred(context, platform, updated)
                return d.optString("access_token")
            }
        }
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        if (user.isBlank() || pwd.isBlank()) throw IllegalStateException("Wosee登录态已过期，请重新登录")
        doLogin(context, user, pwd)
        return AggPrefs.loadCred(context, platform)["access_token"].orEmpty()
    }

    /** OpenAPI 调用（区分 token 与普通鉴权头；401 时自动强制重登一次）。 */
    private fun openApiCall(path: String, appId: String, auth: String, body: String?): JSONObject =
        openApiCallRaw(path, appId, auth, body)

    private fun openApiCallRaw(path: String, appId: String, auth: String, body: String?): JSONObject {
        val client: OkHttpClient = AggHttp.client
        val builder = Request.Builder().url(API + path)
        if (body != null) {
            builder.post(body.toRequestBody("application/json".toMediaType()))
        } else {
            builder.get()
        }
        builder.header("Content-Type", "application/json")
            .header("X-Tg-Platform", "web")
            .header("X-Tg-Sdk-Version", "216")
            .header("X-Tg-App-Pkgname", "")
            .header("Accept-Language", "zh-cn")
            .header("X-Tg-App-Id", appId)
        if (auth.isNotBlank() && auth != "token") builder.header("Authorization", auth)
        if (auth == "token") {
            // 调用方在 _post 中解析 token 后传入实际 token，这里不处理
        }
        return try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                JSONObject(text.ifBlank { "{}" })
            }
        } catch (e: Exception) {
            throw IllegalStateException("Wosee接口异常：${e.message}")
        }
    }

    /** 带账号鉴权的业务 POST（token 鉴权优先，401 强制重登重试一次）。 */
    private fun postWithAuth(context: Context, path: String, body: JSONObject): JSONObject {
        val cred = AggPrefs.loadCred(context, platform)
        val appId = cred["app_id"].orEmpty().ifBlank { APP_ID }
        var token = ensureToken(context)
        var obj = openApiCallRaw(path, appId, token, body.toString())
        if (obj.optInt("code", -1) == 401) {
            val user = cred["username"].orEmpty()
            val pwd = cred["password"].orEmpty()
            if (user.isNotBlank() && pwd.isNotBlank()) {
                doLogin(context, user, pwd)
                token = AggPrefs.loadCred(context, platform)["access_token"].orEmpty()
                obj = openApiCallRaw(path, appId, token, body.toString())
            }
        }
        if (obj.optInt("code", -1) != 200) {
            throw IllegalStateException("$path 失败 code=${obj.optInt("code", -1)} ${obj.optString("msg")}")
        }
        return obj
    }

    /** Wosee支持实时观看（PPCS UDP 直连打洞）。 */
    override val supportsLive: Boolean = true

    /** 获取直播播放源：启动 PPCS UDP 打洞会话并返回本地 MPEG-TS URL。 */
    override fun liveSource(context: Context, device: AggDevice): AggLiveSource? {
        DiagLog.i(TAG, "[Wosee] 启动实时观看：${device.name}（${device.deviceId}）")
        val url = WoseeLiveManager.start(context, device)
        DiagLog.i(TAG, "[Wosee] 本地直播地址已就绪：$url")
        return AggLiveSource(AggLiveKind.MPEG_TS, url)
    }

    /** 停止Wosee直播会话。 */
    override fun stopLive(deviceId: String) {
        DiagLog.i(TAG, "[Wosee] 请求停止直播会话：$deviceId")
        WoseeLiveManager.stop()
    }

    /** Wosee 支持直播录像（本地 TS 字节旁路写文件，收尾转 MP4）。 */
    override fun supportsRecord(device: AggDevice): Boolean = true

    /** 开始 Wosee 录像：生成路径并在当前直播会话上开启旁路录像。 */
    override fun startRecord(context: Context, device: AggDevice): String? {
        val path = LiveRecorder.newPath(context, device)
        return if (WoseeLiveManager.startRecord(path)) path else null
    }

    /** 结束 Wosee 录像：停止旁路录像并收尾发布到设置页所选目录。 */
    override fun stopRecord(context: Context, deviceId: String): String? {
        val raw = WoseeLiveManager.stopRecord() ?: return null
        return LiveRecorder.finalizeAndPublish(context, raw)
    }

    /** Wosee支持云对讲（依赖当前直播会话）。 */
    override fun supportsTalk(context: Context, device: AggDevice): Boolean = true

    /** 开始Wosee云对讲：复用直播 UDP 会话，818 启流后 ch5 上行麦克风。 */
    override fun startTalk(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        DiagLog.i(TAG, "[Wosee] 请求开始云对讲：${device.name}（${device.deviceId}）")
        return WoseeLiveManager.startTalk(onEvent, onLevel)
    }

    /** 结束Wosee云对讲。 */
    override fun stopTalk(deviceId: String) {
        DiagLog.i(TAG, "[Wosee] 请求结束云对讲：$deviceId")
        WoseeLiveManager.stopTalk()
    }

    /** Wosee 支持云台控制（四向圆盘，4096 短命令）。 */
    override fun supportsPtz(context: Context, device: AggDevice): Boolean = true

    /** 发送 Wosee 云台方向命令（h>0 右 / h<0 左，v>0 上 / v<0 下，(0,0) 停止忽略）。 */
    override fun sendPtz(deviceId: String, h: Int, v: Int): Boolean {
        val ok = WoseeLiveManager.sendPtz(h, v)
        if (h != 0 || v != 0) {
            DiagLog.i(TAG, "[Wosee] 云台命令（$deviceId）：h=$h v=$v 结果=$ok")
        }
        return ok
    }

    /**
     * 获取设备连接信息（/v2/device/connection + XOR 解密，对齐 wosee_cloud.get_connection_info）。
     *
     * @return 解密后的连接信息 JSON（含 pwd/ppcs/relay 等）
     */
    fun getConnectionInfo(context: Context, deviceId: String): JSONObject {
        val obj = postWithAuth(context, "/v2/device/connection", JSONObject().put("device_id", deviceId))
        val data = obj.optJSONObject("data") ?: throw IllegalStateException("Wosee连接信息响应为空")
        val enc = data.opt(deviceId)
            ?: throw IllegalStateException("Wosee连接信息响应缺少设备 $deviceId")
        val info = JSONObject()
        if (enc is String) {
            mergeDecryptedConnection(info, enc, "")
        } else if (enc is JSONObject) {
            val keys = enc.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = enc.opt(k)
                if (v is String && v.isNotBlank()) mergeDecryptedConnection(info, v, k)
            }
        }
        if (info.optString("pwd").isBlank()) {
            throw IllegalStateException("Wosee连接信息缺少 pwd（密钥）")
        }
        DiagLog.i(TAG, "[Wosee] 连接信息解密成功（DID=${info.optJSONObject("ppcs")?.optString("p2pid").orEmpty()}）")
        return info
    }

    /** XOR 解密连接信息条目并合并到目标 JSON。 */
    private fun mergeDecryptedConnection(dst: JSONObject, b64: String, fallbackKey: String) {
        val raw = AggCrypto.unb64(b64)
        val key = byteArrayOf(
            0xF0.toByte(), 0xE1.toByte(), 0xD2.toByte(), 0xC3.toByte(),
            0xB4.toByte(), 0xA5.toByte(), 0x96.toByte(), 0x87.toByte(),
        )
        val plain = ByteArray(raw.size) { i -> (raw[i].toInt() xor key[i % key.size].toInt()).toByte() }
        val text = String(plain, Charsets.UTF_8)
        val js = runCatching { JSONObject(text) }.getOrNull()
        if (js != null) {
            val keys = js.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = js.opt(k)
                if (v is String && (k == "ppcs" || k == "webrtc" || k == "tgwebrtc2") &&
                    (v.trimStart().startsWith("{") || v.trimStart().startsWith("["))
                ) {
                    val parsed = runCatching {
                        if (v.trimStart().startsWith("{")) JSONObject(v) else JSONArray(v)
                    }.getOrNull()
                    if (parsed != null) {
                        dst.put(k, parsed)
                        continue
                    }
                }
                dst.put(k, v)
            }
        } else {
            dst.put(fallbackKey, js ?: text)
        }
    }

    // 解析设备型号（优先顶层 model 字段，缺失时从嵌套的 ext_attrs JSON 中提取）
    private fun parseModel(x: JSONObject): String {
        /** 解析 Wosee 设备型号
         *
         * :param x: /v2/device/list 返回的单条设备对象
         * :return: 设备型号字符串（无法解析返回空串）
         */
        val direct = AggPrefs.cleanName(x.optString("model"))
        if (direct.isNotEmpty()) return direct
        val ext = runCatching { JSONObject(x.optString("ext_attrs")) }.getOrNull() ?: return ""
        return AggPrefs.cleanName(ext.optString("model"))
    }

    /** 拉取设备列表（uuid 设备 + 在线状态）。 */
    override fun listDevices(context: Context): List<AggDevice> {
        val obj = postWithAuth(context, "/v2/device/list", JSONObject().put("offset", 0).put("limit", 100))
        val data = obj.opt("data")
        val items: JSONArray = when (data) {
            is JSONObject -> data.optJSONArray("items") ?: JSONArray()
            is JSONArray -> data
            else -> JSONArray()
        }
        val ids = mutableListOf<String>()
        val rawItems = mutableListOf<JSONObject>()
        for (i in 0 until items.length()) {
            val x = items.optJSONObject(i) ?: continue
            val id = x.optString("device_id")
            if (id.isBlank()) continue
            rawItems.add(x)
            ids.add(id)
        }
        val onlineMap = mutableMapOf<String, Pair<Boolean, String>>()
        if (ids.isNotEmpty()) {
            try {
                val o = postWithAuth(
                    context, "/v2/device/online",
                    JSONObject().put("device_id", ids.joinToString(","))
                )
                val od = o.optJSONObject("data") ?: JSONObject()
                ids.forEach { id ->
                    val item = od.optJSONObject(id)
                    val isOn = item?.optBoolean("is_online", false) ?: false
                    val downAt = item?.optLong("down_at", 0) ?: 0L
                    val offlineStr = if (!isOn && downAt > 0) fmtOffline(downAt * 1000) else ""
                    onlineMap[id] = isOn to offlineStr
                }
            } catch (e: Exception) {
                DiagLog.w(TAG, "[Wosee] 在线状态查询失败：${e.message}")
            }
        }
        val out = rawItems.map { x ->
            val id = x.optString("device_id")
            val pair = onlineMap[id]
            val model = parseModel(x)
            AggDevice(
                platform = platform,
                deviceId = id,
                name = AggPrefs.cleanName(x.optString("device_name")).ifBlank { model }.ifBlank { "(未命名)" },
                online = pair?.first ?: x.optBoolean("is_online", false),
                model = model,
                offlineTime = pair?.second.orEmpty(),
            )
        }
        DiagLog.i(
            TAG,
            "[Wosee] 设备列表 ${out.size} 台（在线 ${out.count { it.online }}）：" +
                out.joinToString("、") { "${it.name}(${it.deviceId})${if (it.online) "在线" else "离线"}" },
        )
        return out
    }

    /** 消息云调用（返回 data 对象；非 200 抛异常）。 */
    private fun msgCall(context: Context, path: String, body: JSONObject): JSONObject {
        val text = AggHttp.postBody(
            MSG_API + path,
            body.toString(),
            headers = linkedMapOf(
                "Content-Type" to "application/json; charset=UTF-8",
                "User-Agent" to "okhttp/4.10.0",
            ),
            httpClient = AggHttp.client,
        )
        val obj = JSONObject(text)
        if (obj.optInt("code", -1) != 200) {
            DiagLog.w(TAG, "[Wosee] 消息云 $path 失败：code=${obj.optInt("code", -1)} msg=${obj.optString("msg")}")
            throw IllegalStateException("$path 失败 code=${obj.optInt("code", -1)} ${obj.optString("msg")}")
        }
        return obj.optJSONObject("data") ?: JSONObject()
    }

    /** 消息云 JWT（过期/缺失则用账号密码自动续期）。 */
    private fun msgToken(context: Context): String {
        val cred = AggPrefs.loadCred(context, platform)
        val tok = cred["msg_jwt"].orEmpty()
        if (tok.isNotBlank()) {
            val exp = jwtExp(tok)
            if (exp > System.currentTimeMillis() / 1000) return tok
        }
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        if (user.isBlank() || pwd.isBlank()) throw IllegalStateException("Wosee消息令牌不可用，请重新登录")
        val body = JSONObject().apply {
            put("X-Tg-App-Sdk-Version", "21558")
            put("X-Tg-Sdk-Version", "21558")
            put("app_version_no", "29539")
            put("appid", "5920020")
            put("appstore", "default")
            put("country_code", "CN")
            put("language", "zh-cn")
            put("pkgname", "com.tange365.wosee")
            put("platform", "android")
            put("username", user)
            put("pwd", pwd)
            put("version", "3.53.4")
            put("version_no", "29539")
        }
        DiagLog.i(TAG, "[Wosee] 消息云 JWT 过期/缺失，自动续期")
        val d = msgCall(context, "/app/user/login", body)
        val newTok = d.optString("token")
        if (newTok.isBlank()) throw IllegalStateException("Wosee消息登录未返回 token")
        val updated = cred.toMutableMap()
        updated["msg_jwt"] = newTok
        updated["msg_jwt_saved_at"] = (System.currentTimeMillis() / 1000).toString()
        AggPrefs.saveCred(context, platform, updated)
        return newTok
    }

    /** 解析 JWT 载荷中的 exp（失败返回 0）。 */
    private fun jwtExp(tok: String): Long = runCatching {
        val p = tok.split(".")[1]
        val pad = "=".repeat((4 - p.length % 4) % 4)
        val json = String(android.util.Base64.decode(p + pad, android.util.Base64.URL_SAFE))
        JSONObject(json).optLong("exp", 0)
    }.getOrDefault(0)

    /** 消息体系设备列表（数字 device_id + 名称 + 在线）。 */
    private fun msgDevices(context: Context): List<Triple<String, String, Boolean>> {
        val base = JSONObject().apply {
            put("X-Tg-App-Sdk-Version", "21558")
            put("X-Tg-Sdk-Version", "21558")
            put("app_version_no", "29539")
            put("appid", "5920020")
            put("appstore", "default")
            put("country_code", "CN")
            put("language", "zh-cn")
            put("pkgname", "com.tange365.wosee")
            put("platform", "android")
            put("page", "1")
            put("limit", "100")
            put("version", "3.53.4")
            put("version_no", "29539")
            put("token", msgToken(context))
        }
        val d = try {
            msgCall(context, "/app/v1/device/list", base)
        } catch (e: Exception) {
            if ((e.message ?: "").contains("51023")) {
                val updated = AggPrefs.loadCred(context, platform).toMutableMap()
                updated.remove("msg_jwt")
                AggPrefs.saveCred(context, platform, updated)
                base.put("token", msgToken(context))
                msgCall(context, "/app/v1/device/list", base)
            } else {
                throw e
            }
        }
        val list = d.optJSONArray("list") ?: JSONArray()
        val out = mutableListOf<Triple<String, String, Boolean>>()
        for (i in 0 until list.length()) {
            val x = list.optJSONObject(i) ?: continue
            val id = x.opt("id")?.toString() ?: continue
            if (id.isBlank() || id == "null") continue
            out.add(
                Triple(
                    id,
                    AggPrefs.cleanName(x.optString("name")),
                    x.optBoolean("is_online", false),
                ),
            )
        }
        return out
    }

    /** 拉取一页告警消息。 */
    private fun alarmPage(
        context: Context,
        deviceId: String,
        page: Int,
        limit: Int,
        startTs: Long,
        endTs: Long,
    ): JSONObject {
        val body = JSONObject().apply {
            put("X-Tg-App-Sdk-Version", "21558")
            put("X-Tg-Sdk-Version", "21558")
            put("app_version_no", "29539")
            put("appid", "5920020")
            put("appstore", "default")
            put("country_code", "CN")
            put("language", "zh-cn")
            put("limit", limit.toString())
            put("page", page.toString())
            put("message_type", JSONArray(MSG_TYPES))
            put("pkgname", "com.tange365.wosee")
            put("platform", "android")
            put("start_timestamp", startTs.toString())
            put("end_timestamp", endTs.toString())
            put("device_id", deviceId)
            put("version", "3.53.4")
            put("version_no", "29539")
            put("token", msgToken(context))
        }
        return try {
            msgCall(context, "/app/user/query/alarm_msg", body)
        } catch (e: Exception) {
            if ((e.message ?: "").contains("51023")) {
                val updated = AggPrefs.loadCred(context, platform).toMutableMap()
                updated.remove("msg_jwt")
                AggPrefs.saveCred(context, platform, updated)
                body.put("token", msgToken(context))
                msgCall(context, "/app/user/query/alarm_msg", body)
            } else {
                throw e
            }
        }
    }

    /** 消息体系设备列表：Wosee消息接口需用 /app/v1/device/list 数字设备 ID，不能用普通设备 uuid。 */
    override fun messageDevices(context: Context, devices: List<AggDevice>): List<Pair<String, String>> =
        runCatching { msgDevices(context).map { it.first to it.second } }.getOrDefault(emptyList())

    /**
     * 拉取Wosee告警（按消息体系数字设备逐台翻页，锚点双判停 + 逐页落库与回调）。
     *
     * 增量规则（对齐参考项目 wosee_adapter.alarm_messages）：
     * - 首次无锚点：拉最近 7 天全量；
     * - 有锚点：start_ts=锚点 ts，命中 last_mid 即停，或本页最早 ts < last_ts 越过即停；
     * - 完整拉取自然结束后才把锚点更新为本轮最新一条（中途退出不更新，下次自愈）。
     */
    override fun fetchMessages(
        context: Context,
        devices: List<AggDevice>,
        anchor: (String) -> Pair<String, Long>?,
        onDevice: (String, List<AggMessage>) -> Unit,
        onlyDeviceId: String?,
    ): Int {
        val alarms = msgDevices(context)
        if (alarms.isEmpty()) return 0
        val targets = if (onlyDeviceId.isNullOrBlank()) alarms else alarms.filter { it.first == onlyDeviceId }
        if (targets.isEmpty()) return 0
        val now = System.currentTimeMillis() / 1000
        var totalAdded = 0
        DiagLog.i(TAG, "[Wosee] 消息云设备 ${targets.size} 台：${targets.joinToString("、") { it.second.ifBlank { it.first } }}")
        for ((did, name, _) in targets) {
            val last = anchor(did)
            val lastMid = last?.first.orEmpty()
            val lastTs = last?.second ?: 0L
            val startTs = if (lastTs > 0) lastTs else now - 7 * 86400
            DiagLog.i(
                TAG,
                "[Wosee] 拉取告警：${name.ifBlank { did }}（id=$did）锚点=${lastMid.ifBlank { "无" }} ts=$lastTs 起始=$startTs",
            )
            var page = 1
            var deviceTop: AggMessage? = null
            while (page <= 50) {
                val data = alarmPage(context, did, page, 30, startTs, now)
                val items = data.optJSONArray("items") ?: JSONArray()
                if (items.length() == 0) break
                val batch = mutableListOf<AggMessage>()
                for (i in 0 until items.length()) {
                    val m = items.optJSONObject(i) ?: continue
                    val ts = m.optLong("start_ts", 0)
                    if (ts <= 0) continue
                    val mid = m.opt("msg_id")?.toString().orEmpty()
                    if (mid.isBlank()) continue
                    val tag = m.optString("tag")
                    val imagePath = m.optString("image_path")
                    batch.add(
                        AggMessage(
                            platform = platform,
                            deviceId = did,
                            msgId = mid,
                            startTs = ts,
                            startTime = m.optString("start_time"),
                            tag = tag,
                            tagName = m.optString("tag_name").ifBlank { TAG_LABELS[tag] ?: tag.ifBlank { "告警" } },
                            thumbnail = m.optString("thumbnail").ifBlank { imagePath },
                            nickname = AggPrefs.cleanName(m.optString("nickname"))
                                .ifBlank { AggPrefs.cleanName(name) }
                                .ifBlank { did },
                            imagePath = imagePath,
                            tagIcon = m.optString("tag_icon"),
                        )
                    )
                }
                DiagLog.i(TAG, "[Wosee] 告警 ${name.ifBlank { did }} 第 $page 页：原始 ${items.length()} 条，有效 ${batch.size} 条")
                var stop = false
                if (batch.isNotEmpty()) {
                    val ordered = batch.sortedWith(compareByDescending<AggMessage> { it.startTs }.thenBy { it.msgId })
                    val added = AggMessageStore.addItems(context, platform, did, ordered)
                    totalAdded += added
                    val top = ordered.first()
                    if (deviceTop == null || top.startTs > deviceTop!!.startTs) deviceTop = top
                    onDevice(did, ordered)
                    if (lastMid.isNotBlank() && ordered.any { it.msgId == lastMid }) {
                        stop = true
                        DiagLog.i(TAG, "[Wosee] 命中锚点消息，停止翻页（设备=$did 第 $page 页）")
                    }
                    if (!stop && lastTs > 0 && ordered.minOf { it.startTs } < lastTs) {
                        stop = true
                        DiagLog.i(TAG, "[Wosee] 本页最早早于锚点，停止翻页（设备=$did 第 $page 页）")
                    }
                }
                if (stop) break
                if (items.length() < 30) break
                page += 1
            }
            val top = deviceTop
            if (top != null && (lastTs <= 0 || top.startTs >= lastTs)) {
                AggMessageStore.setLastComplete(context, platform, did, top.msgId, top.startTs)
                DiagLog.i(TAG, "[Wosee] 锚点更新：设备=$did msg=${top.msgId} ts=${top.startTs}")
            }
        }
        DiagLog.i(TAG, "[Wosee] 告警拉取完成：新增 $totalAdded 条")
        return totalAdded
    }

    /**
     * 媒体重签：按目标时刻重新翻页找该 msg_id，取新签名 URL 并原位回写本地存储。
     *
     * 四重止损（对齐参考项目）：最多翻 10 页、同页检测、45 秒总时长预算、单页异常止损。
     */
    override fun refreshMessageMedia(context: Context, message: AggMessage): AggMessage? {
        val did = message.deviceId
        val targetTs = message.startTs
        if (did.isBlank() || targetTs <= 0) return null
        val t0 = System.currentTimeMillis()
        var prevFirst = ""
        var freshThumb = ""
        var freshPath = ""
        var page = 1
        while (page <= 10) {
            if (System.currentTimeMillis() - t0 > 45_000L) {
                DiagLog.w(TAG, "[Wosee] 重签翻页超时止损：设备=$did 已翻 $page 页")
                break
            }
            val arr = try {
                alarmPage(context, did, page, 50, targetTs - 3600, targetTs + 3600)
                    .optJSONArray("items") ?: JSONArray()
            } catch (e: Exception) {
                DiagLog.w(TAG, "[Wosee] 重签翻页异常止损：设备=$did 第 $page 页 ${e.message}")
                break
            }
            if (arr.length() == 0) break
            val first = arr.optJSONObject(0)?.opt("msg_id")?.toString().orEmpty()
            if (first.isNotBlank() && first == prevFirst) break
            prevFirst = first
            var oldest = Long.MAX_VALUE
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val ts = m.optLong("start_ts", 0L)
                if (ts > 0) oldest = minOf(oldest, ts)
                if (m.opt("msg_id")?.toString() == message.msgId) {
                    freshThumb = m.optString("thumbnail")
                    freshPath = m.optString("image_path")
                }
            }
            if (freshThumb.isNotBlank() || freshPath.isNotBlank()) break
            if (oldest != Long.MAX_VALUE && oldest < targetTs) break
            if (arr.length() < 50) break
            page += 1
        }
        if (freshThumb.isBlank() && freshPath.isBlank()) return null
        val newThumb = freshThumb.ifBlank { freshPath }
        AggMessageStore.updateItem(
            context, platform, did, message.msgId,
            mapOf("thumbnail" to newThumb, "image_path" to freshPath),
        )
        DiagLog.i(TAG, "[Wosee] 媒体重签成功：${message.msgId}")
        return message.copy(thumbnail = newThumb, imagePath = freshPath)
    }

    /**
     * 批量重签：翻页到 minTs 覆盖的所有消息，返回 msg_id → (thumbnail, image_path) 新签名表。
     *
     * 供预热器历史缺图补齐时一次性刷新签名（对齐参考项目 bulk_refresh_urls）。
     */
    fun bulkRefreshUrls(context: Context, deviceId: String, minTs: Long, maxPages: Int = 400): Map<String, Pair<String, String>> {
        val out = mutableMapOf<String, Pair<String, String>>()
        val now = System.currentTimeMillis() / 1000
        var page = 1
        while (page <= maxPages) {
            val arr = try {
                alarmPage(context, deviceId, page, 50, minTs, now).optJSONArray("items") ?: JSONArray()
            } catch (e: Exception) {
                DiagLog.w(TAG, "[Wosee] 批量重签失败（第 $page 页）：${e.message}")
                break
            }
            if (arr.length() == 0) break
            var oldest = Long.MAX_VALUE
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val mid = m.opt("msg_id")?.toString().orEmpty()
                val thumb = m.optString("thumbnail")
                val path = m.optString("image_path")
                if (mid.isNotBlank() && (thumb.isNotBlank() || path.isNotBlank())) {
                    out[mid] = thumb to path
                }
                val ts = m.optLong("start_ts", 0L)
                if (ts > 0) oldest = minOf(oldest, ts)
            }
            if (oldest != Long.MAX_VALUE && oldest < minTs) break
            if (arr.length() < 50) break
            page += 1
        }
        DiagLog.i(TAG, "[Wosee] 批量重签：翻 $page 页，覆盖 ${out.size} 条消息")
        return out
    }

    /** 毫秒时间戳 → "MM-dd HH:mm" 本地时间。 */
    private fun fmtOffline(ms: Long): String =
        runCatching { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms)) }
            .getOrDefault("")

    companion object {
        private const val API = "https://openapi-cn01.tange365.com"
        private const val MSG_API = "https://api-cn01.tange365.com"
        private const val APP_ID = "6527214"

        private val MSG_TYPES = listOf(
            "ai_summary", "motion", "sound", "body", "car", "livestock",
            "pet", "fire", "guard", "image_abnormal"
        )

        private val TAG_LABELS = mapOf(
            "ai_summary" to "AI哨兵", "motion" to "移动", "sound" to "声音", "body" to "人形",
            "car" to "车辆变化", "livestock" to "家畜", "pet" to "宠物", "fire" to "火焰",
            "guard" to "看守异常", "image_abnormal" to "画面异常",
        )
    }
}
