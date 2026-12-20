package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.Random

private const val TAG = "聚合监控"

/**
 * 乔安智联平台适配器（移植自参考项目 core/cloud/qiaoan_cloud_api.py 与
 * client/platforms/qiaoan_adapter.py）。
 *
 * 云端协议：SecHttp（X25519 ECDH + AES-256-GCM 全加密通道）调用
 *   /v5/am/login（密码 AES-128-CFB）与 /v5/am/queryDeviceList；
 * 设备：uid / devicePwd（解密盐）/ jooanDeviceInfo（nickName/isOnline/deviceModel/p2pType），
 *       双镜头 TUTK 机型按 uid#0 球机 / uid#1 枪机拆卡；
 * 告警：/v2/event/list_warn_msg 按天逐日拉取（warn_date 8 位数字）；
 * 实时观看：P1 暂未接入 TUTK/OVT 原生 SDK（后续阶段单独攻坚）。
 */
class QiaoanAdapter : AggAdapter {

    override val platform: AggPlatform = AggPlatform.QIAOAN

    @Volatile
    override var state: AggAccountState = AggAccountState.NONE

    @Volatile
    override var message: String = "未登录"

    private val lock = Any()

    /** SecHttp 客户端密钥对与共享密钥（首次使用时生成）。 */
    private var privKey: ByteArray? = null
    private var pubKey: ByteArray? = null
    private var ssKey: ByteArray? = null

    @Volatile
    private var userId: String = ""

    @Volatile
    private var token: String = ""

    @Volatile
    private var loginTs: Long = 0L

    @Volatile
    private var phone: String = ""

    @Volatile
    private var password: String = ""

    /** 读取已保存账号。 */
    override fun savedUsername(context: Context): String =
        AggPrefs.loadCred(context, platform)["username"].orEmpty()

    /** 账号密码登录：保存凭据并走加密通道验证登录。 */
    override fun login(context: Context, usernameIn: String, passwordIn: String, remember: Boolean) {
        val cred = linkedMapOf("username" to usernameIn)
        if (remember && passwordIn.isNotEmpty()) cred["password"] = passwordIn
        AggPrefs.saveCred(context, platform, cred)
        try {
            ensureSec()
            synchronized(lock) {
                phone = usernameIn
                password = passwordIn
                userId = ""
                token = ""
                loginTs = 0L
            }
            doLogin()
            state = AggAccountState.ONLINE
            message = "在线"
            DiagLog.i(TAG, "[乔安智联] 登录成功：${AggPrefs.maskedUser(usernameIn)}")
        } catch (e: Exception) {
            state = AggAccountState.ERROR
            message = e.message ?: "登录失败"
            DiagLog.w(TAG, "[乔安智联] 登录失败：${e.message}")
            throw e
        }
    }

    /** 静默自动登录：凭据齐全时重走加密通道登录。 */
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
            ensureSec()
            synchronized(lock) {
                phone = user
                password = pwd
                userId = ""
                token = ""
                loginTs = 0L
            }
            doLogin()
            state = AggAccountState.ONLINE
            message = "在线"
            true
        } catch (e: Exception) {
            state = AggAccountState.OFFLINE
            message = "登录态失效：${e.message ?: "未知错误"}"
            DiagLog.w(TAG, "[乔安智联] 自动登录失败：${e.message}")
            false
        }
    }

    /** 退出登录：清除 token 与保存的密码（保留账号名，与参考实现一致）。 */
    override fun logout(context: Context) {
        QiaoanLiveManager.stop()
        synchronized(lock) {
            userId = ""
            token = ""
            loginTs = 0L
            password = ""
        }
        val cred = linkedMapOf("username" to savedUsername(context))
        AggPrefs.saveCred(context, platform, cred)
        state = AggAccountState.NONE
        message = "未登录"
    }

    /** 内部：初始化 X25519 客户端密钥与共享密钥。 */
    private fun ensureSec() {
        if (privKey != null && pubKey != null && ssKey != null) return
        val (priv, pub) = AggCrypto.x25519KeyPair()
        val shared = AggCrypto.x25519Agreement(priv, SERVER_PUB_RAW)
        privKey = priv
        pubKey = pub
        ssKey = shared
    }

    /** 内部：执行 /v5/am/login（参考实现登录时连调两次，此处保持一致）。 */
    private fun doLogin() {
        val p: String
        val pwd: String
        synchronized(lock) {
            p = phone
            pwd = password
        }
        if (p.isBlank() || pwd.isBlank()) throw IllegalStateException("乔安智联未配置账号密码")
        DiagLog.i(TAG, "[乔安智联] 开始加密通道登录：${AggPrefs.maskedUser(p)}")
        val body = buildLoginBody(p, pwd)
        val resp = secRequest("/v5/am/login", body)
        val b = resp.optJSONObject("body") ?: JSONObject()
        val uid = b.optString("user_id")
        val tok = b.optString("token")
        if (uid.isBlank() || tok.isBlank()) {
            DiagLog.w(TAG, "[乔安智联] 登录响应缺凭据：${resp.toString().take(200)}")
            throw IllegalStateException("乔安云登录失败：${resp.toString().take(150)}")
        }
        synchronized(lock) {
            userId = uid
            token = tok
            loginTs = System.currentTimeMillis() / 1000
        }
        state = AggAccountState.ONLINE
        message = "在线"
        DiagLog.i(TAG, "[乔安智联] 加密通道登录成功：user_id=$uid token 长度=${tok.length}")
    }

    /** 内部：内存账号字段为空时从已保存凭据补齐（消息页先于启动自动登录时也能登录拉告警）。 */
    private fun ensureCredFromStore(context: Context) {
        val need = synchronized(lock) { phone.isBlank() || password.isBlank() }
        if (!need) return
        val cred = AggPrefs.loadCred(context, platform)
        val u = cred["username"].orEmpty()
        val p = cred["password"].orEmpty()
        if (u.isNotBlank() && p.isNotBlank()) {
            synchronized(lock) {
                if (phone.isBlank()) phone = u
                if (password.isBlank()) password = p
            }
        }
    }

    /** 内部：构造登录请求体（AES-128-CFB 加密密码）。 */
    private fun buildLoginBody(phoneIn: String, pwd: String): JSONObject {
        val key = derivePasswordKey(phoneIn)
        val iv = AggCrypto.randomBytes(16)
        val plain = pwd.toByteArray(Charsets.UTF_8)
        val encrypted = AggCrypto.aesCfb128EncryptWithIv(key, iv, plain)
        val passwordEnc = AggCrypto.b64(encrypted)
        return JSONObject().apply {
            put("header", JSONObject().apply {
                put("seqno", genSeqno())
                put("package_name", PACKAGE_NAME)
                put("client_version", APP_VERSION)
                put("phone_model", PHONE_MODEL)
                put("language", LANGUAGE)
            })
            put("login_mode", "0")
            put("phone_no", phoneIn)
            put("password", passwordEnc)
            put("app_version", APP_VERSION)
            put("phone_model", PHONE_MODEL)
            put("system_version", SYSTEM_VERSION)
            put("client_id", CLIENT_ID)
            put("package_name", PACKAGE_NAME)
            put("phone_brand", PHONE_BRAND)
        }
    }

    /** 派生登录密码密钥：'QiaoAn'+包名+手机号+机型 取后 16 位。 */
    private fun derivePasswordKey(phoneIn: String): ByteArray {
        var s = "QiaoAn" + PACKAGE_NAME + phoneIn + PHONE_MODEL
        s = if (s.length >= 16) s.takeLast(16) else s.padEnd(16, 'A')
        return s.toByteArray(Charsets.UTF_8)
    }

    /** 生成请求序号：yyyyMMddHHmmssSSS + 13 位随机数字。 */
    private fun genSeqno(): String {
        val ts = SimpleDateFormat("yyyyMMddHHmmssSSS", Locale.US).format(Date())
        val rnd = (1..13).joinToString("") { Random().nextInt(10).toString() }
        return ts + rnd
    }

    /** 生成 12 字节 GCM nonce：4 字节随机数字 + 8 字节小端毫秒时间戳。 */
    private fun genNonce(): ByteArray {
        val out = ByteArray(12)
        val r = Random()
        for (i in 0 until 4) out[i] = r.nextInt(10).toByte()
        var ms = System.currentTimeMillis()
        for (i in 0 until 8) {
            out[4 + i] = (ms and 0xff).toByte()
            ms = ms ushr 8
        }
        return out
    }

    /** SecHttp 加密请求：请求体/响应体均 AES-256-GCM（X25519 协商密钥 + 同一 nonce）。 */
    private fun secRequest(path: String, body: JSONObject): JSONObject {
        ensureSec()
        val priv = privKey!!
        val pub = pubKey!!
        val ss = ssKey!!
        val nonce = genNonce()
        val payload = body.toString().toByteArray(Charsets.UTF_8)
        val ct = AggCrypto.aesGcmEncrypt(ss, nonce, payload)
        val pubHex = "302a300506032b656e032100" + AggCrypto.hex(pub)
        val nonceHeader = AggCrypto.b64(nonce).replace("/", "_").replace("+", "-")
        val req = Request.Builder().url(MAIN_URL + path)
            .post(ct.toRequestBody("application/octet-stream".toMediaType()))
            .header("Content-Type", "application/octet-stream")
            .header("X-Sec-Content-Type", "application/json")
            .header("X-Sec-PublicKey", pubHex)
            .header("X-Nonce", nonceHeader)
            .header("User-Agent", "okhttp/4.9.3")
            .build()
        AggHttp.trustAllClient.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                DiagLog.w(TAG, "[乔安智联] $path HTTP ${resp.code}")
                throw IllegalStateException("乔安云 HTTP ${resp.code}")
            }
            val pt = AggCrypto.aesGcmDecrypt(ss, nonce, bytes)
            val text = String(pt, Charsets.UTF_8)
            val json = JSONObject(text)
            val err = json.optString("error_code", "0")
            DiagLog.i(TAG, "[乔安智联] $path -> HTTP ${resp.code} 密文${bytes.size}B 明文${text.length}字符 error_code=$err")
            return json
        }
    }

    /** 内部：确保登录态有效（token 6 小时 TTL，过期或强制时重登）。 */
    private fun ensureLogin(force: Boolean = false) {
        val now = System.currentTimeMillis() / 1000
        synchronized(lock) {
            if (!force && token.isNotBlank() && now - loginTs < TOKEN_TTL_SECONDS) return
        }
        doLogin()
    }

    /** 业务请求（服务端返回 token 失效 E_000_003 时强制重登重试一次）。 */
    private fun checkedRequest(path: String, bodyBuilder: () -> JSONObject): JSONObject {
        ensureLogin()
        var resp = secRequest(path, bodyBuilder())
        val err = resp.optString("error_code", "0")
        if (err == "E_000_003") {
            ensureLogin(force = true)
            resp = secRequest(path, bodyBuilder())
        }
        val err2 = resp.optString("error_code", "0")
        if (err2 != "0" && err2.isNotBlank()) {
            throw IllegalStateException("$path 报错 $err2：${resp.optString("error_msg").take(100)}")
        }
        return resp
    }

    /** 登录后通用 header（user_id / token 等）。 */
    private fun buildHeader(): JSONObject = JSONObject().apply {
        put("seqno", genSeqno())
        put("package_name", PACKAGE_NAME)
        put("client_version", APP_VERSION)
        put("phone_model", PHONE_MODEL)
        put("language", LANGUAGE)
        put("user_id", userId)
        put("token", token)
        put("sdkVersion", SDK_VERSION)
        put("appid", "")
    }

    /** 拉取原始设备行（含 uid/devicePwd/jooanDeviceInfo/binocularLensType）。 */
    private fun deviceRows(): List<JSONObject> {
        val resp = checkedRequest("/v5/am/queryDeviceList") {
            JSONObject().put("header", buildHeader())
        }
        val rows = resp.optJSONObject("data")?.optJSONArray("rows") ?: JSONArray()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    /** 从设备行提取显示名。 */
    private fun rowName(row: JSONObject): String {
        val jdi = row.optJSONObject("jooanDeviceInfo") ?: JSONObject()
        return jdi.optString("nickName").ifBlank {
            row.optString("deviceName").ifBlank {
                row.optString("name").ifBlank { row.optString("uid") }
            }
        }
    }

    /** 拉取设备列表（双镜头 TUTK 机型拆球机/枪机两张卡）。 */
    override fun listDevices(context: Context): List<AggDevice> {
        val rows = deviceRows()
        val out = mutableListOf<AggDevice>()
        for (row in rows) {
            val uid = row.optString("uid")
            if (uid.isBlank()) continue
            val jdi = row.optJSONObject("jooanDeviceInfo") ?: JSONObject()
            val rawOnline = jdi.opt("isOnline") ?: row.opt("online") ?: row.opt("is_online")
            val online = if (rawOnline == null) true else rawOnline.toString().uppercase() in setOf("Y", "1", "TRUE")
            val name = rowName(row)
            val model = jdi.optString("deviceModel")
            val p2pType = jdi.optInt("p2pType", 0)
            val p2pPwd = row.optString("devicePwd").ifBlank { row.optString("p2pPwd") }
            val binocular = row.optInt("binocularLensType", 0)
            val offlineMs = row.optLong("mqttOfflineTime", 0)
            val offlineStr = if (!online && offlineMs > 0) {
                runCatching {
                    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(offlineMs))
                }.getOrDefault("")
            } else {
                ""
            }
            if (p2pType == 0 && binocular != 0) {
                out.add(
                    AggDevice(
                        platform, "$uid#0", "$name 球机", online, model,
                        offlineTime = offlineStr, p2pPwd = p2pPwd, p2pType = p2pType,
                    )
                )
                out.add(
                    AggDevice(
                        platform, "$uid#1", "$name 枪机", online, model,
                        offlineTime = offlineStr, p2pPwd = p2pPwd, p2pType = p2pType,
                    )
                )
            } else {
                out.add(
                    AggDevice(
                        platform, uid, name.ifBlank { uid }, online, model,
                        offlineTime = offlineStr, p2pPwd = p2pPwd, p2pType = p2pType,
                    )
                )
            }
        }
        DiagLog.i(
            TAG,
            "[乔安智联] 设备列表 ${out.size} 台（在线 ${out.count { it.online }}）：" +
                out.joinToString("、") { "${it.name}(${it.deviceId})${if (it.online) "在线" else "离线"}" },
        )
        return out
    }

    /** 拉取某设备某天的报警消息（自动翻页 + eid 去重）。 */
    private fun listWarnMsgs(uid: String, warnDate: String): List<JSONObject> {
        val pageSize = 20
        val seen = mutableSetOf<String>()
        val all = mutableListOf<JSONObject>()
        var retried = false
        var index = 1
        while (index <= 10) {
            val hdr = buildHeader()
            hdr.put("device_list", JSONArray().put(uid))
            val body = JSONObject().apply {
                put("warn_date", warnDate)
                put("page", JSONObject().apply {
                    put("mode", 1); put("from", 0); put("size", pageSize); put("index", index)
                })
                put("header", hdr)
            }
            val resp = secRequest("/v2/event/list_warn_msg", body)
            val err = resp.optString("error_code", "0")
            if (err == "E_000_003" && !retried) {
                ensureLogin(force = true)
                retried = true
                continue
            }
            if (err != "0" && err.isNotBlank()) {
                throw IllegalStateException("list_warn_msg 报错 $err：${resp.optString("error_msg").take(100)}")
            }
            val msgs = resp.optJSONObject("body_info")?.optJSONArray("warn_msg_list") ?: JSONArray()
            val fresh = mutableListOf<JSONObject>()
            for (i in 0 until msgs.length()) {
                val m = msgs.optJSONObject(i) ?: continue
                val eid = m.optString("eid").ifBlank {
                    m.optString("id").ifBlank { m.optString("rowKey").ifBlank { m.optString("event_id") } }
                }
                if (eid.isNotBlank() && seen.add(eid)) fresh.add(m)
                else if (eid.isBlank()) fresh.add(m)
            }
            all.addAll(fresh)
            if (fresh.isEmpty()) break          // 服务端忽略 index 时后续页全是重复项，直接停
            if (msgs.length() < pageSize) break
            index += 1
        }
        return all
    }

    /**
     * 单条云端消息转统一消息模型（保留解密盐与 event_file 私有字段）。
     *
     * @param m list_warn_msg 单条消息
     * @param uid 设备云端 UID
     * @param name 设备显示名
     * @param salt 设备解密盐
     * @param fallbackDay 日期兜底（当天字符串）
     */
    private fun rowToMessage(m: JSONObject, uid: String, name: String, salt: String, fallbackDay: String): AggMessage? {
        val zone = ZoneId.systemDefault()
        val fullFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val etype = m.opt("event_type")?.toString().orEmpty()
        val typeName = m.optString("event_type_name").ifBlank {
            m.optString("bm_event_type_name").ifBlank { EVENT_TYPE_NAMES[etype] ?: "告警$etype" }
        }
        val dateStr = m.optString("event_date").ifBlank { fallbackDay }
        val timeStr = m.optString("event_time")
        val efile = m.optString("event_file")
        var ts = 0L
        val parts = efile.split("-")
        if (parts.size > 1) {
            val seg = parts[1].substringBefore("_")
            if (seg.isNotEmpty() && seg.all { it.isDigit() }) ts = seg.toLong()
        }
        if (ts <= 0L) {
            ts = runCatching {
                java.time.LocalDateTime.parse("$dateStr $timeStr", fullFmt).atZone(zone).toEpochSecond()
            }.getOrDefault(0L)
        }
        if (ts <= 0L) return null
        val eid = m.optString("eid").ifBlank {
            m.optString("id").ifBlank { m.optString("rowKey").ifBlank { m.optString("event_id") } }
        }
        if (eid.isBlank()) return null
        val imgUrl = m.optString("event_file_url")
        val thumb = if (imgUrl.contains("/image/")) imgUrl else ""
        val tag = EVENT_TYPE_TAG[etype] ?: "qiaoan_$etype"
        return AggMessage(
            platform = platform,
            deviceId = uid,
            msgId = "qiaoan_$eid",
            startTs = ts,
            startTime = "$dateStr $timeStr".trim(),
            tag = tag,
            tagName = typeName,
            thumbnail = thumb,
            nickname = name.ifBlank { uid },
            imagePath = thumb,
            salt = salt,
            efile = efile,
        )
    }

    /**
     * 拉取乔安告警：今天起往回最多 7 天逐天拉取，锚点命中/越过即停。
     *
     * 对齐参考项目 qiaoan_adapter.alarm_messages：
     * - 每设备独立锚点 (msg_id, start_ts)，conv 全量落库（add_items 幂等去重）；
     * - 命中 last_mid 即停或当天最早 ts < last_ts 越过即停；
     * - 每天有消息即回调 onDevice，完整拉取自然结束后更新锚点。
     */
    override fun fetchMessages(
        context: Context,
        devices: List<AggDevice>,
        anchor: (String) -> Pair<String, Long>?,
        onDevice: (String, List<AggMessage>) -> Unit,
        onlyDeviceId: String?,
    ): Int {
        ensureCredFromStore(context)
        ensureLogin()
        val rows = deviceRows()
        if (rows.isEmpty()) return 0
        var totalAdded = 0
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dayFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val saltMap = mutableMapOf<String, String>()
        val nameMap = mutableMapOf<String, String>()
        for (row in rows) {
            val uid = row.optString("uid")
            if (uid.isBlank()) continue
            saltMap[uid] = row.optString("devicePwd").ifBlank { row.optString("p2pPwd") }
            nameMap[uid] = rowName(row)
        }
        var uids = nameMap.keys.toList()
        if (!onlyDeviceId.isNullOrBlank()) {
            val want = onlyDeviceId.substringBefore("#")
            uids = if (uids.contains(want)) listOf(want) else emptyList()
        }
        for (uid in uids) {
            val name = nameMap[uid].orEmpty()
            val salt = saltMap[uid].orEmpty()
            val last = anchor(uid)
            val lastMid = last?.first.orEmpty()
            val lastTs = last?.second ?: 0L
            DiagLog.i(TAG, "[乔安智联] 拉取告警：${name.ifBlank { uid }}（uid=$uid）锚点=${lastMid.ifBlank { "无" }} ts=$lastTs")
            var deviceTop: AggMessage? = null
            for (d in 0 until 7) {
                val day = today.minusDays(d.toLong())
                val warnDate = day.format(dayFmt)
                val dayStr = day.format(dateFmt)
                val msgs = try {
                    listWarnMsgs(uid, warnDate)
                } catch (e: Exception) {
                    DiagLog.w(TAG, "[乔安智联] 拉取消息失败（$uid $warnDate）：${e.message}")
                    continue
                }
                if (msgs.isEmpty()) continue
                val conv = msgs.mapNotNull { rowToMessage(it, uid, name, salt, dayStr) }
                var stop = false
                if (conv.isNotEmpty()) {
                    val ordered = conv.sortedWith(compareByDescending<AggMessage> { it.startTs }.thenBy { it.msgId })
                    totalAdded += AggMessageStore.addItems(context, platform, uid, ordered)
                    onDevice(uid, ordered)
                    val top = ordered.first()
                    if (deviceTop == null || top.startTs > deviceTop!!.startTs) deviceTop = top
                    if (lastMid.isNotBlank() && ordered.any { it.msgId == lastMid }) {
                        stop = true
                        DiagLog.i(TAG, "[乔安智联] 命中锚点消息，停止回溯（设备=$uid 日期=$warnDate）")
                    }
                    if (!stop && lastTs > 0 && ordered.minOf { it.startTs } < lastTs) {
                        stop = true
                        DiagLog.i(TAG, "[乔安智联] 当天最早早于锚点，停止回溯（设备=$uid 日期=$warnDate）")
                    }
                }
                if (stop) break
            }
            val top = deviceTop
            if (top != null && (lastTs <= 0 || top.startTs >= lastTs)) {
                AggMessageStore.setLastComplete(context, platform, uid, top.msgId, top.startTs)
                DiagLog.i(TAG, "[乔安智联] 锚点更新：设备=$uid msg=${top.msgId} ts=${top.startTs}")
            }
        }
        DiagLog.i(TAG, "[乔安智联] 告警拉取完成：新增 $totalAdded 条")
        return totalAdded
    }

    /**
     * 下载并解密乔安告警截图（OVT 新款 _enc.jpg 走 AES-256-CTR，老款明文直下）。
     *
     * 对齐参考项目 qiaoan_adapter.decrypt_alarm_image：
     * key = md5("<uid>&<salt>&Jooan&<报警Unix秒>") 的 32 位 hex 作为 AES-256 密钥，IV=key 前 16 位。
     */
    private fun decryptAlarmImage(message: AggMessage): ByteArray? {
        val url = message.thumbnail.ifBlank { message.imagePath }
        if (url.isBlank()) return null
        return try {
            val data = AggHttp.getBytes(
                url,
                mapOf("User-Agent" to "okhttp/4.9.3"),
                AggHttp.trustAllClient,
            )
            if (!message.efile.contains("_enc")) {
                if (data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()) data else null
            } else {
                val parts = message.efile.split("-")
                val ts = parts.getOrNull(1)?.substringBefore("_").orEmpty()
                if (ts.isBlank() || !ts.all { it.isDigit() } || message.salt.isBlank()) {
                    null
                } else {
                    val keyStr = AggCrypto.md5Hex("${message.deviceId}&${message.salt}&Jooan&$ts")
                    val keyBytes = keyStr.toByteArray(Charsets.US_ASCII)
                    val iv = keyStr.substring(0, 16).toByteArray(Charsets.US_ASCII)
                    val plain = AggCrypto.aesCtr(keyBytes, iv, data)
                    if (plain.size >= 2 && plain[0] == 0xFF.toByte() && plain[1] == 0xD8.toByte()) plain else null
                }
            }
        } catch (e: Exception) {
            DiagLog.w(TAG, "[乔安智联] 告警截图下载/解密失败：${message.msgId} ${e.message}")
            null
        }
    }

    /** 平台特殊缩略图/原图：乔安缩略图即原图，下载后按机型解密返回 JPEG 字节。 */
    override fun fetchMessageThumbnailBytes(context: Context, message: AggMessage, big: Boolean): ByteArray? =
        decryptAlarmImage(message)

    /** 媒体重签：按消息日期重查当天列表，取新 event_file_url 并回写存储。 */
    override fun refreshMessageMedia(context: Context, message: AggMessage): AggMessage? {
        val did = message.deviceId
        val st = message.startTime
        val day = if (st.length >= 10) st.substring(0, 10).replace("-", "") else ""
        if (did.isBlank() || day.isBlank()) return null
        return try {
            ensureCredFromStore(context)
            ensureLogin()
            val rows = listWarnMsgs(did, day)
            var fresh: AggMessage? = null
            for (m in rows) {
                val item = rowToMessage(m, did, message.nickname, message.salt, st.take(10)) ?: continue
                if (item.msgId != message.msgId) continue
                if (item.thumbnail.contains("/image/")) {
                    AggMessageStore.updateItem(
                        context, platform, did, message.msgId,
                        mapOf("thumbnail" to item.thumbnail, "image_path" to item.thumbnail),
                    )
                    fresh = message.copy(thumbnail = item.thumbnail, imagePath = item.thumbnail)
                }
                break
            }
            fresh
        } catch (e: Exception) {
            DiagLog.w(TAG, "[乔安智联] 媒体重签失败：${message.msgId} ${e.message}")
            null
        }
    }

    /** 乔安实时观看参数（UID/P2P 密码/P2P 类型/选定通道）。 */
    data class QiaoanLiveParams(
        val uid: String,
        val pwd: String,
        val p2pType: Int,
        val selectedChannel: Int,
    )

    /** 乔安支持实时观看（TUTK 老款直连 + JaRTC/OVT 新款 I420 编码转 TS）。 */
    override val supportsLive: Boolean = true

    /** 获取直播播放源：启动乔安会话并返回本地 MPEG-TS URL。 */
    override fun liveSource(context: Context, device: AggDevice): AggLiveSource? {
        DiagLog.i(TAG, "[乔安智联] 启动实时观看：${device.name}（${device.deviceId}）")
        val url = QiaoanLiveManager.start(context, device)
        DiagLog.i(TAG, "[乔安智联] 本地直播地址已就绪：$url")
        return AggLiveSource(AggLiveKind.MPEG_TS, url)
    }

    /** 停止乔安直播会话。 */
    override fun stopLive(deviceId: String) {
        DiagLog.i(TAG, "[乔安智联] 请求停止直播会话：$deviceId")
        QiaoanLiveManager.stop()
    }

    /** 乔安支持直播录像（本地 TS 字节旁路写文件，收尾转 MP4）。 */
    override fun supportsRecord(device: AggDevice): Boolean = true

    /** 开始乔安录像：生成路径并在当前直播会话上开启旁路录像。 */
    override fun startRecord(context: Context, device: AggDevice): String? {
        val path = LiveRecorder.newPath(context, device)
        return if (QiaoanLiveManager.startRecord(path)) path else null
    }

    /** 结束乔安录像：停止旁路录像并收尾发布到设置页所选目录。 */
    override fun stopRecord(context: Context, deviceId: String): String? {
        val raw = QiaoanLiveManager.stopRecord() ?: return null
        return LiveRecorder.finalizeAndPublish(context, raw)
    }

    /** 乔安支持云对讲（TUTK 老款自采上行、OVT 新款走 SDK 麦克风）。 */
    override fun supportsTalk(context: Context, device: AggDevice): Boolean = true

    /** 开始乔安云对讲。 */
    override fun startTalk(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        DiagLog.i(TAG, "[乔安智联] 请求开始云对讲：${device.name}（${device.deviceId}）")
        return QiaoanLiveManager.startTalk(device, onEvent, onLevel)
    }

    /** 结束乔安云对讲。 */
    override fun stopTalk(deviceId: String) {
        DiagLog.i(TAG, "[乔安智联] 请求结束云对讲：$deviceId")
        QiaoanLiveManager.stopTalk()
    }

    /** 乔安支持云台（球机/OVT；TUTK 单看枪机 #1 无云台）。 */
    override fun supportsPtz(context: Context, device: AggDevice): Boolean {
        if (device.p2pType == 0 && device.deviceId.endsWith("#1")) return false
        return true
    }

    /** 发送乔安云台方向命令（0x11001，TUTK 发球机 ch0，OVT 走 SDK）。 */
    override fun sendPtz(deviceId: String, h: Int, v: Int): Boolean {
        val ok = QiaoanLiveManager.sendPtz(deviceId, h, v)
        DiagLog.i(TAG, "[乔安智联] 云台命令（$deviceId）：h=$h v=$v 结果=$ok")
        return ok
    }

    /**
     * 获取设备直播参数：优先用列表缓存；缺失时重新拉取设备行补齐（UID/密码/P2P 类型）。
     */
    fun liveParams(context: Context, device: AggDevice): QiaoanLiveParams {
        val rawId = device.deviceId
        val uid = rawId.substringBefore("#")
        val ch = rawId.substringAfter("#", "").toIntOrNull() ?: 0
        var pwd = device.p2pPwd
        var p2pType = device.p2pType
        if (pwd.isBlank()) {
            DiagLog.i(TAG, "[乔安智联] 缓存缺少 P2P 密码，重新拉取设备列表补齐：$uid")
            val rows = deviceRows()
            val row = rows.firstOrNull { it.optString("uid") == uid }
                ?: throw IllegalStateException("未找到乔安设备 $uid")
            pwd = row.optString("devicePwd").ifBlank { row.optString("p2pPwd") }
            val jdi = row.optJSONObject("jooanDeviceInfo") ?: JSONObject()
            p2pType = jdi.optInt("p2pType", 0)
        }
        if (pwd.isBlank()) throw IllegalStateException("乔安设备缺少 P2P 密码（uid=$uid）")
        DiagLog.i(
            TAG,
            "[乔安智联] 直播参数：uid=$uid p2pType=${if (p2pType == 1) "OVT/JaRTC" else "TUTK"} 通道=$ch 密码长度=${pwd.length}",
        )
        return QiaoanLiveParams(uid, pwd, p2pType, ch)
    }

    companion object {
        private const val MAIN_URL = "https://qacloudapi.jooancloud.com"
        private const val PACKAGE_NAME = "com.jooan.qiaoanzhilian"
        private const val APP_VERSION = "5.3.22.66"
        private const val CLIENT_ID = "2FOOMZMA6ZNH2U36ANQO"
        private const val PHONE_MODEL = "LE2110"
        private const val PHONE_BRAND = "OnePlus"
        private const val SYSTEM_VERSION = "12"
        private const val LANGUAGE = "zh_CN"
        private const val SDK_VERSION = "1.3.5.08"
        private const val TOKEN_TTL_SECONDS = 6 * 3600

        private val SERVER_PUB_RAW = AggCrypto.unhex("70785cd6207fee382af57d3d8c3a787244d35c038a70f3a6ef101a88e0c5a57e")

        private val EVENT_TYPE_NAMES = mapOf(
            "0" to "移动侦测", "102" to "人形侦测", "105" to "宠物侦测",
            "107" to "车辆侦测", "106" to "哭声侦测",
        )

        private val EVENT_TYPE_TAG = mapOf(
            "0" to "motion", "102" to "body", "105" to "pet", "107" to "car", "106" to "sound",
        )
    }
}
