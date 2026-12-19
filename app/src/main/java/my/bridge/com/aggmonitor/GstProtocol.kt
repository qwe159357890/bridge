package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

private const val TAG = "聚合监控[GST]"

/** GST 公共签名工具（移植自参考项目 gst_events.accept_sign / sign_md5_v1）。 */
object GstSign {

    /** SHA256 摘要字节。 */
    fun sha256(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)

    /** HMAC-SHA256 原始字节。 */
    fun hmacSha256(key: ByteArray, msg: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(msg)
    }

    /** 小写十六进制字符串。 */
    fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        bytes.forEach { sb.append(String.format("%02x", it.toInt() and 0xFF)) }
        return sb.toString()
    }

    /**
     * Accept-Sign 双层 HMAC 签名（对齐参考项目 accept_sign）。
     *
     * 注意参数顺序：Python hmac.new(key=raw, msg=sk) 与常规 key=sk 相反，必须严格一致。
     */
    fun acceptSign(accessKey: String, requestTime: String, uri: String, sk: String, body: String): String {
        val raw = "$accessKey|$requestTime|$uri".toByteArray(Charsets.UTF_8)
        val inner = hmacSha256(raw, sk.toByteArray(Charsets.UTF_8))
        val bodyHash = sha256(body.toByteArray(Charsets.UTF_8))
        return hex(hmacSha256(inner, bodyHash))
    }

    /** MD5V1 参数签名：MD5(secret&k1=v1&k2=v2...)，key 升序。 */
    fun signMd5V1(secret: String, params: Map<String, String>): String {
        val parts = mutableListOf(secret)
        params.keys.sorted().forEach { k ->
            parts.add("$k=${params.getValue(k)}")
        }
        val text = parts.joinToString("&")
        return hex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))
    }
}

/** 极简 protobuf 编解码（对齐参考项目 gst_live_record.pb_varint/pb_str/parse_pb）。 */
object GstPb {

    /** 无符号 varint 编码。 */
    fun varint(v0: Long): ByteArray {
        var v = v0
        val out = ByteArrayOutputStream()
        while (true) {
            val b = (v and 0x7F).toInt()
            v = v ushr 7
            if (v != 0L) {
                out.write(b or 0x80)
            } else {
                out.write(b)
                break
            }
        }
        return out.toByteArray()
    }

    /** varint 字段（wire type 0）。 */
    fun uint(field: Int, v: Long): ByteArray =
        varint(((field shl 3) or 0).toLong()) + varint(v)

    /** length-delimited 字段（wire type 2）。 */
    fun bytes(field: Int, data: ByteArray): ByteArray =
        varint(((field shl 3) or 2).toLong()) + varint(data.size.toLong()) + data

    /** string / 嵌套消息字段（wire type 2）。 */
    fun str(field: Int, s: String): ByteArray = bytes(field, s.toByteArray(Charsets.UTF_8))

    /** 嵌套消息字段（wire type 2）。 */
    fun msg(field: Int, body: ByteArray): ByteArray = bytes(field, body)

    /** 解析结果字段。 */
    data class Field(val num: Int, val wire: Int, val intVal: Long = 0, val data: ByteArray? = null)

    /** 解析一层 protobuf 字段（未知 wire type 停止，对齐 Python parse_pb）。 */
    fun parse(buf: ByteArray): List<Field> {
        val out = mutableListOf<Field>()
        var i = 0
        val n = buf.size
        while (i < n) {
            var v = 0L
            var sh = 0
            while (true) {
                if (i >= n) return out
                val b = buf[i].toInt() and 0xFF
                i++
                v = v or ((b and 0x7F).toLong() shl sh)
                sh += 7
                if ((b and 0x80) == 0) break
            }
            val field = (v ushr 3).toInt()
            val wire = (v and 7L).toInt()
            when (wire) {
                0 -> {
                    var x = 0L
                    sh = 0
                    while (true) {
                        if (i >= n) return out
                        val b = buf[i].toInt() and 0xFF
                        i++
                        x = x or ((b and 0x7F).toLong() shl sh)
                        sh += 7
                        if ((b and 0x80) == 0) break
                    }
                    out.add(Field(field, wire, x))
                }
                2 -> {
                    var ln = 0L
                    sh = 0
                    while (true) {
                        if (i >= n) return out
                        val b = buf[i].toInt() and 0xFF
                        i++
                        ln = ln or ((b and 0x7F).toLong() shl sh)
                        sh += 7
                        if ((b and 0x80) == 0) break
                    }
                    val len = ln.toInt().coerceAtMost(maxOf(0, n - i))
                    out.add(Field(field, wire, data = buf.copyOfRange(i, i + len)))
                    i += len
                }
                5 -> {
                    if (i + 4 > n) return out
                    out.add(Field(field, wire, data = buf.copyOfRange(i, i + 4)))
                    i += 4
                }
                1 -> {
                    if (i + 8 > n) return out
                    out.add(Field(field, wire, data = buf.copyOfRange(i, i + 8)))
                    i += 8
                }
                else -> return out
            }
        }
        return out
    }

    /** 字段号 → 值列表映射。 */
    fun fieldsMap(buf: ByteArray): Map<Int, List<Field>> = parse(buf).groupBy { it.num }
}

/** 解析后的 relay MediaPackage。 */
data class GstMediaPackage(
    val type: Int,
    val payload: ByteArray,
    val f3: Int,
    val f6: Long?,
    val f10: Long?,
    val f11: Int,
)

/** 解析后的 relay ServerCmd（回放/查询响应）。 */
data class GstServerCmd(
    val type: Int,
    val errorCode: Long,
    val msg: String,
)

/** relay 节点信息。 */
data class GstRelayInfo(val ip: String, val port: Int, val channel: String)

/**
 * GST relay 底层协议（移植自参考项目 gst_live_record.py / gst_sd_remote.py）。
 *
 * 链路：TLS 直连 relay:50921 → RelayMessage{type=1,request{...}} 登录 →
 * Response result=0 → RelayMessage{type=9,clientCmd{type=1,deviceId=xxxxS_...}} StartLive →
 * 持续读取 4 字节大端长度帧，解析嵌套字段 5 的 MediaPackage；每 15s 发 Ping 心跳。
 */
object GstRelay {

    const val NHE_DEVICE_ID = "xxxxS_481f2d354428"
    private const val CLIENT_ID = "148cd55a-2eb"
    private const val PRODUCT_SECRET = "3CpNGOkDe7iB313pdFdR"
    private const val SOUL_BASE = "https://soul-media.camera.komect.com"
    private const val FALLBACK_IP = "36.134.224.11"
    private const val FALLBACK_PORT = 50921

    private val random = SecureRandom()

    /** 本客户端独立 ANDRC 标识（防坑㉔：不能复用手机 App 的 ID）。 */
    val localCid: String by lazy {
        String.format("ANDRC_%012x", random.nextLong() and 0xFFFFFFFFFFFFL)
    }

    /** 生成一个新的独立 ANDRC 标识（对讲独立 relay 会话必须与直播使用不同 cid，避免互相踢线）。 */
    fun newCid(): String = String.format("ANDRC_%012x", random.nextLong() and 0xFFFFFFFFFFFFL)

    /** 构造带 4 字节大端长度前缀的 relay 帧。 */
    private fun frame(msg: ByteArray): ByteArray {
        val len = msg.size
        val head = byteArrayOf(
            ((len ushr 24) and 0xFF).toByte(),
            ((len ushr 16) and 0xFF).toByte(),
            ((len ushr 8) and 0xFF).toByte(),
            (len and 0xFF).toByte(),
        )
        return head + msg
    }

    /** 构造登录帧（字段对齐 gst_live_record.build_login）。 */
    fun buildLoginFrame(token: String, cid: String, channel: String): ByteArray {
        val req = GstPb.str(1, "") + GstPb.str(2, "") +
            GstPb.str(3, cid) + GstPb.str(4, cid) +
            GstPb.str(5, "") + GstPb.str(6, "") +
            GstPb.uint(7, 2) +
            GstPb.str(9, "13.0") +
            GstPb.str(11, channel) +
            GstPb.str(12, NHE_DEVICE_ID) +
            GstPb.str(13, token) +
            GstPb.uint(16, 4) +
            GstPb.str(20, CLIENT_ID) +
            GstPb.uint(22, 1)
        val msg = GstPb.uint(1, 1) + GstPb.msg(2, req)
        return frame(msg)
    }

    /** 构造 ClientCmd 帧（type=1 启停流/回放，type=2 停止回放，type=4 查询）。 */
    fun buildClientCmdFrame(cmdType: Int, deviceId: String, clientMsg: String? = null): ByteArray {
        var ccmd = GstPb.uint(1, cmdType.toLong()) + GstPb.str(2, deviceId)
        if (!clientMsg.isNullOrEmpty()) ccmd += GstPb.str(5, clientMsg)
        val msg = GstPb.uint(1, 9) + GstPb.msg(10, ccmd)
        return frame(msg)
    }

    /** 构造 StartLive 帧（RelayMessage{type=9, clientCmd{type=1, deviceId=SN}}）。 */
    fun buildStartLiveFrame(): ByteArray =
        frame(GstPb.uint(1, 9) + GstPb.msg(10, GstPb.uint(1, 1) + GstPb.str(2, NHE_DEVICE_ID)))

    /** 构造 Ping 心跳帧（RelayMessage{type=5, f6=Ping{f1=0}}）。 */
    fun buildPingFrame(): ByteArray =
        frame(GstPb.uint(1, 5) + GstPb.msg(6, GstPb.uint(1, 0)))

    /** 调用 soul /app/relay/ip/list 获取 relay 节点（失败回退固定节点）。 */
    fun pickRelay(token: String): GstRelayInfo {
        try {
            val body = JSONObject().put("data", JSONObject().put("deviceId", NHE_DEVICE_ID)).toString()
            val ts = System.currentTimeMillis().toString()
            val path = "/app/relay/ip/list"
            val headers = linkedMapOf(
                "User-Agent" to "okhttp/4.11.0",
                "Content-Type" to "application/json; charset=utf-8",
                "Request-Version" to "1",
                "Accept-Time" to ts,
                "Accept-AccessKey" to CLIENT_ID,
                "userToken" to token,
                "Accept-Sign" to GstSign.acceptSign(CLIENT_ID, ts, path, PRODUCT_SECRET, body),
            )
            val text = AggHttp.postBody(SOUL_BASE + path, body, headers, AggHttp.trustAllClient)
            val j = JSONObject(text)
            val list = j.optJSONObject("data")?.optJSONArray("ipList")
            if (list != null && list.length() > 0) {
                val e = list.optJSONObject(0)
                val ip = e?.optString("publicIp").orEmpty()
                val port = e?.optInt("downloadPort", 0) ?: 0
                val ch = e?.optString("channelName").orEmpty().ifBlank { "720p" }
                if (ip.isNotBlank() && port > 0) {
                    DiagLog.i(TAG, "[GST] relay 分配成功：$ip:$port channel=$ch")
                    return GstRelayInfo(ip, port, ch)
                }
            }
            DiagLog.w(TAG, "[GST] relay 分配响应缺少节点，回退固定节点：${text.take(160)}")
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] relay 分配请求失败，回退固定节点：${e.message}")
        }
        return GstRelayInfo(FALLBACK_IP, FALLBACK_PORT, "720p")
    }

    /** 建立信任全部证书的 TLS 连接（对齐 Python ssl.CERT_NONE）。 */
    fun openTls(ip: String, port: Int, connectTimeoutMs: Int = 10000): SSLSocket {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, trustAll, SecureRandom())
        val raw = Socket()
        raw.connect(InetSocketAddress(ip, port), connectTimeoutMs)
        raw.tcpNoDelay = true
        val ssl = ctx.socketFactory.createSocket(raw, ip, port, true) as SSLSocket
        ssl.soTimeout = connectTimeoutMs
        ssl.startHandshake()
        return ssl
    }

    /** 发送一帧（完整刷新输出）。 */
    fun send(sock: SSLSocket, data: ByteArray) {
        sock.getOutputStream().write(data)
        sock.getOutputStream().flush()
    }

    /** 读取一帧（4 字节大端长度 + body）；超时/断连返回 null。 */
    fun readFrame(sock: SSLSocket, timeoutMs: Int): ByteArray? {
        try {
            sock.soTimeout = timeoutMs
            val input: InputStream = sock.getInputStream()
            val head = ByteArray(4)
            var got = 0
            while (got < 4) {
                val n = input.read(head, got, 4 - got)
                if (n < 0) return null
                got += n
            }
            val len = ((head[0].toInt() and 0xFF) shl 24) or
                ((head[1].toInt() and 0xFF) shl 16) or
                ((head[2].toInt() and 0xFF) shl 8) or
                (head[3].toInt() and 0xFF)
            if (len <= 0 || len > (1 shl 23)) return null
            val body = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = input.read(body, off, minOf(65536, len - off))
                if (n < 0) break
                off += n
            }
            return if (off == len) body else null
        } catch (e: SocketTimeoutException) {
            return null
        } catch (e: Exception) {
            return null
        }
    }

    /** 登录 relay：建 TLS → 发登录帧 → 读响应（不发送 StartLive/回放命令）。 */
    fun openRelaySocket(token: String): Pair<SSLSocket, String> {
        // SD 回放/缩略图独立连接必须用独立 cid，避免与直播共用 cid 被中继连带踢线
        val cid = newCid()
        val relay = pickRelay(token)
        DiagLog.i(TAG, "[GST] 连接 relay=${relay.ip}:${relay.port} channel=${relay.channel} cid=$cid")
        val sock = openTls(relay.ip, relay.port)
        send(sock, buildLoginFrame(token, cid, relay.channel))
        val resp = readFrame(sock, 8000)
        if (resp == null) {
            runCatching { sock.close() }
            throw IllegalStateException("GST relay 登录无响应")
        }
        DiagLog.i(TAG, "[GST] relay 登录响应 ${resp.size} 字节")
        return sock to cid
    }

    /** 建立实时直播连接：登录 relay 后发送 StartLive。 */
    fun openLive(token: String, cid: String, relay: GstRelayInfo): SSLSocket {
        val sock = openTls(relay.ip, relay.port)
        send(sock, buildLoginFrame(token, cid, relay.channel))
        val resp = readFrame(sock, 8000)
        if (resp == null) {
            runCatching { sock.close() }
            throw IllegalStateException("GST relay 登录无响应")
        }
        DiagLog.i(TAG, "[GST] relay 登录响应 ${resp.size} 字节，发送 StartLive")
        send(sock, buildStartLiveFrame())
        return sock
    }

    /** 提取 RelayMessage 字段 5 的 MediaPackage。 */
    fun extractMediaPackage(body: ByteArray): GstMediaPackage? {
        val top = GstPb.fieldsMap(body)
        val mpRaw = top[5]?.firstOrNull()?.data ?: return null
        val mp = GstPb.fieldsMap(mpRaw)
        val type = mp[1]?.firstOrNull()?.intVal?.toInt() ?: return null
        val payload = mp[8]?.firstOrNull()?.data ?: ByteArray(0)
        val f3 = mp[3]?.firstOrNull()?.intVal?.toInt() ?: 0
        val f6 = mp[6]?.firstOrNull()?.intVal
        val f10 = mp[10]?.firstOrNull()?.intVal
        val f11 = mp[11]?.firstOrNull()?.intVal?.toInt() ?: 0
        return GstMediaPackage(type, payload, f3, f6, f10, f11)
    }

    /** 解析 RelayMessage 字段 8 的 ServerCmd（type/errorCode/msg 文本）。 */
    fun parseServerCmd(body: ByteArray): GstServerCmd? {
        val top = GstPb.fieldsMap(body)
        val raw = top[8]?.firstOrNull()?.data ?: return null
        val sc = GstPb.fieldsMap(raw)
        val type = sc[2]?.firstOrNull()?.intVal?.toInt() ?: 0
        val err = sc[4]?.firstOrNull()?.intVal ?: 0L
        val msgField = sc[6]?.firstOrNull() ?: sc[9]?.firstOrNull()
        val msg = when {
            msgField?.data != null -> String(msgField.data, Charsets.UTF_8)
            msgField != null -> msgField.intVal.toString()
            else -> ""
        }
        return GstServerCmd(type, err, msg)
    }

    /** 等待指定类型 ServerCmd（每 15s 自动 Ping）；超时返回 null。 */
    fun waitServerCmd(sock: SSLSocket, wantType: Int, timeoutMs: Int = 8000): GstServerCmd? {
        val t0 = System.currentTimeMillis()
        var lastPing = t0
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            val now = System.currentTimeMillis()
            if (now - lastPing >= 15000) {
                runCatching { send(sock, buildPingFrame()) }
                lastPing = now
            }
            val body = readFrame(sock, 1000) ?: continue
            val sc = parseServerCmd(body) ?: continue
            if (sc.type == wantType) return sc
            DiagLog.i(TAG, "[GST] 忽略 ServerCmd type=${sc.type} error=${sc.errorCode} msg=${sc.msg.take(80)}")
        }
        return null
    }

    /** 读取并丢弃残留帧（防复用连接时旧帧混入下一次回放）。 */
    fun drainSocket(sock: SSLSocket, maxWaitMs: Int = 2000, idleMs: Int = 200): Int {
        val t0 = System.currentTimeMillis()
        var count = 0
        while (System.currentTimeMillis() - t0 < maxWaitMs) {
            val fr = readFrame(sock, idleMs) ?: break
            count++
        }
        return count
    }

    /** 发送停止回放命令并排空残留媒体包。 */
    fun stopPlayback(sock: SSLSocket, cid: String, drain: Boolean = true) {
        runCatching { send(sock, buildClientCmdFrame(2, cid)) }
        if (drain) {
            val dropped = drainSocket(sock)
            if (dropped > 0) DiagLog.i(TAG, "[GST] 停止回放后丢弃残留包 $dropped 个")
        }
    }

    /** 内存缓存各平台 relay 地址解析（避免重复请求 soul）。 */
    @Suppress("unused")
    private val relayCache = ConcurrentHashMap<String, GstRelayInfo>()
}
