package my.bridge.com.aggmonitor

import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

import my.bridge.com.core.common.DiagLog

private const val CLOSELI_TAG = "聚合监控[千里眼closeli]"

/**
 * 千里眼 closeli 协议栈（videoPlatform=10 设备，如 IPC-CMCC-E437）取址与解复用。
 *
 * 移植自参考项目 client/qly/closeli.py，链路与网页端 closeli h5player 同源：
 * 1. 设备详情 `/h5player/api/open/esd/deviceDetail` → region / 在线状态 / relay 节点；
 * 2. relay 节点 `/h5player/api/open/esd/getRelayIp` → relayhost:relayport；
 * 3. 配置 `/h5player/api/open/config` → html5PlayerRegionServer（region→播放域名映射）；
 * 4. 直播/回放均走 `wss://<播放服务>/h5player/live`，连上后首条文本帧发查询串；
 * 5. 自定义 FLV tag：99=H.265 Annex B、98=G.711a、88=绝对毫秒时间戳、97=JSON 等。
 * 签名：参数按键名排序拼成 k=v 串，前缀固定 secret，取 MD5 十六进制。
 */
object QlyCloseli {

    /** 接口基址。 */
    const val API_BASE = "https://webclient.reservehemu.com"

    /** 默认清晰度通道。 */
    const val CHANNEL = "720p"

    /** 设备 ID 前缀（closeli 云端要求 xxxxS_ 前缀）。 */
    const val SN_PREFIX = "xxxxS_"

    /** WebSocket 专用客户端：关闭读超时（长连接流式接收，无数据超时由业务层自行判定）。 */
    val wsClient: OkHttpClient = AggHttp.client.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private const val SECRET = "html5_open_api_check_secret"
    private const val LIVE_HOST_FALLBACK = "webclient.reservehemu.com"

    /** 清晰度通道名到云端 channelId 的映射（对齐 h5player 内部表）。 */
    private val CHANNEL_ID_MAP = mapOf("1080p" to "3", "720p" to "2", "qvga" to "1")

    /** config 映射缓存（region→播放服务域名，1 小时有效）。 */
    @Volatile
    private var configTs: Long = 0L

    @Volatile
    private var configMap: Map<String, String> = emptyMap()

    private val configLock = Any()

    /** 计算小写十六进制 MD5。 */
    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /**
     * 计算 closeli open api 签名（MD5(secret + 按键名排序的 k=v 串联)）。
     *
     * @param params 请求参数字典（可含 signature 与 null 值，均跳过）
     * @return 32 位小写 MD5 签名字符串
     */
    fun signParams(params: Map<String, String?>): String {
        val sb = StringBuilder(SECRET)
        params.keys.sorted().forEach { k ->
            if (k == "signature") return@forEach
            val v = params[k] ?: return@forEach
            sb.append(k).append('=').append(v)
        }
        return md5Hex(sb.toString())
    }

    /**
     * 调用 closeli open api（x-www-form-urlencoded 表单，自动附签名）。
     *
     * @param path 接口路径（以 / 开头）
     * @param params 请求参数字典
     * @return 响应 JSON 对象
     */
    fun apiPost(path: String, params: Map<String, String?>): JSONObject {
        val p = linkedMapOf<String, String?>()
        p.putAll(params)
        p["signature"] = signParams(p)
        val body = p.entries
            .filter { it.value != null }
            .joinToString("&") { "${it.key}=${it.value}" }
        val text = AggHttp.postBody(
            url = API_BASE + path,
            body = body,
            headers = emptyMap(),
            httpClient = AggHttp.client,
            contentType = "application/x-www-form-urlencoded",
        )
        return try {
            JSONObject(text)
        } catch (e: Exception) {
            throw IllegalStateException("closeli 响应解析失败：${text.take(120)}")
        }
    }

    /**
     * 解码 config 接口返回的混淆字符串（对齐 h5player 前端 o(e) 解码函数）。
     *
     * 流程：JS unescape（%uXXXX / %XX）→ 对半轮转 → 反转 →
     * 首字符减长度、后续逐字符减去前一个已还原字符。
     *
     * @param data 接口返回的混淆字符串
     * @return 解码后的明文字符串
     */
    fun decodeObfuscated(data: String): String {
        if (data.isEmpty()) return ""
        var s = Regex("%u([0-9a-fA-F]{4})").replace(data) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
        s = Regex("%([0-9a-fA-F]{2})").replace(s) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
        val units = IntArray(s.length) { s[it].code }
        val n = units.size
        if (n == 0) return ""
        val k = n / 2
        val rotated = IntArray(n)
        for (i in 0 until k) rotated[i] = units[n - k + i]
        for (i in 0 until n - k) rotated[k + i] = units[i]
        rotated.reverse()
        val out = IntArray(n)
        out[0] = (rotated[0] - n) and 0xFFFF
        for (i in 1 until n) out[i] = (rotated[i] - out[i - 1]) and 0xFFFF
        val sb = StringBuilder(n)
        for (v in out) sb.append(v.toChar())
        return sb.toString()
    }

    /**
     * 获取播放服务域名映射（按 region 查，带 1 小时进程内缓存）。
     *
     * @param region 设备详情里的 region（如 file-fh-ydy.reservehemu.com:8843/cds）
     * @return 播放服务域名（查询失败回退 webclient.reservehemu.com）
     */
    fun getPlayHost(region: String): String {
        val now = System.currentTimeMillis()
        val map = synchronized(configLock) {
            if (now - configTs > 3_600_000L || configMap.isEmpty()) {
                runCatching {
                    val d = apiPost("/h5player/api/open/config", emptyMap())
                    if (d.optInt("code", -1) == 0) {
                        val cfg = JSONObject(decodeObfuscated(d.optString("data")))
                        val m = cfg.optJSONObject("html5PlayerRegionServer")
                        if (m != null) {
                            val out = mutableMapOf<String, String>()
                            val keys = m.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                out[key] = m.optString(key)
                            }
                            configMap = out
                            configTs = now
                        }
                    }
                }.onFailure { DiagLog.w(CLOSELI_TAG, "[千里眼closeli] 获取播放服务配置失败：${it.message}") }
            }
            configMap
        }
        return map[region]?.takeIf { it.isNotBlank() } ?: LIVE_HOST_FALLBACK
    }

    /**
     * 调 esd/deviceDetail 取设备详情（在线状态 onlineStatus=available / region / relay 列表）。
     *
     * @param token 设备 token（playParams.token）
     * @param productKey 设备 productKey（playParams.productKey）
     * @param sn 设备 SN（不带 xxxxS_ 前缀）
     * @return 接口响应 JSON
     */
    fun getDeviceDetail(token: String, productKey: String, sn: String): JSONObject =
        apiPost(
            "/h5player/api/open/esd/deviceDetail",
            mapOf("token" to token, "productKey" to productKey, "deviceId" to SN_PREFIX + sn),
        )

    /**
     * 调 esd/getRelayIp 取设备当前 relay 节点与 wss 地址。
     *
     * @param token 设备 token
     * @param productKey 设备 productKey
     * @param sn 设备 SN
     * @param channel 清晰度通道（默认 720p）
     * @return 接口响应 JSON（code=0 时 data 含 relayhost/relayport/wssUrl 等）
     */
    fun getRelayIp(
        token: String,
        productKey: String,
        sn: String,
        channel: String = CHANNEL,
    ): JSONObject = apiPost(
        "/h5player/api/open/esd/getRelayIp",
        mapOf(
            "token" to token,
            "productKey" to productKey,
            "deviceId" to SN_PREFIX + sn,
            "channel" to channel,
        ),
    )

    /** 解析设备详情与 relay 节点（优先 getRelayIp，失败回退设备详情 iplist）。 */
    private fun resolveRelay(detail: JSONObject, token: String, productKey: String, sn: String, channel: String): Pair<String, String> {
        var relayHost = ""
        var relayPort = ""
        val rd = runCatching { getRelayIp(token, productKey, sn, channel) }.getOrNull()
        val rdata = if (rd != null && rd.optInt("code", -1) == 0) rd.optJSONObject("data") else null
        if (rdata != null) {
            relayHost = rdata.optString("relayhost").ifBlank { rdata.optString("publicip") }
            relayPort = rdata.optString("relayport").ifBlank { rdata.optString("privateport") }
        }
        if (relayHost.isBlank()) {
            val iplist = detail.optJSONArray("iplist")
            val first = if (iplist != null && iplist.length() > 0) iplist.optJSONObject(0) else null
            if (first != null) {
                relayHost = first.optString("relayhost")
                relayPort = first.optString("relayport")
            }
        }
        return relayHost to relayPort
    }

    /**
     * 构造 closeli 直播 WebSocket 连接目标（对齐 h5player _getPlayUrl + WSLoader）。
     *
     * @param token 设备 token
     * @param productKey 设备 productKey
     * @param sn 设备 SN（不带 xxxxS_ 前缀）
     * @param deviceName 设备名称（拼进查询串，可空）
     * @param channel 清晰度通道（默认 720p）
     * @return WebSocket 目标（wsUrl + 首条文本查询串 + region）
     */
    fun buildWsTarget(
        token: String,
        productKey: String,
        sn: String,
        deviceName: String = "",
        channel: String = CHANNEL,
    ): CloseliTarget {
        val d = getDeviceDetail(token, productKey, sn)
        if (d.optInt("code", -1) != 0) {
            throw IllegalStateException("获取 closeli 设备详情失败：${d.optString("memo").ifBlank { d.toString().take(120) }}")
        }
        val detail = d.optJSONObject("data") ?: JSONObject()
        val (relayHost, relayPort) = resolveRelay(detail, token, productKey, sn, channel)
        val region = detail.optString("region")
        val host = getPlayHost(region)
        val now = System.currentTimeMillis()
        val query = listOf(
            "requestTime" to now.toString(),
            "productKey" to productKey,
            "deviceId" to (SN_PREFIX + sn),
            "channelNo" to "",
            "token" to token,
            "hasAudio" to "true",
            "region" to region,
            "isPermanentStorage" to "false",
            "channel" to channel,
            "deviceName" to deviceName.ifBlank { sn },
            "clientId" to "WEBCLIENT_H5_$now",
            "shareId" to "",
            "relayServer" to if (relayHost.isNotBlank()) "$relayHost:$relayPort" else "",
            "h264PlayByCanvas" to "false",
            "isSDCardPlayback" to "false",
            "preConnect" to "false",
            "supportG711" to "true",
        ).joinToString("&") { "${it.first}=${it.second}" }
        return CloseliTarget("wss://$host/h5player/live", query, region)
    }

    /** 把清晰度通道名映射为 closeli 云端 channelId（未知值回退 "2"）。 */
    fun mapChannelId(channel: String): String =
        CHANNEL_ID_MAP[channel.lowercase()] ?: "2"

    /**
     * 构造 closeli SD 卡回放 WebSocket 连接目标（对齐 h5player isSDCardPlayback 分支）。
     *
     * @param token 设备 token
     * @param productKey 设备 productKey
     * @param sn 设备 SN
     * @param startMs 回放起始毫秒时间戳
     * @param endMs 回放结束毫秒时间戳
     * @param deviceName 设备名称（可空）
     * @param channel 清晰度通道（默认 720p）
     * @param playbackScale 回放倍速（1=正常速度）
     * @return WebSocket 目标（wsUrl + 首条文本查询串 + region）
     */
    fun buildPlaybackTarget(
        token: String,
        productKey: String,
        sn: String,
        startMs: Long,
        endMs: Long,
        deviceName: String = "",
        channel: String = CHANNEL,
        playbackScale: Int = 1,
    ): CloseliTarget {
        val d = getDeviceDetail(token, productKey, sn)
        if (d.optInt("code", -1) != 0) {
            throw IllegalStateException("获取 closeli 设备详情失败：${d.optString("memo").ifBlank { d.toString().take(120) }}")
        }
        val detail = d.optJSONObject("data") ?: JSONObject()
        val (relayHost, relayPort) = resolveRelay(detail, token, productKey, sn, channel)
        val region = detail.optString("region")
        val host = getPlayHost(region)
        val now = System.currentTimeMillis()
        val query = listOf(
            "requestTime" to now.toString(),
            "productKey" to productKey,
            "deviceId" to (SN_PREFIX + sn),
            "channelNo" to "",
            "token" to token,
            "hasAudio" to "true",
            "region" to region,
            "isPermanentStorage" to "false",
            "startTime" to startMs.toString(),
            "downloadServer" to "",
            "channelId" to mapChannelId(channel),
            "shareId" to "",
            "h264PlayByCanvas" to "false",
            "channel" to channel,
            "deviceName" to deviceName.ifBlank { sn },
            "clientId" to "WEBCLIENT_H5_PLAYBACK_$now",
            "relayServer" to if (relayHost.isNotBlank()) "$relayHost:$relayPort" else "",
            "endTime" to endMs.toString(),
            "playbackScale" to playbackScale.toString(),
            "isSDCardPlayback" to "true",
            "preConnect" to "false",
            "supportG711" to "true",
        ).joinToString("&") { "${it.first}=${it.second}" }
        return CloseliTarget("wss://$host/h5player/live", query, region)
    }

    /**
     * 查询 closeli 设备 SD 卡录像时间轴分段。
     *
     * 连接 h5player 回放 WebSocket（首条文本帧发回放查询串），再发送二进制时间轴请求
     * `[100] + JSON{startTime,endTime,pageSize}`，等待类型 5 的响应（URL 编码 JSON）。
     *
     * @param token 设备 token
     * @param productKey 设备 productKey
     * @param sn 设备 SN
     * @param startMs 查询起始毫秒时间戳
     * @param endMs 查询结束毫秒时间戳
     * @param deviceName 设备名称（可空）
     * @param timeoutMs 等待时间轴响应上限毫秒
     * @return 按开始时间升序的录像分段列表
     */
    fun querySdSections(
        token: String,
        productKey: String,
        sn: String,
        startMs: Long,
        endMs: Long,
        deviceName: String = "",
        timeoutMs: Long = 12000L,
    ): List<QlyRecordSegment> {
        val target = buildPlaybackTarget(token, productKey, sn, startMs, endMs, deviceName)
        val resultRef = AtomicReference<List<QlyRecordSegment>?>(null)
        val errorRef = AtomicReference<String?>(null)
        val done = CountDownLatch(1)
        val request = Request.Builder().url(target.wsUrl).build()
        val ws = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(target.query)
                // 给服务端处理首条查询串的短暂间隔后发送时间轴请求
                Thread({
                    runCatching { Thread.sleep(400) }
                    val req = JSONObject()
                        .put("startTime", startMs)
                        .put("endTime", endMs)
                        .put("pageSize", 200)
                        .toString()
                    val bytes = byteArrayOf(100) + req.toByteArray(Charsets.UTF_8)
                    runCatching { webSocket.send(bytes.toByteString(0, bytes.size)) }
                }, "qly-sd-timeline-req").apply {
                    isDaemon = true
                    start()
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val arr = bytes.toByteArray()
                if (arr.isEmpty() || (arr[0].toInt() and 0xFF) != 5) return
                try {
                    val txt = URLDecoder.decode(
                        String(arr, 1, arr.size - 1, Charsets.UTF_8),
                        "UTF-8",
                    )
                    val msg = JSONObject(txt)
                    if (msg.optInt("cmdType", 0) != 100) return
                    val list = msg.optJSONArray("list")
                    val out = mutableListOf<QlyRecordSegment>()
                    if (list != null) {
                        for (i in 0 until list.length()) {
                            val it = list.optJSONObject(i) ?: continue
                            val st = it.optString("start_time").toLongOrNull() ?: 0L
                            val en = it.optString("end_time").toLongOrNull() ?: 0L
                            if (en > st) out.add(QlyRecordSegment(st, en))
                        }
                    }
                    out.sortBy { it.startMs }
                    resultRef.set(out)
                    done.countDown()
                    runCatching { webSocket.close(1000, "done") }
                } catch (e: Exception) {
                    errorRef.set("解析 SD 卡时间轴失败：${e.message}")
                    done.countDown()
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // 忽略文本帧
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (resultRef.get() == null) {
                    errorRef.set("查询 SD 卡时间轴失败：${t.message ?: "连接失败"}")
                    done.countDown()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (resultRef.get() == null) {
                    errorRef.set("查询 SD 卡时间轴失败：连接已关闭（$code）")
                    done.countDown()
                }
            }
        })
        val finished = done.await(timeoutMs, TimeUnit.MILLISECONDS)
        runCatching { ws.cancel() }
        if (!finished) throw IllegalStateException("查询 SD 卡时间轴超时（设备无响应）")
        errorRef.get()?.let { throw IllegalStateException(it) }
        return resultRef.get() ?: emptyList()
    }

    /**
     * 判断 H.265 Annex B 帧是否为关键帧（录像起点判定）。
     *
     * 扫描起始码后的 NAL 头（2 字节，类型 = (b0 >> 1) & 0x3F），
     * 含 VPS(32)/SPS(33)/PPS(34) 或 IDR(19/20)/CRA(21) 即判定为关键帧。
     *
     * @param payload H.265 Annex B 裸帧字节串
     * @return true=关键帧，false=普通帧
     */
    fun isHevcKeyframe(payload: ByteArray): Boolean {
        var pos = indexOfStartCode(payload, 0)
        while (pos >= 0) {
            val off = pos + 3
            if (off + 1 < payload.size) {
                val b = payload[off].toInt() and 0xFF
                val nalType = (b shr 1) and 0x3F
                if (nalType == 32 || nalType == 33 || nalType == 34 ||
                    nalType == 19 || nalType == 20 || nalType == 21
                ) {
                    return true
                }
            }
            pos = indexOfStartCode(payload, pos + 3)
        }
        return false
    }

    /** 在字节数组中从 from 起查找 Annex B 起始码 00 00 01 的下标（找不到返回 -1）。 */
    private fun indexOfStartCode(buf: ByteArray, from: Int): Int {
        var i = from
        while (i + 2 < buf.size) {
            if ((buf[i].toInt() and 0xFF) == 0 &&
                (buf[i + 1].toInt() and 0xFF) == 0 &&
                (buf[i + 2].toInt() and 0xFF) == 1
            ) {
                return i
            }
            i++
        }
        return -1
    }

    /** closeli WebSocket 连接目标（地址 / 首条查询串 / region）。 */
    data class CloseliTarget(
        val wsUrl: String,
        val query: String,
        val region: String,
    )
}

/**
 * closeli 自定义 FLV 流式解复用器：喂入字节块，产出带时间戳的完整 tag。
 *
 * FLV tag 头 11 字节：type(1)+dataSize(3)+timestamp(3)+tsExt(1)+streamId(3)，
 * 随后 payload(dataSize) 与 4 字节 PreviousTagSize；时间戳单位毫秒。
 */
class CloseliFlvDemuxer {

    /** 解析出的单个 FLV tag（类型 / 时间戳毫秒 / 载荷）。 */
    data class FlvTag(
        val type: Int,
        val tsMs: Long,
        val payload: ByteArray,
    )

    private var buf = ByteArray(64 * 1024)
    private var len = 0
    private var headerDone = false

    /** 追加字节到内部缓冲并保证容量。 */
    private fun append(chunk: ByteArray) {
        if (len + chunk.size > buf.size) {
            var cap = buf.size
            while (cap < len + chunk.size) cap *= 2
            buf = buf.copyOf(cap)
        }
        System.arraycopy(chunk, 0, buf, len, chunk.size)
        len += chunk.size
    }

    /** 丢弃缓冲头部 n 字节。 */
    private fun dropFront(n: Int) {
        if (n <= 0) return
        if (n >= len) {
            len = 0
            return
        }
        System.arraycopy(buf, n, buf, 0, len - n)
        len -= n
    }

    /**
     * 喂入一段流字节，返回本次能完整解析出的 FLV tag 列表。
     *
     * @param chunk HTTP 流/WebSocket 帧字节块
     * @return 完整 tag 列表；跨块的半个 tag 留在内部缓冲等待下次
     */
    fun feed(chunk: ByteArray): List<FlvTag> {
        val out = mutableListOf<FlvTag>()
        append(chunk)
        if (!headerDone) {
            if (len < 13) return out
            if (!(buf[0] == 'F'.code.toByte() && buf[1] == 'L'.code.toByte() && buf[2] == 'V'.code.toByte())) {
                throw IllegalStateException("closeli 流不是 FLV 格式")
            }
            dropFront(13)
            headerDone = true
        }
        var off = 0
        while (len - off >= 11) {
            val t = buf[off].toInt() and 0xFF
            val size = ((buf[off + 1].toInt() and 0xFF) shl 16) or
                ((buf[off + 2].toInt() and 0xFF) shl 8) or
                (buf[off + 3].toInt() and 0xFF)
            if (len - off < 11 + size + 4) break
            val ts = ((buf[off + 4].toInt() and 0xFF).toLong() shl 16) or
                ((buf[off + 5].toInt() and 0xFF).toLong() shl 8) or
                (buf[off + 6].toInt() and 0xFF).toLong() or
                ((buf[off + 7].toInt() and 0xFF).toLong() shl 24)
            val payload = buf.copyOfRange(off + 11, off + 11 + size)
            out.add(FlvTag(t, ts, payload))
            off += 15 + size
        }
        if (off > 0) dropFront(off)
        return out
    }
}
