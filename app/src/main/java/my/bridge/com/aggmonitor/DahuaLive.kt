package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

private const val TAG = "聚合监控[大华]"

/**
 * 大华云联云端纯协议取流（移植自 scripts/dahua_test/arm64/lc_pull_py.py）。
 *
 * 链路：smb 密码登录（DahuaAdapter 已有）→ St_ token → openapi getRtspUrl →
 * 媒体节点 TCP 伪 RTSP（PLAY/&method=0）→ $ 交织 RTP 重组 DHAV 帧 →
 * I 帧/音频 AES-128-ECB 解密 → H.265 AnnexB + G.711A → 本地 MPEG-TS HTTP。
 */
private object DahuaDhav {

    /** AES-128-ECB 无填充解密（长度自动截断为 16 倍数）。 */
    fun ecbDecrypt(data: ByteArray, key: ByteArray): ByteArray {
        val n = data.size / 16 * 16
        if (n <= 0) return ByteArray(0)
        return try {
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            cipher.doFinal(data, 0, n)
        } catch (e: Exception) {
            DiagLog.w(TAG, "大华 ECB 解密失败：${e.message}")
            ByteArray(0)
        }
    }

    /** 读取小端 u16。 */
    private fun le16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    /** 读取小端 u32。 */
    private fun le32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)

    /** 在 [from, until) 范围查找字节 0x95。 */
    private fun find95(b: ByteArray, from: Int, until: Int): Int {
        val end = minOf(until, b.size)
        var i = maxOf(from, 0)
        while (i < end) {
            if (b[i] == 0x95.toByte()) return i
            i++
        }
        return -1
    }

    /** 单帧 DHAV 视频 → H.265 AnnexB（I 帧解密 0x95 扩展密区）。 */
    fun dhavToH265(frame: ByteArray, aesKey: ByteArray): ByteArray {
        if (frame.size <= 8) return ByteArray(0)
        val body = frame.copyOfRange(0, frame.size - 8)
        if (body.size < 0x18) return ByteArray(0)
        val ftype = frame[4].toInt() and 0xFF
        if (ftype == 0xFC) {
            return if (body.size > 40) body.copyOfRange(40, body.size) else ByteArray(0)
        }
        if (ftype == 0xFD) {
            val win = frame[0x16].toInt() and 0xFF
            val rel = find95(body, 0x18, 0x18 + win)
            if (rel < 0) {
                return if (body.size > 0x18) body.copyOfRange(0x18, body.size) else ByteArray(0)
            }
            if (rel + 8 > body.size) return ByteArray(0)
            val ext = body.copyOfRange(rel, body.size)
            val off = le16(ext, 2)
            val encLen = le32(ext, 4)
            val start = off + win + 0x18
            val end = start + ((encLen / 16) * 16).toInt()
            if (start < 0 || start > body.size) return ByteArray(0)
            val safeEnd = minOf(end, body.size)
            val dec = ecbDecrypt(body.copyOfRange(start, safeEnd), aesKey)
            val tail = if (safeEnd < body.size) body.copyOfRange(safeEnd, body.size) else ByteArray(0)
            return dec + tail
        }
        return ByteArray(0)
    }

    /** DHAV 音频帧 → G.711A PCM（密区 AES-128-ECB 解密，块独立可逐包解）。 */
    fun decodeAudio(frame: ByteArray, aesKey: ByteArray): ByteArray {
        if (frame.size <= 8) return ByteArray(0)
        val body = frame.copyOfRange(0, frame.size - 8)
        if (body.size < 0x18) return ByteArray(0)
        val win = frame[0x16].toInt() and 0xFF
        val rel = find95(frame, 0x18, 0x18 + win)
        if (rel < 0) return body.copyOfRange(0x18, body.size)
        if (rel + 8 > frame.size) return ByteArray(0)
        val ext = frame.copyOfRange(rel, frame.size)
        val off = le16(ext, 2)
        val encLen = le32(ext, 4)
        val start = off + win + 0x18
        if (start < 0 || start > body.size) return ByteArray(0)
        val encEndRaw = start + ((encLen / 16) * 16).toInt()
        val encEnd = minOf(encEndRaw, body.size)
        val enc = ecbDecrypt(body.copyOfRange(start, encEnd), aesKey)
        val tail = if (encEnd < body.size) body.copyOfRange(encEnd, body.size) else ByteArray(0)
        return enc + tail
    }
}

/** 生成 openapi getRtspUrl 请求地址（签名信封与乐橙开放平台规范对齐）。 */
object DahuaOpenApi {

    private const val GATEWAY = "https://openapi.lechange.cn:443/openapi/"
    private const val APP_ID = "lc0f0bdc646f954771"
    private const val APP_SECRET = "e0e4a6c44fc74e9284b8aaaf7439ce"

    /** 计算乐橙开放平台 sign = Base64(HMAC-SHA256(sha256(secret), raw))。 */
    private fun calcSign(timeS: String, nonce: String, secret: String): String {
        val raw = "time:$timeS,nonce:$nonce,appSecret:$secret"
        val password = AggCrypto.sha256Hex(secret).lowercase()
        val digest = GstSign.hmacSha256(password.toByteArray(Charsets.UTF_8), raw.toByteArray(Charsets.UTF_8))
        return AggCrypto.b64(digest)
    }

    /** 调 getRtspUrl 获取媒体节点直连地址（host:port/path?query）。 */
    fun getRtspUrl(stToken: String, sn: String): String {
        val params = JSONObject().apply {
            put("windowNum", "")
            put("videoLimit", 0)
            put("deviceType", "")
            put("skipAuth", "true")
            put("rtspToken", "")
            put("project", "")
            put("timeLimit", false)
            put("requestType", "real")
            put("encrypt", "2")
            put("type", "RTSV1")
            put("recordId", "")
            put("owner", "")
            put("design", "")
            put("deviceId", sn)
            put("assistStream", "true")
            put("duration", "")
            put("token", stToken)
            put("endTime", "")
            put("streamId", "0")
            put("channelId", "0")
            put("ownerType", "open")
            put("startTime", "")
        }
        val timeS = (System.currentTimeMillis() / 1000).toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val body = JSONObject().apply {
            put(
                "system",
                JSONObject()
                    .put("ver", "1.0")
                    .put("appId", APP_ID)
                    .put("sign", calcSign(timeS, nonce, APP_SECRET))
                    .put("time", timeS.toLong())
                    .put("nonce", nonce),
            )
            put("id", UUID.randomUUID().toString().replace("-", ""))
            put("params", params)
        }.toString()
        val text = AggHttp.postBody(
            GATEWAY + "getRtspUrl",
            body,
            linkedMapOf("Content-Type" to "application/json"),
            AggHttp.client,
        )
        val resp = JSONObject(text)
        val url = resp.optJSONObject("result")?.optJSONObject("data")?.optString("url").orEmpty()
        if (url.isBlank()) {
            throw IllegalStateException("大华 getRtspUrl 失败：${text.take(220)}")
        }
        DiagLog.i(TAG, "[大华] getRtspUrl 成功（URL 长度=${url.length}）")
        return url
    }
}

/**
 * 大华实时直播会话：getRtspUrl → 媒体节点伪 RTSP → DHAV 重组解密 → 本地 MPEG-TS HTTP。
 */
class DahuaLiveSession(private val context: Context, private val device: AggDevice) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer)
    private val recorder = LiveFrameRecorder(videoH264 = false)
    private var encoder: GstAudioEncoder? = null
    @Volatile
    private var stopped = false
    private var sock: Socket? = null
    private var streamThread: Thread? = null
    private var keepaliveThread: Thread? = null
    @Volatile
    private var cseq = 0
    private var restartHost = ""
    private var restartPath = ""
    private val aesKey: ByteArray = ByteArray(16).also { out ->
        val snBytes = device.deviceId.toByteArray(Charsets.UTF_8)
        System.arraycopy(snBytes, 0, out, 0, minOf(16, snBytes.size))
    }
    private val streamStartNs = System.nanoTime()

    private fun elapsedMs(): Long = (System.nanoTime() - streamStartNs) / 1_000_000L

    /** 同步建立大华云端取流会话并返回本地 TS URL。 */
    fun start(): String {
        try {
            val adapter = AggMonitorStore.adapter(AggPlatform.DAHUA) as? DahuaAdapter
                ?: throw IllegalStateException("大华适配器不可用")
            DiagLog.i(TAG, "[大华] 开始建立直播会话：${device.name}（SN=${device.deviceId}）")
            val url = adapter.getLiveRtspUrl(context, device.deviceId)
            val clean = url.substringAfter("://", url)
            restartHost = clean.substringBefore("/")
            restartPath = clean.substringAfter("/", "")
            val host = restartHost.substringBefore(":")
            val port = restartHost.substringAfter(":").toIntOrNull() ?: 554
            DiagLog.i(TAG, "[大华] 连接媒体节点 $host:$port 路径长度=${restartPath.length}")
            val s = Socket()
            s.connect(InetSocketAddress(host, port), 15000)
            s.soTimeout = 15000
            sock = s
            val cseq0 = cseq++
            val req = "PLAY /$restartPath&method=0 HTTP/1.1\r\nAccpet-Sdp: Private\r\n" +
                "Connection: keep-alive\r\nCseq: $cseq0\r\nHost: $restartHost\r\n" +
                "Range: npt=0.000000-\r\nSpeed: 1.000000\r\n" +
                "User-Agent: Http Stream Client/1.0\r\n\r\n"
            s.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
            s.getOutputStream().flush()

            // 读响应头直到 \r\n\r\n，剩余字节即首批流数据
            var buf = ByteArray(0)
            val tmp = ByteArray(8192)
            var headerEnd = -1
            val headerDeadline = System.currentTimeMillis() + 15000
            while (System.currentTimeMillis() < headerDeadline) {
                val n = s.getInputStream().read(tmp)
                if (n < 0) throw IllegalStateException("大华媒体节点连接中断（响应头不完整）")
                buf += tmp.copyOfRange(0, n)
                headerEnd = indexOfCrlfCrlf(buf)
                if (headerEnd >= 0) break
            }
            if (headerEnd < 0) throw IllegalStateException("大华媒体节点响应头超时")
            val headText = String(buf.copyOfRange(0, headerEnd), Charsets.UTF_8)
            val tail = buf.copyOfRange(headerEnd + 4, buf.size)
            DiagLog.i(TAG, "[大华] 媒体节点已响应：${headText.lineSequence().firstOrNull().orEmpty()} 首块=${tail.size}B")

            val enc = GstAudioEncoder(muxer)
            enc.onAdts = { base, idx, adts -> recorder.onAudioAdts(base + idx * 128L, adts) }
            if (enc.start()) {
                encoder = enc
                muxer.audioEnabled = true
            } else {
                muxer.audioEnabled = false
            }
            val portLocal = server.start()
            val playUrl = "http://127.0.0.1:$portLocal/live.ts"
            DiagLog.i(TAG, "[大华] 本地 TS 播放地址：$playUrl")
            keepaliveThread = Thread({ keepaliveLoop() }, "dahua-ka").apply {
                isDaemon = true
                start()
            }
            streamThread = Thread({ streamLoop(s, tail) }, "dahua-live").apply {
                isDaemon = true
                start()
            }
            return playUrl
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    /** 查找 HTTP 头结束分隔符 \r\n\r\n。 */
    private fun indexOfCrlfCrlf(b: ByteArray): Int {
        var i = 0
        while (i + 3 < b.size) {
            if (b[i] == 0x0D.toByte() && b[i + 1] == 0x0A.toByte() &&
                b[i + 2] == 0x0D.toByte() && b[i + 3] == 0x0A.toByte()
            ) {
                return i
            }
            i++
        }
        return -1
    }

    /** 每 10 秒发送 PLAY &method=2 保活（响应头会在流中穿插，由解析循环剥离）。 */
    private fun keepaliveLoop() {
        while (!stopped) {
            try {
                Thread.sleep(10000)
                if (stopped) return
                val s = sock ?: return
                val c = cseq++
                val req = "PLAY /$restartPath&method=2 HTTP/1.1\r\nAccpet-Sdp: Private\r\n" +
                    "Connection: keep-alive\r\nCseq: $c\r\nHost: $restartHost\r\n" +
                    "User-Agent: Http Stream Client/1.0\r\n\r\n"
                s.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                s.getOutputStream().flush()
            } catch (e: Exception) {
                if (!stopped) DiagLog.w(TAG, "[大华] 保活发送失败：${e.message}")
                return
            }
        }
    }

    /** 读取处理 $ 交织 RTP：视频 PT98 拼 DHAV 帧，音频 PT8 解密喂编码器。 */
    private fun streamLoop(s: Socket, initialTail: ByteArray) {
        var buf = initialTail
        var curTs = -1L
        val curFrame = ByteArrayOutputStream()
        var started = false
        var sawAudio = false
        var framesOut = 0
        var audioPkts = 0
        var lastData = System.currentTimeMillis()
        var lastSilence = 0L
        val startMs = System.currentTimeMillis()
        val tmp = ByteArray(65536)

        fun flushFrame() {
            if (curFrame.size() == 0) return
            val frame = curFrame.toByteArray()
            curFrame.reset()
            if (!started) {
                if (frame.size > 4 && (frame[4].toInt() and 0xFF) == 0xFD) {
                    started = true
                } else {
                    return
                }
            }
            val ftype = if (frame.size > 4) frame[4].toInt() and 0xFF else 0
            val h265 = DahuaDhav.dhavToH265(frame, aesKey)
            if (h265.isNotEmpty()) {
                val ts = elapsedMs()
                val key = ftype == 0xFD
                muxer.writeVideo(h265, ts, key)
                recorder.onVideoFrame(h265, ts, key)
                framesOut++
            }
        }

        try {
            s.soTimeout = 1000
            while (!stopped) {
                val now = System.currentTimeMillis()
                if (now - lastData > 15000) throw IllegalStateException("大华媒体流 15 秒无数据，断开")
                // 无音频设备静音兜底（2 秒内无真音频则按 25 包/秒喂 A-law 静音）
                if (!sawAudio && muxer.isStarted && encoder != null && now - startMs > 2000 && now - lastSilence >= 40) {
                    lastSilence = now
                    encoder?.feed(ByteArray(320) { 0xD5.toByte() }, elapsedMs())
                }
                // 解析当前缓冲内所有完整 $ 帧
                var needRead = false
                while (true) {
                    if (buf.isEmpty()) {
                        needRead = true
                        break
                    }
                    if (buf[0] != 0x24.toByte()) {
                        if (buf.size >= 5 && buf[0] == 'H'.code.toByte() && buf[1] == 'T'.code.toByte() &&
                            buf[2] == 'T'.code.toByte() && buf[3] == 'P'.code.toByte() && buf[4] == '/'.code.toByte()
                        ) {
                            val end = indexOfCrlfCrlf(buf)
                            if (end < 0) {
                                needRead = true
                                break
                            }
                            buf = buf.copyOfRange(end + 4, buf.size)
                            continue
                        }
                        val nxt = buf.indexOfFirst(0x24.toByte())
                        if (nxt < 0) {
                            buf = ByteArray(0)
                            needRead = true
                            break
                        }
                        buf = buf.copyOfRange(nxt, buf.size)
                        continue
                    }
                    if (buf.size < 4) {
                        needRead = true
                        break
                    }
                    val ln = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
                    val need = 4 + ln
                    if (buf.size < need) {
                        needRead = true
                        break
                    }
                    val pkt = buf.copyOfRange(4, need)
                    buf = if (need < buf.size) buf.copyOfRange(need, buf.size) else ByteArray(0)
                    if (pkt.size < 12) continue
                    if (((pkt[0].toInt() and 0xFF) shr 6) != 2) continue
                    val pt = pkt[1].toInt() and 0x7F
                    if (pt == 98) {
                        val ts = ((pkt[4].toLong() and 0xFF) shl 24) or ((pkt[5].toLong() and 0xFF) shl 16) or
                            ((pkt[6].toLong() and 0xFF) shl 8) or (pkt[7].toLong() and 0xFF)
                        if (curTs >= 0 && ts != curTs) flushFrame()
                        curTs = ts
                        curFrame.write(pkt, 12, pkt.size - 12)
                    } else if (pt == 8 && encoder != null) {
                        sawAudio = true
                        audioPkts++
                        val audio = DahuaDhav.decodeAudio(pkt.copyOfRange(12, pkt.size), aesKey)
                        if (audio.isNotEmpty() && muxer.isStarted) {
                            encoder?.feed(audio, elapsedMs())
                        }
                    }
                }
                if (!needRead) continue
                try {
                    val n = s.getInputStream().read(tmp)
                    if (n < 0) throw IllegalStateException("大华媒体节点关闭连接")
                    if (n > 0) {
                        buf += tmp.copyOfRange(0, n)
                        lastData = System.currentTimeMillis()
                    }
                } catch (e: SocketTimeoutException) {
                    // 1s 无数据，继续检查存活/静音兜底
                }
            }
        } catch (e: Exception) {
            if (!stopped) DiagLog.e(TAG, "[大华] 直播流异常：${e.message}", e)
        } finally {
            runCatching { flushFrame() }
            DiagLog.i(TAG, "[大华] 直播流结束：视频帧 $framesOut 音频包 $audioPkts")
            buffer.close()
            runCatching { encoder?.stop() }
            runCatching { server.stop() }
        }
    }

    /** 判断会话是否已被取消/停止（供管理器在阻塞启动返回后校验）。 */
    fun isStopped(): Boolean = stopped

    /** 开始录像：帧级旁路写独立 TS 文件（补参数集，不与直播缓冲竞争）。 */
    fun startRecord(path: String): Boolean = recorder.start(path)

    /** 结束录像，返回原始 TS 文件路径（未在录像返回 null）。 */
    fun stopRecord(): String? = recorder.stop()

    /** 停止会话并释放资源（幂等）。 */
    fun stop() {
        if (stopped) return
        stopped = true
        runCatching { recorder.stop() }
        DiagLog.i(TAG, "[大华] 停止直播会话：${device.name}（${device.deviceId}）")
        runCatching { sock?.close() }
        buffer.close()
        runCatching { encoder?.stop() }
        runCatching { server.stop() }
        runCatching { keepaliveThread?.interrupt() }
        runCatching { streamThread?.interrupt() }
    }

    /** 工具：ByteArray 查找指定字节，返回下标或 -1。 */
    private fun ByteArray.indexOfFirst(value: Byte): Int {
        for (i in indices) if (this[i] == value) return i
        return -1
    }
}

/** 大华直播会话管理器（同时只保留一路）。 */
object DahuaLiveManager {

    private val lock = Any()
    private var session: DahuaLiveSession? = null

    /** 启动某设备的大华直播会话并返回本地 TS URL。 */
    fun start(context: Context, device: AggDevice): String {
        val s = DahuaLiveSession(context.applicationContext, device)
        val old: DahuaLiveSession?
        synchronized(lock) {
            old = session
            session = s
        }
        runCatching { old?.stop() }
        return try {
            val url = s.start()
            if (s.isStopped()) throw IllegalStateException("已取消")
            url
        } catch (e: Exception) {
            synchronized(lock) { if (session === s) session = null }
            runCatching { s.stop() }
            throw e
        }
    }

    /** 开始当前大华直播会话录像（把本地 TS 字节旁路写入文件）。 */
    fun startRecord(path: String): Boolean {
        val s = synchronized(lock) { session } ?: return false
        return s.startRecord(path)
    }

    /** 结束当前大华直播会话录像，返回原始 TS 文件路径。 */
    fun stopRecord(): String? {
        val s = synchronized(lock) { session } ?: return null
        return s.stopRecord()
    }

    /** 停止当前大华直播会话。 */
    fun stop() {
        val s = synchronized(lock) {
            val cur = session
            session = null
            cur
        }
        runCatching { s?.stop() }
    }
}
