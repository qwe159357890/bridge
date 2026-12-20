package my.bridge.com.aggmonitor

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import my.bridge.com.core.common.DiagLog
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

private const val TAG = "聚合监控"

/**
 * 千里眼纯协议会话客户端（移植自参考项目 scripts/qly_test/qly_client.py）。
 *
 * 链路：
 * 1. 账密双登：/api/user/login 连调两次（预检+建会话），参数掩码 + 白名单签名信封；
 * 2. Cookie：从 Set-Cookie 提取 frvm-fe-bff.sid / frvm-fe-bff.sid.sig 手工维护；
 * 3. 组织/区域：登录区域状态接口 + 组织列表接口取 region 与 rootStoreId；
 * 4. 设备列表：/api/device/device-list（type=0，需 storeId/region）；
 * 5. 直播地址：vnplayer BFF live/url（urlType=3）取 relay RTSP 地址（约 1 小时有效）。
 *
 * 注意：
 * - Python json.dumps(separators=(',', ':')) 的字段顺序是签名输入的一部分，
 *   本类用 LinkedHashMap 手工拼 JSON，保证键序与参考实现一致；
 * - 账号、密码、签名串一律不落日志。
 */
class QlyClient {

    /** 千里眼接口通用错误。 */
    class QlyException(message: String) : Exception(message)

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Cookie 存储：name -> value（frvm-fe-bff.sid / frvm-fe-bff.sid.sig）。 */
    private val cookies = linkedMapOf<String, String>()

    /** 随机源（掩码字符与 imei/sessionId 生成）。 */
    private val random = SecureRandom()

    /** 登录后拿到的企业区域。 */
    var region: String = ""
        private set

    /** 登录后拿到的根门店 ID。 */
    var rootStoreId: String = ""
        private set

    /** 取随机掩码字符（默认 5 位，字符表与参考实现一致）。 */
    private fun mask(n: Int = 5): String {
        val sb = StringBuilder()
        repeat(n) { sb.append(MASK_CHARS[random.nextInt(MASK_CHARS.length)]) }
        return sb.toString()
    }

    /** 千里眼掩码编码：随机 5 字符前缀 + base64(utf8)。 */
    private fun maskString(s: String): String =
        mask(5) + Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    /** 计算小写十六进制 MD5。 */
    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** 按插入顺序拼 JSON（对齐 Python json.dumps(separators=(',', ':'))）。 */
    private fun buildJson(fields: Map<String, Any>): String {
        val sb = StringBuilder("{")
        var first = true
        fields.forEach { (k, v) ->
            if (!first) sb.append(',')
            first = false
            sb.append(JSONObject.quote(k)).append(':')
            when (v) {
                is Number, is Boolean -> sb.append(v.toString())
                else -> sb.append(JSONObject.quote(v.toString()))
            }
        }
        sb.append('}')
        return sb.toString()
    }

    /** 构造请求头（md5=请求体哈希；signature=白名单子集按固定键序哈希）。 */
    private fun buildHeaders(body: String, dmk: String? = null, token: String? = null): Map<String, String> {
        val h = linkedMapOf(
            "Accept" to "application/json",
            "Content-Type" to "application/json;charset=utf-8",
            "User-Agent" to FINGERPRINT_UA,
            "appid" to APPID,
            "version" to "1.0.0",
            "timestamp" to System.currentTimeMillis().toString(),
            "netType" to "none",
            "imei" to "fake-" + mask(32),
            "sessionId" to "fake-" + mask(32),
            "signatureAlgorithm" to "algorithm-v1",
            "md5" to md5Hex(body),
            "os" to "Win32",
            "osVersion" to FINGERPRINT_OS_VERSION,
            "browserName" to FINGERPRINT_BROWSER,
            "phoneModel" to "chrome",
            "phoneName" to "Google Inc.",
            "clientId" to FINGERPRINT_CLIENT_ID,
            "clientModel" to "Win64; x64",
            "clientName" to "Win64; x64",
            "computerSystem" to "Win64; x64",
        )
        if (token != null) h["token"] = token
        if (dmk != null) h["dataMaskKeys"] = dmk
        val sub = linkedMapOf<String, Any>()
        for (k in SIGN_WHITELIST) {
            val v = h[k] ?: continue
            sub[k] = v
        }
        h["signature"] = md5Hex(buildJson(sub))
        return h
    }

    /** 从响应头提取并保存 Cookie（同名覆盖）。 */
    private fun saveCookies(resp: Response) {
        val all = resp.headers.values("Set-Cookie").joinToString(" ")
        COOKIE_REGEX.findAll(all).forEach { m ->
            cookies[m.groupValues[1]] = m.groupValues[2]
        }
    }

    /** 发送 JSON POST 并解析响应 JSON（非 2xx 直接抛异常）。 */
    private fun post(path: String, body: String, dmk: String? = null, token: String? = null): JSONObject {
        val headers = buildHeaders(body, dmk, token)
        val builder = Request.Builder()
            .url(BASE + path)
            .post(body.toRequestBody("application/json;charset=utf-8".toMediaType()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (cookies.isNotEmpty()) {
            builder.header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
        client.newCall(builder.build()).execute().use { resp ->
            saveCookies(resp)
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw QlyException("HTTP ${resp.code}")
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                throw QlyException("响应解析失败：${text.take(120)}")
            }
        }
    }

    /** 业务 POST（与原实现一致：带固定占位 token，签名白名单包含它）。 */
    private fun businessPost(path: String, fields: Map<String, Any>, dmk: String? = null): JSONObject =
        post(path, buildJson(fields), dmk = dmk, token = "FROM_SESSION")

    /** 账密双登并取 region / rootStoreId（成功后本实例可继续调用设备与取址接口）。 */
    fun login(username: String, password: String): QlyClient {
        cookies.clear()
        region = ""
        rootStoreId = ""
        val loginFields = linkedMapOf<String, Any>(
            "type" to "0",
            "platform" to "WEB",
            "account" to maskString(username),
            "password" to maskString(md5Hex(password)),
        )
        val body = buildJson(loginFields)
        val dmk = maskString("account,password")
        DiagLog.i(TAG, "[千里眼] 登录开始：${AggPrefs.maskedUser(username)}")
        repeat(2) { i ->
            val d = post("/api/user/login", body, dmk = dmk)
            DiagLog.i(TAG, "[千里眼] 第 ${i + 1} 次账密信封返回：resultCode=${d.optString("resultCode")} msg=${d.optString("resultMsg")}")
            if (d.optString("resultCode") != "000000") {
                throw QlyException("登录失败：${d.optString("resultMsg").ifBlank { d.optString("resultCode") }}")
            }
            val trust = d.optJSONObject("data")?.optInt("trust", -1) ?: -1
            if (trust != 1) {
                throw QlyException("终端未信任（trust=$trust），需短信信任")
            }
        }
        // region：新会话可能返回 300003 未查询到上次登录企业，此时回退组织列表里的 region
        val d2 = runCatching {
            businessPost("/hoa-api-proxy/v3/qly/fums/get/user/login/region/and/expire/status", emptyMap())
        }.onFailure { DiagLog.w(TAG, "[千里眼] 查询登录区域异常：${it.message}") }.getOrNull()
        region = d2?.optJSONObject("data")?.optString("region") ?: ""
        DiagLog.i(TAG, "[千里眼] 登录区域接口 resultCode=${d2?.optString("resultCode")} region=${region.take(10)}…")
        val d3 = runCatching {
            businessPost("/hoa-api-proxy/v3/qly/foms/user/orgs", emptyMap())
        }.onFailure { DiagLog.w(TAG, "[千里眼] 查询组织异常：${it.message}") }.getOrNull()
        val orgs = d3?.optJSONArray("data")
        if (orgs != null && orgs.length() > 0) {
            val first = orgs.optJSONObject(0)
            rootStoreId = first?.optString("rootStoreId") ?: ""
            if (region.isBlank()) region = first?.optString("region") ?: ""
        }
        DiagLog.i(TAG, "[千里眼] 组织接口 orgs=${orgs?.length() ?: 0} rootStoreId=$rootStoreId region=${region.take(10)}…")
        if (region.isBlank()) throw QlyException("未获取到企业 region（登录态或组织接口异常）")
        DiagLog.i(TAG, "[千里眼] 登录成功（region=${region.take(6)}…）")
        return this
    }

    /** 调官方在线状态同步接口刷新单台设备的服务端缓存状态（对齐参考端 sync_online_status）。 */
    fun syncOnlineStatus(deviceId: String) {
        val fields = linkedMapOf<String, Any>(
            "region" to region,
            "deviceId" to deviceId,
        )
        val d = businessPost("/hoa-api-proxy/v3/qly/fdms/device/online/status/sync", fields)
        if (d.optString("resultCode") != "000000") {
            throw QlyException(
                "同步在线状态失败：${d.optString("resultMsg").ifBlank { d.optString("resultCode") }}",
            )
        }
    }

    /** 拉取设备列表（type=0 需 storeId/region，参数对齐参考实现）。 */
    fun deviceList(page: Int = 1, pageSize: Int = 10): List<QlyDeviceRow> {
        val fields = linkedMapOf<String, Any>(
            "storeId" to rootStoreId,
            "region" to region,
            "type" to 0,
            "isOrderInfos" to 1,
            "isThumbnailUrl" to 1,
            "page" to page,
            "pageSize" to pageSize,
            "isStared" to 1,
            "isOwnerDomain" to 1,
        )
        val d = businessPost("/api/device/device-list", fields)
        if (d.optString("resultCode") != "000000") {
            val err = "设备列表失败：${d.optString("resultMsg").ifBlank { d.optString("resultCode") }}"
            DiagLog.w(TAG, "[千里眼] $err")
            throw QlyException(err)
        }
        val arr = d.optJSONArray("data") ?: JSONArray()
        val out = mutableListOf<QlyDeviceRow>()
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            val sn = it.optString("deviceId")
            if (sn.isBlank()) continue
            val pp = it.optJSONObject("playParams")
            // closeli 栈设备（videoPlatform=10）顶层无 deviceToken，取流 token 在 playParams.token
            val token = it.optString("deviceToken").ifBlank { pp?.optString("token").orEmpty() }
            val videoPlatform = pp?.optInt("videoPlatform", 0)?.takeIf { v -> v != 0 }
                ?: it.optInt("videoPlatform", 0)
            val productKey = pp?.optString("productKey").orEmpty()
            val row = QlyDeviceRow(
                deviceId = sn,
                model = it.optString("deviceType"),
                online = it.optInt("onlineStatus", 0) == 1,
                deviceToken = token,
                rawName = it.optString("deviceName"),
                videoPlatform = videoPlatform,
                productKey = productKey,
            )
            out.add(row)
            DiagLog.i(
                TAG,
                "[千里眼] 设备：${row.model}·${sn.takeLast(4)}（SN=$sn，在线=${row.online}，协议栈=${row.videoPlatform}，原始名=${row.rawName}）",
            )
        }
        DiagLog.i(TAG, "[千里眼] 设备列表接口返回 ${out.size} 台（total=${d.optInt("total", -1)}）")
        return out
    }

    /** 调 vnplayer BFF live/url（urlType=6）取 vnsp WSS 直播地址（录像旁路拉流用）。 */
    fun getLiveWssUrl(sn: String, deviceToken: String): String {
        if (deviceToken.isBlank()) throw QlyException("设备 token 缺失，请刷新设备列表")
        val parameters = JSONObject()
            .put("urlType", 6)
            .put("effectiveTime", 3600)
            .put("deviceSn", sn)
        val body = JSONObject()
            .put("parameters", parameters)
            .put("path", "/cmiot/v2/api/device/live/url")
            .put("method", "GET")
            .put("token", deviceToken)
            .put("type", "0")
            .put("appid", VNPLAYER_APPID)
            .toString()
        val req = Request.Builder()
            .url(VNPLAYER_BFF)
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("Origin", "https://open.cmviot.cn")
            .header("Referer", "https://open.cmviot.cn/websdk/2.57.0/main.html")
            .header("User-Agent", FINGERPRINT_UA)
            .header("Content-Type", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw QlyException("取录像拉流地址失败：HTTP ${resp.code}")
            val d = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw QlyException("取录像拉流地址响应解析失败")
            }
            if (d.optString("resultCode") != "000000") {
                throw QlyException(
                    "取录像拉流地址失败：${d.optString("resultMsg").ifBlank { d.optString("resultCode") }}",
                )
            }
            val data = d.optJSONObject("data")
            val url = data?.optString("url").takeUnless { it.isNullOrBlank() }
                ?: data?.optString("liveUrl").orEmpty()
            if (url.isBlank()) throw QlyException("录像拉流地址为空")
            return url
        }
    }

    /**
     * 调 vnplayer BFF live/url（urlType=3）取 relay RTSP 地址（票据约 1 小时）。
     *
     * @param sn 设备 SN
     * @param deviceToken 设备列表返回的 deviceToken
     * @return relay RTSP 地址
     */
    fun getRelayUrl(sn: String, deviceToken: String): String {
        if (deviceToken.isBlank()) throw QlyException("设备 token 缺失，请刷新设备列表")
        val parameters = JSONObject()
            .put("urlType", 3)
            .put("effectiveTime", 3600)
            .put("deviceSn", sn)
        val body = JSONObject()
            .put("parameters", parameters)
            .put("path", "/cmiot/v2/api/device/live/url")
            .put("method", "GET")
            .put("token", deviceToken)
            .put("type", "0")
            .put("appid", VNPLAYER_APPID)
            .toString()
        DiagLog.i(TAG, "[千里眼] 请求 vnplayer 直播地址：SN=$sn urlType=3")
        val req = Request.Builder()
            .url(VNPLAYER_BFF)
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("Origin", "https://open.cmviot.cn")
            .header("Referer", "https://open.cmviot.cn/websdk/2.57.0/main.html")
            .header("User-Agent", FINGERPRINT_UA)
            .header("Content-Type", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw QlyException("取播放地址失败：HTTP ${resp.code}")
            val d = try {
                JSONObject(text)
            } catch (e: Exception) {
                DiagLog.e(TAG, "[千里眼] 直播地址响应非 JSON：${text.take(200)}", e)
                throw QlyException("取播放地址响应解析失败")
            }
            if (d.optString("resultCode") != "000000") {
                val err = "取播放地址失败：${d.optString("resultMsg").ifBlank { d.optString("resultCode") }}"
                DiagLog.w(TAG, "[千里眼] $err 响应=${text.take(200)}")
                throw QlyException(err)
            }
            val data = d.optJSONObject("data")
            val url = data?.optString("url").takeUnless { it.isNullOrBlank() }
                ?: data?.optString("liveUrl").orEmpty()
            if (url.isBlank()) {
                DiagLog.w(TAG, "[千里眼] 直播地址响应缺字段：${text.take(200)}")
                throw QlyException("播放地址为空")
            }
            DiagLog.i(TAG, "[千里眼] relay 地址已获取（有效期至 ${data?.optString("expireTime").orEmpty()}）")
            return url
        }
    }

    /** 调 vnplayer BFF api-biz 通用接口（统一走公开 BFF 转发，返回响应 JSON）。 */
    private fun apiBiz(path: String, parameters: JSONObject, token: String): JSONObject {
        if (token.isBlank()) throw QlyException("设备 token 缺失，请刷新设备列表")
        val body = JSONObject()
            .put("parameters", parameters)
            .put("path", path)
            .put("method", "GET")
            .put("token", token)
            .put("type", "0")
            .put("appid", VNPLAYER_APPID)
            .toString()
        val req = Request.Builder()
            .url(VNPLAYER_BFF)
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("Origin", "https://open.cmviot.cn")
            .header("Referer", "https://open.cmviot.cn/websdk/2.57.0/main.html")
            .header("User-Agent", FINGERPRINT_UA)
            .header("Content-Type", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw QlyException("请求失败：HTTP ${resp.code}")
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                throw QlyException("响应解析失败：${text.take(120)}")
            }
        }
    }

    /** 查询 vnsp 栈设备（C4651）指定时间范围的 SD 卡录像分段（含 hasMore 翻页与重叠合并）。 */
    fun listRecordSegments(
        sn: String,
        startMs: Long,
        endMs: Long,
        token: String,
    ): List<QlyRecordSegment> {
        if (token.isBlank()) throw QlyException("设备 token 缺失，请刷新设备列表")
        val all = mutableListOf<QlyRecordSegment>()
        var curEnd = endMs
        for (page in 0 until 10) {
            val params = JSONObject()
                .put("deviceSn", sn)
                .put("storageType", "1")
                .put("streamType", 1)
                .put("recordType", 1)
                .put("startTime", startMs.toString())
                .put("endTime", curEnd.toString())
            val d = apiBiz("/cmiot/v2/device/record/list", params, token)
            val rc = d.optString("resultCode")
            if (rc != "000000") {
                val msg = d.optString("resultMsg").ifBlank { rc }
                if (rc == "200001" || msg.contains("不在线")) {
                    throw QlyException("设备不在线，无法查询 SD 卡录像")
                }
                throw QlyException("查询 SD 卡录像失败：$msg")
            }
            val data = d.optJSONObject("data")
            val recs = data?.optJSONArray("recordList") ?: JSONArray()
            if (recs.length() == 0) break
            var gotAny = false
            var oldest = Long.MAX_VALUE
            for (i in 0 until recs.length()) {
                val item = recs.optJSONObject(i) ?: continue
                val st = item.optString("startTime").toLongOrNull() ?: 0L
                val en = item.optString("endTime").toLongOrNull() ?: 0L
                if (st > 0 && st < oldest) oldest = st
                if (en > st) {
                    all.add(QlyRecordSegment(st, en))
                    gotAny = true
                }
            }
            val hasMoreRaw = data?.opt("hasMore")
            val hasMore = when (hasMoreRaw) {
                is Boolean -> hasMoreRaw
                is Number -> hasMoreRaw.toInt() != 0
                is String -> hasMoreRaw == "true" || hasMoreRaw == "1"
                else -> false
            }
            if (!gotAny || !hasMore) break
            if (oldest == Long.MAX_VALUE || oldest >= curEnd) break
            curEnd = oldest
        }
        all.sortBy { it.startMs }
        val merged = mutableListOf<QlyRecordSegment>()
        for (seg in all) {
            val last = merged.lastOrNull()
            if (last != null && seg.startMs <= last.endMs + 1000L) {
                if (seg.endMs > last.endMs) merged[merged.size - 1] = last.copy(endMs = seg.endMs)
            } else {
                merged.add(seg)
            }
        }
        DiagLog.i(TAG, "[千里眼] vnsp SD 录像分段 ${merged.size} 段（$startMs ~ $endMs）")
        return merged
    }

    /** 调 api-biz `/cmiot/v2/api/device/record/address/time` 取 vnsp 栈设备的 SD 回放地址。 */
    fun getVnspPlaybackTarget(
        sn: String,
        startMs: Long,
        endMs: Long,
        token: String,
    ): QlyPlaybackTarget {
        if (token.isBlank()) throw QlyException("设备 token 缺失，请刷新设备列表")
        val params = JSONObject()
            .put("deviceSn", sn)
            .put("startTime", startMs.toString())
            .put("endTime", endMs.toString())
            .put("type", "VNSP")
            .put("storageType", "1")
        val d = apiBiz("/cmiot/v2/api/device/record/address/time", params, token)
        val rc = d.optString("resultCode")
        if (rc != "000000") {
            val msg = d.optString("resultMsg").ifBlank { rc }
            if (rc == "200001" || msg.contains("不在线")) throw QlyException("设备不在线，无法回放")
            throw QlyException("获取回放地址失败：$msg")
        }
        val arr = d.optJSONArray("data")
        if (arr == null || arr.length() == 0) throw QlyException("该时间点没有可回放的录像")
        val addr = arr.optJSONObject(0)
        val url = addr?.optString("url").orEmpty()
        if (url.isBlank()) throw QlyException("回放地址为空")
        val realStart = addr?.optString("startTime")?.toLongOrNull() ?: startMs
        val realEnd = addr?.optString("endTime")?.toLongOrNull() ?: endMs
        DiagLog.i(TAG, "[千里眼] vnsp 回放地址已获取（$realStart ~ $realEnd）")
        return QlyPlaybackTarget(url, realStart, realEnd)
    }

    /** 千里眼设备行（原始字段子集）。 */
    data class QlyDeviceRow(
        val deviceId: String,
        val model: String,
        val online: Boolean,
        val deviceToken: String,
        val rawName: String,
        /** 协议栈标识（10=closeli，20=vnsp，0=未知）。 */
        val videoPlatform: Int = 0,
        /** closeli 设备 productKey（非 closeli 为空）。 */
        val productKey: String = "",
    )

    companion object {
        private const val BASE = "https://qly.cmviot.cn/frvm-fe-bff"
        private const val VNPLAYER_BFF = "https://open.cmviot.cn/vnplayer-bff/player/api-biz"
        private const val VNPLAYER_APPID = "c9ozz47akmvfkriiejiacubru0grlsuw"
        private const val MASK_CHARS = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
        private const val APPID = "7ffe54b078ee92ed4f91c94b0eef16e6"

        /** 签名白名单键序（与参考实现一致）。 */
        private val SIGN_WHITELIST = listOf(
            "appid", "bundleId", "dataMaskKeys", "md5", "msgSeq", "timestamp", "token", "version"
        )

        /** Cookie 提取正则（只认千里眼会话的两个 Cookie）。 */
        private val COOKIE_REGEX = Regex("(frvm-fe-bff\\.sid(?:\\.sig)?)=([^;,]+)")

        private const val FINGERPRINT_CLIENT_ID = "8A9718F79362578418F6D90CF4EBB843"
        private const val FINGERPRINT_BROWSER = "Edge/159"
        private const val FINGERPRINT_OS_VERSION = "159.0.0.0"
        private const val FINGERPRINT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/159.0.0.0 Safari/537.36 Edg/159.0.0.0"
    }
}

/** 千里眼 SD 卡录像分段（毫秒时间戳，起止左闭右开语义由调用方按段判断）。 */
data class QlyRecordSegment(
    val startMs: Long,
    val endMs: Long,
)

/** 千里眼 vnsp 栈 SD 回放地址（WSS 地址与实际上/下界毫秒时间戳）。 */
data class QlyPlaybackTarget(
    val url: String,
    val startMs: Long,
    val endMs: Long,
)
