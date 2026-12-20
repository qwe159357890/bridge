package my.bridge.com.aggmonitor

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

import my.bridge.com.core.common.DiagLog

private const val HJQ_OLD_RELAY_TAG = "聚合监控[和家亲老款]"

/**
 * 和家亲老款 CM2P-S 直播本地中转会话。
 *
 * 上游 HTTP 直播券流 → GstStreamBuffer → 本地 HTTP TS 服务 → ExoPlayer；
 * 录像直接旁路复用同一缓冲（不再另开上游连接，避免直播券单连接限制），
 * 与参考项目「本地中转 + ffmpeg 直拉本地 URL」同构。
 */
class HejiaqinOldLiveSession(
    context: Context,
    private val device: AggDevice,
    private val url: String,
) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val stopped = AtomicBoolean(false)

    @Volatile
    private var call: Call? = null

    @Volatile
    private var response: Response? = null

    private var thread: Thread? = null

    /** 启动上游拉流与本地中转服务，返回本地播放地址（失败抛异常）。 */
    fun start(): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0")
            .get()
            .build()
        val c = AggHttp.trustAllClient.newCall(req)
        call = c
        val resp = try {
            c.execute()
        } catch (e: Exception) {
            throw IllegalStateException("和家亲直播拉流失败：${e.message}")
        }
        response = resp
        if (!resp.isSuccessful) {
            val code = resp.code
            runCatching { resp.close() }
            throw IllegalStateException("和家亲直播拉流失败：HTTP $code")
        }
        val body = resp.body ?: run {
            runCatching { resp.close() }
            throw IllegalStateException("和家亲直播响应为空")
        }
        val port = server.start()
        val local = "http://127.0.0.1:$port/live.ts"
        DiagLog.i(HJQ_OLD_RELAY_TAG, "[和家亲老款] 本地中转已启动：$local（${device.name}）")
        thread = Thread({
            try {
                val input = body.byteStream()
                val buf = ByteArray(32 * 1024)
                while (!stopped.get()) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) buffer.add(buf.copyOf(n))
                }
            } catch (e: Exception) {
                if (!stopped.get()) DiagLog.w(HJQ_OLD_RELAY_TAG, "[和家亲老款] 上游拉流异常：${e.message}")
            } finally {
                buffer.close()
            }
        }, "hjq-old-relay").apply {
            isDaemon = true
            start()
        }
        return local
    }

    /** 判断会话是否已被取消/停止。 */
    fun isStopped(): Boolean = stopped.get()

    /** 开始录像：把本地中转 TS 字节旁路写入文件。 */
    fun startRecord(path: String): Boolean = buffer.startRecording(path)

    /** 结束录像，返回原始录像文件路径（未在录像返回 null）。 */
    fun stopRecord(): String? = buffer.stopRecording()

    /** 停止直播会话：取消上游请求、关闭缓冲与本地服务（幂等）。 */
    fun stop() {
        if (!stopped.getAndSet(true)) {
            runCatching { call?.cancel() }
            val t = thread
            if (t != null && t !== Thread.currentThread()) runCatching { t.join(1200) }
            thread = null
            runCatching { response?.close() }
            response = null
            call = null
            buffer.close()
            runCatching { server.stop() }
            DiagLog.i(HJQ_OLD_RELAY_TAG, "[和家亲老款] 直播中转已停止（${device.deviceId}）")
        }
    }
}

/** 和家亲老款 CM2P-S 直播中转管理器（同一时刻只保留一路）。 */
object HejiaqinOldLiveManager {

    private val lock = Any()
    private var session: HejiaqinOldLiveSession? = null

    /** 启动某设备的老款和家亲直播中转并返回本地 TS URL。 */
    fun start(context: Context, device: AggDevice, url: String): String {
        val s = HejiaqinOldLiveSession(context.applicationContext, device, url)
        val old: HejiaqinOldLiveSession?
        synchronized(lock) {
            old = session
            session = s
        }
        runCatching { old?.stop() }
        return try {
            val local = s.start()
            if (s.isStopped()) throw IllegalStateException("已取消")
            local
        } catch (e: Exception) {
            synchronized(lock) { if (session === s) session = null }
            runCatching { s.stop() }
            throw e
        }
    }

    /** 开始当前老款和家亲会话录像。 */
    fun startRecord(path: String): Boolean {
        val s = synchronized(lock) { session } ?: return false
        return s.startRecord(path)
    }

    /** 结束当前老款和家亲会话录像，返回原始文件路径。 */
    fun stopRecord(): String? {
        val s = synchronized(lock) { session } ?: return null
        return s.stopRecord()
    }

    /** 停止当前老款和家亲直播中转。 */
    fun stop() {
        val s = synchronized(lock) {
            val cur = session
            session = null
            cur
        }
        runCatching { s?.stop() }
    }
}
