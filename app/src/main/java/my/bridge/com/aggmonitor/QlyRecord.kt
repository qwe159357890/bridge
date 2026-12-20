package my.bridge.com.aggmonitor

import android.content.Context
import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject

import my.bridge.com.core.common.DiagLog

private const val QLY_RECORD_TAG = "聚合监控[千里眼录像]"

/**
 * 千里眼 vnsp 栈（C4651 等）直播录像器。
 *
 * 参考项目用 ffmpeg 对 relay RTSP 另起一路流拷贝；Android 端无 ffmpeg，
 * 改为另取 urlType=6 的 vnsp WSS 直播地址，拉 cflv 流（tag 9=H.265、tag 8=G.711a），
 * 经 GstTsMuxer + GstAudioEncoder 复用为本地 MPEG-TS 文件写入磁盘。
 */
class QlyVnspRecorder(
    private val device: AggDevice,
    private val wsUrl: String,
    private val path: String,
) {

    private val stopped = AtomicBoolean(false)
    private val wsLock = Any()
    private val wsQueue = LinkedBlockingQueue<WsEvent>()

    @Volatile
    private var ws: WebSocket? = null

    private var out: BufferedOutputStream? = null
    private var muxer: GstTsMuxer? = null
    private var encoder: GstAudioEncoder? = null
    private var thread: Thread? = null
    private var videoCount = 0
    private var audioCount = 0

    /** WebSocket 事件（OkHttp 回调线程投递，录像线程消费）。 */
    private sealed class WsEvent {
        object Open : WsEvent()
        data class Text(val text: String) : WsEvent()
        data class Binary(val data: ByteArray) : WsEvent()
        data class Closed(val code: Int, val reason: String) : WsEvent()
        data class Failure(val msg: String) : WsEvent()
    }

    /** 启动录像：打开文件、起 TS 复用器与音频编码器、后台线程拉流（失败抛异常）。 */
    fun start() {
        val os = BufferedOutputStream(FileOutputStream(path), 256 * 1024)
        out = os
        val m = GstTsMuxer(null, false) { bytes -> runCatching { os.write(bytes) } }
        muxer = m
        val enc = GstAudioEncoder(m)
        if (enc.start()) {
            encoder = enc
            m.audioEnabled = true
        } else {
            m.audioEnabled = false
        }
        DiagLog.i(QLY_RECORD_TAG, "[千里眼录像] 开始录像（vnsp WSS cflv → TS）：$path")
        thread = Thread({ run() }, "qly-vnsp-record").apply {
            isDaemon = true
            start()
        }
    }

    /** 停止录像：发停止命令、关连接、停编码器、关文件，返回最终文件路径（空文件删除返回 null）。 */
    fun stop(): String? {
        if (!stopped.getAndSet(true)) {
            val socket = synchronized(wsLock) {
                val cur = ws
                ws = null
                cur
            }
            if (socket != null) {
                runCatching {
                    socket.send(
                        JSONObject()
                            .put("cmd", "playLiveStop")
                            .put("deviceId", device.deviceId)
                            .toString(),
                    )
                }
                runCatching { socket.close(1000, "bye") }
                runCatching { socket.cancel() }
            }
            val t = thread
            if (t != null && t !== Thread.currentThread()) runCatching { t.join(2000) }
            thread = null
            runCatching { encoder?.stop() }
            encoder = null
            runCatching { out?.flush() }
            runCatching { out?.close() }
            out = null
            DiagLog.i(
                QLY_RECORD_TAG,
                "[千里眼录像] 录像结束：$path（视频 ${videoCount} 帧，音频 ${audioCount} 包）",
            )
        }
        return LiveRecorder.finalizeFile(path)
    }

    /** 录像主线程：WSS 登录 → playLiveStart → 解 cflv 写 TS 文件 → 心跳。 */
    private fun run() {
        try {
            val socket = connectWs()
            val openDeadline = System.currentTimeMillis() + 15000
            var opened = false
            while (!opened && System.currentTimeMillis() < openDeadline) {
                if (stopped.get()) return
                val ev = wsQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                when (ev) {
                    is WsEvent.Open -> opened = true
                    is WsEvent.Failure -> throw IllegalStateException("录像拉流连接失败：${ev.msg}")
                    is WsEvent.Closed -> throw IllegalStateException("录像拉流连接已关闭（${ev.code}）")
                    else -> {}
                }
            }
            if (!opened) throw IllegalStateException("录像拉流连接超时")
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
            var keepAliveMs = 20000L
            var loginOk = false
            val loginDeadline = System.currentTimeMillis() + 10000
            while (!loginOk && System.currentTimeMillis() < loginDeadline) {
                if (stopped.get()) return
                val ev = wsQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                when (ev) {
                    is WsEvent.Text -> {
                        val msg = runCatching { JSONObject(ev.text) }.getOrNull() ?: continue
                        if (!msg.has("resultCode")) continue
                        if (msg.optString("resultCode") != "000000") {
                            throw IllegalStateException(
                                "录像拉流登录失败：${msg.optString("resultMsg").ifBlank { msg.optString("resultCode") }}",
                            )
                        }
                        keepAliveMs = (msg.optString("keepAlive").toLongOrNull() ?: 20000L).coerceAtLeast(5000L)
                        loginOk = true
                    }
                    is WsEvent.Failure -> throw IllegalStateException("录像拉流连接断开：${ev.msg}")
                    is WsEvent.Closed -> throw IllegalStateException("录像拉流连接断开：${ev.reason.ifBlank { "已关闭" }}")
                    else -> {}
                }
            }
            if (!loginOk) throw IllegalStateException("录像拉流登录响应超时")
            socket.send(JSONObject().put("cmd", "playLiveStart").put("deviceId", device.deviceId).toString())
            val demux = CflvDemuxer()
            val m = muxer ?: return
            var lastVideoTs = 0L
            var lastAudioTs = 0L
            var lastPing = System.currentTimeMillis()
            var pingSeq = 0
            while (!stopped.get()) {
                val now = System.currentTimeMillis()
                if (now - lastPing >= keepAliveMs - 2000L) {
                    pingSeq++
                    val ping = JSONObject().put("cmd", "ping").put("sequenceNum", pingSeq).toString()
                    if (!socket.send(ping)) throw IllegalStateException("录像拉流心跳发送失败")
                    lastPing = now
                }
                val ev = wsQueue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                when (ev) {
                    is WsEvent.Binary -> {
                        for (tag in demux.feed(ev.data)) {
                            when (tag.type) {
                                9 -> {
                                    val isKey = tag.dataType == 1 || QlyCloseli.isHevcKeyframe(tag.payload)
                                    var f6 = tag.tsMs
                                    if (f6 <= lastVideoTs) f6 = lastVideoTs + 33L
                                    lastVideoTs = f6
                                    m.writeVideo(tag.payload, f6, isKey)
                                    videoCount++
                                    if (videoCount == 1) {
                                        DiagLog.i(QLY_RECORD_TAG, "[千里眼录像] 首帧视频已写入（${tag.payload.size}B）")
                                    }
                                }
                                8 -> {
                                    if (m.isStarted) {
                                        var f6 = tag.tsMs
                                        if (f6 <= lastAudioTs) f6 = lastAudioTs + 40L
                                        lastAudioTs = f6
                                        encoder?.feed(normalizeAlaw(tag.payload), f6)
                                        audioCount++
                                    }
                                }
                                else -> {}
                            }
                        }
                    }
                    is WsEvent.Text -> {
                        val msg = runCatching { JSONObject(ev.text) }.getOrNull() ?: continue
                        val cmd = msg.optString("cmd")
                        if (cmd == "end") {
                            DiagLog.i(QLY_RECORD_TAG, "[千里眼录像] 收到流结束消息")
                            return
                        }
                    }
                    is WsEvent.Failure -> throw IllegalStateException("录像拉流中断：${ev.msg}")
                    is WsEvent.Closed -> if (!stopped.get()) {
                        throw IllegalStateException("录像拉流断开：${ev.reason.ifBlank { "已关闭" }}")
                    }
                    is WsEvent.Open -> {}
                }
            }
        } catch (e: Exception) {
            if (!stopped.get()) DiagLog.w(QLY_RECORD_TAG, "[千里眼录像] 录像异常结束：${e.message}")
        }
    }

    /** 建立录像用 WebSocket 连接。 */
    private fun connectWs(): WebSocket {
        val request = Request.Builder().url(wsUrl).build()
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

    /** 去除 cflv 音频 tag 末尾的 1 字节 0 填充（统一为 320B/40ms）。 */
    private fun normalizeAlaw(payload: ByteArray): ByteArray = when {
        payload.size == 321 && payload.last().toInt() == 0 -> payload.copyOfRange(0, 320)
        payload.size > 320 -> payload.copyOfRange(0, 320)
        else -> payload
    }
}

/** 千里眼 vnsp 栈直播录像管理器（按设备 ID 维护，同一设备只保留一路录像）。 */
object QlyVnspRecorderManager {

    private val lock = Any()
    private val recorders = mutableMapOf<String, QlyVnspRecorder>()

    /**
     * 启动 vnsp 栈设备录像（先取 WSS 直播地址，再创建录像器）。
     *
     * @param context 应用上下文
     * @param device 设备模型
     * @param token 设备 token
     * @return 录像文件路径（失败抛异常）
     */
    fun start(context: Context, device: AggDevice, token: String): String {
        stop(device.deviceId)
        val wsUrl = QlyClient().getLiveWssUrl(device.deviceId, token)
        val path = LiveRecorder.newPath(context, device)
        val r = QlyVnspRecorder(device, wsUrl, path)
        r.start()
        synchronized(lock) { recorders[device.deviceId] = r }
        return path
    }

    /** 停止某设备的 vnsp 录像，返回最终文件路径（未在录像返回 null）。 */
    fun stop(deviceId: String): String? {
        val r = synchronized(lock) { recorders.remove(deviceId) } ?: return null
        return r.stop()
    }

    /** 停止全部 vnsp 录像（退出登录时调用）。 */
    fun stopAll() {
        val all = synchronized(lock) {
            val list = recorders.values.toList()
            recorders.clear()
            list
        }
        all.forEach { runCatching { it.stop() } }
    }
}
