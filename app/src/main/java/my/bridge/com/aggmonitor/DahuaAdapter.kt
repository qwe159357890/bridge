package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private const val TAG = "聚合监控"

/**
 * 大华云联平台适配器（移植自参考项目 client/dahua/cloud.py 与 client/platforms/dahua_adapter.py）。
 *
 * 登录：getSalt → 双重 HmacMD5 → oauth/token；
 * 网关：X-DD-Signature 三层签名（9 行明文 HMAC-SHA256 + Content-MD5/Content-Signature）；
 * 设备：getDeviceListAndShareDeviceByCompanyId（SN / 名称 / 在线 / 型号 / playInfo）；
 * 告警：messagePage 全局告警 feed（按行内 deviceId 归位，缩略图链接为加密 DHAV，暂只展示文字）；
 * 实时观看：云端 getRtspUrl → 媒体节点伪 RTSP → DHAV 重组 + I 帧/音频 AES 解密 → 本地 MPEG-TS（DahuaLive.kt）。
 */
class DahuaAdapter : AggAdapter {

    override val platform: AggPlatform = AggPlatform.DAHUA

    @Volatile
    override var state: AggAccountState = AggAccountState.NONE

    @Volatile
    override var message: String = "未登录"

    private val lock = Any()

    @Volatile
    private var accessToken: String = ""

    @Volatile
    private var salt: String = ""

    @Volatile
    private var userId: String = ""

    @Volatile
    private var companyId: String = ""

    /** 读取已保存账号。 */
    override fun savedUsername(context: Context): String =
        AggPrefs.loadCred(context, platform)["username"].orEmpty()

    /** 账号密码登录：保存凭据并验证 oauth/token。 */
    override fun login(context: Context, usernameIn: String, password: String, remember: Boolean) {
        val cred = linkedMapOf("username" to usernameIn)
        if (remember && password.isNotEmpty()) cred["password"] = password
        AggPrefs.saveCred(context, platform, cred)
        try {
            passwordLogin(context, usernameIn, password)
            state = AggAccountState.ONLINE
            message = "在线"
            DiagLog.i(TAG, "[大华云联] 登录成功：${AggPrefs.maskedUser(usernameIn)}")
        } catch (e: Exception) {
            state = AggAccountState.ERROR
            message = e.message ?: "登录失败"
            DiagLog.w(TAG, "[大华云联] 登录失败：${e.message}")
            throw e
        }
    }

    /** 静默自动登录：凭据可用时重新获取短时令牌。 */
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
            passwordLogin(context, user, pwd)
            state = AggAccountState.ONLINE
            message = "在线"
            true
        } catch (e: Exception) {
            state = AggAccountState.OFFLINE
            message = "登录态失效：${e.message ?: "未知错误"}"
            DiagLog.w(TAG, "[大华云联] 自动登录失败：${e.message}")
            false
        }
    }

    /** 退出登录：清除会话与密码（保留账号名）。 */
    override fun logout(context: Context) {
        DahuaLiveManager.stop()
        synchronized(lock) {
            accessToken = ""
            salt = ""
            userId = ""
            companyId = ""
        }
        AggPrefs.saveCred(context, platform, linkedMapOf("username" to savedUsername(context)))
        state = AggAccountState.NONE
        message = "未登录"
    }

    /** 内部：账号密码登录获取 access_token / salt / userId / companyId。 */
    private fun passwordLogin(context: Context, user: String, pwd: String) {
        DiagLog.i(TAG, "[大华云联] 登录开始：${AggPrefs.maskedUser(user)}")
        val h = baseHeaders()
        val saltUrl = "$HOST/gateway/auth/user/getSalt?username=${AggCrypto.encRfc3986(user)}"
        val d = JSONObject(AggHttp.get(saltUrl, h, AggHttp.client))
        val data = d.optJSONObject("data") ?: throw IllegalStateException("大华 getSalt 响应异常")
        val saltVal = data.optString("salt")
        val random = data.optString("random")
        if (saltVal.isBlank() || random.isBlank()) throw IllegalStateException("大华 getSalt 缺少 salt/random")
        DiagLog.i(TAG, "[大华云联] getSalt 成功（salt 长度=${saltVal.length}）")
        val a = AggCrypto.hmacMd5Hex(saltVal, pwd)
        val sign = AggCrypto.hmacMd5Hex(random, a)
        val tokenUrl = "$HOST/gateway/auth/oauth/token?username=${AggCrypto.encRfc3986(user)}" +
            "&password=$sign&grant_type=password&scope=ui&client_id=litepc&client_secret=browser" +
            "&uniqueCode=pybridge001"
        val res = JSONObject(
            AggHttp.postBody(
                tokenUrl, "{}", headers = h, httpClient = AggHttp.client,
                contentType = "application/json;charset=utf-8",
            )
        )
        if (res.optString("code") != "0") {
            DiagLog.w(TAG, "[大华云联] oauth/token 失败：${res.toString().take(200)}")
            throw IllegalStateException("大华密码登录失败：${res.toString().take(160)}")
        }
        val rd = res.optJSONObject("data") ?: throw IllegalStateException("大华登录响应为空")
        val tok = rd.optString("access_token")
        val saltOut = rd.optString("salt")
        if (tok.isBlank()) throw IllegalStateException("大华登录未返回 access_token")
        DiagLog.i(TAG, "[大华云联] oauth/token 成功：userId=${rd.opt("userId")} companyId=${rd.optString("companyId")}")
        synchronized(lock) {
            accessToken = tok
            salt = saltOut.ifBlank { saltVal }
            userId = rd.opt("userId")?.toString().orEmpty()
            companyId = rd.optString("companyId").ifBlank { DEFAULT_COMPANY_ID }
        }
        val old = AggPrefs.loadCred(context, platform).toMutableMap()
        old["company_id"] = synchronized(lock) { companyId }
        AggPrefs.saveCred(context, platform, old)
    }

    /** 大华支持实时观看（云端 getRtspUrl + DHAV 纯协议解密）。 */
    override val supportsLive: Boolean = true

    /** 获取直播播放源：启动大华云端取流会话并返回本地 MPEG-TS URL。 */
    override fun liveSource(context: Context, device: AggDevice): AggLiveSource? {
        DiagLog.i(TAG, "[大华云联] 启动实时观看：${device.name}（SN=${device.deviceId}）")
        val url = DahuaLiveManager.start(context, device)
        DiagLog.i(TAG, "[大华云联] 本地直播地址已就绪：$url")
        return AggLiveSource(AggLiveKind.MPEG_TS, url)
    }

    /** 停止大华直播会话。 */
    override fun stopLive(deviceId: String) {
        DiagLog.i(TAG, "[大华云联] 请求停止直播会话：$deviceId")
        DahuaLiveManager.stop()
    }

    /** 大华支持直播录像（本地 TS 字节旁路写文件，收尾转 MP4）。 */
    override fun supportsRecord(device: AggDevice): Boolean = true

    /** 开始大华录像：生成路径并在当前直播会话上开启旁路录像。 */
    override fun startRecord(context: Context, device: AggDevice): String? {
        val path = LiveRecorder.newPath(context, device)
        return if (DahuaLiveManager.startRecord(path)) path else null
    }

    /** 结束大华录像：停止旁路录像并收尾发布到设置页所选目录。 */
    override fun stopRecord(context: Context, deviceId: String): String? {
        val raw = DahuaLiveManager.stopRecord() ?: return null
        return LiveRecorder.finalizeAndPublish(context, raw)
    }

    /** 内部：确保网关会话有效（token/salt 缺失时按保存的账号密码重登）。 */
    private fun ensureGatewaySession(context: Context) {
        val missing = synchronized(lock) { accessToken.isBlank() || salt.isBlank() }
        if (!missing) return
        val cred = AggPrefs.loadCred(context, platform)
        val user = cred["username"].orEmpty()
        val pwd = cred["password"].orEmpty()
        if (user.isBlank() || pwd.isBlank()) throw IllegalStateException("大华云联登录态已失效，请重新登录")
        passwordLogin(context, user, pwd)
    }

    /** 从 getToken 响应中提取 St_ 票据。 */
    private fun extractStToken(resp: JSONObject): String {
        val d = resp.opt("data")
        return when (d) {
            is String -> if (d.startsWith("St_")) d else ""
            is JSONObject -> d.optString("token").ifBlank { d.optString("data") }.takeIf { it.startsWith("St_") }.orEmpty()
            else -> ""
        }
    }

    /** 获取（并缓存）St_ 票据：有效期约 3 天，本地按 2 天内复用；失败自动重登重试一次。 */
    fun getStToken(context: Context): String {
        val cred = AggPrefs.loadCred(context, platform)
        val cached = cred["st_token"].orEmpty()
        val savedAt = cred["st_token_time"].orEmpty().toLongOrNull() ?: 0L
        val now = System.currentTimeMillis() / 1000
        if (cached.startsWith("St_") && savedAt > 0 && now - savedAt < 2 * 86400) return cached

        ensureGatewaySession(context)
        var resp = callGateway("GET", "/gateway//device/lechange/getToken")
        var st = extractStToken(resp)
        if (st.isBlank()) {
            DiagLog.w(TAG, "[大华云联] getToken 首次失败，重登后重试：${resp.toString().take(160)}")
            val user = cred["username"].orEmpty()
            val pwd = cred["password"].orEmpty()
            if (user.isNotBlank() && pwd.isNotBlank()) {
                passwordLogin(context, user, pwd)
                resp = callGateway("GET", "/gateway//device/lechange/getToken")
                st = extractStToken(resp)
            }
        }
        if (st.isBlank()) throw IllegalStateException("大华 getToken 失败：${resp.toString().take(200)}")
        val updated = AggPrefs.loadCred(context, platform).toMutableMap()
        updated["st_token"] = st
        updated["st_token_time"] = now.toString()
        AggPrefs.saveCred(context, platform, updated)
        DiagLog.i(TAG, "[大华云联] St_ 票据已刷新（长度=${st.length}）")
        return st
    }

    /** 获取设备当前直播媒体节点地址（getRtspUrl）。 */
    fun getLiveRtspUrl(context: Context, sn: String): String {
        val st = getStToken(context)
        return DahuaOpenApi.getRtspUrl(st, sn)
    }

    /** 基础请求头（与参考实现一致，签名体系的一部分）。 */
    private fun baseHeaders(): LinkedHashMap<String, String> = linkedMapOf(
        "accept" to "application/json, text/plain, */*",
        "content-type" to "application/json",
        "x-dd-client" to "windows",
        "clientid" to "100108",
        "x-dd-clientversion" to "",
        "x-dd-clienttype" to "pc",
        "x-dd-nonce" to "",
        "clienttype" to "8",
        "version" to "v8",
        "origin" to HOST,
        "referer" to "$HOST/xw/workbench/basic/videoSurveillance",
        "user-agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36 Edg/158.0.0.0",
    )

    /** 计算网关三层签名头。 */
    private fun signHeaders(method: String, urlPath: String, bodyJson: String): Map<String, String> {
        val tok: String
        val saltVal: String
        synchronized(lock) {
            tok = accessToken
            saltVal = salt
        }
        val ts = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        var norm = if (urlPath.startsWith("/gateway")) urlPath else "/gateway$urlPath"
        norm = norm.replace("/gateway//", "/gateway/")
        val contentSha = AggCrypto.sha256Hex(bodyJson)
        val lines = listOf(
            "url:$norm", "method:${method.uppercase()}", "content-type:application/json",
            "content-sha256:$contentSha", "x-dd-client:windows", "x-dd-clienttype:pc",
            "x-dd-clientversion:", "x-dd-time:$ts", "x-dd-nonce:$nonce",
        ).sorted()
        val sig = AggCrypto.hmacSha256Hex(saltVal, lines.joinToString("\n"))
        val h = baseHeaders()
        h["authorization"] = "Bearer $tok"
        h["timestamp"] = ts
        h["timeoffset"] = "-28800000"
        h["nonce"] = nonce
        h["x-dd-time"] = ts
        h["x-dd-nonce"] = nonce
        h["x-dd-signature"] = sig
        if (method.uppercase() == "POST") {
            val contentMd5 = AggCrypto.hmacMd5Hex(saltVal, "body=$bodyJson")
            h["content-md5"] = contentMd5
            val f = AggCrypto.md5Hex(saltVal + nonce + ts)
            h["content-signature"] = AggCrypto.b64(AggCrypto.unhex(AggCrypto.hmacSha256Hex(f, contentMd5)))
        }
        return h
    }

    /** 带签名调用网关接口（urlPath 原样保留双斜杠以匹配服务端路由）。 */
    private fun callGateway(method: String, urlPath: String, data: JSONObject? = null): JSONObject {
        val bodyJson = data?.toString() ?: "{}"
        val headers = signHeaders(method, urlPath, bodyJson)
        val text = if (method.uppercase() == "POST") {
            AggHttp.postBody(HOST + urlPath, bodyJson, headers, AggHttp.client)
        } else {
            AggHttp.get(HOST + urlPath, headers, AggHttp.client)
        }
        return JSONObject(text.ifBlank { "{}" })
    }

    /** 拉取设备列表。 */
    override fun listDevices(context: Context): List<AggDevice> {
        val cid = synchronized(lock) { companyId }.ifBlank {
            AggPrefs.loadCred(context, platform)["company_id"].orEmpty().ifBlank { DEFAULT_COMPANY_ID }
        }
        val body = JSONObject().apply {
            put("companyId", cid)
            put("page", 1)
            put("size", 100)
        }
        val r = callGateway(
            "POST",
            "/gateway/device/lechange/getDeviceListAndShareDeviceByCompanyId",
            body,
        )
        val arr = r.optJSONArray("data") ?: JSONArray()
        val out = mutableListOf<AggDevice>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            val sn = d.optString("deviceId")
            if (sn.isBlank()) continue
            val onlineStr = d.opt("status")?.toString() ?: d.opt("online")?.toString().orEmpty()
            val online = onlineStr.lowercase() in setOf("1", "online", "true")
            val statusTs = d.optString("lastStatusTimestamp").toLongOrNull() ?: 0L
            val offlineStr = if (!online && statusTs > 0) {
                runCatching {
                    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(statusTs))
                }.getOrDefault("")
            } else {
                ""
            }
            out.add(
                AggDevice(
                    platform = platform,
                    deviceId = sn,
                    name = d.optString("deviceName").ifBlank { d.optString("name").ifBlank { "(未命名)" } },
                    online = online,
                    model = d.optString("deviceModel").ifBlank {
                        d.optString("model").ifBlank { d.optString("deviceType") }
                    },
                    offlineTime = offlineStr,
                )
            )
        }
        DiagLog.i(
            TAG,
            "[大华云联] 设备列表 ${out.size} 台（在线 ${out.count { it.online }}）：" +
                out.joinToString("、") { "${it.name}(${it.deviceId})${if (it.online) "在线" else "离线"}" },
        )
        return out
    }

    /** 告警分页（全局 feed，按行内 deviceId 归位）。 */
    private fun messagePage(page: Int, pageSize: Int, days: Int): JSONArray {
        val now = java.time.LocalDateTime.now()
        val start = now.minusDays(days.toLong())
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val enc = { s: String -> s.replace(" ", "%20") }
        val uid = synchronized(lock) { userId }
        val urlPath = "/gateway//messagecenter/message/messagePage?pageSize=$pageSize&pageNum=$page" +
            "&msgTypes=1&createStartTime=${enc(start.format(fmt))}&createEndTime=${enc(now.format(fmt))}" +
            "&alarmType=&userId=$uid&status="
        val r = callGateway("GET", urlPath)
        val rows = r.optJSONObject("data")?.optJSONArray("rows") ?: JSONArray()
        DiagLog.i(TAG, "[大华云联] messagePage 第 $page 页（days=$days）-> ${rows.length()} 条")
        return rows
    }

    /**
     * 拉取大华告警：messagePage 全局 feed 单次分页 + 按行内 deviceId 分组归位。
     *
     * 增量规则（对齐参考项目 dahua_adapter.alarm_messages）：每设备独立锚点水位线，
     * 行 createTime <= 水位线或命中 last_mid 即标该设备完成；整页都老于最小水位线或
     * 不足一页退出；结束后逐设备回调 onDevice 并更新锚点。
     */
    override fun fetchMessages(
        context: Context,
        devices: List<AggDevice>,
        anchor: (String) -> Pair<String, Long>?,
        onDevice: (String, List<AggMessage>) -> Unit,
        onlyDeviceId: String?,
    ): Int {
        purgeMisfiled(context)
        ensureGatewaySession(context)
        var devs = devices.map { it.deviceId }.filter { it.isNotBlank() }
        if (!onlyDeviceId.isNullOrBlank()) {
            devs = listOf(onlyDeviceId)
        } else if (devs.isEmpty()) {
            devs = try {
                listDevices(context).map { it.deviceId }
            } catch (e: Exception) {
                DiagLog.w(TAG, "[大华云联] 告警拉取：设备列表失败：${e.message}")
                emptyList()
            }
        }
        if (devs.isEmpty()) return 0
        val now = System.currentTimeMillis() / 1000
        val starts = mutableMapOf<String, Long>()
        val lastMids = mutableMapOf<String, String>()
        for (did in devs) {
            val last = anchor(did)
            lastMids[did] = last?.first.orEmpty()
            starts[did] = last?.second?.takeIf { it > 0 } ?: (now - 7 * 86400)
        }
        val minStart = starts.values.minOrNull() ?: (now - 7 * 86400)
        val days = (((now - minStart) / 86400).toInt() + 1).coerceIn(7, 90)
        val zone = ZoneId.systemDefault()
        val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val done = mutableMapOf<String, Boolean>()
        val deviceTop = mutableMapOf<String, AggMessage>()
        val devBatch = mutableMapOf<String, MutableList<AggMessage>>()
        val limit = 30
        var page = 1
        var totalAdded = 0
        DiagLog.i(TAG, "[大华云联] 开始拉取告警：目标设备 ${starts.size} 台（${starts.keys.joinToString("、")}）")
        while (page <= 50 && !starts.keys.all { done[it] == true }) {
            val rows = messagePage(page, limit, days)
            if (rows.length() == 0) break
            var newestTs = 0L
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val rdev = row.optString("deviceId")
                if (!starts.containsKey(rdev) || done[rdev] == true) continue
                val ts = row.optLong("createTime", 0L) / 1000
                newestTs = maxOf(newestTs, ts)
                if (ts <= (starts[rdev] ?: 0L)) {
                    done[rdev] = true
                    continue
                }
                val urls = row.optJSONArray("origPictureUrls") ?: JSONArray()
                var jpg = ""
                var thumb = ""
                for (j in 0 until urls.length()) {
                    val u = urls.optString(j)
                    if (u.lowercase().contains(".jpg")) {
                        if (jpg.isBlank()) jpg = u
                        if (u.lowercase().contains("thumb_qcif") && thumb.isBlank()) thumb = u
                    }
                }
                if (thumb.isBlank()) thumb = jpg
                val tsStr = Instant.ofEpochSecond(ts).atZone(zone).toLocalDateTime().format(timeFmt)
                val mid = row.optString("id").ifBlank { row.optString("alarmId") }
                if (mid.isBlank()) continue
                val item = AggMessage(
                    platform = platform,
                    deviceId = rdev,
                    msgId = mid,
                    startTs = ts,
                    startTime = tsStr,
                    tag = row.optString("alarmType"),
                    tagName = row.optString("alarmTypeStr").ifBlank { row.optString("alarmType") },
                    thumbnail = thumb,
                    nickname = row.optString("deviceName"),
                    imagePath = jpg,
                    messageId = row.optString("messageId"),
                    channel = row.optString("channelName"),
                    statusStr = row.optString("statusStr"),
                )
                devBatch.getOrPut(rdev) { mutableListOf() }.add(item)
                val top = deviceTop[rdev]
                if (top == null || ts > top.startTs) deviceTop[rdev] = item
                if (mid == lastMids[rdev]) done[rdev] = true
            }
            if (newestTs <= minStart) break
            if (rows.length() < limit) break
            page += 1
        }
        for (did in devs) {
            val batch = devBatch[did].orEmpty()
            if (batch.isEmpty()) continue
            val ordered = batch.sortedWith(compareByDescending<AggMessage> { it.startTs }.thenBy { it.msgId })
            totalAdded += AggMessageStore.addItems(context, platform, did, ordered)
            onDevice(did, ordered)
            val top = deviceTop[did]
            if (top != null && top.startTs >= (starts[did] ?: 0L)) {
                AggMessageStore.setLastComplete(context, platform, did, top.msgId, top.startTs)
                DiagLog.i(TAG, "[大华云联] 锚点更新：设备=$did msg=${top.msgId} ts=${top.startTs}")
            }
        }
        DiagLog.i(TAG, "[大华云联] 告警拉取完成：新增 $totalAdded 条（翻页 $page 页）")
        return totalAdded
    }

    /**
     * 错位自愈：删除 device_id 与媒体 URL 内嵌 SN（/7_msgpic/<SN>_img/）不符的历史行。
     *
     * 幂等，每轮拉取前跑一遍（对齐参考项目 _purge_misfiled）。
     */
    private fun purgeMisfiled(context: Context): Int {
        var removed = 0
        try {
            val regex = Regex("/7_msgpic/([A-Za-z0-9]+)_img/")
            AggMessageStore.getDevices(context, platform).forEach { did ->
                AggMessageStore.getItems(context, platform, did).forEach { m ->
                    val match = regex.find(m.thumbnail)
                    val sn = match?.groupValues?.getOrNull(1)
                    if (sn != null && sn != did) {
                        if (AggMessageStore.deleteItem(context, platform, did, m.msgId)) removed++
                    }
                }
            }
            if (removed > 0) DiagLog.w(TAG, "[大华云联] 消息错位行自愈：删除 $removed 条")
        } catch (e: Exception) {
            DiagLog.w(TAG, "[大华云联] 错位行自愈失败（不影响拉取）：${e.message}")
        }
        return removed
    }

    /**
     * 大华告警图片获取：下载原字节后按 DHAV/HSEncrypt 解密为明文 JPEG。
     *
     * 列表缩略图优先我 qcif 小图（约 6KB），原图档优先 `_0.jpg` 大图；两者都只是 URL 不同，
     * 解密算法一致（密钥 = 设备 SN 二级派生，纯本地完成，无需 token/服务端协商）。
     *
     * @param big true=原图档，false=列表缩略图
     */
    override fun fetchMessageThumbnailBytes(context: Context, message: AggMessage, big: Boolean): ByteArray? {
        val url = if (big) {
            message.imagePath.ifBlank { message.thumbnail }
        } else {
            message.thumbnail.ifBlank { message.imagePath }
        }
        if (url.isBlank()) return null
        return try {
            val raw = AggHttp.getBytes(
                url,
                mapOf("User-Agent" to "okhttp/4.9.3"),
                AggHttp.trustAllClient,
            )
            if (raw.isEmpty()) {
                DiagLog.w(TAG, "[大华云联] 告警图片下载为空：${message.msgId}（big=$big）")
                null
            } else if (DahuaDhavDecrypt.isJpeg(raw)) {
                raw
            } else {
                DahuaDhavDecrypt.decrypt(raw, message.deviceId).also {
                    if (it == null) {
                        DiagLog.w(
                            TAG,
                            "[大华云联] 告警图片解密失败：${message.msgId}（SN=${message.deviceId}，${raw.size}B，big=$big）",
                        )
                    }
                }
            }
        } catch (e: Exception) {
            DiagLog.w(TAG, "[大华云联] 告警图片下载失败：${message.msgId}（big=$big）${e.message}")
            null
        }
    }

    /** 媒体重签：经 alarmMessage/info/<message_id> 取新签名 URL 并回写本地存储。 */
    override fun refreshMessageMedia(context: Context, message: AggMessage): AggMessage? {
        val mid = message.messageId
        if (mid.isBlank()) return null
        return try {
            ensureGatewaySession(context)
            val r = callGateway("GET", "/gateway//messagecenter/alarmMessage/info/$mid")
            val data = r.optJSONObject("data") ?: JSONObject()
            val urls = data.optJSONArray("origPictureUrls") ?: JSONArray()
            var jpg = ""
            var thumb = ""
            for (j in 0 until urls.length()) {
                val u = urls.optString(j)
                if (u.lowercase().contains(".jpg")) {
                    if (jpg.isBlank()) jpg = u
                    if (u.lowercase().contains("thumb_qcif") && thumb.isBlank()) thumb = u
                }
            }
            if (jpg.isBlank()) return null
            val finalThumb = thumb.ifBlank { jpg }
            AggMessageStore.updateItem(
                context, platform, message.deviceId, message.msgId,
                mapOf("thumbnail" to finalThumb, "image_path" to jpg),
            )
            message.copy(thumbnail = finalThumb, imagePath = jpg)
        } catch (e: Exception) {
            DiagLog.w(TAG, "[大华云联] 媒体重签失败：${message.msgId} ${e.message}")
            null
        }
    }

    companion object {
        private const val HOST = "https://smb.cloud-dahua.com"
        private const val DEFAULT_COMPANY_ID = "701359971"
    }
}
