package my.bridge.com.aggmonitor

import android.content.Context
import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.concurrent.Executors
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

private const val CLOSELI_LIVE_TAG = "聚合监控[千里眼closeli]"

/**
 * 千里眼 closeli 协议栈实时直播会话（videoPlatform=10 设备，如 IPC-CMCC-E437）。
 *
 * 移植自参考项目 client/qly/session.py 的 closeli 分支：
 * 1. 取址：QlyCloseli.buildWsTarget → wss://<播放host>/h5player/live；
 * 2. 连上后首条文本帧发查询串，随后接收自定义 FLV 流（帧类型 0=FLV、4=响应消息）；
 * 3. FLV tag 99=H.265 Annex B 裸帧、98=G.711a 音频帧 → GstTsMuxer 复用为本地 MPEG-TS
 *    （音频经 GstAudioEncoder 转 AAC），本地 HTTP 服务交给 ExoPlayer 播放；
 * 4. 断线后按退避（1/2/4/8/15/30 秒）自动重连；
 * 5. 对讲复用同一条直播 WebSocket：二进制帧 `1 + PCM16LE`（300ms/4800B），结束发 `2`。
 */
class QlyCloseliLiveSession(
    private val context: Context,
    private val device: AggDevice,
    private val token: String,
    private val productKey: String,
) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer)
    private var encoder: GstAudioEncoder? = null
    private val stopped = AtomicBoolean(false)
    private val wsLock = Any()
    private val talkLock = Any()
    private val recLock = Any()

    @Volatile
    private var ws: WebSocket? = null

    private var recMuxer: GstTsMuxer? = null
    private var recEncoder: GstAudioEncoder? = null
    private var recOut: BufferedOutputStream? = null
    private var recPath: String? = null

    @Volatile
    private var recVideoCount: Int = 0

    @Volatile
    private var recAudioCount: Int = 0

    @Volatile
    private var talk: QlyCloseliTalkSession? = null

    @Volatile
    private var connectGeneration: Int = 0

    @Volatile
    private var reconnectScheduled: Boolean = false

    private val reconnectExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "qly-closeli-reconnect").apply { isDaemon = true }
    }

    /**
     * 启动 closeli 直播会话并返回本地 TS 播放地址（失败抛异常）。
     *
     * @return 本地 HTTP MPEG-TS 地址（http://127.0.0.1:<port>/live.ts）
     */
    fun start(): String {
        try {
            val enc = GstAudioEncoder(muxer)
            if (enc.start()) {
                encoder = enc
                muxer.audioEnabled = true
            } else {
                muxer.audioEnabled = false
            }
            // 首次取址同步执行：取址失败直接抛给界面显示错误，避免界面永久停在“正在连接设备”
            val firstTarget = QlyCloseli.buildWsTarget(token, productKey, device.deviceId, device.name)
            val port = server.start()
            val url = "http://127.0.0.1:$port/live.ts"
            DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播本地 TS 地址：$url（${device.name}）")
            connectWithTarget(firstTarget, 0)
            return url
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    /** 建立一轮 WebSocket 连接（失败/断开由监听回调按退避重连）。 */
    private fun connectOnce(attempt: Int) {
        if (stopped.get()) return
        try {
            val target = QlyCloseli.buildWsTarget(token, productKey, device.deviceId, device.name)
            connectWithTarget(target, attempt)
        } catch (e: Exception) {
            DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播建链异常：${e.message}")
            scheduleReconnect(attempt + 1)
        }
    }

    /** 使用已取到的连接目标建立 WebSocket 连接。 */
    private fun connectWithTarget(target: QlyCloseli.CloseliTarget, attempt: Int) {
        if (stopped.get()) return
        val gen = ++connectGeneration
        try {
            DiagLog.i(
                CLOSELI_LIVE_TAG,
                "[千里眼closeli] 直播建链：${device.name}（SN=${device.deviceId}，region=${target.region}，第 ${attempt + 1} 次）",
            )
            val request = Request.Builder().url(target.wsUrl).build()
            val socket = QlyCloseli.wsClient.newWebSocket(request, object : WebSocketListener() {
                private val startedAt = System.currentTimeMillis()
                private val demux = CloseliFlvDemuxer()
                private var firstBody = true
                private var lastVideoTs = 0L
                private var lastAudioTs = 0L
                private var audioInfoLogged = false
                private var videoCount = 0
                private var audioCount = 0

                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (stopped.get() || gen != connectGeneration) {
                        runCatching { webSocket.close(1000, "bye") }
                        return
                    }
                    synchronized(wsLock) {
                        if (gen == connectGeneration) ws = webSocket
                    }
                    DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播 WebSocket 已连接，发送查询串")
                    webSocket.send(target.query)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播收到文本：${text.take(200)}")
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (stopped.get() || gen != connectGeneration) return
                    val data = bytes.toByteArray()
                    if (data.isEmpty()) return
                    val frameType = data[0].toInt() and 0xFF
                    if (frameType == 0) {
                        val body = if (data.size > 1) data.copyOfRange(1, data.size) else ByteArray(0)
                        if (firstBody) {
                            firstBody = false
                            // 对齐网页端：收到首块流数据后回一次 REQUEST_WS_TIME（cmd=3）
                            val reply = byteArrayOf(3) + "{\"time\":0,\"cmd\":3}".toByteArray(Charsets.UTF_8)
                            runCatching { webSocket.send(reply.toByteString(0, reply.size)) }
                        }
                        val tags = try {
                            demux.feed(body)
                        } catch (e: Exception) {
                            DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] FLV 解复用异常：${e.message}")
                            runCatching { webSocket.close(1000, "demux error") }
                            return
                        }
                        for (tag in tags) {
                            when (tag.type) {
                                99 -> {
                                    // H.265 Annex B 裸帧：首个关键帧开始写入 TS
                                    val isKey = QlyCloseli.isHevcKeyframe(tag.payload)
                                    var f6 = tag.tsMs
                                    if (f6 <= lastVideoTs) f6 = lastVideoTs + 33L
                                    lastVideoTs = f6
                                    if (!muxer.isStarted && !isKey) continue
                                    muxer.writeVideo(tag.payload, f6, isKey)
                                    videoCount++
                                    if (videoCount == 1) {
                                        DiagLog.i(
                                            CLOSELI_LIVE_TAG,
                                            "[千里眼closeli] 直播首帧视频已写入 TS（${tag.payload.size}B，关键帧=$isKey）",
                                        )
                                    }
                                    // 录像旁路：同帧写入录像 TS 复用器（未起录时 recMuxer 为 null）
                                    val rec = synchronized(recLock) { recMuxer }
                                    if (rec != null) {
                                        rec.writeVideo(tag.payload, f6, isKey)
                                        recVideoCount++
                                    }
                                }
                                98 -> {
                                    // G.711a 音频帧（320B/40ms）：TS 启动后送入 AAC 编码器
                                    if (muxer.isStarted) {
                                        var f6 = tag.tsMs
                                        if (f6 <= lastAudioTs) f6 = lastAudioTs + 40L
                                        lastAudioTs = f6
                                        encoder?.feed(tag.payload, f6)
                                        audioCount++
                                        if (audioCount == 1) {
                                            DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播首帧音频已入队（${tag.payload.size}B）")
                                        }
                                        val rec = synchronized(recLock) { recMuxer }
                                        val recEnc = synchronized(recLock) { recEncoder }
                                        if (rec != null && rec.isStarted) {
                                            recEnc?.feed(tag.payload, f6)
                                            recAudioCount++
                                        }
                                    }
                                }
                                else -> {}
                            }
                        }
                    } else if (frameType == 4) {
                        // 响应消息（URL 编码 JSON）：cmd=1 为 AUDIO_ENCODE_INFO
                        runCatching {
                            val txt = URLDecoder.decode(
                                String(data, 1, data.size - 1, Charsets.UTF_8),
                                "UTF-8",
                            )
                            val msg = JSONObject(txt)
                            if (msg.optInt("cmd", -1) == 1 && !audioInfoLogged) {
                                audioInfoLogged = true
                                DiagLog.i(
                                    CLOSELI_LIVE_TAG,
                                    "[千里眼closeli] 音频编码信息：${msg.optString("data").take(200)}",
                                )
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (stopped.get() || gen != connectGeneration) return
                    DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播连接失败：${t.message}")
                    val next = if (System.currentTimeMillis() - startedAt > 20000L) 0 else attempt + 1
                    scheduleReconnect(next)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (stopped.get() || gen != connectGeneration) return
                    DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播连接关闭：$code $reason")
                    val next = if (System.currentTimeMillis() - startedAt > 20000L) 0 else attempt + 1
                    scheduleReconnect(next)
                }
            })
            synchronized(wsLock) {
                if (gen == connectGeneration) ws = socket
            }
        } catch (e: Exception) {
            DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播建链异常：${e.message}")
            scheduleReconnect(attempt + 1)
        }
    }

    /** 按退避序列安排一次重连（可被 stop 打断）。 */
    private fun scheduleReconnect(attempt: Int) {
        if (stopped.get() || reconnectScheduled) return
        reconnectScheduled = true
        val delaySec = BACKOFF[attempt.coerceIn(0, BACKOFF.size - 1)]
        DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播断开，${delaySec}s 后重连（第 ${attempt + 1} 次）")
        runCatching {
            reconnectExec.execute {
                try {
                    var waited = 0L
                    while (waited < delaySec * 1000L && !stopped.get()) {
                        Thread.sleep(100)
                        waited += 100
                    }
                    reconnectScheduled = false
                    if (!stopped.get()) connectOnce(attempt)
                } catch (e: Exception) {
                    reconnectScheduled = false
                    if (!stopped.get()) DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 重连线程异常：${e.message}")
                }
            }
        }.onFailure { reconnectScheduled = false }
    }

    /** 线程安全发送 WebSocket 二进制帧（流控与对讲共用同一条连接）。 */
    private fun sendBinaryInternal(payload: ByteArray): Boolean {
        val socket = synchronized(wsLock) { ws } ?: return false
        return try {
            socket.send(payload.toByteString(0, payload.size))
        } catch (e: Exception) {
            DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 二进制帧发送失败：${e.message}")
            false
        }
    }

    /**
     * 开始 closeli 对讲（复用直播 WebSocket 上行 PCM16LE）。
     *
     * @param onEvent 状态回调（true=已开启，false=失败/结束）
     * @param onLevel 麦克风音量电平回调（0~1）
     * @return 是否受理
     */
    fun startTalk(onEvent: (Boolean, String) -> Unit, onLevel: (Float) -> Unit): Boolean {
        if (stopped.get()) {
            onEvent(false, "直播会话已结束，无法对讲")
            return false
        }
        val socket = synchronized(wsLock) { ws }
        if (socket == null) {
            onEvent(false, "直播连接尚未就绪，请稍后再试")
            return false
        }
        val existing = synchronized(talkLock) { talk }
        if (existing != null && existing.isRunning()) return true
        val t = QlyCloseliTalkSession(
            context = context,
            sendFrame = { payload -> sendBinaryInternal(payload) },
            onEvent = onEvent,
            onLevel = onLevel,
        )
        synchronized(talkLock) { talk = t }
        t.start()
        return true
    }

    /** 结束 closeli 对讲（幂等）。 */
    fun stopTalk() {
        val t = synchronized(talkLock) {
            val cur = talk
            talk = null
            cur
        }
        runCatching { t?.stop() }
    }

    /**
     * 开始录像：把直播流旁路写入独立 TS 文件（与直播播放互不影响）。
     *
     * @param path 输出文件路径（.ts）
     * @return 是否成功开始录像
     */
    fun startRecord(path: String): Boolean {
        if (stopped.get()) return false
        val os = try {
            BufferedOutputStream(FileOutputStream(path), 256 * 1024)
        } catch (e: Exception) {
            DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 打开录像文件失败：${e.message}")
            return false
        }
        val m = GstTsMuxer(null, false) { bytes -> runCatching { os.write(bytes) } }
        val enc = GstAudioEncoder(m)
        if (!enc.start()) m.audioEnabled = false
        synchronized(recLock) {
            recOut = os
            recMuxer = m
            recEncoder = enc
            recPath = path
            recVideoCount = 0
            recAudioCount = 0
        }
        DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 开始录像：$path")
        return true
    }

    /**
     * 结束录像：停止录像音频编码器、关闭文件并返回最终路径（空文件删除返回 null）。
     *
     * @return 录像文件路径；未在录像返回 null
     */
    fun stopRecord(): String? {
        var enc: GstAudioEncoder? = null
        var os: BufferedOutputStream? = null
        var path: String? = null
        synchronized(recLock) {
            enc = recEncoder
            os = recOut
            path = recPath
            recMuxer = null
            recEncoder = null
            recOut = null
            recPath = null
        }
        val p = path ?: return null
        runCatching { enc?.stop() }
        runCatching { os?.flush() }
        runCatching { os?.close() }
        DiagLog.i(
            CLOSELI_LIVE_TAG,
            "[千里眼closeli] 录像结束：$p（视频 $recVideoCount 帧，音频 $recAudioCount 包）",
        )
        return LiveRecorder.finalizeFile(p)
    }

    /** 停止直播会话：收尾对讲、关闭 WebSocket、停止音频编码与本地 TS 服务（幂等）。 */
    fun stop() {
        if (!stopped.getAndSet(true)) {
            stopTalk()
            runCatching { stopRecord() }
            connectGeneration++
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
            runCatching { reconnectExec.shutdownNow() }
            DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 直播会话已停止（${device.deviceId}）")
        }
    }

    companion object {
        /** 重连退避（秒）：连续失败按序增长，成功后复位。 */
        private val BACKOFF = longArrayOf(1, 2, 4, 8, 15, 30)
    }
}

/**
 * closeli 对讲上行会话（移植自参考项目 client/qly/closeli_talk.py）。
 *
 * 复用直播 WebSocket：二进制帧 = 1 字节类型前缀 + 8000Hz 单声道 PCM16LE；
 * 类型 1 = 音频数据（4800B/300ms），类型 2 = 结束对讲。
 */
private class QlyCloseliTalkSession(
    private val context: Context,
    private val sendFrame: (ByteArray) -> Boolean,
    private val onEvent: (Boolean, String) -> Unit,
    private val onLevel: (Float) -> Unit,
) {

    private val stopFlag = AtomicBoolean(false)
    private var thread: Thread? = null

    @Volatile
    private var mic: TalkMic? = null

    /** 启动对讲线程（幂等）。 */
    fun start() {
        if (thread?.isAlive == true) return
        stopFlag.set(false)
        thread = Thread({ run() }, "qly-closeli-talk").apply {
            isDaemon = true
            start()
        }
    }

    /** 停止对讲并等待线程收尾（停止帧由线程 finally 统一发送）。 */
    fun stop() {
        if (!stopFlag.getAndSet(true)) {
            val t = thread
            if (t != null && t !== Thread.currentThread()) runCatching { t.join(1800) }
            thread = null
        }
    }

    /** 对讲线程是否存活。 */
    fun isRunning(): Boolean = thread?.isAlive == true

    /** 对讲主流程：打开麦克风 → 300ms/4800B PCM16LE 分块 → 经直播 WS 上行 → 结束发类型 2。 */
    private fun run() {
        var started = false
        var reported = false
        try {
            val queue = LinkedBlockingQueue<ByteArray>(8)
            val m = TalkMic(
                context = context,
                frameSamples = TALK_CHUNK_SAMPLES,
                gain = 1f,
                format = TalkFrameFormat.PCM16,
                onFrame = { f ->
                    queue.poll()
                    queue.offer(f)
                },
                onLevel = onLevel,
                onError = { msg ->
                    if (!stopFlag.get()) {
                        reported = true
                        onEvent(false, msg)
                    }
                },
            )
            m.start()
            mic = m
            started = true
            DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 对讲已开始：300ms/4800B PCM16LE 上行")
            onEvent(true, "")
            while (!stopFlag.get()) {
                val pcm = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                val frame = ByteArray(pcm.size + 1)
                frame[0] = TALK_DATA
                System.arraycopy(pcm, 0, frame, 1, pcm.size)
                if (!sendFrame(frame)) throw IllegalStateException("直播连接不可用，对讲中断")
            }
        } catch (e: Exception) {
            if (!stopFlag.get()) {
                DiagLog.w(CLOSELI_LIVE_TAG, "[千里眼closeli] 对讲异常：${e.message}")
                reported = true
                onEvent(false, if (started) "对讲已中断：${e.message}" else "对讲建立失败：${e.message ?: "未知错误"}")
            }
        } finally {
            runCatching { mic?.stop() }
            mic = null
            runCatching { sendFrame(byteArrayOf(TALK_STOP)) }
            DiagLog.i(CLOSELI_LIVE_TAG, "[千里眼closeli] 对讲会话已关闭")
            if (!reported) onEvent(false, "")
        }
    }

    companion object {
        /** 对讲采样率（服务端 isG711Audio=true → 8000Hz）。 */
        private const val TALK_SAMPLE_RATE = 8000

        /** 每块采样数（2400 采样 = 300ms = 4800 字节，对齐网页端 AudioTalk 缓冲）。 */
        private const val TALK_CHUNK_SAMPLES = 2400

        /** 音频数据帧类型前缀。 */
        private const val TALK_DATA: Byte = 1

        /** 停止对讲帧类型前缀。 */
        private const val TALK_STOP: Byte = 2
    }
}

/** closeli 直播会话管理器（按设备 ID 维护，同一设备只保留一路）。 */
object QlyCloseliLiveManager {

    private val lock = Any()
    private val sessions = mutableMapOf<String, QlyCloseliLiveSession>()

    /**
     * 启动（或重建）某设备的 closeli 直播会话并返回本地 TS 地址。
     *
     * @param context 应用上下文
     * @param device 统一设备模型
     * @param token 设备 token（playParams.token）
     * @param productKey 设备 productKey（playParams.productKey）
     * @return 本地 HTTP MPEG-TS 地址
     */
    fun start(context: Context, device: AggDevice, token: String, productKey: String): String {
        val old = synchronized(lock) { sessions.remove(device.deviceId) }
        runCatching { old?.stop() }
        val s = QlyCloseliLiveSession(context.applicationContext, device, token, productKey)
        val url = s.start()
        synchronized(lock) { sessions[device.deviceId] = s }
        return url
    }

    /** 停止某设备的 closeli 直播会话（幂等）。 */
    fun stop(deviceId: String) {
        val s = synchronized(lock) { sessions.remove(deviceId) }
        runCatching { s?.stop() }
    }

    /** 停止全部 closeli 直播会话（退出登录/切平台时调用）。 */
    fun stopAll() {
        val all = synchronized(lock) {
            val list = sessions.values.toList()
            sessions.clear()
            list
        }
        all.forEach { runCatching { it.stop() } }
    }

    /** 在某设备的 closeli 直播会话上开始对讲（需先建立直播连接）。 */
    fun startTalk(
        deviceId: String,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        val s = synchronized(lock) { sessions[deviceId] }
        if (s == null) {
            onEvent(false, "请先进入直播并等待连接建立后再开启对讲")
            return false
        }
        return s.startTalk(onEvent, onLevel)
    }

    /** 结束某设备的 closeli 对讲；返回是否找到对应直播会话。 */
    fun stopTalk(deviceId: String): Boolean {
        val s = synchronized(lock) { sessions[deviceId] } ?: return false
        s.stopTalk()
        return true
    }

    /** 在某设备的 closeli 直播会话上开始录像（需直播会话已建立）。 */
    fun startRecord(deviceId: String, path: String): Boolean {
        val s = synchronized(lock) { sessions[deviceId] } ?: return false
        return s.startRecord(path)
    }

    /** 结束某设备的 closeli 录像，返回最终文件路径（未在录像返回 null）。 */
    fun stopRecord(deviceId: String): String? {
        val s = synchronized(lock) { sessions[deviceId] } ?: return null
        return s.stopRecord()
    }
}
