package my.bridge.com.aggmonitor

import android.content.Context
import android.util.Base64
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import my.bridge.com.core.common.DiagLog
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

private const val QLY_TALK_TAG = "聚合监控[千里眼对讲]"
private const val QLY_BFF = "https://open.cmviot.cn/vnplayer-bff/player/api-biz"
private const val QLY_VNPLAYER_APPID = "c9ozz47akmvfkriiejiacubru0grlsuw"
private const val QLY_TRACK_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36"
private const val QLY_FRAME_SAMPLES = 640
private const val QLY_SAMPLE_RATE = 8000

/** mini-FLV onMetaData 136 字节模板（源自参考端 mpegts_custom.js 程序化提取，零转写误差）。 */
private const val QLY_META_B64 =
    "AAAAABIAAHUAAAAAAAAAAgAKb25NZXRhRGF0YQgAAAAEAAxhdWRpb2NvZGVjaWQAAAAAAAAAAAAADWF1ZGlv" +
        "ZGF0YXJhdGUAAAAAAAAAAAAAD2F1ZGlvc2FtcGxlcmF0ZQAAAAAAAAAAAAAPYXVkaW9zYW1wbGVzaXpl" +
        "AAAAAAAAAAAAAAAAhA=="

/** 千里眼云对讲管理器（同一时刻只保留一路会话）。 */
object QlyTalkManager {

    private val lock = Any()
    private var active: QlyTalkSession? = null

    // 启动千里眼对讲会话
    fun start(
        context: Context,
        sn: String,
        token: String,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        /** 创建并启动千里眼对讲工作线程
         *
         * :param context: 应用上下文
         * :param sn: 设备 SN
         * :param token: 设备 deviceToken（取对讲地址用）
         * :param onEvent: 状态回调（true=已开启，false=失败/结束）
         * :param onLevel: 麦克风电平回调（0~1）
         * :return: 是否受理
         */
        val s = QlyTalkSession(context.applicationContext, sn, token, onEvent, onLevel)
        val old = synchronized(lock) {
            val cur = active
            active = s
            cur
        }
        runCatching { old?.stop() }
        return s.start()
    }

    // 结束当前千里眼对讲
    fun stop() {
        /** 停止当前对讲话 talk 会话并清理引用
         *
         * :return: 无
         */
        val s = synchronized(lock) {
            val cur = active
            active = null
            cur
        }
        runCatching { s?.stop() }
    }
}

/**
 * 千里眼对讲会话（移植自参考项目 client/qly/talk.py）：
 * vnsp WSS 长链 → login(vnspType=media) → playLiveStart → talkStart →
 * 麦克风 48k 采集经 TalkMic 降噪/降采样/编码 A-law → mini-FLV 封帧（首帧 157+640，
 * 后续 16+640，80ms 节拍）上行 → talkStop 收尾。
 */
private class QlyTalkSession(
    private val context: Context,
    private val sn: String,
    private val token: String,
    private val onEvent: (Boolean, String) -> Unit,
    private val onLevel: (Float) -> Unit,
) {

    private val stopFlag = AtomicBoolean(false)
    private var thread: Thread? = null
    @Volatile private var ws: WebSocket? = null
    @Volatile private var addrCall: Call? = null
    @Volatile private var wsFailure: String? = null
    private val openLatch = CountDownLatch(1)
    private val textQueue = LinkedBlockingQueue<String>(32)
    private var mic: TalkMic? = null

    // 启动后台对讲线程
    fun start(): Boolean {
        /** 异步启动千里眼对讲
         *
         * :return: 是否受理
         */
        if (stopFlag.get()) return false
        val t = Thread({ run() }, "qly-talk").apply {
            isDaemon = true
            start()
        }
        thread = t
        return true
    }

    // 停止对讲并等待线程收尾
    fun stop() {
        /** 置停止位、取消取址请求并等待对讲线程结束
         *
         * :return: 无
         */
        if (!stopFlag.getAndSet(true)) {
            runCatching { addrCall?.cancel() }
            val t = thread
            if (t != null && t !== Thread.currentThread()) runCatching { t.join(1800) }
            thread = null
        }
    }

    // 取对讲 WSS 地址（vnplayer BFF wss/address type=1）
    private fun getWssAddress(): String {
        /** 调 vnplayer BFF 获取对讲长链 WSS 地址
         *
         * :return: wss 地址字符串
         */
        val parameters = JSONObject()
            .put("deviceSn", sn)
            .put("type", "1")
            .put("effectiveTime", 3600 * 24)
        val body = JSONObject()
            .put("parameters", parameters)
            .put("path", "/cmiot/v2/api/device/wss/address")
            .put("method", "GET")
            .put("token", token)
            .put("type", "0")
            .put("appid", QLY_VNPLAYER_APPID)
            .toString()
        val req = Request.Builder()
            .url(QLY_BFF)
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("Origin", "https://open.cmviot.cn")
            .header("Referer", "https://open.cmviot.cn/websdk/2.57.0/main.html")
            .header("User-Agent", QLY_TRACK_UA)
            .header("Content-Type", "application/json")
            .build()
        val call = AggHttp.client.newCall(req)
        addrCall = call
        val text = try {
            call.execute().use { resp: Response ->
                val t = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("取对讲地址失败：HTTP ${resp.code}")
                t
            }
        } finally {
            addrCall = null
        }
        val d = JSONObject(text)
        if (d.optString("resultCode") != "000000") {
            throw IllegalStateException(
                "取对讲地址失败：${d.optString("resultMsg").ifBlank { d.optString("resultCode") }}",
            )
        }
        val data = d.optJSONObject("data")
        val addr = data?.optString("wssAddress")?.takeIf { it.isNotBlank() }
            ?: data?.optString("url").orEmpty()
        if (addr.isBlank()) throw IllegalStateException("对讲地址为空")
        return addr
    }

    // 发送文本帧
    private fun sendText(text: String) {
        /** 向 vnsp WSS 发送 JSON 文本帧
         *
         * :param text: JSON 文本
         * :return: 无
         */
        val s = ws ?: throw IllegalStateException("对讲长链未连接")
        if (!s.send(text)) throw IllegalStateException("对讲长链发送失败")
    }

    // 发送二进制帧
    private fun sendBinary(data: ByteArray) {
        /** 向 vnsp WSS 发送 mini-FLV 二进制音频帧
         *
         * :param data: mini-FLV 音频帧
         * :return: 无
         */
        val s = ws ?: throw IllegalStateException("对讲长链未连接")
        if (!s.send(data.toByteString(0, data.size))) throw IllegalStateException("对讲长链发送失败")
    }

    // 等待满足条件的文本响应
    private fun awaitText(timeoutMs: Long, predicate: (JSONObject) -> Boolean): JSONObject? {
        /** 在超时时间内等待满足条件的 JSON 响应
         *
         * :param timeoutMs: 超时毫秒
         * :param predicate: 判定条件
         * :return: 命中的 JSON 对象，超时返回 null
         */
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (stopFlag.get()) throw InterruptedException()
            val fail = wsFailure
            if (fail != null) throw IllegalStateException("对讲长链中断：$fail")
            val remain = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
            val text = textQueue.poll(minOf(remain, 100L), TimeUnit.MILLISECONDS) ?: continue
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: continue
            if (predicate(obj)) return obj
        }
        return null
    }

    // 构造 mini-FLV 首帧（FLV头 + onMetaData + 音频 tag，157+a）
    private fun firstFrame(payload: ByteArray): ByteArray {
        /** 构造对讲首帧 mini-FLV 数据
         *
         * :param payload: A-law 裸流（640B）
         * :return: 157+payload 首帧
         */
        val f = ByteArray(157 + payload.size)
        f[0] = 'F'.code.toByte()
        f[1] = 'L'.code.toByte()
        f[2] = 'V'.code.toByte()
        f[3] = 0x01
        f[4] = 0x04
        f[8] = 0x09
        val meta = Base64.decode(QLY_META_B64, Base64.NO_WRAP)
        System.arraycopy(meta, 0, f, 9, minOf(meta.size, 136))
        writeBeDouble(f, 57, 7.0)
        writeBeDouble(f, 81, 8.0)
        writeBeDouble(f, 107, 8000.0)
        writeBeDouble(f, 133, 8.0)
        f[145] = 0x08
        val tagLen = payload.size + 1
        f[146] = ((tagLen shr 16) and 0xFF).toByte()
        f[147] = ((tagLen shr 8) and 0xFF).toByte()
        f[148] = (tagLen and 0xFF).toByte()
        f[156] = 0x72
        System.arraycopy(payload, 0, f, 157, payload.size)
        return f
    }

    // 构造后续 mini-FLV 音频帧（PrevTagSize + 音频 tag，16+a）
    private fun audioFrame(idx: Int, payload: ByteArray): ByteArray {
        /** 构造第 idx 帧（从 1 起）后续音频帧
         *
         * :param idx: 帧序号
         * :param payload: A-law 裸流（640B）
         * :return: 16+payload 音频帧
         */
        val f = ByteArray(16 + payload.size)
        val prev = 12 + payload.size
        f[0] = ((prev shr 24) and 0xFF).toByte()
        f[1] = ((prev shr 16) and 0xFF).toByte()
        f[2] = ((prev shr 8) and 0xFF).toByte()
        f[3] = (prev and 0xFF).toByte()
        f[4] = 0x08
        val tagLen = payload.size + 1
        f[5] = ((tagLen shr 16) and 0xFF).toByte()
        f[6] = ((tagLen shr 8) and 0xFF).toByte()
        f[7] = (tagLen and 0xFF).toByte()
        val ts = idx.toLong() * QLY_FRAME_SAMPLES * 1000L / QLY_SAMPLE_RATE
        f[8] = ((ts shr 16) and 0xFF).toByte()
        f[9] = ((ts shr 8) and 0xFF).toByte()
        f[10] = (ts and 0xFF).toByte()
        f[11] = ((ts shr 24) and 0xFF).toByte()
        f[15] = 0x72
        System.arraycopy(payload, 0, f, 16, payload.size)
        return f
    }

    // 按大端写入 double（onMetaData 数值字段修补）
    private fun writeBeDouble(buf: ByteArray, off: Int, value: Double) {
        /** 以 IEEE754 大端写入 8 字节双精度数
         *
         * :param buf: 目标数组
         * :param off: 起始偏移
         * :param value: 数值
         * :return: 无
         */
        val bits = java.lang.Double.doubleToLongBits(value)
        for (i in 0 until 8) {
            buf[off + i] = ((bits ushr (56 - i * 8)) and 0xFF).toByte()
        }
    }

    // 主流程：取址 → WSS 登录 → 起直播 → talkStart → 推流 → talkStop
    private fun run() {
        /** 千里眼对讲全链（后台线程执行）
         *
         * :return: 无
         */
        var started = false
        try {
            val addr = getWssAddress()
            if (stopFlag.get()) return
            DiagLog.i(QLY_TALK_TAG, "[千里眼对讲] 已取 WSS 地址（SN=$sn）")
            val request = Request.Builder().url(addr).build()
            val socket = AggHttp.client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    openLatch.countDown()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    // 记录服务端文本消息（媒体质量指标每 2 秒一条，仅记调试级避免刷屏）
                    val cmd = runCatching { JSONObject(text).optString("cmd") }.getOrDefault("")
                    if (cmd != "mediaQualityMetrics") {
                        DiagLog.i(QLY_TALK_TAG, "[千里眼对讲] 收到文本：${text.take(240)}")
                    }
                    if (!textQueue.offer(text)) {
                        textQueue.poll()
                        textQueue.offer(text)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (wsFailure == null) wsFailure = t.message ?: "连接失败"
                    openLatch.countDown()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!stopFlag.get() && wsFailure == null) wsFailure = "连接已关闭（$code）"
                    openLatch.countDown()
                }
            })
            ws = socket
            // 等待 WSS 建链（最多 15 秒，停止可中断）
            val openDeadline = System.currentTimeMillis() + 15000
            while (openLatch.count > 0L && System.currentTimeMillis() < openDeadline) {
                if (stopFlag.get()) throw InterruptedException()
                openLatch.await(100, TimeUnit.MILLISECONDS)
            }
            if (openLatch.count > 0L) throw IllegalStateException("对讲长链连接超时")
            wsFailure?.let { throw IllegalStateException("对讲长链连接失败：$it") }
            // 登录（vnspType=media）
            val clientMac = "web_vnsp_${sn}_${System.currentTimeMillis()}_" +
                UUID.randomUUID().toString().replace("-", "").take(5)
            val login = JSONObject()
                .put("cmd", "login")
                .put("playerType", 2)
                .put("deviceId", sn)
                .put("vnspType", "media")
                .put("clientMac", clientMac)
                .put("vnspVersion", "1.0.30")
            sendText(login.toString())
            val loginResp = awaitText(8000) { it.has("resultCode") }
                ?: throw IllegalStateException("对讲长链登录无响应")
            if (loginResp.optString("resultCode") != "000000") {
                throw IllegalStateException(
                    "对讲长链登录失败：${loginResp.optString("resultMsg").ifBlank { loginResp.optString("resultCode") }}",
                )
            }
            // 起直播（XCAM 约束：只在直播时支持对讲）
            sendText(JSONObject().put("cmd", "playLiveStart").put("deviceId", sn).toString())
            Thread.sleep(1500)
            if (stopFlag.get()) return
            sendText(JSONObject().put("cmd", "talkStart").put("deviceId", sn).toString())
            // 等待 talkStart 回执：参考端仅以「明确被拒」作为失败，部分机型/网络下回执可能延迟或不返回；
            // 这里放宽为等待 8 秒，超时不直接判失败，按兼容策略继续启动麦克风上行并保留诊断日志。
            val ack = awaitText(8000) { it.optString("cmd") == "talkStart" }
            if (ack != null) {
                if (ack.optString("resultCode") != "000000") {
                    val code = ack.optString("resultCode")
                    val hint = if (code == "004") "（其他客户端正在对讲）" else ""
                    throw IllegalStateException(
                        "talkStart 被拒：${ack.optString("resultMsg").ifBlank { code }}$hint",
                    )
                }
                DiagLog.i(QLY_TALK_TAG, "[千里眼对讲] talkStart 回执成功（${ack.optString("resultCode")}）")
            } else {
                DiagLog.w(
                    QLY_TALK_TAG,
                    "[千里眼对讲] talkStart 等待回执超时（8s），按参考端兼容策略继续启动麦克风上行",
                )
            }
            // 启动麦克风采集（8k 帧长 640 样本 = 80ms）
            val queue = LinkedBlockingQueue<ByteArray>(8)
            val m = TalkMic(
                context = context,
                frameSamples = QLY_FRAME_SAMPLES,
                gain = 1f,
                onFrame = { f -> queue.poll(); queue.offer(f) },
                onLevel = onLevel,
                onError = { msg -> onEvent(false, msg) },
            )
            m.start()
            mic = m
            started = true
            DiagLog.i(QLY_TALK_TAG, "[千里眼对讲] 对讲已开始：80ms/640B A-law mini-FLV 上行")
            onEvent(true, "")
            var idx = 0
            var lastPing = System.currentTimeMillis()
            var pingSeq = 0
            while (!stopFlag.get()) {
                val now = System.currentTimeMillis()
                if (now - lastPing >= 15000) {
                    lastPing = now
                    pingSeq++
                    sendText(JSONObject().put("cmd", "ping").put("sequenceNum", pingSeq).toString())
                }
                wsFailure?.let { throw IllegalStateException("对讲长链中断：$it") }
                val payload = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                val frame = if (idx == 0) firstFrame(payload) else audioFrame(idx, payload)
                sendBinary(frame)
                idx++
            }
        } catch (e: InterruptedException) {
            // 停止流程打断
        } catch (e: Exception) {
            if (!stopFlag.get()) {
                DiagLog.w(QLY_TALK_TAG, "[千里眼对讲] 异常：${e.message}")
                onEvent(false, if (started) "对讲已中断：${e.message}" else "对讲建立失败：${e.message ?: "未知错误"}")
            }
        } finally {
            runCatching { mic?.stop() }
            mic = null
            val s = ws
            ws = null
            if (s != null) {
                runCatching {
                    s.send(JSONObject().put("cmd", "talkStop").put("deviceId", sn).toString())
                }
                runCatching { s.close(1000, "bye") }
            }
            DiagLog.i(QLY_TALK_TAG, "[千里眼对讲] 会话已关闭")
            onEvent(false, "")
        }
    }
}
