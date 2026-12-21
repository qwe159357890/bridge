package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "聚合监控[GST]"

/**
 * 和家亲 GST-G360-CM 云端链路（移植自参考项目 gst_events.py / gst_pc_live.py）。
 *
 * 负责：
 * 1. nhe oauth token 获取与缓存：优先缓存 → 临期 refreshToken 续期 → 最后才走
 *    密码登录链 + `/oauth/third/auth/login`（避免频繁顶掉手机 App 会话）；
 * 2. vrs 入口解析（api-media region → soul region → 固定域名）；
 * 3. 最近事件 / 时间轴事件接口与统一 AggMessage 转换；
 * 4. 事件回放起止区间解析（供 SD 卡缩略图使用）。
 */
object GstCloud {

    /** GST 设备数字 SN（消息设备标识）。 */
    const val GST_SN = "4999050000030783"

    /** GST 设备在 nhe / relay 体系的源设备 ID。 */
    const val NHE_DEVICE_ID = GstRelay.NHE_DEVICE_ID

    private const val CLIENT_ID = "148cd55a-2eb"
    private const val PRODUCT_SECRET = "3CpNGOkDe7iB313pdFdR"
    private const val SOUL_BASE = "https://soul-media.camera.komect.com"
    private const val API_MEDIA = "https://api-media.camera.komect.com"
    private const val VRS_BASE_FALLBACK = "https://file-gy-node-media.camera.komect.com:50443"
    private const val DEVICE_UUID = "864457040909498"
    private const val CLOUD_DID = 296975976L

    private const val CACHE_KEY_TOKEN = "token"
    private const val CACHE_KEY_REFRESH = "refreshToken"
    private const val CACHE_KEY_EXPIRE = "expireAt"
    private const val CACHE_KEY_UNIFIED = "unifiedId"

    private const val REFRESH_MARGIN_SEC = 12 * 3600L
    private const val TOKEN_TTL_FALLBACK_SEC = (3.5 * 86400).toLong()

    private val lock = Any()

    /** vrs 入口内存缓存（对齐参考项目全局 _CDS_BASE）。 */
    @Volatile
    private var vrsBaseCache: String = ""

    /** 已识别为 GST 云栈的设备 SN 集合（由和家亲适配器按型号/类型库/fullInfo 动态登记）。 */
    private val gstSns: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** 登记/更新某设备是否属于 GST 云栈（多机型多设备动态判定，不再只认固定 SN）。 */
    fun registerGstSn(deviceId: String, isGst: Boolean) {
        val sn = deviceId.trim()
        if (sn.isEmpty()) return
        if (isGst) gstSns.add(sn) else gstSns.remove(sn)
    }

    /** 清空动态登记的 GST 设备集合（和家亲退出登录时调用；固定 SN 兜底仍保留）。 */
    fun clearGstRegistry() {
        gstSns.clear()
    }

    /** 判断设备标识是否 GST 云栈设备（动态识别集合 + 历史固定 SN 兜底）。 */
    fun isGstSn(deviceId: String): Boolean = deviceId == GST_SN || gstSns.contains(deviceId)

    /**
     * 读取 nhe 会话缓存摘要（供设备信息弹窗展示，不返回令牌明文）。
     *
     * @param context 应用上下文
     * @return 含 cached / expireAt / uid / did / unifiedId / clientId / mobile / refreshCached 的 JSON
     */
    fun tokenStatus(context: Context): JSONObject {
        val c = AggPrefs.gstNheCache(context) ?: JSONObject()
        return JSONObject().apply {
            put("cached", c.optString(CACHE_KEY_TOKEN).isNotBlank())
            put("expireAt", c.optLong(CACHE_KEY_EXPIRE, 0L))
            put("uid", c.optString("uid"))
            put("did", c.optString("did"))
            put("unifiedId", c.optString(CACHE_KEY_UNIFIED).ifBlank { c.optString("uid") })
            put("clientId", c.optString("clientId").ifBlank { CLIENT_ID })
            put("mobile", c.optString("mobile"))
            put("refreshCached", c.optString(CACHE_KEY_REFRESH).isNotBlank())
        }
    }

    /** URL 编码（空格编码为 %20）。 */
    private fun urlEnc(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** 表单编码（保持插入顺序）。 */
    private fun formBody(params: Map<String, String>): String =
        params.entries.joinToString("&") { "${urlEnc(it.key)}=${urlEnc(it.value)}" }

    /**
     * 获取 nhe oauth token（不反复触发完整登录，按参考项目缓存/续期策略）。
     */
    fun getToken(context: Context, forceRefresh: Boolean = false): String {
        synchronized(lock) {
            val now = System.currentTimeMillis() / 1000
            val cache = AggPrefs.gstNheCache(context)
            val token = cache?.optString(CACHE_KEY_TOKEN).orEmpty()
            val rt = cache?.optString(CACHE_KEY_REFRESH).orEmpty()
            val expireAt = cache?.optLong(CACHE_KEY_EXPIRE, 0L) ?: 0L

            if (!forceRefresh && token.isNotBlank() && expireAt > 0 && now < expireAt - REFRESH_MARGIN_SEC) {
                return token
            }
            if (rt.isNotBlank()) {
                DiagLog.i(TAG, "[GST] nhe token 临期/强制刷新，尝试 refreshToken 续期")
                val refreshed = refreshToken(context, rt, token)
                if (refreshed.isNotBlank()) return refreshed
                if (!forceRefresh && token.isNotBlank() && now < expireAt) {
                    DiagLog.w(TAG, "[GST] refreshToken 失败但旧 token 未过期，继续使用旧 token")
                    return token
                }
            }
            DiagLog.i(TAG, "[GST] nhe token 缓存缺失/过期，走和家亲账号链重新登录并换取 nhe token")
            val data = thirdAuthLogin(context)
            return data
        }
    }

    /** 用 refreshToken 换新 accessToken（失败返回空串，不抛异常）。 */
    private fun refreshToken(context: Context, refreshToken: String, oldToken: String): String {
        return try {
            val body = JSONObject().put(
                "data",
                JSONObject().put("refreshToken", refreshToken).put("grantType", "refresh_token"),
            ).toString()
            val j = nhePostJson(SOUL_BASE, "/oauth/token", body, oldToken)
            if (j == null || j.optInt("code", -1) != 200) {
                DiagLog.w(TAG, "[GST] oauth/token 刷新失败：${j?.toString()?.take(160) ?: "空响应"}")
                return ""
            }
            val d = j.optJSONObject("data") ?: return ""
            val newToken = d.optString("accessToken").ifBlank { d.optString("token") }
            if (newToken.isBlank()) {
                DiagLog.w(TAG, "[GST] oauth/token 响应缺 accessToken")
                return ""
            }
            val newRt = d.optString("refreshToken").ifBlank { refreshToken }
            val expireAt = normalizeExpire(d.opt("expireDate"))
            val cache = AggPrefs.gstNheCache(context) ?: JSONObject()
            cache.put(CACHE_KEY_TOKEN, newToken)
            cache.put(CACHE_KEY_REFRESH, newRt)
            cache.put(CACHE_KEY_EXPIRE, expireAt)
            if (d.has("unifiedId")) cache.put(CACHE_KEY_UNIFIED, d.optString("unifiedId"))
            AggPrefs.saveGstNheCache(context, cache)
            DiagLog.i(TAG, "[GST] nhe token 已通过 refreshToken 续期（新 token 长度=${newToken.length}）")
            newToken
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] refreshToken 请求异常：${e.message}")
            ""
        }
    }

    /** 走和家亲密码登录链拿 videoToken，再兑换 nhe oauth token 并写入缓存。 */
    private fun thirdAuthLogin(context: Context): String {
        val adapter = AggMonitorStore.adapter(AggPlatform.HEJIAQIN) as? HejiaqinAdapter
            ?: throw IllegalStateException("GST nhe 登录失败：和家亲适配器不可用")
        var (user, videoToken) = adapter.gstAuth(context, forceRelogin = false)
        if (user.isBlank() || videoToken.isBlank()) {
            val cred = AggPrefs.loadCred(context, AggPlatform.HEJIAQIN)
            user = cred["username"].orEmpty()
            videoToken = cred["videoToken"].orEmpty()
        }
        if (user.isBlank() || videoToken.isBlank()) {
            throw IllegalStateException("GST nhe 登录失败：缺失和家亲账号/videoToken")
        }
        try {
            return doThirdAuth(context, user, videoToken)
        } catch (e: Exception) {
            // videoToken 可能已过期：强制重走一次和家亲登录链再试
            DiagLog.w(TAG, "[GST] 首次 third/auth 失败，强制重登和家亲获取新 videoToken 后重试：${e.message}")
            val pair = adapter.gstAuth(context, forceRelogin = true)
            return doThirdAuth(context, pair.first, pair.second)
        }
    }

    /** 调用 api-media /oauth/third/auth/login 换取 nhe token 并缓存。 */
    private fun doThirdAuth(context: Context, user: String, videoToken: String): String {
        val extra = JSONObject().apply {
            put("phone", user)
            put("appName", "hejiaqin")
            put("deviceId", DEVICE_UUID)
            put("version", "10.13.0")
            put("deviceType", "ANDROID")
            put("token", videoToken)
        }.toString()
        val url = "$API_MEDIA/oauth/third/auth/login?client_id=$CLIENT_ID" +
            "&login_type=BiFang&account=${urlEnc(user)}" +
            "&extra=${urlEnc(extra)}&sig=00000000000000000000000000000000"
        DiagLog.i(TAG, "[GST] 请求 oauth/third/auth/login 换取 nhe token：${AggPrefs.maskedUser(user)}")
        val text = AggHttp.postBody(
            url, "",
            headers = linkedMapOf("User-Agent" to "okhttp/4.11.0"),
            httpClient = AggHttp.trustAllClient,
            contentType = "application/x-www-form-urlencoded",
        )
        val j = JSONObject(text)
        val d = j.optJSONObject("data") ?: throw IllegalStateException("GST nhe oauth 登录失败：${text.take(200)}")
        val token = d.optString("token")
        if (token.isBlank()) throw IllegalStateException("GST nhe oauth 未返回 token：${text.take(200)}")
        val cache = JSONObject().apply {
            put(CACHE_KEY_TOKEN, token)
            put(CACHE_KEY_REFRESH, d.optString("refreshToken"))
            put(CACHE_KEY_EXPIRE, normalizeExpire(d.opt("expireDate")))
            put(CACHE_KEY_UNIFIED, d.optString("unifiedId").ifBlank { d.optString("uid") })
            if (d.has("uid")) put("uid", d.optString("uid"))
            if (d.has("did")) put("did", d.optString("did"))
            if (d.has("clientId")) put("clientId", d.optString("clientId"))
            if (d.has("mobile")) put("mobile", d.optString("mobile"))
        }
        AggPrefs.saveGstNheCache(context, cache)
        DiagLog.i(TAG, "[GST] nhe oauth 登录成功：token 长度=${token.length} unifiedId=${d.optString("unifiedId")}")
        return token
    }

    /** expireDate 兼容毫秒/秒两种形态；无效回退 3.5 天。 */
    private fun normalizeExpire(raw: Any?): Long {
        val v = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
        if (v <= 0) return System.currentTimeMillis() / 1000 + TOKEN_TTL_FALLBACK_SEC
        val sec = (if (v > 1e12) v / 1000.0 else v).toLong()
        return if (sec > 0) sec else System.currentTimeMillis() / 1000 + TOKEN_TTL_FALLBACK_SEC
    }

    /** NHE JSON POST（带 Accept-Sign/userToken 头，失败返回 null）。 */
    private fun nhePostJson(base: String, path: String, body: String, token: String): JSONObject? {
        return try {
            val ts = System.currentTimeMillis().toString()
            val headers = linkedMapOf(
                "User-Agent" to "okhttp/4.11.0",
                "Content-Type" to "application/json; charset=utf-8",
                "Request-Version" to "1",
                "Accept-AccessKey" to CLIENT_ID,
                "Accept-Time" to ts,
                "Accept-Sign" to GstSign.acceptSign(CLIENT_ID, ts, path, PRODUCT_SECRET, body),
                "userToken" to token,
                "shareId" to "",
            )
            val text = AggHttp.postBody(base + path, body, headers, AggHttp.trustAllClient)
            JSONObject(text)
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] NHE 请求失败 $path：${e.message}")
            null
        }
    }

    /** 解析当前生效的 vrs 入口（api-media region → soul region → 固定域名）。 */
    fun resolveVrsBase(token: String): String {
        vrsBaseCache.takeIf { it.isNotBlank() }?.let { return it }
        var base = ""
        try {
            val nowMs = System.currentTimeMillis()
            val params = linkedMapOf(
                "token" to token,
                "client_id" to CLIENT_ID,
                "device_id" to NHE_DEVICE_ID,
                "timestamp" to nowMs.toString(),
            )
            params["sign"] = GstSign.signMd5V1(PRODUCT_SECRET, params)
            val text = AggHttp.postBody(
                "$API_MEDIA/app/v2/region/list",
                formBody(params),
                linkedMapOf("User-Agent" to "okhttp/4.11.0"),
                AggHttp.trustAllClient,
                "application/x-www-form-urlencoded",
            )
            val j = JSONObject(text)
            val regs = j.optJSONObject("data")?.optJSONArray("regionList")
            if (regs != null) {
                for (i in 0 until regs.length()) {
                    val reg = regs.optJSONObject(i) ?: continue
                    if (!reg.isNull("end_time")) {
                        val end = reg.optLong("end_time", 0L)
                        if (end > 0 && end < nowMs) continue
                    }
                    val cds = reg.optString("cds_url").trimEnd('/')
                    if (cds.isNotBlank()) {
                        base = if (cds.endsWith("/cds")) cds.dropLast(4) else cds
                        break
                    }
                }
            }
            DiagLog.i(TAG, "[GST] region/api-media cds_url 解析：${base.ifBlank { "空" }}")
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] api-media region 解析失败：${e.message}")
        }
        if (base.isBlank()) {
            val j = nhePostJson(
                SOUL_BASE,
                "/device/region/v2/list",
                JSONObject().put("data", JSONObject().put("deviceId", NHE_DEVICE_ID)).toString(),
                token,
            )
            val arr = j?.optJSONArray("data")
            val nowMs = System.currentTimeMillis()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val reg = arr.optJSONObject(i) ?: continue
                    val end = reg.optLong("endTime", 0L)
                    if (end > 0 && end < nowMs) continue
                    val addr = reg.optJSONObject("serverAddresses")?.optString("vrs_server").orEmpty()
                    if (addr.isNotBlank()) {
                        base = addr.trimEnd('/')
                        break
                    }
                }
            }
            DiagLog.i(TAG, "[GST] region/soul vrs_server 解析：${base.ifBlank { "空" }}")
        }
        if (base.isBlank()) {
            base = VRS_BASE_FALLBACK
            DiagLog.w(TAG, "[GST] region 接口未解析到入口，回退固定 VRS：$base")
        }
        vrsBaseCache = base
        return base
    }

    /** 表单 POST Cdn 事件接口（返回响应文本；非 200 抛异常）。 */
    private fun cdnPostForm(base: String, path: String, params: Map<String, String>, token: String): String {
        val ts = System.currentTimeMillis().toString()
        val headers = linkedMapOf(
            "User-Agent" to "okhttp/4.11.0",
            "Accept-AccessKey" to CLIENT_ID,
            "Accept-Time" to ts,
            "Accept-Sign" to GstSign.acceptSign(CLIENT_ID, ts, path, PRODUCT_SECRET, ""),
            "token" to token,
        )
        return AggHttp.postBody(
            base.trimEnd('/') + path,
            formBody(params),
            headers,
            AggHttp.trustAllClient,
            "application/x-www-form-urlencoded",
        )
    }

    /** 拉取最近事件列表（recently/list，返回事件对象列表，通常新→旧）。 */
    private fun fetchRecentEvents(context: Context, token: String, limit: Int = 50): List<JSONObject> {
        val base = resolveVrsBase(token)
        val params = linkedMapOf(
            "token" to token,
            "client_id" to CLIENT_ID,
            "device_id" to NHE_DEVICE_ID,
            "channel_id" to "2",
            "limit_num" to limit.toString(),
        )
        params["sig"] = GstSign.signMd5V1(PRODUCT_SECRET, params)
        val text = cdnPostForm(base, "/lecam/v1/event/recently/list", params, token)
        val out = mutableListOf<JSONObject>()
        val json: Any? = runCatching {
            val t = text.trimStart()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t)
        }.getOrNull()
        when (json) {
            is JSONArray -> collectEvents(json, out)
            is JSONObject -> collectEvents(json.optJSONArray("data"), out)
        }
        DiagLog.i(TAG, "[GST] recently/list 拉取事件 ${out.size} 条（limit=$limit）")
        return out
    }

    /** 从设备数组里展开 events。 */
    private fun collectEvents(arr: JSONArray?, out: MutableList<JSONObject>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val dev = arr.optJSONObject(i) ?: continue
            val evs = dev.optJSONArray("events") ?: continue
            for (j in 0 until evs.length()) {
                evs.optJSONObject(j)?.let { out.add(it) }
            }
        }
    }

    /** 拉取时间轴事件列表（/timeline/event/list，带真实 startTime/endTime）。 */
    private fun fetchTimelineEvents(context: Context, token: String, startMs: Long, endMs: Long): List<JSONObject> {
        if (token.isBlank()) return emptyList()
        val nowMs = System.currentTimeMillis()
        val end = if (endMs > 0) endMs else nowMs
        val start = if (startMs > 0) startMs else end - 7 * 86400L * 1000
        val base = resolveVrsBase(token).trimEnd('/')
        val body = JSONObject().put(
            "data",
            JSONObject()
                .put("cloudDid", CLOUD_DID)
                .put("startTime", start)
                .put("endTime", end)
                .put("pageSize", 100),
        ).toString()
        val j = nhePostJson(base, "/timeline/event/list", body, token)
        if (j == null || j.optInt("code", -1) != 200) {
            DiagLog.w(TAG, "[GST] timeline/event/list 响应异常：${j?.toString()?.take(180) ?: "空"}")
            return emptyList()
        }
        val arr = j.optJSONObject("data")?.optJSONArray("eventList")
        val out = mutableListOf<JSONObject>()
        if (arr != null) {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
        }
        DiagLog.i(TAG, "[GST] timeline/event/list 返回事件 ${out.size} 条（范围 $start ~ $end）")
        return out
    }

    /** eventType → (tag, 中文名)（对齐参考项目 EVENT_TYPE_MAP）。 */
    private fun eventTypeTag(etype: Int): Pair<String, String> = when (etype) {
        1 -> "motion" to "移动侦测"
        2 -> "sound" to "声音侦测"
        3 -> "face" to "人脸检测"
        4 -> "body" to "人形检测"
        13 -> "motion" to "PIR 侦测"
        16, 18, 19, 131 -> "doorbell" to "门铃呼叫"
        56 -> "tamper" to "防拆告警"
        62 -> "region" to "区域入侵"
        64 -> "parabola" to "高空抛物"
        65 -> "ebike" to "电动车检测"
        1502 -> "motion" to "移动侦测"
        else -> "gst_$etype" to "事件 $etype"
    }

    /**
     * 拉取 GST 告警消息（recently/list + timeline 补齐真实时长，转为统一 AggMessage）。
     */
    fun fetchGstAlarms(
        context: Context,
        deviceId: String,
        deviceName: String,
        sinceTs: Long,
    ): List<AggMessage> {
        val token = getToken(context)
        if (token.isBlank()) throw IllegalStateException("GST nhe token 为空")
        val evs = fetchRecentEvents(context, token, 50)
        if (evs.isEmpty()) return emptyList()

        // 用时间轴事件列表补齐真实 endTime（recently/list 的 endTime 通常等于触发当秒）
        val tmap = mutableMapOf<String, JSONObject>()
        val starts = evs.mapNotNull { ev ->
            val s = ev.optLong("startTime", 0L)
            if (s > 0) s else null
        }
        if (starts.isNotEmpty()) {
            val tl = fetchTimelineEvents(
                context, token,
                starts.min() - 60000,
                starts.max() + 60000,
            )
            tl.forEach { te ->
                val eid = te.optString("eventId")
                if (eid.isNotBlank()) {
                    tmap[eid] = te
                    tmap[eid.substringBefore("_")] = te
                }
            }
        }

        val zone = ZoneId.systemDefault()
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val out = mutableListOf<AggMessage>()
        for (e in evs) {
            val startMs = e.optLong("startTime", 0L)
            if (startMs <= 0) continue
            val tsSec = startMs / 1000
            if (sinceTs > 0 && tsSec <= sinceTs) continue
            val numericId = e.optString("eventId").substringBefore("_")
            var te = tmap[numericId] ?: tmap[e.optString("eventId")]
            if (te == null) {
                te = tmap.values.firstOrNull {
                    kotlin.math.abs(it.optLong("startTime", 0L) - startMs) <= 3000
                }
            }
            val endMs = te?.optLong("endTime", 0L)?.takeIf { it > 0 }
                ?: e.optLong("endTime", 0L)
            // 真实结束时间（recently/list 的 endTime 常等于触发当秒）：用于事件录像起止与缓存命名
            val realEnd = if (endMs <= startMs) startMs + 30000 else endMs
            val etype = e.optString("eventType").toIntOrNull() ?: e.optInt("eventType", 0)
            val (tag, tagName) = eventTypeTag(etype)
            val msgId = e.optString("eventId").ifBlank { "gst_${startMs}_$etype" }
            out.add(
                AggMessage(
                    platform = AggPlatform.HEJIAQIN,
                    deviceId = deviceId,
                    msgId = msgId,
                    startTs = tsSec,
                    startTime = Instant.ofEpochSecond(tsSec).atZone(zone).toLocalDateTime().format(fmt),
                    tag = tag,
                    tagName = tagName,
                    thumbnail = "",
                    nickname = deviceName.ifBlank { "和家亲摄像头" },
                    vStart = startMs,
                    vEnd = realEnd,
                )
            )
        }
        out.sortByDescending { it.startTs }
        DiagLog.i(TAG, "[GST] 告警转换完成：${out.size} 条（设备=$deviceName SN=$deviceId）")
        return out
    }

    /**
     * 解析某条 GST 消息对应的 SD 录像起止毫秒：优先回查时间轴匹配真实时长，失败回退 30 秒。
     */
    fun resolveEventRange(context: Context, msg: AggMessage): Pair<Long, Long> {
        val startMs = msg.startTs * 1000
        if (startMs <= 0) return 0L to 0L
        val numericId = msg.msgId.substringBefore("_")
        return try {
            val token = getToken(context)
            val evs = fetchTimelineEvents(context, token, startMs - 30000, startMs + 30000)
            var match: JSONObject? = null
            for (ev in evs) {
                val eid = ev.optString("eventId")
                if (numericId.isNotBlank() && (eid == numericId || eid.substringBefore("_") == numericId)) {
                    match = ev
                    break
                }
                if (kotlin.math.abs(ev.optLong("startTime", 0L) - startMs) <= 3000) {
                    match = ev
                    break
                }
            }
            if (match != null) {
                val ms = match.optLong("startTime", startMs).takeIf { it > 0 } ?: startMs
                val me = match.optLong("endTime", 0L)
                if (me > ms) return ms to me
            }
            startMs to (startMs + 30000)
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] 解析事件起止失败，回退 30 秒窗口：${e.message}")
            startMs to (startMs + 30000)
        }
    }
}
