package my.bridge.com.aggmonitor

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket
import kotlin.math.floor
import kotlin.random.Random
import my.bridge.com.core.common.DiagLog
import org.json.JSONArray
import org.json.JSONObject

private const val HJQ_TALK_TAG = "聚合监控[和家亲对讲]"
// 对讲虚拟号查询接口（App VoIP SDK：OkManager.getOttVirtualNum）
private const val HJQ_VNUM_URL = "https://aicall.komect.com/fy/phone/device/public/vnum"
private const val HJQ_VNUM_APPKEY = "wo1h5v626mm1wblb"
private const val HJQ_VNUM_AES_KEY = "ks1iocxnc38kiqda"
// 对讲开始提示音时长估算：摄像头播完无回传信号，按固定时长延后转绿与起推流
private const val HJQ_TONE_DELAY_MS = 1500L

/** 和家亲对讲会话统一停止接口。 */
private interface HejiaqinTalkSession {
    fun stop()
}

/** 和家亲云对讲管理器：按机型分发 GST-G360-CM（relay 对讲）与 CM2P-S（8887 喊话）。 */
object HejiaqinTalkManager {

    private val lock = Any()
    private var active: HejiaqinTalkSession? = null

    // 启动 GST-G360-CM 对讲
    fun startGst(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        /** 启动 GST-G360-CM 对讲（独立 relay 连接，40ms A-law 上行）
         *
         * :param context: 应用上下文
         * :param device: 目标设备
         * :param onEvent: 状态回调（true=已开始，false=失败/结束）
         * :param onLevel: 麦克风电平回调
         * :return: 是否受理
         */
        val s = GstTalkSession(context.applicationContext, device, onEvent, onLevel)
        val old = synchronized(lock) {
            val cur = active
            active = s
            cur
        }
        runCatching { old?.stop() }
        return s.start()
    }

    // 启动老款 CM2P-S 对讲
    fun startCmcc(
        context: Context,
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        /** 启动 CM2P-S 喊话（8887 CMCC 链路 + RTP 推流）
         *
         * :param context: 应用上下文
         * :param device: 目标设备
         * :param onEvent: 状态回调
         * :param onLevel: 麦克风电平回调
         * :return: 是否受理
         */
        val andlinkId = runCatching {
            (AggMonitorStore.adapter(AggPlatform.HEJIAQIN) as? HejiaqinAdapter)?.andlinkId(device.deviceId)
        }.getOrNull().orEmpty()
        val s = CmccTalkSession(context.applicationContext, device, andlinkId, onEvent, onLevel)
        val old = synchronized(lock) {
            val cur = active
            active = s
            cur
        }
        runCatching { old?.stop() }
        return s.start()
    }

    // 结束当前和家亲对讲
    fun stop() {
        /** 停止当前和家亲对讲话 talk 会话并清理引用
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
 * GST-G360-CM 对讲：独立 relay TLS 会话（登录 → StartLive → BeginAudioTalk →
 * 40ms/320B A-law 上行 + 15s Ping；结束时发空载荷结束包）。
 */
private class GstTalkSession(
    private val context: Context,
    private val device: AggDevice,
    private val onEvent: (Boolean, String) -> Unit,
    private val onLevel: (Float) -> Unit,
) : HejiaqinTalkSession {

    private val stopFlag = AtomicBoolean(false)
    private var thread: Thread? = null
    @Volatile private var sock: SSLSocket? = null
    private var mic: TalkMic? = null

    // 构造对讲开始/音频/结束 MediaPackage 帧（对齐 gst_talk.build_media_package）
    private fun buildMediaFrame(
        mpType: Int,
        seq: Int,
        startMs: Long,
        durationMs: Long,
        payload: ByteArray,
    ): ByteArray {
        /** 构造带 4 字节长度前缀的 relay 对讲上行帧
         *
         * :param mpType: MediaPackage f1（3=BeginAudioTalk，1=音频/结束）
         * :param seq: 包序号
         * :param startMs: 音频起始相对毫秒
         * :param durationMs: 音频时长毫秒
         * :param payload: A-law 载荷
         * :return: 完整帧字节
         */
        val mp = concatBytes(
            GstPb.uint(1, mpType.toLong()),
            GstPb.uint(2, 0),
            GstPb.uint(3, 0),
            GstPb.uint(4, durationMs),
            GstPb.uint(5, payload.size.toLong()),
            GstPb.uint(6, startMs),
            GstPb.uint(7, seq.toLong()),
            GstPb.bytes(8, payload),
            GstPb.str(9, GstRelay.NHE_DEVICE_ID),
        )
        val msg = concatBytes(GstPb.uint(1, 4), GstPb.msg(5, mp))
        return concatBytes(intToBe4(msg.size), msg)
    }

    // 构造 BeginAudioTalk 的 10 字节编码描述
    private fun buildTalkDesc(): ByteArray {
        /** 构造 G.711A 8kHz 对讲开始描述（00000000 + "a117" + 05 88）
         *
         * :return: 10 字节编码描述
         */
        return concatBytes(byteArrayOf(0, 0, 0, 0), intToLe4(0x37313161L), byteArrayOf(5, 0x88.toByte()))
    }

    // 启动对讲线程
    fun start(): Boolean {
        /** 异步启动 GST 对讲（建立独立 relay 连接并开始上行）
         *
         * :return: 是否受理
         */
        if (stopFlag.get()) return false
        val t = Thread({ run() }, "gst-talk").apply {
            isDaemon = true
            start()
        }
        thread = t
        return true
    }

    // 对讲主流程：建链 → 麦克风 → BeginAudioTalk → 40ms 定拍发送
    private fun run() {
        /** GST 对讲全流程（后台线程执行）
         *
         * :return: 无
         */
        var started = false
        var seq = 0
        try {
            val token = GstCloud.getToken(context)
            // 对讲独立 relay 连接必须使用独立 cid：与直播共用 cid 时，对讲断开会被中继连带踢掉直播
            val cid = GstRelay.newCid()
            val relay = GstRelay.pickRelay(token)
            DiagLog.i(HJQ_TALK_TAG, "[GST对讲] 连接 relay=${relay.ip}:${relay.port} channel=${relay.channel} cid=$cid")
            val s = GstRelay.openTls(relay.ip, relay.port)
            sock = s
            GstRelay.send(s, GstRelay.buildLoginFrame(token, cid, relay.channel))
            val resp = GstRelay.readFrame(s, 8000)
                ?: throw IllegalStateException("relay 登录无响应")
            DiagLog.i(HJQ_TALK_TAG, "[GST对讲] relay 登录响应 ${resp.size} 字节，发送 StartLive")
            GstRelay.send(s, GstRelay.buildStartLiveFrame())
            val input = s.getInputStream()
            s.soTimeout = 20
            val rxBuf = ByteArray(128 * 1024)
            var rxLen = 0
            // 缓冲读取并拆分 4 字节大端长度帧；返回本次解出的帧体列表
            fun pollBodies(maxWaitMs: Long = 20): List<ByteArray> {
                /** 读取一批 relay 帧体（保留半包数据避免丢帧）
                 *
                 * :param maxWaitMs: 单次等待超时
                 * :return: 完整帧体列表
                 */
                val bodies = mutableListOf<ByteArray>()
                val t0 = System.currentTimeMillis()
                while (System.currentTimeMillis() - t0 < maxWaitMs && rxLen < rxBuf.size) {
                    try {
                        val n = input.read(rxBuf, rxLen, rxBuf.size - rxLen)
                        if (n < 0) throw IllegalStateException("relay 连接已断开")
                        rxLen += n
                        if (n > 0) break
                    } catch (e: SocketTimeoutException) {
                        break
                    }
                }
                var off = 0
                while (rxLen - off >= 4) {
                    val ln = ((rxBuf[off].toInt() and 0xFF) shl 24) or
                        ((rxBuf[off + 1].toInt() and 0xFF) shl 16) or
                        ((rxBuf[off + 2].toInt() and 0xFF) shl 8) or
                        (rxBuf[off + 3].toInt() and 0xFF)
                    if (ln <= 0 || ln > (1 shl 23)) {
                        off = rxLen
                        break
                    }
                    if (rxLen - off < 4 + ln) break
                    bodies.add(rxBuf.copyOfRange(off + 4, off + 4 + ln))
                    off += 4 + ln
                }
                if (off > 0) {
                    val remain = rxLen - off
                    if (remain > 0) System.arraycopy(rxBuf, off, rxBuf, 0, remain)
                    rxLen = remain
                }
                return bodies
            }
            // 等待直播会话建立（收到首个 MediaPackage 或最多 3 秒）
            val waitT0 = System.currentTimeMillis()
            var liveStarted = false
            while (System.currentTimeMillis() - waitT0 < 3000 && !stopFlag.get()) {
                for (body in pollBodies(200)) {
                    if (GstRelay.extractMediaPackage(body) != null) {
                        liveStarted = true
                        break
                    }
                }
                if (liveStarted) break
            }
            DiagLog.i(HJQ_TALK_TAG, "[GST对讲] 直播会话${if (liveStarted) "已建立" else "等待超时仍继续"}")
            val queue = LinkedBlockingQueue<ByteArray>(8)
            val m = TalkMic(
                context = context,
                frameSamples = 320,
                gain = 1f,
                onFrame = { f -> queue.poll(); queue.offer(f) },
                onLevel = onLevel,
                onError = { msg -> onEvent(false, msg) },
            )
            m.start()
            mic = m
            // BeginAudioTalk：MediaPackage f1=3 + 10B 编码描述
            GstRelay.send(s, buildMediaFrame(3, seq, 0, 0, buildTalkDesc()))
            seq++
            Thread.sleep(100)
            started = true
            DiagLog.i(HJQ_TALK_TAG, "[GST对讲] 对讲已开始：40ms/320B A-law 上行（${device.name}）")
            onEvent(true, "")
            val silence = ByteArray(320) { 0xD5.toByte() }
            var cumMs = 0L
            var nextSend = System.currentTimeMillis()
            var lastPing = System.currentTimeMillis()
            while (!stopFlag.get()) {
                val now = System.currentTimeMillis()
                // 持续收下行帧维持直播连接（媒体内容丢弃）
                for (body in pollBodies(10)) {
                    GstRelay.extractMediaPackage(body)
                }
                if (now - lastPing >= 15000) {
                    lastPing = now
                    runCatching { GstRelay.send(s, GstRelay.buildPingFrame()) }
                }
                if (now >= nextSend) {
                    val payload = queue.poll() ?: silence
                    cumMs += 40
                    GstRelay.send(s, buildMediaFrame(1, seq, cumMs, 40, payload))
                    seq++
                    nextSend += 40
                    if (System.currentTimeMillis() - nextSend > 200) nextSend = System.currentTimeMillis()
                }
                Thread.sleep(5)
            }
        } catch (e: InterruptedException) {
            // 停止流程打断
        } catch (e: Exception) {
            if (!stopFlag.get()) {
                DiagLog.w(HJQ_TALK_TAG, "[GST对讲] 异常：${e.message}")
                onEvent(false, if (started) "对讲已中断：${e.message}" else "对讲建立失败：${e.message ?: "未知错误"}")
            }
        } finally {
            val userStop = stopFlag.get()
            runCatching { mic?.stop() }
            mic = null
            val s = sock
            sock = null
            if (s != null) {
                if (started) {
                    runCatching {
                        GstRelay.send(s, buildMediaFrame(1, seq, 0, 0, ByteArray(0)))
                        // 结束包发出后保持 relay 会话 3 秒，让摄像头把“结束对讲”提示音完整播完再断链
                        DiagLog.i(HJQ_TALK_TAG, "[GST对讲] 结束包已发送，保持连接 3 秒后关闭")
                        Thread({
                            runCatching {
                                Thread.sleep(3000)
                                s.close()
                                DiagLog.i(HJQ_TALK_TAG, "[GST对讲] 延迟 3 秒后已关闭 relay 连接")
                            }
                        }, "gst-talk-close").apply {
                            isDaemon = true
                            start()
                        }
                    }.onFailure {
                        runCatching { s.close() }
                    }
                } else {
                    runCatching { s.close() }
                }
            }
            DiagLog.i(HJQ_TALK_TAG, "[GST对讲] 会话已关闭")
            // 用户主动结束时界面已复位，不再回调 false，避免延迟收尾的回调误清新一轮对讲状态
            if (!userStop) onEvent(false, "")
        }
    }

    // 停止对讲并等待线程收尾
    override fun stop() {
        /** 置停止位并等待发送线程释放资源
         *
         * :return: 无
         */
        if (!stopFlag.getAndSet(true)) {
            val t = thread
            if (t != null && t !== Thread.currentThread()) runCatching { t.join(1800) }
            thread = null
        }
    }
}

/**
 * 老款 CM2P-S 喊话：8887 CMCC 链路（登录①→Nonce→登录②→心跳→INVITE→200OK 解析音频块→ACK→
 * RTP PT=8 PCMA 160B/20ms 推流→BYE）。下行音频直接丢弃，对讲只做本机麦克风上行。
 */
private class CmccTalkSession(
    private val context: Context,
    private val device: AggDevice,
    private val andlinkId: String,
    private val onEvent: (Boolean, String) -> Unit,
    private val onLevel: (Float) -> Unit,
) : HejiaqinTalkSession {

    private val stopFlag = AtomicBoolean(false)
    private var thread: Thread? = null
    @Volatile private var sock: Socket? = null
    @Volatile private var udp: DatagramSocket? = null
    private var mic: TalkMic? = null
    @Volatile private var activeCallId: String = ""

    private val serverHost = "36.137.109.225"
    private val serverPort = 8887
    private val xorKey = 0x7B
    private val user = "H13355009078120147"
    private val version = "Common|1.30.0|1.30.0.0.1233|APP|HJQ|Android|||"
    private val sessionId = "N4XDsIjVSftv2v7VgP/u8qtWIbwK3oUq3kVY/fQoz/u/d6QFXrmaQg8O+GdwuJo3"
    private val passIdB64 = "yaq6ZKkCH6BfHs/fm+kkXQ=="
    // 对讲对端标识改为按设备动态查询虚拟号（App VoIP SDK：OkManager.getOttVirtualNum）
    @Volatile
    private var oppNumber: String = ""

    // 启动喊话线程
    fun start(): Boolean {
        /** 异步启动 CM2P-S 喊话全链
         *
         * :return: 是否受理
         */
        if (stopFlag.get()) return false
        val t = Thread({ run() }, "cmcc-talk").apply {
            isDaemon = true
            start()
        }
        thread = t
        return true
    }

    // 停止喊话
    override fun stop() {
        /** 置停止位并等待主线程退出
         *
         * :return: 无
         */
        if (!stopFlag.getAndSet(true)) {
            val t = thread
            if (t != null && t !== Thread.currentThread()) runCatching { t.join(2500) }
            thread = null
        }
    }

    // 构造 CMCC 帧（payload 逐字节 XOR 0x7B）
    private fun buildFrame(code: Int, payload: ByteArray): ByteArray {
        /** 封装一帧 8887 CMCC 协议帧
         *
         * :param code: 消息码
         * :param payload: 明文字节
         * :return: 完整帧字节
         */
        val xored = ByteArray(payload.size) { i -> (payload[i].toInt() xor xorKey).toByte() }
        return concatBytes(
            "CMCC".toByteArray(Charsets.US_ASCII),
            intToBe4(2),
            intToBe4(xored.size),
            intToBe4(code),
            xored,
        )
    }

    // 发送一帧 CMCC 消息
    private fun sendFrame(s: Socket, code: Int, payload: ByteArray) {
        /** 向 8887 连接发送 CMCC 帧
         *
         * :param s: TCP socket
         * :param code: 消息码
         * :param payload: 明文载荷
         * :return: 无
         */
        s.getOutputStream().write(buildFrame(code, payload))
        s.getOutputStream().flush()
    }

    // CMCC 流式收包器：边收边解析，满足条件立刻返回（避免固定等待导致握手超过 UI 12s 超时）
    private class CmccRx(private val s: Socket) {
        private var buf = ByteArray(16384)
        private var len = 0
        private var off = 0
        private val tmp = ByteArray(8192)
        private val input = s.getInputStream()

        // 等待满足条件的帧，超时返回 false
        fun waitFor(maxMs: Long, onFrame: (Int, ByteArray) -> Unit, done: () -> Boolean): Boolean {
            /** 在 maxMs 内持续接收并解析帧，命中 done 立即返回
             *
             * :param maxMs: 最大等待毫秒
             * :param onFrame: 每收到一帧的回调 (消息码, 明文载荷)
             * :param done: 提前结束判定
             * :return: 是否因 done 条件满足而结束
             */
            val deadline = System.currentTimeMillis() + maxMs
            while (true) {
                parse(onFrame)
                if (done()) return true
                val now = System.currentTimeMillis()
                if (now >= deadline) return false
                s.soTimeout = minOf(100L, (deadline - now).coerceAtLeast(1L)).toInt()
                try {
                    val n = input.read(tmp)
                    if (n < 0) return false
                    if (n > 0) append(tmp, n)
                } catch (e: SocketTimeoutException) {
                    // 等待下一批数据
                } catch (e: Exception) {
                    return false
                }
            }
        }

        // 追加原始字节（自动扩容/整理偏移）
        private fun append(data: ByteArray, n: Int) {
            /** 将新收到的字节追加到缓冲尾部
             *
             * :param data: 新数据
             * :param n: 有效长度
             * :return: 无
             */
            if (len + n > buf.size) {
                if (off > 0) {
                    val remain = len - off
                    if (remain > 0) System.arraycopy(buf, off, buf, 0, remain)
                    len = remain
                    off = 0
                }
                if (len + n > buf.size) {
                    buf = buf.copyOf(maxOf(buf.size * 2, len + n))
                }
            }
            System.arraycopy(data, 0, buf, len, n)
            len += n
        }

        // 解析缓冲中所有完整 CMCC 帧
        private fun parse(onFrame: (Int, ByteArray) -> Unit) {
            /** 从当前缓冲解析所有完整帧并推进偏移
             *
             * :param onFrame: 帧回调
             * :return: 无
             */
            while (true) {
                if (len - off < 16) break
                val magicOk = buf[off] == 'C'.code.toByte() && buf[off + 1] == 'M'.code.toByte() &&
                    buf[off + 2] == 'C'.code.toByte() && buf[off + 3] == 'C'.code.toByte()
                val verOk = buf[off + 4] == 0.toByte() && buf[off + 5] == 0.toByte() &&
                    buf[off + 6] == 0.toByte() && buf[off + 7] == 2.toByte()
                if (!magicOk || !verOk) {
                    off++
                    continue
                }
                val ln = ((buf[off + 8].toInt() and 0xFF) shl 24) or
                    ((buf[off + 9].toInt() and 0xFF) shl 16) or
                    ((buf[off + 10].toInt() and 0xFF) shl 8) or
                    (buf[off + 11].toInt() and 0xFF)
                val code = ((buf[off + 12].toInt() and 0xFF) shl 24) or
                    ((buf[off + 13].toInt() and 0xFF) shl 16) or
                    ((buf[off + 14].toInt() and 0xFF) shl 8) or
                    (buf[off + 15].toInt() and 0xFF)
                if (ln !in 0..8192) {
                    off++
                    continue
                }
                if (len - off < 16 + ln) break
                val payload = ByteArray(ln) { k -> (buf[off + 16 + k].toInt() xor 0x7B).toByte() }
                off += 16 + ln
                onFrame(code, payload)
            }
            if (off == len) {
                off = 0
                len = 0
            } else if (off > 4096) {
                val remain = len - off
                System.arraycopy(buf, off, buf, 0, remain)
                len = remain
                off = 0
            }
        }
    }

    // protobuf varint 编码
    private fun pbVarintRaw(v0: Long): ByteArray {
        /** 编码无符号 varint
         *
         * :param v0: 非负整数
         * :return: varint 字节
         */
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

    // protobuf varint 字段
    private fun pbVarint(field: Int, v: Long): ByteArray =
        concatBytes(pbVarintRaw(((field shl 3) or 0).toLong()), pbVarintRaw(v))

    // protobuf 长度字段
    private fun pbStr(field: Int, valIn: Any): ByteArray {
        /** 编码 protobuf 长度前缀字段（字符串或字节串）
         *
         * :param field: 字段号
         * :param valIn: 字符串或字节数组
         * :return: 编码字节
         */
        val bytes = when (valIn) {
            is ByteArray -> valIn
            is String -> valIn.toByteArray(Charsets.UTF_8)
            else -> valIn.toString().toByteArray(Charsets.UTF_8)
        }
        return concatBytes(
            pbVarintRaw(((field shl 3) or 2).toLong()),
            pbVarintRaw(bytes.size.toLong()),
            bytes,
        )
    }

    // protobuf 单层字段解析结果
    private data class PbField(val field: Int, val wire: Int, val intVal: Long = 0, val data: ByteArray? = null)

    // 遍历 protobuf 顶层字段
    private fun pbWalk(d: ByteArray): List<PbField> {
        /** 解析一层 protobuf 字段（未知 wire 停止）
         *
         * :param d: 序列化字节
         * :return: 字段列表
         */
        val out = mutableListOf<PbField>()
        var i = 0
        val n = d.size
        while (i < n) {
            var v = 0L
            var sh = 0
            while (true) {
                if (i >= n) return out
                val b = d[i].toInt() and 0xFF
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
                        val b = d[i].toInt() and 0xFF
                        i++
                        x = x or ((b and 0x7F).toLong() shl sh)
                        sh += 7
                        if ((b and 0x80) == 0) break
                    }
                    out.add(PbField(field, 0, x))
                }
                2 -> {
                    var ln = 0L
                    sh = 0
                    while (true) {
                        if (i >= n) return out
                        val b = d[i].toInt() and 0xFF
                        i++
                        ln = ln or ((b and 0x7F).toLong() shl sh)
                        sh += 7
                        if ((b and 0x80) == 0) break
                    }
                    val len = ln.toInt().coerceAtMost(maxOf(0, n - i))
                    out.add(PbField(field, 2, 0, d.copyOfRange(i, i + len)))
                    i += len
                }
                5 -> {
                    if (i + 4 > n) return out
                    out.add(PbField(field, 5, 0, d.copyOfRange(i, i + 4)))
                    i += 4
                }
                1 -> {
                    if (i + 8 > n) return out
                    out.add(PbField(field, 1, 0, d.copyOfRange(i, i + 8)))
                    i += 8
                }
                else -> return out
            }
        }
        return out
    }

    // 三层 MD5 生成登录密码
    private fun makePassword(nonce: String): String {
        /** 按和家亲 IMS 规则计算三层 MD5 密码
         *
         * :param nonce: 登录①返回的 24 位十六进制 Nonce
         * :return: 32 位十六进制密码
         */
        val md5 = MessageDigest.getInstance("MD5")
        fun hex(s: String): String = md5.digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val hex1 = hex("$user:sip_reg:a7a35f76")
        val hex2 = hex("REGISTER:sip:sip_reg")
        return hex("$hex1:$nonce:$hex2")
    }

    // AES/ECB/PKCS5Padding 加密设备标识（对齐 App StringUtils.enCiper）
    private fun encryptDeviceId(deviceKey: String): String {
        /** 把 andlink 设备 ID 加密为虚拟号接口要求的 deviceId 参数
         *
         * :param deviceKey: andlink 设备条目 ID（cmcc-<type>-<SN>）
         * :return: Base64 无换行密文
         */
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(HJQ_VNUM_AES_KEY.toByteArray(Charsets.UTF_8), "AES"))
        val raw = cipher.doFinal(deviceKey.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    // URL 参数编码
    private fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // 查询设备级对讲虚拟号（返回 <vNum>_ims_Talk 作为 OPP）
    private fun queryVirtualNum(deviceKey: String): String {
        /** 查询设备对讲虚拟号
         *
         * 接口：GET HJQ_VNUM_URL?deviceId=<AES(andlink_id)>&appKey=<VoIP SDK appKey>；
         * 入参必须传 andlink 完整 ID（cmcc-<type>-<SN>），传纯 SN 服务端返回空 vNum。
         *
         * :param deviceKey: andlink 设备条目 ID，缺省时回退纯 SN
         * :return: 对讲对端标识 <vNum>_ims_Talk
         */
        val url = "$HJQ_VNUM_URL?deviceId=${urlEnc(encryptDeviceId(deviceKey))}&appKey=${urlEnc(HJQ_VNUM_APPKEY)}"
        val text = AggHttp.get(url, emptyMap(), AggHttp.trustAllClient)
        val j = JSONObject(text)
        val vnum = j.optString("vNum").ifBlank { j.optString("vnum") }.trim()
        if (vnum.isEmpty()) throw IllegalStateException("查询对讲虚拟号失败：${text.take(200)}")
        DiagLog.i(
            HJQ_TALK_TAG,
            "[喊话] 对讲虚拟号已获取：设备标识=$deviceKey vNum=$vnum deviceId=${j.optString("deviceId").take(48)}",
        )
        return "${vnum}_ims_Talk"
    }

    // 从资产读取 INVITE 模板并注入动态 CallId/密钥/对端标识
    private fun buildInvite(callId: String, keys: String, opp: String): ByteArray {
        /** 构造 INVITE payload（模板树来自 assets/hejiaqin_invite_tree.json）
         *
         * 模板 SDP 音频 m 行首选 opus/16000(122)，部分新机型（如宇视 T242MC）会据此
         * 协商应答“106 122”，而本端上行固定推 PCMA；在发起侧把音频编码收敛为仅
         * PCMA(8)+telephone-event(106) 后，服务端 200OK 稳定应答“106 8”。
         *
         * :param callId: 新 CallId
         * :param keys: 新 f506 密钥对
         * :param opp: 设备级对端标识 <vNum>_ims_Talk（替换模板内旧设备常量）
         * :return: protobuf 明文 payload
         */
        val text = context.assets.open("hejiaqin_invite_tree.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val tree = JSONArray(text)
        // 取叶子字节（JSONObject{"b":base64} 或普通字符串）
        fun leafBytes(v: Any?): ByteArray? = when (v) {
            is JSONObject -> runCatching { Base64.decode(v.getString("b"), Base64.NO_WRAP) }.getOrNull()
            is String -> v.toByteArray(Charsets.UTF_8)
            else -> null
        }
        // 收集子节点中 f3 文本字段并按空格拼接（用于识别 rtpmap/fmtp 编码名）
        fun field3Text(sub: JSONArray): String {
            /** 读取 f5 子树中 f3 文本字段拼接串
             *
             * :param sub: f5 嵌套字段数组
             * :return: 按空格拼接后的文本
             */
            val parts = mutableListOf<String>()
            for (i in 0 until sub.length()) {
                val sx = sub.optJSONArray(i) ?: continue
                if (sx.optInt(0) != 3) continue
                val raw = leafBytes(sx.opt(2)) ?: continue
                parts.add(String(raw, Charsets.ISO_8859_1))
            }
            return parts.joinToString(" ")
        }
        // 音频编码收敛：端口列表固定 8 106，删除 Opus/G729/FEC/PCMU 旧编码树
        for (i in 0 until tree.length()) {
            val root = tree.optJSONArray(i) ?: continue
            if (root.optInt(0) != 3 || root.optInt(1) != 2) continue
            val node = root.optJSONArray(2) ?: continue
            for (j in 0 until node.length()) {
                val block = node.optJSONArray(j) ?: continue
                if (block.optInt(0) != 2 || block.optInt(1) != 2) continue
                val fields = block.optJSONArray(2) ?: continue
                val ptToks = mutableListOf<String>()
                for (k in 0 until fields.length()) {
                    val x = fields.optJSONArray(k) ?: continue
                    if (x.optInt(0) != 4 || x.optInt(1) != 2) continue
                    val raw = leafBytes(x.opt(2)) ?: continue
                    ptToks.addAll(
                        String(raw, Charsets.ISO_8859_1).split(Regex("\\s+")).filter { it.isNotEmpty() }
                    )
                }
                if ("8" !in ptToks && "122" !in ptToks) continue
                val newFields = JSONArray()
                var weird = 0
                for (k in 0 until fields.length()) {
                    val x = fields.optJSONArray(k) ?: continue
                    val f = x.optInt(0)
                    val wt = x.optInt(1)
                    if (f == 4 && wt == 2) {
                        // 端口列表收敛为 PCMA(8) + telephone-event(106)
                        val nf = JSONArray()
                        nf.put(4)
                        nf.put(2)
                        nf.put(
                            JSONObject().put(
                                "b",
                                Base64.encodeToString(
                                    "8 106".toByteArray(Charsets.UTF_8),
                                    Base64.NO_WRAP,
                                ),
                            )
                        )
                        newFields.put(nf)
                        continue
                    }
                    val sub = x.optJSONArray(2)
                    if (f == 5 && wt == 2 && sub != null) {
                        val txt = field3Text(sub)
                        if (txt.contains("telephone-event")) {
                            newFields.put(x)
                        } else if (txt.startsWith("122 ") || txt.contains("G729") || txt.contains("reed-solomon")) {
                            // 删除 Opus/G729/FEC 旧编码树
                        } else {
                            // 旧编码树：首个为 PCMA(8) rtpmap，第二个为 PCMU(0) rtpmap
                            weird++
                            if (weird == 1) newFields.put(x)
                        }
                        continue
                    }
                    newFields.put(x)
                }
                val nb = JSONArray()
                nb.put(2)
                nb.put(2)
                nb.put(newFields)
                node.put(j, nb)
            }
        }
        val reCallId = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{8}-\\d{10}-\\d{6}-H13355009078120147@[\\d.]+$")
        val reKeys = Regex("^a:[0-9A-F]{8},v:[0-9A-F]{8}$")
        val reOpp = Regex("^\\d+_ims_Talk$")
        var oppHits = 0

        fun serializeNode(node: JSONArray): ByteArray {
            /** 递归序列化 INVITE 字段树并替换变量叶子
             *
             * :param node: 当前层字段节点数组
             * :return: 序列化字节
             */
            val out = ByteArrayOutputStream()
            for (idx in 0 until node.length()) {
                val entry = node.getJSONArray(idx)
                val f = entry.getInt(0)
                val wt = entry.getInt(1)
                out.write(pbVarintRaw(((f shl 3) or wt).toLong()))
                if (wt == 0) {
                    out.write(pbVarintRaw(entry.getLong(2)))
                    continue
                }
                if (wt == 1 || wt == 5) {
                    // 定长 64/32 位叶子：直接写原始字节，不加长度前缀
                    val raw = entry.get(2)
                    if (raw is JSONObject) out.write(Base64.decode(raw.getString("b"), Base64.NO_WRAP))
                    continue
                }
                val v = entry.get(2)
                val body: ByteArray = when (v) {
                    is JSONObject -> {
                        val raw = Base64.decode(v.getString("b"), Base64.NO_WRAP)
                        val txt = String(raw, Charsets.ISO_8859_1)
                        when {
                            reCallId.matches(txt) -> callId.toByteArray(Charsets.UTF_8)
                            reKeys.matches(txt) -> keys.toByteArray(Charsets.UTF_8)
                            reOpp.matches(txt) -> {
                                oppHits++
                                opp.toByteArray(Charsets.UTF_8)
                            }
                            else -> raw
                        }
                    }
                    is JSONArray -> serializeNode(v)
                    is String -> v.toByteArray(Charsets.UTF_8)
                    else -> ByteArray(0)
                }
                out.write(pbVarintRaw(body.size.toLong()))
                out.write(body)
            }
            return out.toByteArray()
        }
        val out = serializeNode(tree)
        if (opp.isNotBlank() && oppHits == 0) {
            throw IllegalStateException("INVITE 模板未替换对端标识（模板缺少 *_ims_Talk 叶子）")
        }
        return out
    }

    // 解析 200OK 中的音频媒体块
    private fun findAudioMedia(d: ByteArray, depth: Int, result: MediaResult): Boolean {
        /** 递归查找 200OK 中带 PT=8 的音频媒体 IP/端口
         *
         * 旧逻辑用前 6 字节是否含字符 '8' 判断，视频块 PT="98" 也会误命中导致音频
         * 推到视频端口；改为按空白分词后精确匹配词元 "8"。
         *
         * :param d: protobuf 字节
         * :param depth: 当前递归深度
         * :param result: 输出结果（ip/port）
         * :return: 是否找到
         */
        if (depth > 5 || result.ip.isNotEmpty()) return result.ip.isNotEmpty()
        val fields = pbWalk(d)
        val ipRegex = Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")
        for (idx in fields.indices) {
            val f = fields[idx]
            if (f.wire != 2 || f.data == null) continue
            val txt = String(f.data, Charsets.UTF_8)
            if (ipRegex.matches(txt)) {
                val nxt = fields.getOrNull(idx + 1)
                val nxt2 = fields.getOrNull(idx + 2)
                if (nxt != null && nxt.wire == 0 && nxt.intVal in 1024..65535) {
                    val pt = if (nxt2 != null && nxt2.wire == 2 && nxt2.data != null) nxt2.data else ByteArray(0)
                    val toks = String(pt, Charsets.ISO_8859_1)
                        .split(Regex("\\s+")).filter { it.isNotEmpty() }
                    if ("8" in toks) {
                        result.ip = txt
                        result.port = nxt.intVal.toInt()
                        return true
                    }
                }
            }
            if (f.data.size > 8) {
                if (findAudioMedia(f.data, depth + 1, result)) return true
            }
        }
        return false
    }

    // 保存音频媒体解析结果
    private class MediaResult {
        var ip: String = ""
        var port: Int = 0
    }

    // 生成指定长度随机十六进制串
    private fun randHex(len: Int): String {
        /** 生成小写随机十六进制串
         *
         * :param len: 字符数
         * :return: 随机串
         */
        val chars = "0123456789abcdef"
        return (0 until len).map { chars[Random.nextInt(chars.length)] }.joinToString("")
    }

    // 生成指定长度随机数字串
    private fun randDigits(len: Int): String {
        /** 生成纯数字随机串
         *
         * :param len: 字符数
         * :return: 随机数字串
         */
        return (0 until len).map { ('0' + Random.nextInt(10)) }.joinToString("")
    }

    // 自动流程主函数
    private fun run() {
        /** CM2P-S 喊话全链（后台线程执行）
         *
         * :return: 无
         */
        var udpSock: DatagramSocket? = null
        var rxSock: CmccRx? = null
        var started = false
        var ackSent = false
        try {
            val t0 = System.currentTimeMillis()
            // 虚拟号查询优先用 andlink 完整 ID，未取到时回退纯 SN
            val deviceKey = andlinkId.ifBlank { device.deviceId }
            oppNumber = queryVirtualNum(deviceKey)
            if (stopFlag.get()) return
            val socket = Socket()
            socket.connect(InetSocketAddress(serverHost, serverPort), 10000)
            sock = socket
            val rx = CmccRx(socket)
            rxSock = rx
            val tConn = System.currentTimeMillis()
            val localIp = socket.localAddress?.hostAddress ?: "192.168.1.5"
            val r1 = randHex(8)
            val r2 = randHex(8)
            val r3 = randDigits(6)
            val callId = "$r1-$r2-${System.currentTimeMillis() / 1000}-$r3-$user@$localIp"
            // 登录①
            val login1 = concatBytes(
                pbStr(2, user),
                pbStr(7, version),
                pbStr(8, (100000000 + Random.nextInt(900000000)).toString()),
                pbVarint(10, 37),
                pbStr(11, callId),
                pbStr(500, "0"),
            )
            sendFrame(socket, 0x3e8, login1)
            var nonce = ""
            rx.waitFor(3000, { code, payload ->
                if (code == 0x3e8) {
                    for (f in pbWalk(payload)) {
                        if (f.field == 7 && f.wire == 2 && f.data != null) {
                            val txt = String(f.data, Charsets.UTF_8)
                            if (Regex("^[0-9a-f]{24}$").matches(txt)) nonce = txt
                        }
                    }
                }
            }, { nonce.isNotEmpty() || stopFlag.get() })
            if (stopFlag.get()) return
            if (nonce.isEmpty()) throw IllegalStateException("登录① 未拿到 Nonce")
            val tLogin1 = System.currentTimeMillis()
            // 登录②（带 ExtraParam 绑定）
            val pwd = makePassword(nonce)
            val extra1 = concatBytes(pbStr(1, "sessionID"), pbStr(2, sessionId))
            val extra2 = concatBytes(pbStr(1, "passID"), pbStr(2, passIdB64))
            val login2 = concatBytes(
                pbStr(2, user),
                pbStr(3, pwd),
                pbStr(5, nonce),
                pbStr(7, version),
                pbStr(8, (100000000 + Random.nextInt(900000000)).toString()),
                pbVarint(10, 37),
                pbStr(11, callId),
                pbStr(116, extra1),
                pbStr(116, extra2),
                pbStr(500, "0"),
            )
            sendFrame(socket, 0x3e8, login2)
            var loginOk = false
            rx.waitFor(4000, { code, payload ->
                if (code == 0x3e8) {
                    val hit = pbWalk(payload).any { f ->
                        f.field == 6 && f.wire == 2 && f.data != null &&
                            String(f.data, Charsets.UTF_8).contains("200")
                    }
                    if (hit) loginOk = true
                }
            }, { loginOk || stopFlag.get() })
            if (stopFlag.get()) return
            if (!loginOk) throw IllegalStateException("登录② 未通过")
            val tLogin2 = System.currentTimeMillis()
            // 心跳 + 构造 INVITE（每次换新 CallId/密钥/设备级对端标识）；心跳最多等 0.15s 看应答
            sendFrame(socket, 0x1f40, ByteArray(0))
            rx.waitFor(150, { _, _ -> }, { false })
            val newCallId = "${randHex(8)}-${randHex(8)}-${System.currentTimeMillis() / 1000}-${randDigits(6)}-$user@$localIp"
            fun rand8Upper(): String {
                /** 生成 8 位大写十六进制密钥串
                 *
                 * :return: 8 位大写十六进制
                 */
                val chars = "0123456789ABCDEF"
                return (0 until 8).map { chars[Random.nextInt(chars.length)] }.joinToString("")
            }
            activeCallId = newCallId
            val keys = "a:${rand8Upper()},v:${rand8Upper()}"
            val invite = buildInvite(newCallId, keys, oppNumber)
            val clientKey = keys.substring(2, 10).toLong(16)
            sendFrame(socket, 0x7d0, invite)
            // 收 200OK 并解析音频媒体块（解析到音频块立即继续，不再额外等待 3 秒）
            val allFa0 = mutableListOf<ByteArray>()
            var mediaFound: MediaResult? = null
            rx.waitFor(10000, { code, payload ->
                if (code == 0xfa0) {
                    allFa0.add(payload)
                    if (mediaFound == null) {
                        val m = MediaResult()
                        if (findAudioMedia(payload, 0, m)) mediaFound = m
                    }
                }
            }, { mediaFound != null || stopFlag.get() })
            if (stopFlag.get()) return
            val media = mediaFound ?: throw IllegalStateException(
                "200OK 未解析出音频媒体块（OPP=$oppNumber frames=${allFa0.size} lens=${allFa0.map { it.size }}）"
            )
            val tInvite = System.currentTimeMillis()
            DiagLog.i(
                HJQ_TALK_TAG,
                "[喊话] 握手耗时：虚拟号+连接=${tConn - t0}ms 登录①=${tLogin1 - tConn}ms " +
                    "登录②=${tLogin2 - tLogin1}ms 200OK=${tInvite - tLogin2}ms",
            )
            DiagLog.i(HJQ_TALK_TAG, "[喊话] 音频媒体块：${media.ip}:${media.port}")
            // ACK（不发则停留未确认态，摄像头喇叭不开）
            var ackResult = 0L
            var ackProxy: ByteArray? = null
            if (allFa0.isNotEmpty()) {
                for (f in pbWalk(allFa0[0])) {
                    if (f.field == 1 && f.wire == 0) ackResult = f.intVal
                    if (f.field == 127 && f.wire == 2) ackProxy = f.data
                }
            }
            val proxy = ackProxy ?: concatBytes(pbStr(1, user), pbStr(2, oppNumber))
            val ackCallInfo = concatBytes(
                pbStr(1, user), pbStr(2, user), pbStr(3, oppNumber),
                pbStr(4, newCallId), pbStr(502, "0"),
            )
            val ackPayload = concatBytes(pbVarint(1, ackResult), pbStr(2, ackCallInfo), pbStr(127, proxy))
            sendFrame(socket, 0x2710, ackPayload)
            ackSent = true
            DiagLog.i(HJQ_TALK_TAG, "[喊话] ACK 已发（result=$ackResult）")
            // 提示音等待：摄像头收到 INVITE 后本地播“对讲开始”提示音，播完不回传任何信号；
            // 按固定时长延后转绿与起推流，等待可被停止立即打断（打断后仍走 BYE 收尾）
            val toneEnd = System.currentTimeMillis() + HJQ_TONE_DELAY_MS
            var toneCancelled = false
            while (System.currentTimeMillis() < toneEnd) {
                if (stopFlag.get()) {
                    toneCancelled = true
                    break
                }
                Thread.sleep(minOf(50L, (toneEnd - System.currentTimeMillis()).coerceAtLeast(1L)))
            }
            if (!toneCancelled && !stopFlag.get()) {
                // 麦克风 + UDP 推流（G.711A PT=8，160B/20ms）
                val audioUdp = DatagramSocket()
                udpSock = audioUdp
                udp = audioUdp
                val queue = LinkedBlockingQueue<ByteArray>(16)
                val m = TalkMic(
                    context = context,
                    frameSamples = 160,
                    gain = 1f,
                    onFrame = { f -> queue.poll(); queue.offer(f) },
                    onLevel = onLevel,
                    onError = { msg -> onEvent(false, msg) },
                )
                m.start()
                mic = m
                val target = InetSocketAddress(media.ip, media.port)
                val rtcpTarget = InetSocketAddress(media.ip, media.port + 1)
                var seq = Random.nextInt(0, 30001)
                var ts = Random.nextInt(0, 60001).toLong()
                var frameN = 0
                var lastHb = 0L
                started = true
                DiagLog.i(HJQ_TALK_TAG, "[喊话] 对讲已开始：RTP 推流 → ${media.ip}:${media.port}（${device.name}）")
                onEvent(true, "")
                while (!stopFlag.get()) {
                    val now = System.currentTimeMillis()
                    if (now - lastHb >= 1000) {
                        lastHb = now
                        runCatching { sendFrame(socket, 0x1f40, ByteArray(0)) }
                        runCatching {
                            val ntp = now / 1000.0 + 2208988800.0
                            val ntpS = floor(ntp).toLong()
                            val ntpF = ((ntp - ntpS) * 4294967296.0).toLong()
                            val sr = concatBytes(
                                byteArrayOf(0x80.toByte(), 200.toByte(), 0x00, 0x06),
                                intToBe4(clientKey.toInt()),
                                intToBe4(ntpS.toInt()),
                                intToBe4(ntpF.toInt()),
                                intToBe4(ts.toInt()),
                                intToBe4(frameN),
                                intToBe4(frameN * 160),
                            )
                            val sdes = concatBytes(
                                byteArrayOf(0x81.toByte(), 202.toByte(), 0x00, 0x02),
                                intToBe4(clientKey.toInt()),
                                byteArrayOf(0x01, 0x00, 0x00, 0x00),
                            )
                            val pkt = concatBytes(sr, sdes)
                            audioUdp.send(DatagramPacket(pkt, pkt.size, rtcpTarget))
                        }
                    }
                    val frame = queue.poll()
                    if (frame != null) {
                        val hdr = concatBytes(
                            byteArrayOf(0x80.toByte(), 8, ((seq shr 8) and 0xFF).toByte(), (seq and 0xFF).toByte()),
                            intToBe4(ts.toInt()),
                            intToBe4(clientKey.toInt()),
                        )
                        val rtp = concatBytes(hdr, frame)
                        runCatching { audioUdp.send(DatagramPacket(rtp, rtp.size, target)) }
                        seq = (seq + 1) and 0xFFFF
                        ts = (ts + 160) and 0xFFFFFFFFL
                        frameN++
                    } else {
                        Thread.sleep(5)
                    }
                }
            }
        } catch (e: InterruptedException) {
            // 停止流程打断
        } catch (e: Exception) {
            if (!stopFlag.get()) {
                DiagLog.w(HJQ_TALK_TAG, "[喊话] 异常：${e.message}")
                onEvent(false, if (started) "对讲已中断：${e.message}" else "对讲建立失败：${e.message ?: "未知错误"}")
            }
        } finally {
            runCatching { mic?.stop() }
            mic = null
            runCatching { udp?.close() }
            udp = null
            val socket = sock
            sock = null
            if (socket != null) {
                if (started || ackSent) {
                    runCatching {
                        val callInfo = concatBytes(
                            pbStr(1, user), pbStr(2, user), pbStr(3, oppNumber),
                            pbStr(4, activeCallId), pbStr(502, "0"),
                        )
                        sendFrame(socket, 0x1388, concatBytes(pbStr(1, callInfo), pbStr(2, pbStr(3, "bye"))))
                        rxSock?.waitFor(500, { _, _ -> }, { false })
                    }
                }
                runCatching { socket.close() }
            }
            DiagLog.i(HJQ_TALK_TAG, "[喊话] 会话已关闭")
            onEvent(false, "")
        }
    }
}
