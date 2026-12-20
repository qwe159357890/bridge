package my.bridge.com.aggmonitor

import android.content.Context
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

import my.bridge.com.core.common.DiagLog

private const val QLY_PLAYBACK_TAG = "聚合监控[千里眼回放]"
private const val QLY_PLAYBACK_NO_DATA_TIMEOUT_MS = 30_000L

/**
 * 千里眼 SD 卡回放会话：vnsp 栈（C4651）与 closeli 栈（IPC-CMCC-E437）统一实现。
 *
 * 移植自参考项目 client/qly/playback.py：
 * - vnsp：record/address/time 取 WSS 回放地址 → login → playBackStart → cflv 流
 *   （tag 9=H.265 Annex B、tag 8=G.711a、tag 18=script）；
 * - closeli：h5player/live + isSDCardPlayback=true 查询串 → 自定义 FLV 流
 *   （tag 99=H.265、tag 98=G.711a、tag 88=6 字节绝对毫秒时间戳）；
 * - 视频/音频统一经 GstTsMuxer + GstAudioEncoder 复用为本地 MPEG-TS，交给 ExoPlayer 播放；
 * - 播放位置由流内时间戳计算（vnsp = 起始时间 + tag 相对偏移；closeli = tag88 绝对时间戳）。
 */
class QlyPlaybackSession(
    private val context: Context,
    private val device: AggDevice,
    private val adapter: QlyAdapter,
    private val startMs: Long,
    private val endMs: Long,
    private val onStatus: (String) -> Unit,
    private val onPosition: (Long) -> Unit,
    private val onEnded: (String) -> Unit,
) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer)
    private var encoder: GstAudioEncoder? = null
    private val stopped = AtomicBoolean(false)
    private val wsLock = Any()

    @Volatile
    private var ws: WebSocket? = null

    private var thread: Thread? = null
    private val wsQueue = LinkedBlockingQueue<WsEvent>()
    private val isCloseli: Boolean = device.videoPlatform == 10
    private var framesSeen = 0
    private var lastPos = -1L
    private var endReason = "播放结束"

    /** WebSocket 事件（OkHttp 回调线程投递，会话线程消费）。 */
    private sealed class WsEvent {
        object Open : WsEvent()
        data class Text(val text: String) : WsEvent()
        data class Binary(val data: ByteArray) : WsEvent()
        data class Closed(val code: Int, val reason: String) : WsEvent()
        data class Failure(val msg: String) : WsEvent()
    }

    /**
     * 启动回放会话：起本地 TS 服务并返回播放地址，网络拉流在后台线程执行。
     *
     * @return 本地 HTTP MPEG-TS 地址（http://127.0.0.1:<port>/live.ts）
     */
    fun start(): String {
        val enc = GstAudioEncoder(muxer)
        if (enc.start()) {
            encoder = enc
            muxer.audioEnabled = true
        } else {
            muxer.audioEnabled = false
        }
        val port = server.start()
        val url = "http://127.0.0.1:$port/live.ts"
        DiagLog.i(
            QLY_PLAYBACK_TAG,
            "[千里眼回放] 启动本地 TS 地址：$url（${device.name} ${device.deviceId}，协议栈=${if (isCloseli) "closeli" else "vnsp"}）",
        )
        thread = Thread({ run() }, "qly-playback").apply {
            isDaemon = true
            start()
        }
        return url
    }

    /** 主动停止回放会话（幂等，可重复调用；主动停止不再回调 onEnded）。 */
    fun stop() {
        if (!stopped.getAndSet(true)) {
            val s = synchronized(wsLock) {
                val cur = ws
                ws = null
                cur
            }
            runCatching { s?.close(1000, "bye") }
            runCatching { s?.cancel() }
            val t = thread
            if (t != null && t !== Thread.currentThread()) runCatching { t.join(1500) }
            thread = null
            cleanup()
            DiagLog.i(QLY_PLAYBACK_TAG, "[千里眼回放] 会话已停止（${device.deviceId}）")
        }
    }

    /** 会话主流程：按协议栈分支执行，结束后回调 onEnded 并清理资源。 */
    private fun run() {
        try {
            if (isCloseli) playCloseli() else playVnsp()
            if (!stopped.get()) onEnded(endReason)
        } catch (e: Exception) {
            if (!stopped.get()) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "回放失败"
                DiagLog.w(QLY_PLAYBACK_TAG, "[千里眼回放] 回放失败（$startMs ~ $endMs）：$msg")
                onEnded(msg)
            }
        } finally {
            cleanup()
        }
    }

    /** 清理会话底层资源（幂等）：关闭连接、停止音频编码与本地 TS 服务。 */
    private fun cleanup() {
        val s = synchronized(wsLock) {
            val cur = ws
            ws = null
            cur
        }
        runCatching { s?.close(1000, "bye") }
        runCatching { s?.cancel() }
        runCatching { encoder?.stop() }
        encoder = null
        runCatching { server.stop() }
        runCatching { buffer.close() }
    }

    /** 建立 WebSocket 连接并把回调事件投递到内部队列。 */
    private fun connectWs(url: String): WebSocket {
        val request = Request.Builder().url(url).build()
        val socket = QlyCloseli.wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsQueue.offer(WsEvent.Open)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                wsQueue.offer(WsEvent.Text(text))
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                wsQueue.offer(WsEvent.Binary(bytes.toByteArray()))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                wsQueue.offer(WsEvent.Closed(code, reason))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                wsQueue.offer(WsEvent.Failure(t.message ?: "连接失败"))
            }
        })
        synchronized(wsLock) { ws = socket }
        return socket
    }

    /** 等待 WebSocket 建链完成（最多 timeoutMs；停止可打断）。 */
    private fun awaitOpen(timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (stopped.get()) throw InterruptedException()
            val remain = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
            val ev = wsQueue.poll(minOf(remain, 100L), TimeUnit.MILLISECONDS) ?: continue
            when (ev) {
                is WsEvent.Open -> return
                is WsEvent.Failure -> throw IllegalStateException("连接失败：${ev.msg}")
                is WsEvent.Closed -> throw IllegalStateException("连接已关闭（${ev.code}）")
                else -> {}
            }
        }
        throw IllegalStateException("连接超时")
    }

    /** 发送二进制帧到当前回放连接。 */
    private fun sendBinary(socket: WebSocket, bytes: ByteArray): Boolean =
        runCatching { socket.send(bytes.toByteString(0, bytes.size)) }.getOrDefault(false)

    /** 去除 cflv 音频 tag 末尾的 1 字节 0 填充（统一为 320B/40ms）。 */
    private fun normalizeAudio(payload: ByteArray): ByteArray = when {
        payload.size == 321 && payload.last().toInt() == 0 -> payload.copyOfRange(0, 320)
        payload.size > 320 -> payload.copyOfRange(0, 320)
        else -> payload
    }

    /** 播放位置变化时回调（相同值不重复回调）。 */
    private fun emitPosition(posMs: Long) {
        if (posMs == lastPos) return
        lastPos = posMs
        onPosition(posMs)
    }

    /** 读取 6 字节大端无符号整数（closeli tag88 绝对毫秒时间戳）。 */
    private fun be48(b: ByteArray): Long {
        var v = 0L
        for (i in 0 until 6) v = (v shl 8) or (b[i].toLong() and 0xFF)
        return v
    }

    /** closeli 栈回放：回放 WS 查询串 → 自定义 FLV → 本地 TS / 音频编码。 */
    private fun playCloseli() {
        onStatus("正在获取回放地址…")
        val target = adapter.closeliPlaybackTarget(context, device, startMs, endMs)
        onStatus("正在连接回放…")
        connectWs(target.wsUrl)
        awaitOpen(15000)
        val socket = synchronized(wsLock) { ws } ?: throw IllegalStateException("回放连接已关闭")
        socket.send(target.query)
        val demux = CloseliFlvDemuxer()
        var firstBody = true
        var lastData = System.currentTimeMillis()
        var curPos = 0L
        DiagLog.i(QLY_PLAYBACK_TAG, "[千里眼回放] closeli 回放开始：$startMs ~ $endMs（${device.deviceId}）")
        while (!stopped.get()) {
            val ev = wsQueue.poll(1000, TimeUnit.MILLISECONDS)
            if (ev == null) {
                if (System.currentTimeMillis() - lastData > QLY_PLAYBACK_NO_DATA_TIMEOUT_MS) {
                    throw IllegalStateException("回放数据超时（设备无数据返回）")
                }
                continue
            }
            when (ev) {
                is WsEvent.Binary -> {
                    lastData = System.currentTimeMillis()
                    val data = ev.data
                    if (data.isEmpty()) continue
                    val frameType = data[0].toInt() and 0xFF
                    if (frameType == 0) {
                        val body = if (data.size > 1) data.copyOfRange(1, data.size) else ByteArray(0)
                        if (firstBody) {
                            firstBody = false
                            // 对齐网页端：收到首块流数据后回一次 REQUEST_WS_TIME（cmd=3）
                            val reply = byteArrayOf(3) + "{\"time\":0,\"cmd\":3}".toByteArray(Charsets.UTF_8)
                            sendBinary(socket, reply)
                        }
                        val tags = demux.feed(body)
                        for (tag in tags) {
                            when (tag.type) {
                                99 -> {
                                    val f6 = if (curPos > 0) curPos else startMs + tag.tsMs
                                    val isKey = QlyCloseli.isHevcKeyframe(tag.payload)
                                    if (!muxer.isStarted && !isKey) continue
                                    muxer.writeVideo(tag.payload, f6, isKey)
                                    framesSeen++
                                }
                                98 -> {
                                    if (muxer.isStarted) {
                                        val f6 = if (curPos > 0) curPos else startMs + tag.tsMs
                                        encoder?.feed(normalizeAudio(tag.payload), f6)
                                    }
                                }
                                88 -> {
                                    if (tag.payload.size >= 6) {
                                        val pos = be48(tag.payload)
                                        if (pos > 1_000_000_000_000L) {
                                            curPos = pos
                                            emitPosition(pos)
                                            if (endMs > 0 && pos >= endMs - 300) {
                                                endReason = "播放结束"
                                                return
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (frameType == 4) {
                        runCatching {
                            val txt = URLDecoder.decode(
                                String(data, 1, data.size - 1, Charsets.UTF_8),
                                "UTF-8",
                            )
                            val msg = JSONObject(txt)
                            if (msg.optInt("cmd", -1) == 1) {
                                DiagLog.i(
                                    QLY_PLAYBACK_TAG,
                                    "[千里眼回放] closeli 音频编码信息：${msg.optString("data").take(160)}",
                                )
                            }
                        }
                    }
                }
                is WsEvent.Text -> DiagLog.i(QLY_PLAYBACK_TAG, "[千里眼回放] closeli 收到文本：${ev.text.take(160)}")
                is WsEvent.Failure -> throw IllegalStateException("回放连接断开：${ev.msg}")
                is WsEvent.Closed -> if (!stopped.get()) {
                    throw IllegalStateException("回放连接断开：${ev.reason.ifBlank { "已关闭" }}")
                }
                is WsEvent.Open -> {}
            }
        }
    }

    /** vnsp 栈回放：取址 → WSS login/playBackStart → cflv 解复用 → 本地 TS / 音频编码。 */
    private fun playVnsp() {
        onStatus("正在获取回放地址…")
        val target = adapter.vnspPlaybackTarget(context, device, startMs, endMs)
        val baseStart = target.startMs
        val actualEnd = target.endMs
        onStatus("正在连接回放…")
        connectWs(target.url)
        awaitOpen(15000)
        val socket = synchronized(wsLock) { ws } ?: throw IllegalStateException("回放连接已关闭")
        val clientMac = "web_vnsp_${device.deviceId}_${System.currentTimeMillis()}_" +
            UUID.randomUUID().toString().replace("-", "").take(5)
        val login = JSONObject()
            .put("cmd", "login")
            .put("playerType", 2)
            .put("deviceId", device.deviceId)
            .put("vnspType", "media")
            .put("clientMac", clientMac)
            .put("vnspVersion", "1.0.30")
        socket.send(login.toString())
        // 等待登录响应并读取 keepAlive
        var keepAliveMs = 20000L
        val loginDeadline = System.currentTimeMillis() + 10000
        var loginOk = false
        while (!loginOk && System.currentTimeMillis() < loginDeadline) {
            if (stopped.get()) throw InterruptedException()
            val ev = wsQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
            when (ev) {
                is WsEvent.Text -> {
                    val msg = runCatching { JSONObject(ev.text) }.getOrNull() ?: continue
                    if (!msg.has("resultCode")) continue
                    if (msg.optString("resultCode") != "000000") {
                        throw IllegalStateException(
                            "回放登录失败：${msg.optString("resultMsg").ifBlank { msg.optString("resultCode") }}",
                        )
                    }
                    keepAliveMs = (msg.optString("keepAlive").toLongOrNull() ?: 20000L).coerceAtLeast(5000L)
                    loginOk = true
                }
                is WsEvent.Failure -> throw IllegalStateException("回放连接断开：${ev.msg}")
                is WsEvent.Closed -> throw IllegalStateException("回放连接断开：${ev.reason.ifBlank { "已关闭" }}")
                else -> {}
            }
        }
        if (!loginOk) throw IllegalStateException("回放登录响应超时")
        val playStart = JSONObject()
            .put("cmd", "playBackStart")
            .put("deviceId", device.deviceId)
            .put("startTime", baseStart)
            .put("endTime", actualEnd)
            .put("sourceType", "1")
            .put("isReverse", "0")
        socket.send(playStart.toString())
        val demux = CflvDemuxer()
        var lastData = System.currentTimeMillis()
        var lastPing = System.currentTimeMillis()
        var pingSeq = 0
        var startedOk = false
        DiagLog.i(QLY_PLAYBACK_TAG, "[千里眼回放] vnsp 回放开始：$baseStart ~ $actualEnd（${device.deviceId}）")
        while (!stopped.get()) {
            val now = System.currentTimeMillis()
            if (now - lastPing >= keepAliveMs - 2000L) {
                pingSeq++
                val ping = JSONObject().put("cmd", "ping").put("sequenceNum", pingSeq).toString()
                if (!socket.send(ping)) throw IllegalStateException("回放心跳发送失败")
                lastPing = now
            }
            val ev = wsQueue.poll(500, TimeUnit.MILLISECONDS)
            if (ev == null) {
                if (startedOk && System.currentTimeMillis() - lastData > QLY_PLAYBACK_NO_DATA_TIMEOUT_MS) {
                    throw IllegalStateException("回放数据超时（设备无数据返回）")
                }
                continue
            }
            when (ev) {
                is WsEvent.Text -> {
                    lastData = System.currentTimeMillis()
                    val msg = runCatching { JSONObject(ev.text) }.getOrNull() ?: continue
                    val cmd = msg.optString("cmd")
                    if (cmd == "end") {
                        endReason = "播放结束"
                        return
                    }
                    if (cmd == "playBackStart") {
                        val rc = msg.optString("resultCode")
                        if (rc.isNotEmpty() && rc != "000000") {
                            throw IllegalStateException("启动回放失败：${msg.optString("resultMsg").ifBlank { rc }}")
                        }
                        startedOk = true
                        continue
                    }
                    val rc = msg.optString("resultCode")
                    if (!startedOk && rc.isNotEmpty()) {
                        if (rc != "000000") {
                            throw IllegalStateException("启动回放失败：${msg.optString("resultMsg").ifBlank { rc }}")
                        }
                        startedOk = true
                    }
                }
                is WsEvent.Binary -> {
                    lastData = System.currentTimeMillis()
                    startedOk = true
                    for (tag in demux.feed(ev.data)) {
                        when (tag.type) {
                            9 -> {
                                val pos = baseStart + tag.tsMs
                                val isKey = tag.dataType == 1 || QlyCloseli.isHevcKeyframe(tag.payload)
                                if (!muxer.isStarted && !isKey) continue
                                muxer.writeVideo(tag.payload, pos, isKey)
                                framesSeen++
                                emitPosition(pos)
                                if (actualEnd > baseStart && pos >= actualEnd - 300) {
                                    endReason = "播放结束"
                                    return
                                }
                            }
                            8 -> {
                                if (muxer.isStarted) {
                                    encoder?.feed(normalizeAudio(tag.payload), baseStart + tag.tsMs)
                                }
                            }
                        }
                    }
                }
                is WsEvent.Failure -> throw IllegalStateException("回放连接断开：${ev.msg}")
                is WsEvent.Closed -> if (!stopped.get()) {
                    throw IllegalStateException("回放连接断开：${ev.reason.ifBlank { "已关闭" }}")
                }
                is WsEvent.Open -> {}
            }
        }
    }
}

/**
 * vnsp 回放 cflv 流式解复用器：喂入字节块，产出 `(tag_type, ts_ms, payload, dataType)`。
 *
 * 移植自参考项目 client/qly/playback.py 的 CflvDemuxer：
 * cflv 头 26 字节（魔数 CFLV，头长在 offset 22~26），首个 tag 前可能有 4 字节对齐填充；
 * 每个 tag 为 11 字节头（type(1)+?(1)+ts(4)+size(4)+dataType(1)）+ payload + 3 字节尾部。
 */
class CflvDemuxer {

    /** 解析出的单个 cflv tag（类型 / 相对毫秒时间戳 / 载荷 / 数据类型位）。 */
    data class CflvTag(
        val type: Int,
        val tsMs: Long,
        val payload: ByteArray,
        val dataType: Int,
    )

    private var buf = ByteArray(64 * 1024)
    private var len = 0
    private var started = false
    private var pos = 0
    private var headerSize = 26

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

    /** 查找 CFLV 魔数下标（找不到返回 -1）。 */
    private fun findMagic(): Int {
        var i = 0
        while (i + 3 < len) {
            if (buf[i] == 'C'.code.toByte() && buf[i + 1] == 'F'.code.toByte() &&
                buf[i + 2] == 'L'.code.toByte() && buf[i + 3] == 'V'.code.toByte()
            ) {
                return i
            }
            i++
        }
        return -1
    }

    /** 读取指定偏移的 4 字节大端无符号整数。 */
    private fun be32(off: Int): Long =
        ((buf[off].toInt() and 0xFF).toLong() shl 24) or
            ((buf[off + 1].toInt() and 0xFF).toLong() shl 16) or
            ((buf[off + 2].toInt() and 0xFF).toLong() shl 8) or
            (buf[off + 3].toInt() and 0xFF).toLong()

    /**
     * 喂入一段 cflv 字节，返回本次能完整解析出的 tag 列表。
     *
     * @param chunk WebSocket 二进制流字节块
     * @return 完整 tag 列表；不完整部分留在内部缓冲
     */
    fun feed(chunk: ByteArray): List<CflvTag> {
        val out = mutableListOf<CflvTag>()
        append(chunk)
        if (!started) {
            val idx = findMagic()
            if (idx < 0) {
                if (len > 4) dropFront(len - 4)
                return out
            }
            if (idx > 0) dropFront(idx)
            if (len < 26) return out
            val hs = be32(22)
            if (hs in 26L..4096L) headerSize = hs.toInt()
            started = true
            pos = headerSize
        }
        while (true) {
            if (pos + 11 > len) break
            val t = buf[pos].toInt() and 0xFF
            val size = be32(pos + 6)
            val valid = (t == 8 || t == 9 || t == 18) &&
                size in 1L..(8L * 1024 * 1024) &&
                buf[pos + 1].toInt() == 0
            if (!valid) {
                // 对齐扫描：向后最多 64 字节寻找下一个合法 tag 头（头部填充/杂散字节）
                var found = false
                val limit = minOf(pos + 64, len - 11)
                var scan = pos
                while (scan <= limit) {
                    val t2 = buf[scan].toInt() and 0xFF
                    if ((t2 == 8 || t2 == 9 || t2 == 18) && buf[scan + 1].toInt() == 0) {
                        val s2 = be32(scan + 6)
                        if (s2 in 1L..(8L * 1024 * 1024)) {
                            pos = scan
                            found = true
                            break
                        }
                    }
                    scan++
                }
                if (!found) break
                continue
            }
            val need = pos + 11L + size + 3L
            if (len.toLong() < need) break
            val ts = be32(pos + 2)
            val dataType = buf[pos + 10].toInt() and 0xFF
            val payload = buf.copyOfRange(pos + 11, (pos + 11L + size).toInt())
            out.add(CflvTag(t, ts, payload, dataType))
            pos += (11L + size + 3L).toInt()
        }
        if (pos > 0) {
            dropFront(pos)
            pos = 0
        }
        return out
    }
}
