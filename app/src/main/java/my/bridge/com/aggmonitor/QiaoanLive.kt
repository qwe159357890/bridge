package my.bridge.com.aggmonitor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import my.bridge.com.core.common.DiagLog
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "聚合监控[乔安]"

/** 小端 2 个 int32 payload（TUTK/OVT 控制命令通用）。 */
private fun leInts(a: Int, b: Int): ByteArray =
    ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(a).putInt(b).array()

/** OVT 应用层 SendUserData 命令帧：00 + 大端 cmd + 大端 len + payload。 */
private fun ovtPackCmd(cmd: Int, payload: ByteArray): ByteArray {
    val out = ByteArray(9 + payload.size)
    out[0] = 0x00
    out[1] = ((cmd shr 24) and 0xFF).toByte()
    out[2] = ((cmd shr 16) and 0xFF).toByte()
    out[3] = ((cmd shr 8) and 0xFF).toByte()
    out[4] = (cmd and 0xFF).toByte()
    val len = payload.size
    out[5] = ((len shr 24) and 0xFF).toByte()
    out[6] = ((len shr 16) and 0xFF).toByte()
    out[7] = ((len shr 8) and 0xFF).toByte()
    out[8] = (len and 0xFF).toByte()
    System.arraycopy(payload, 0, out, 9, len)
    return out
}

/** 检测 H.264 AnnexB 帧是否包含关键帧（IDR=5 或 SPS=7）。 */
private fun isH264KeyFrame(data: ByteArray): Boolean {
    var i = 0
    var found = false
    while (i + 3 < data.size) {
        val scLen = when {
            data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte() -> 4
            data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte() -> 3
            else -> 0
        }
        if (scLen > 0) {
            val hdr = i + scLen
            if (hdr < data.size) {
                found = true
                val type = data[hdr].toInt() and 0x1F
                if (type == 5 || type == 7) return true
                i = hdr + 1
                continue
            }
        }
        i++
    }
    if (!found && data.isNotEmpty()) {
        val type = data[0].toInt() and 0x1F
        return type == 5 || type == 7
    }
    return false
}

/** 将 MediaCodec 输出的 H.264 统一转成 AnnexB 格式（兼容 4 字节长度前缀）。 */
private fun normalizeH264(data: ByteArray): ByteArray {
    if (data.size >= 4 && data[0] == 0.toByte() && data[1] == 0.toByte() &&
        (data[2] == 1.toByte() || (data[2] == 0.toByte() && data[3] == 1.toByte()))
    ) {
        return data
    }
    val out = ByteArrayOutputStream()
    var pos = 0
    var ok = data.isNotEmpty()
    while (pos + 4 <= data.size) {
        val len = ((data[pos].toInt() and 0xFF) shl 24) or ((data[pos + 1].toInt() and 0xFF) shl 16) or
            ((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)
        if (len <= 0 || pos + 4 + len > data.size) {
            ok = false
            break
        }
        out.write(byteArrayOf(0, 0, 0, 1))
        out.write(data, pos + 4, len)
        pos += 4 + len
    }
    if (ok && pos == data.size && out.size() > 0) return out.toByteArray()
    if (data.isEmpty()) return data
    return byteArrayOf(0, 0, 0, 1) + data
}

/** 裁剪数据到首个 Annex-B 起始码（00 00 01 / 00 00 00 01），兼容 SDK 帧前可能附带的头部。 */
private fun trimAnnexBStart(b: ByteArray): ByteArray {
    var i = 0
    while (i + 3 < b.size) {
        if (b[i] == 0.toByte() && b[i + 1] == 0.toByte() &&
            (b[i + 2] == 1.toByte() || (b[i + 2] == 0.toByte() && b[i + 3] == 1.toByte()))
        ) {
            return if (i == 0) b else b.copyOfRange(i, b.size)
        }
        i++
    }
    return b
}

/** 无符号 16bit RTP seq 比较：a < b 返回 true（差值小于 32768 视为 a 在前）。 */
private fun seqLess(a: Int, b: Int): Boolean = ((a - b) and 0xFFFF) > 0x8000

/** 从 from 起查找 ADTS 同步字 0xFF + 指定第二字节，返回下标（未找到返回 -1）。 */
private fun findOvtAdtsSync(b: ByteArray, len: Int, from: Int, second: Int): Int {
    var i = from
    while (i + 1 < len) {
        if ((b[i].toInt() and 0xFF) == 0xFF && (b[i + 1].toInt() and 0xFF) == second) return i
        i++
    }
    return -1
}

/** ADTS 采样率索引映射为采样率（未知回退 16000Hz）。 */
private fun adtsSampleRate(idx: Int): Int = when (idx) {
    0 -> 96000
    1 -> 88200
    2 -> 64000
    3 -> 48000
    4 -> 44100
    5 -> 32000
    6 -> 24000
    7 -> 22050
    8 -> 16000
    9 -> 12000
    10 -> 11025
    11 -> 8000
    12 -> 7350
    else -> 16000
}

/**
 * OVT I420 原始帧 → MediaCodec H.264 编码器 → TS 复用器。
 */
private class I420H264Encoder(
    private val width: Int,
    private val height: Int,
    private val muxer: GstTsMuxer,
) {
    private val info = MediaCodec.BufferInfo()
    private var codec: MediaCodec? = null
    private var spsPps: ByteArray? = null
    private var frames = 0

    /** 每编码出一帧 H.264 后的旁路回调（录像复用：帧数据 / 时间戳 / 是否关键帧）。 */
    var onFrame: ((ByteArray, Long, Boolean) -> Unit)? = null

    init {
        startCodec()
    }

    /** 创建并启动 H.264 编码器。 */
    private fun startCodec() {
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        fmt.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
        )
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000)
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, 20)
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
        codec = c
        DiagLog.i(TAG, "[乔安] OVT I420→H264 编码器已启动 ${width}x$height")
    }

    /** 按 Image plane 的 rowStride/pixelStride 拷贝一块平面数据。 */
    private fun copyPlane(
        src: ByteArray,
        srcOffset: Int,
        srcWidth: Int,
        srcHeight: Int,
        srcStride: Int,
        dst: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
    ) {
        if (pixelStride == 1) {
            for (r in 0 until srcHeight) {
                dst.position(r * rowStride)
                dst.put(src, srcOffset + r * srcStride, srcWidth)
            }
        } else {
            for (r in 0 until srcHeight) {
                for (col in 0 until srcWidth) {
                    dst.position(r * rowStride + col * pixelStride)
                    dst.put(src[srcOffset + r * srcStride + col])
                }
            }
        }
    }

    /** 送入一帧 I420 并排空编码输出写入 TS。 */
    fun encode(i420: ByteArray, w: Int, h: Int, elapsedMs: Long) {
        val c = codec ?: return
        if (w != width || h != height) return
        val yuvSize = w * h * 3 / 2
        val inIdx = c.dequeueInputBuffer(20_000)
        if (inIdx >= 0) {
            val img = runCatching { c.getInputImage(inIdx) }.getOrNull()
            if (img != null) {
                copyPlane(
                    i420, 0, w, h, w,
                    img.planes[0].buffer, img.planes[0].rowStride, img.planes[0].pixelStride,
                )
                copyPlane(
                    i420, w * h, w / 2, h / 2, w / 2,
                    img.planes[1].buffer, img.planes[1].rowStride, img.planes[1].pixelStride,
                )
                copyPlane(
                    i420, w * h + (w * h) / 4, w / 2, h / 2, w / 2,
                    img.planes[2].buffer, img.planes[2].rowStride, img.planes[2].pixelStride,
                )
                // 使用 Image 输入时必须传入有效 YUV 数据长度；传 0 会被编码器当作空帧导致零输出
                c.queueInputBuffer(inIdx, 0, yuvSize, elapsedMs * 1000, 0)
            } else {
                val ib = c.getInputBuffer(inIdx)
                if (ib != null) {
                    ib.clear()
                    val n = minOf(ib.capacity(), i420.size)
                    ib.put(i420, 0, n)
                    c.queueInputBuffer(inIdx, 0, n, elapsedMs * 1000, 0)
                } else {
                    c.queueInputBuffer(inIdx, 0, yuvSize, elapsedMs * 1000, 0)
                }
            }
        }
        while (true) {
            val outIdx = c.dequeueOutputBuffer(info, 0)
            if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                DiagLog.i(TAG, "[乔安] OVT H264 输出格式：${c.outputFormat}")
                continue
            }
            if (outIdx < 0) break
            val size = info.size
            if (size > 0) {
                val ob = c.getOutputBuffer(outIdx)
                if (ob != null) {
                    val raw = ByteArray(size)
                    ob.position(info.offset)
                    ob.get(raw, 0, size)
                    val normalized = normalizeH264(raw)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        spsPps = normalized
                        DiagLog.i(TAG, "[乔安] OVT 已缓存 SPS/PPS（${normalized.size}B）")
                    } else if (normalized.isNotEmpty()) {
                        val key = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                        var outData = normalized
                        val cfg = spsPps
                        if (key && cfg != null) outData = cfg + normalized
                        muxer.writeVideo(outData, elapsedMs, key)
                        onFrame?.invoke(outData, elapsedMs, key)
                        frames++
                        if (frames == 1 || frames % 100 == 0) {
                            DiagLog.i(TAG, "[乔安] OVT 编码输出 frames=$frames key=$key size=${outData.size}")
                        }
                    }
                }
            }
            c.releaseOutputBuffer(outIdx, false)
        }
    }

    /** 停止并释放编码器。 */
    fun stop() {
        val c = codec
        codec = null
        if (c != null) {
            runCatching { c.stop() }
            runCatching { c.release() }
        }
        DiagLog.i(TAG, "[乔安] OVT 编码器已停止（累计输出 $frames 帧）")
    }
}

/**
 * 乔安智联实时直播会话：
 * - p2pType=0：TUTK 老款（IOTC/AVAPIs，H.264 + AAC-ADTS 直接进 TS；双镜头开 ch0+ch1）；
 * - p2pType=1：JaRTC/OVT 新款（librtcsdk 回调 I420 → MediaCodec H264 → TS，无音频）。
 */
class QiaoanLiveSession(private val context: Context, private val device: AggDevice) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer, videoH264 = true)
    private val recorder = LiveFrameRecorder(videoH264 = true)
    @Volatile
    private var stopped = false
    private var sessionStartNs = System.nanoTime()

    private var sid = -1
    private val ais = linkedMapOf<Int, Int>()
    private val threads = mutableListOf<Thread>()
    private var ovtHandle = -1
    private var ovtEncoder: I420H264Encoder? = null
    private var ovtEncW = 0
    private var ovtEncH = 0
    private var tutkAudioBase: Long? = null
    private var tutkAudioIdx = 0
    private var tutkVideoFrames = 0
    private var tutkAudioFrames = 0
    @Volatile private var tutkAudioRawPackets = 0
    @Volatile private var tutkAudioStarted = false
    @Volatile private var tutkAudioReady = false
    private val tutkAudioLock = Any()
    private val tutkPendingAudio = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()
    private var tutkAudioFlushed = false
    private var ovtAudioBase: Long? = null
    private var ovtAudioIdx = 0
    private var ovtAudioTicks = 5760L
    private var ovtAudioPackets = 0
    private var ovtAudioFrames = 0
    @Volatile private var ovtAudioReady = false
    @Volatile private var talkActive = false
    private var talkMic: TalkMic? = null
    private var talkThread: Thread? = null
    private var talkStop: AtomicBoolean? = null
    private var talkKeepaliveStop: AtomicBoolean? = null
    @Volatile private var lastTalkStopAt = 0L

    private fun elapsedMs(): Long = (System.nanoTime() - sessionStartNs) / 1_000_000L

    /** 同步建立直播会话并返回本地 TS 播放地址。 */
    fun start(): String {
        sessionStartNs = System.nanoTime()
        try {
            val adapter = AggMonitorStore.adapter(AggPlatform.QIAOAN) as? QiaoanAdapter
                ?: throw IllegalStateException("乔安适配器不可用")
            val p = adapter.liveParams(context, device)
            DiagLog.i(
                TAG,
                "[乔安] 开始建立直播会话：${device.name}（uid=${p.uid} 通道=${p.selectedChannel} " +
                    "类型=${if (p.p2pType == 1) "OVT/JaRTC" else "TUTK"}）",
            )
            DiagLog.flushToFile()
            return if (p.p2pType == 1) {
                QiaoanNative.ensureOvtLoaded()
                startOvt(p)
            } else {
                QiaoanNative.ensureTutkLoaded()
                startTutk(p)
            }
        } catch (t: Throwable) {
            DiagLog.e(TAG, "[乔安] 建立直播会话失败：${t.message}", t)
            DiagLog.flushToFile()
            stop()
            throw t
        }
    }

    // ===================== TUTK 老款 =====================

    /** 启动 TUTK 老款取流（双镜头自动开 ch0+ch1，取选定通道视频 + ch0 音频）。 */
    private fun startTutk(p: QiaoanAdapter.QiaoanLiveParams): String {
        val license = context.assets.open("qiaoan_tutk_license.key")
            .bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        DiagLog.i(TAG, "[乔安] TUTK 初始化开始（license 长度=${license.length}）")
        DiagLog.flushToFile()
        val initRet = QiaoanNative.tutkInit(license)
        DiagLog.i(TAG, "[乔安] TUTK tutkInit 返回 ret=$initRet")
        DiagLog.flushToFile()
        if (initRet != 0) throw IllegalStateException("TUTK 初始化失败 ret=$initRet")
        var connSid = -1
        for (attempt in 0 until 4) {
            connSid = QiaoanNative.tutkConnect(p.uid)
            if (connSid >= 0) break
            DiagLog.w(TAG, "[乔安] TUTK 连接设备失败 ret=$connSid（第 ${attempt + 1}/4 次，3 秒后重试）")
            if (attempt < 3) Thread.sleep(3000)
        }
        if (connSid < 0) throw IllegalStateException("TUTK 连接设备失败 ret=$connSid（设备离线/休眠）")
        sid = connSid
        DiagLog.i(TAG, "[乔安] TUTK 已连接设备 sid=$sid，开始打开通道")
        // 双镜头设备必须同一会话先后打开 ch0+ch1（参考 puller：单开通道设备不推流；单镜头仅 ch0）
        val isDual = device.deviceId.contains("#")
        val selectedCh = if (isDual) p.selectedChannel else 0
        val channels = if (isDual) listOf(0, 1) else listOf(0)
        for (ch in channels) {
            val ai = QiaoanNative.tutkOpenChannel(sid, ch, "admin", p.pwd)
            if (ai < 0) {
                DiagLog.w(TAG, "[乔安] TUTK 打开 ch$ch 失败 ret=$ai，跳过该通道")
                continue
            }
            ais[ch] = ai
            DiagLog.i(TAG, "[乔安] TUTK ch$ch 已打开 ai=$ai，发送启流命令序列")
            val r1 = QiaoanNative.tutkSendIoctrl(ai, 66336, leInts(ch, 1))
            DiagLog.i(TAG, "[乔安] TUTK 66336(切主码流) ret=$r1")
            Thread.sleep(120)
            val r2 = QiaoanNative.tutkSendIoctrl(ai, 511, leInts(ch, 0))
            DiagLog.i(TAG, "[乔安] TUTK 511(启流) ret=$r2")
            Thread.sleep(120)
            val r3 = QiaoanNative.tutkSendIoctrl(ai, 768, leInts(ai, 0))
            DiagLog.i(TAG, "[乔安] TUTK 768(开声音) ret=$r3")
            Thread.sleep(120)
        }
        if (ais.isEmpty()) throw IllegalStateException("TUTK 所有 AV 通道打开失败")
        // 音频轨延后到首个有效 ADTS 帧到达再启用，避免“PMT 声明音频但无音频包”导致 ExoPlayer 一直缓冲
        muxer.audioEnabled = false
        val port = server.start()
        val url = "http://127.0.0.1:$port/live.ts"
        DiagLog.i(
            TAG,
            "[乔安] TUTK 启流完成：通道=${ais.keys.toList()} 选定=ch$selectedCh 本地地址=$url（音频轨待首帧到达启用）",
        )
        // 视频与音频线程并行启动：视频首关键帧起播前会等待音频首帧就绪，
        // 保证首个 PMT 就包含音频轨（避免 ExoPlayer 先按纯视频准备后忽略后补音频轨）
        for ((ch, ai) in ais) {
            startThread("qiaoan-tutk-v$ch") { tutkVideoLoop(ai, ch, ch == selectedCh) }
        }
        if (ais.containsKey(0) && !tutkAudioStarted) {
            tutkAudioStarted = true
            startThread("qiaoan-tutk-a0") { tutkAudioLoop(ais.getValue(0)) }
            DiagLog.i(TAG, "[乔安] TUTK 音频接收线程已启动（与视频线程并行收流）")
        }
        return url
    }

    /** 启动一个守护线程并登记，便于停止时中断。 */
    private fun startThread(name: String, body: () -> Unit) {
        val t = Thread(body, name).apply {
            isDaemon = true
            start()
        }
        synchronized(threads) { threads.add(t) }
    }

    /** TUTK 视频收帧循环（H.264 AnnexB 直接写 TS；-20012 视为暂无数据静默重试）。 */
    private fun tutkVideoLoop(ai: Int, ch: Int, selected: Boolean) {
        val buf = ByteArray(4 * 1024 * 1024)
        var firstLogged = false
        var lastErrLog = 0L
        var lastPollLog = 0L
        var lastRet = 0
        while (!stopped) {
            val n = QiaoanNative.tutkRecvFrame(ai, buf)
            lastRet = n
            if (n > 0) {
                if (selected) {
                    val rawData = buf.copyOf(n)
                    val data = trimAnnexBStart(rawData)
                    val key = isH264KeyFrame(data)
                    if (!firstLogged) {
                        firstLogged = true
                        val head = (0 until minOf(n, 16)).joinToString(" ") {
                            "%02x".format(buf[it].toInt() and 0xFF)
                        }
                        DiagLog.i(
                            TAG,
                            "[乔安] TUTK 首个视频帧 ch$ch 大小=${n}B 裁剪后=${data.size}B key=$key head=$head",
                        )
                    }
                    // 首个关键帧真正起播前，最多等 800ms 让音频首帧先把 PMT 音频轨置位
                    if (key && !muxer.isStarted && !tutkAudioReady) {
                        val waitStart = System.currentTimeMillis()
                        while (!stopped && !tutkAudioReady &&
                            System.currentTimeMillis() - waitStart < 800
                        ) {
                            try {
                                Thread.sleep(5)
                            } catch (e: InterruptedException) {
                                break
                            }
                        }
                        if (tutkAudioReady) {
                            DiagLog.i(
                                TAG,
                                "[乔安] TUTK 首视频帧等待音频首帧 ${System.currentTimeMillis() - waitStart}ms 后起播（PMT 含音频轨）",
                            )
                        } else {
                            DiagLog.w(TAG, "[乔安] TUTK 等待音频首帧超时 800ms，先按纯视频起播")
                        }
                    }
                    tutkVideoFrames++
                    val vTs = elapsedMs()
                    muxer.writeVideo(data, vTs, key)
                    recorder.onVideoFrame(data, vTs, key)
                    if (muxer.isStarted) {
                        synchronized(tutkAudioLock) {
                            if (!tutkAudioFlushed) {
                                tutkAudioFlushed = true
                                var flushCount = 0
                                while (true) {
                                    val f = tutkPendingAudio.poll() ?: break
                                    writeTutkAudioLocked(f)
                                    flushCount++
                                }
                                if (flushCount > 0) {
                                    DiagLog.i(TAG, "[乔安] TUTK 起播后补写缓存的音频帧 $flushCount 帧")
                                }
                            }
                        }
                    }
                    if (tutkVideoFrames % 200 == 0) {
                        DiagLog.i(
                            TAG,
                            "[乔安] TUTK 收流中：视频帧=$tutkVideoFrames 音频原始包=$tutkAudioRawPackets 音频帧=$tutkAudioFrames",
                        )
                    }
                }
            } else if (n == -301) {
                if (!stopped) DiagLog.w(TAG, "[乔安] TUTK ch$ch 连接断开(-301)")
                break
            } else if (n == -300 || n == -20012) {
                // -20012=暂无数据（参考官方 App 每 4ms 重试），不刷日志
                try {
                    Thread.sleep(4)
                } catch (e: InterruptedException) {
                    break
                }
            } else {
                val now = System.currentTimeMillis()
                if (now - lastErrLog > 5000) {
                    lastErrLog = now
                    DiagLog.w(TAG, "[乔安] TUTK 收帧返回异常 ret=$n（ch$ch，忽略重试）")
                }
                try {
                    Thread.sleep(33)
                } catch (e: InterruptedException) {
                    break
                }
            }
            val now = System.currentTimeMillis()
            if (selected && tutkVideoFrames == 0 && now - lastPollLog > 5000) {
                lastPollLog = now
                DiagLog.i(TAG, "[乔安] TUTK 等待视频帧中：ch$ch 最近返回=$lastRet")
            }
        }
    }

    /** 在音频锁内写一帧 ADTS 音频到 TS（首帧建立音频 PTS 基准）。 */
    private fun writeTutkAudioLocked(frame: ByteArray) {
        if (!muxer.isStarted) return
        if (tutkAudioBase == null) tutkAudioBase = elapsedMs()
        muxer.writeAudioAdts(tutkAudioBase!!, tutkAudioIdx, frame)
        recorder.onAudioAdts(tutkAudioBase!! + tutkAudioIdx * 128L, frame)
        tutkAudioIdx++
        tutkAudioFrames++
    }

    /** TUTK 音频收帧循环（AAC-ADTS 拆帧写 TS；首帧到达后才启用 PMT 音频轨）。 */
    private fun tutkAudioLoop(ai: Int) {
        val buf = ByteArray(4096)
        var rawPackets = 0
        var largeLogged = 0
        var lastErrLog = 0L
        while (!stopped) {
            val n = QiaoanNative.tutkRecvAudio(ai, buf)
            if (n > 0) {
                if (n > 16 && largeLogged < 5) {
                    largeLogged++
                    val dumpLen = minOf(n, 640)
                    val dump = (0 until dumpLen).joinToString("") {
                        "%02x".format(buf[it].toInt() and 0xFF)
                    }
                    var sync = findOvtAdtsSync(buf, n, 0, 0xF1)
                    if (sync < 0) sync = findOvtAdtsSync(buf, n, 0, 0xF9)
                    DiagLog.i(TAG, "[乔安] TUTK 音频大包#$largeLogged len=$n adtsSync=$sync hex=$dump")
                }
                rawPackets++
                tutkAudioRawPackets = rawPackets
                // 扫描包内 ADTS 帧（兼容 SDK 可能在帧前附带头部前缀的情况）
                var off = findOvtAdtsSync(buf, n, 0, 0xF1)
                if (off < 0) off = findOvtAdtsSync(buf, n, 0, 0xF9)
                while (off >= 0 && off + 7 <= n) {
                    val flen = ((buf[off + 3].toInt() and 0x03) shl 11) or
                        ((buf[off + 4].toInt() and 0xFF) shl 3) or
                        ((buf[off + 5].toInt() and 0xE0) shr 5)
                    if (flen < 7 || off + flen > n) break
                    val frame = buf.copyOfRange(off, off + flen)
                    if (!tutkAudioReady) {
                        // 先置位音频轨再通知视频线程可起播，保证首个 PMT 同时声明视频+音频
                        muxer.enableAudio(true)
                        tutkAudioReady = true
                        DiagLog.i(TAG, "[乔安] TUTK 音频首帧到达，启用 TS 音频轨（ADTS ${frame.size}B）")
                    }
                    synchronized(tutkAudioLock) {
                        if (muxer.isStarted) {
                            writeTutkAudioLocked(frame)
                        } else if (tutkPendingAudio.size < 64) {
                            // 视频尚未起播（未建 TS 起播基准）先缓存音频帧，起播后立即补齐
                            tutkPendingAudio.add(frame)
                        }
                    }
                    off += flen
                    var next = findOvtAdtsSync(buf, n, off, 0xF1)
                    if (next < 0) next = findOvtAdtsSync(buf, n, off, 0xF9)
                    off = next
                }
            } else if (n == -301) {
                break
            } else if (n == -300 || n == -20012) {
                try {
                    Thread.sleep(4)
                } catch (e: InterruptedException) {
                    break
                }
            } else {
                val now = System.currentTimeMillis()
                if (now - lastErrLog > 5000) {
                    lastErrLog = now
                    DiagLog.w(TAG, "[乔安] TUTK 收音频返回异常 ret=$n（忽略重试）")
                }
                try {
                    Thread.sleep(33)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }
    }

    // ===================== OVT / JaRTC 新款 =====================

    /** 启动 OVT 新款取流（切换主码流后 I420 编码为 H.264 写 TS）。 */
    private fun startOvt(p: QiaoanAdapter.QiaoanLiveParams): String {
        muxer.audioEnabled = false
        val base = File(context.filesDir, "qiaoan_ovt")
        val certDir = File(base, "XQSdkCer")
        val logDir = File(base, "XQSdkLog")
        certDir.mkdirs()
        logDir.mkdirs()
        // 官方 APK 内置 CA 证书 assets/https/qacloud_client.cer，需落到 XQSdkCer 目录供 CertHelper 合并
        val caFile = File(certDir, "qacloud_client.cer")
        if (!caFile.exists()) {
            runCatching {
                context.assets.open("qiaoan_qacloud_client.cer").use { input ->
                    caFile.outputStream().use { output -> input.copyTo(output) }
                }
            }.onFailure { DiagLog.w(TAG, "[乔安] 写入 OVT CA 证书失败：${it.message}") }
        }
        DiagLog.i(TAG, "[乔安] OVT 步骤1：ovtPrepare 准备配置（CA=${caFile.exists()} ${caFile.length()}B）...")
        DiagLog.flushToFile()
        val prepRet = QiaoanNative.ovtPrepare(certDir.absolutePath, logDir.absolutePath)
        DiagLog.i(TAG, "[乔安] OVT ovtPrepare 返回 ret=$prepRet")
        DiagLog.flushToFile()
        if (prepRet != 0) throw IllegalStateException("OVT 配置准备失败 ret=$prepRet")
        DiagLog.i(TAG, "[乔安] OVT 步骤2：ovtInitiate 调用 RtcForappInitiate ...")
        DiagLog.flushToFile()
        val initRet = QiaoanNative.ovtInitiate(context)
        DiagLog.i(TAG, "[乔安] OVT ovtInitiate 返回 ret=$initRet")
        DiagLog.flushToFile()
        if (initRet != 0) throw IllegalStateException("OVT 初始化失败 ret=$initRet")
        DiagLog.i(TAG, "[乔安] OVT 步骤3：ovtSetLogLevel ...")
        DiagLog.flushToFile()
        val lvlRet = QiaoanNative.ovtSetLogLevel(1)
        DiagLog.i(TAG, "[乔安] OVT ovtSetLogLevel 返回 ret=$lvlRet")
        DiagLog.flushToFile()
        DiagLog.i(TAG, "[乔安] OVT 步骤4：ovtInstallAudioHook 安装音频 hook ...")
        DiagLog.flushToFile()
        val audioHookReady = QiaoanNative.ovtInstallAudioHook()
        // 音频轨默认关闭：必须等真正解析到首个 ADTS 音频帧后才挂载，
        // 否则 PMT 声明了音轨却无音频 PES，会令 ExoPlayer 永远等待音频而卡 BUFFERING
        muxer.audioEnabled = false
        DiagLog.i(TAG, "[乔安] OVT 音频 hook 状态：${if (audioHookReady) "就绪" else "不可用"}")
        DiagLog.flushToFile()
        val handle = QiaoanNative.ovtStartP2P(p.uid, p.pwd)
        DiagLog.i(TAG, "[乔安] OVT ovtStartP2P 返回 handle=$handle")
        DiagLog.flushToFile()
        if (handle < 0) throw IllegalStateException("OVT StartP2P 失败 ret=$handle")
        ovtHandle = handle
        DiagLog.i(TAG, "[乔安] OVT StartP2P 成功 handle=$handle，等待接收就绪")
        DiagLog.flushToFile()
        var ready = false
        for (i in 0 until 45) {
            if (stopped) throw IllegalStateException("已取消")
            val r = QiaoanNative.ovtSetShouldReceive(handle)
            if (r >= 0) {
                ready = true
                break
            }
            if (i % 5 == 0) DiagLog.i(TAG, "[乔安] OVT SetShouldReceive ret=$r，继续等待（${i + 1}s）")
            Thread.sleep(1000)
        }
        if (!ready) throw IllegalStateException("OVT 接收就绪超时（45 秒，SetShouldReceive 一直失败）")
        // 开启 SDK 扬声器/音频接收链路（否则不下发音频 RTP 解密）；本地播放由 TS+ExoPlayer 负责，
        // WebRtcAudioTrack 桩类不会真实放音
        QiaoanNative.ovtEnableSpeaker(handle, true)
        QiaoanNative.ovtEnableMic(handle, false)
        DiagLog.i(TAG, "[乔安] OVT 已开启 SDK 音频接收（本地出理由 TS+ExoPlayer 负责）")

        val frameBuf = ByteArray(8 * 1024 * 1024)
        val meta = IntArray(2)
        // 先 START 等首帧（子码流），再 STOP→SET_STREAM→START 切主码流（对齐参考 ovt_puller）
        QiaoanNative.ovtSendUserData(handle, ovtPackCmd(511, leInts(0, 0)))
        val first = waitOvtFrame(frameBuf, meta, 10_000)
        DiagLog.i(TAG, "[乔安] OVT 首帧（子码流）：len=$first ${meta[0]}x${meta[1]}")
        QiaoanNative.ovtSendUserData(handle, ovtPackCmd(767, leInts(0, 0)))
        Thread.sleep(300)
        QiaoanNative.ovtSendUserData(handle, ovtPackCmd(66336, leInts(0, 1)))
        Thread.sleep(150)
        QiaoanNative.ovtSendUserData(handle, ovtPackCmd(511, leInts(0, 0)))
        val mainLen = waitOvtFrame(frameBuf, meta, 12_000)
        if (mainLen <= 0) throw IllegalStateException("OVT 主码流首帧超时")
        val w = meta[0]
        val h = meta[1]
        if (w <= 0 || h <= 0) throw IllegalStateException("OVT 首帧尺寸非法 ${w}x$h")
        DiagLog.i(TAG, "[乔安] OVT 主码流首帧：len=$mainLen ${w}x$h，启动 H264 编码")
        ovtEncW = w
        ovtEncH = h
        ovtAudioReady = false
        // 尽早启动音频线程：首个音频帧到达后才开启 PMT 音频轨，保证编码器产出首个关键帧时
        // 若存在音频则首 PMT 同时含 H.264+AAC；若无音频则纯视频起播不阻塞
        if (audioHookReady) {
            startThread("qiaoan-ovt-audio") { ovtAudioLoop() }
            DiagLog.i(TAG, "[乔安] OVT 音频线程已启动（收到首个 ADTS 帧后才挂音频轨）")
        } else {
            DiagLog.w(TAG, "[乔安] OVT 音频 hook 未就绪，降级为纯视频播放")
        }
        val enc = I420H264Encoder(w, h, muxer)
        enc.onFrame = { data, ts, key -> recorder.onVideoFrame(data, ts, key) }
        ovtEncoder = enc
        enc.encode(frameBuf, w, h, elapsedMs())
        val port = server.start()
        val url = "http://127.0.0.1:$port/live.ts"
        DiagLog.i(TAG, "[乔安] OVT 本地地址=$url")
        startThread("qiaoan-ovt") { ovtReadLoop(frameBuf, meta) }
        return url
    }

    /** OVT 音频线程：从 native hook 队列取 PT=100 RTP 包，按 seq 排序去重后提取 ADTS 写 TS。 */
    private fun ovtAudioLoop() {
        val buf = ByteArray(2048)
        val pend = HashMap<Int, ByteArray>()
        var nextSeq: Int? = null
        var lastFlush = System.currentTimeMillis()
        var lastStat = System.currentTimeMillis()
        var loggedFormat = false
        val counters = LongArray(6)
        try {
            while (!stopped) {
                val n = QiaoanNative.ovtReadAudioRtp(buf)
                val now = System.currentTimeMillis()
                if (n <= 0) {
                    // 乱序窗口超时：放弃丢失空洞，从最小暂存 seq 继续
                    if (pend.isNotEmpty() && now - lastFlush > 300) {
                        val nxt = pend.keys.minOrNull()
                        if (nxt != null) {
                            nextSeq = nxt
                            lastFlush = now
                        }
                    }
                    if (now - lastStat >= 5000) {
                        lastStat = now
                        QiaoanNative.ovtAudioHookCounters(counters)
                        DiagLog.i(
                            TAG,
                            "[乔安] OVT 音频状态：RTP包=$ovtAudioPackets 输出=$ovtAudioFrames " +
                                "hook[unprotect=${counters[0]} pt100=${counters[1]} 入队=${counters[2]} 丢弃=${counters[3]} " +
                                "首非100PT=${counters[4] - 1} 自动ADTS=${counters[5]}]",
                        )
                    }
                    try {
                        Thread.sleep(5)
                    } catch (e: InterruptedException) {
                        break
                    }
                    continue
                }
                if (n < 12) continue
                ovtAudioPackets++
                val seq = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
                var idx = findOvtAdtsSync(buf, n, 12, 0xF1)
                if (idx < 0) idx = findOvtAdtsSync(buf, n, 12, 0xF9)
                if (idx < 0 || idx + 7 > n) continue
                val flen = ((buf[idx + 3].toInt() and 0x03) shl 11) or
                    ((buf[idx + 4].toInt() and 0xFF) shl 3) or
                    ((buf[idx + 5].toInt() and 0xE0) shr 5)
                if (flen < 7 || flen > n - idx) continue
                val frame = buf.copyOfRange(idx, idx + flen)
                if (!ovtAudioReady) {
                    // 首个真实 ADTS 帧到达才向 TS 声明音频轨（PMT 此时起含音频）
                    muxer.enableAudio(true)
                    ovtAudioReady = true
                    DiagLog.i(TAG, "[乔安] OVT 音频首帧到达，启用 TS 音频轨（ADTS ${frame.size}B）")
                }
                if (!loggedFormat) {
                    loggedFormat = true
                    val b2 = frame[2].toInt() and 0xFF
                    val freqIdx = (b2 shr 2) and 0x0F
                    val sr = adtsSampleRate(freqIdx)
                    val chan = ((b2 and 0x01) shl 2) or ((frame[3].toInt() and 0xC0) shr 6)
                    ovtAudioTicks = (1024L * 90000L) / sr.coerceAtLeast(8000)
                    DiagLog.i(
                        TAG,
                        "[乔安] OVT 音频首帧：ADTS ${frame.size}B 采样率=${sr}Hz 声道=$chan 每帧tick=$ovtAudioTicks",
                    )
                }
                val curNext = nextSeq
                if (curNext != null && seqLess(seq, curNext)) continue
                if (pend.containsKey(seq)) continue
                pend[seq] = frame
                if (nextSeq == null) nextSeq = seq
                while (true) {
                    val ns = nextSeq ?: break
                    val f = pend.remove(ns) ?: break
                    emitOvtAudio(f)
                    nextSeq = (ns + 1) and 0xFFFF
                    lastFlush = System.currentTimeMillis()
                }
                if (pend.size > 64 || (pend.isNotEmpty() && System.currentTimeMillis() - lastFlush > 300)) {
                    val nxt = pend.keys.minOrNull()
                    if (nxt != null) {
                        nextSeq = nxt
                        lastFlush = System.currentTimeMillis()
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopped) DiagLog.e(TAG, "[乔安] OVT 音频线程异常：${e.message}", e)
        } finally {
            DiagLog.i(TAG, "[乔安] OVT 音频线程结束：RTP包=$ovtAudioPackets 输出帧=$ovtAudioFrames")
        }
    }

    /** 把一帧 ADTS AAC 写入 TS 复用器（按实际采样率步长推进 PTS）。 */
    private fun emitOvtAudio(frame: ByteArray) {
        if (!muxer.isStarted) return
        if (ovtAudioBase == null) ovtAudioBase = elapsedMs()
        muxer.writeAudioAdts(ovtAudioBase!!, ovtAudioIdx, frame, ovtAudioTicks)
        recorder.onAudioAdts(ovtAudioBase!! + ovtAudioIdx * (ovtAudioTicks / 90L), frame, ovtAudioTicks)
        ovtAudioIdx++
        ovtAudioFrames++
        if (ovtAudioFrames == 1 || ovtAudioFrames % 200 == 0) {
            DiagLog.i(TAG, "[乔安] OVT 音频输出中：frames=$ovtAudioFrames RTP包=$ovtAudioPackets 帧长=${frame.size}B")
        }
    }

    /** 等待一帧 OVT I420 数据（返回帧长，超时返回 -1）。 */
    private fun waitOvtFrame(out: ByteArray, meta: IntArray, timeoutMs: Long): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !stopped) {
            val n = QiaoanNative.ovtRecvFrame(out, meta)
            if (n > 0) return n
        }
        return -1
    }

    /** OVT 取帧循环：分辨率变化重建编码器，持续把 I420 编成 H.264 写 TS。 */
    private fun ovtReadLoop(out: ByteArray, meta: IntArray) {
        var lastFrame = System.currentTimeMillis()
        var loggedFirst = true
        try {
            while (!stopped) {
                val n = QiaoanNative.ovtRecvFrame(out, meta)
                if (n <= 0) {
                    if (System.currentTimeMillis() - lastFrame > 15_000) {
                        throw IllegalStateException("OVT 15 秒无视频帧")
                    }
                    continue
                }
                lastFrame = System.currentTimeMillis()
                val w = meta[0]
                val h = meta[1]
                if (w <= 0 || h <= 0) continue
                if (w != ovtEncW || h != ovtEncH) {
                    DiagLog.i(TAG, "[乔安] OVT 分辨率变化：${ovtEncW}x$ovtEncH → ${w}x$h，重建编码器")
                    runCatching { ovtEncoder?.stop() }
                    ovtEncoder = null
                    ovtEncW = w
                    ovtEncH = h
                    ovtEncoder = I420H264Encoder(w, h, muxer).also { e ->
                        e.onFrame = { data, ts, key -> recorder.onVideoFrame(data, ts, key) }
                    }
                }
                ovtEncoder?.encode(out, w, h, elapsedMs())
                if (loggedFirst && n > 0) {
                    loggedFirst = false
                    DiagLog.i(TAG, "[乔安] OVT 开始持续编码 ${w}x$h")
                }
            }
        } catch (e: Exception) {
            if (!stopped) DiagLog.e(TAG, "[乔安] OVT 收帧线程异常：${e.message}", e)
        } finally {
            buffer.close()
        }
    }

    /** 当前会话是否对应指定设备（管理器转发对讲前校验）。 */
    fun matches(deviceId: String): Boolean = device.deviceId == deviceId

    /** 开始云对讲：按取流形态分 TUTK（自采麦克风 8k A-law 上行）与 OVT（SDK 麦克风上行）。 */
    fun startTalk(onEvent: (Boolean, String) -> Unit, onLevel: (Float) -> Unit): Boolean {
        /** 启动乔安对讲（异步握手，状态经 onEvent 通知）
         *
         * :param onEvent: 对讲状态回调（true=已开始，false=失败/结束）
         * :param onLevel: 麦克风电平回调（0~1）
         * :return: 是否受理
         */
        if (stopped) {
            onEvent(false, "直播会话已结束")
            return false
        }
        if (talkActive || talkThread?.isAlive == true) {
            onEvent(false, "对讲已在进行中")
            return false
        }
        return if (ovtHandle >= 0) {
            startOvtTalk(onEvent)
        } else {
            startTutkTalk(onEvent, onLevel)
        }
    }

    // TUTK 老款对讲：848 起流 + 麦克风 20ms/160B A-law avSendAudioData 上行
    private fun startTutkTalk(onEvent: (Boolean, String) -> Unit, onLevel: (Float) -> Unit): Boolean {
        /** 启动 TUTK 对讲上行线程
         *
         * :param onEvent: 状态回调
         * :param onLevel: 麦克风电平回调
         * :return: 是否受理
         */
        val ai = ais[0] ?: ais.values.firstOrNull()
        if (ai == null) {
            onEvent(false, "TUTK 通道未打开，无法对讲")
            return false
        }
        val queue = LinkedBlockingQueue<ByteArray>(16)
        val stop = AtomicBoolean(false)
        val mic = TalkMic(
            context = context,
            frameSamples = 160,
            gain = 1f,
            onFrame = { frame -> queue.poll(); queue.offer(frame) },
            onLevel = onLevel,
            onError = { msg -> onEvent(false, msg) },
        )
        try {
            mic.start()
        } catch (e: Exception) {
            onEvent(false, e.message ?: "麦克风打开失败")
            return false
        }
        talkMic = mic
        talkStop = stop
        talkActive = true
        val t = Thread({
            var started = false
            try {
                // 开讲冷却 1.5s：上次停讲后引擎未收尾时直接重开可能死等
                val gap = System.currentTimeMillis() - lastTalkStopAt
                if (lastTalkStopAt > 0 && gap in 1 until 1500) Thread.sleep(1500 - gap)
                val ret = QiaoanNative.tutkSendIoctrl(ai, 848, leInts(ai, 0))
                DiagLog.i(TAG, "[乔安] TUTK SPEAKER_START(848) ai=$ai ret=$ret")
                if (ret < 0) {
                    onEvent(false, "对讲开启失败（848 ret=$ret）")
                    return@Thread
                }
                if (stop.get() || stopped) return@Thread
                started = true
                DiagLog.i(TAG, "[乔安] TUTK 对讲已开始：麦克风 20ms/160B A-law 上行")
                onEvent(true, "")
                var frameNo = 0
                var lastKa = System.currentTimeMillis()
                var lastWarn = 0L
                while (!stop.get() && !stopped) {
                    val now = System.currentTimeMillis()
                    if (now - lastKa >= 8000) {
                        lastKa = now
                        QiaoanNative.tutkSendIoctrl(ai, 848, leInts(ai, 0))
                    }
                    val frame = queue.poll(20, TimeUnit.MILLISECONDS) ?: continue
                    val r = QiaoanNative.tutkSendAudio(ai, frame, frameNo and 0xFFFF, System.currentTimeMillis())
                    frameNo++
                    if (r < 0 && r != -20006) {
                        if (now - lastWarn > 2000) {
                            lastWarn = now
                            DiagLog.w(TAG, "[乔安] TUTK 对讲上行返回 ret=$r")
                        }
                        Thread.sleep(10)
                    }
                }
            } catch (e: InterruptedException) {
                // 停止流程打断
            } catch (e: Exception) {
                if (!stopped && !stop.get()) {
                    DiagLog.w(TAG, "[乔安] TUTK 对讲异常：${e.message}")
                    onEvent(false, "对讲异常：${e.message ?: "未知错误"}")
                }
            } finally {
                talkActive = false
                runCatching { mic.stop() }
                talkMic = null
                if (talkStop === stop) talkStop = null
                if (started) {
                    val r = runCatching { QiaoanNative.tutkSendIoctrl(ai, 849, leInts(ai, 0)) }.getOrDefault(-1)
                    DiagLog.i(TAG, "[乔安] TUTK SPEAKER_STOP(849) ai=$ai ret=$r")
                }
                lastTalkStopAt = System.currentTimeMillis()
                onEvent(false, "")
            }
        }, "qiaoan-tutk-talk").apply {
            isDaemon = true
            start()
        }
        talkThread = t
        return true
    }

    // 对讲线程可中断等待（每 50ms 检查停止位，避免停止后仍操作已释放的 SDK 句柄）
    private fun sleepTalk(stop: AtomicBoolean, ms: Long): Boolean {
        /** 分段休眠并在停止时尽快返回
         *
         * :param stop: 对讲停止标志
         * :param ms: 等待毫秒
         * :return: 正常等待完成且未停止返回 true
         */
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (stop.get() || stopped) return false
            val left = end - System.currentTimeMillis()
            try {
                Thread.sleep(minOf(50L, left.coerceAtLeast(1L)))
            } catch (e: InterruptedException) {
                return false
            }
        }
        return !stop.get() && !stopped
    }

    // OVT 新款对讲：848 + EnableMicrophone(1)；SDK 引擎采集上行，848 每 8s 保活
    private fun startOvtTalk(onEvent: (Boolean, String) -> Unit): Boolean {
        /** 启动 OVT 对讲控制线程
         *
         * :param onEvent: 状态回调
         * :return: 是否受理
         */
        val h = ovtHandle
        if (h < 0) {
            onEvent(false, "OVT 会话未就绪")
            return false
        }
        val stop = AtomicBoolean(false)
        val kaStop = AtomicBoolean(false)
        talkStop = stop
        talkKeepaliveStop = kaStop
        talkActive = true
        val t = Thread({
            var started = false
            try {
                val gap = System.currentTimeMillis() - lastTalkStopAt
                if (lastTalkStopAt > 0 && gap in 1 until 1500) {
                    if (!sleepTalk(stop, 1500 - gap)) return@Thread
                }
                val r1 = QiaoanNative.ovtSendUserData(h, ovtPackCmd(848, ByteArray(0)))
                val r2 = QiaoanNative.ovtEnableMic(h, true)
                DiagLog.i(TAG, "[乔安] OVT 对讲开讲：848 ret=$r1 EnableMicrophone(1) ret=$r2")
                if (r1 < 0 || r2 != 0) {
                    onEvent(false, "对讲开启失败（848=$r1，麦克风=$r2）")
                    return@Thread
                }
                if (stop.get() || stopped) {
                    runCatching { QiaoanNative.ovtEnableMic(h, false) }
                    runCatching { QiaoanNative.ovtSendUserData(h, ovtPackCmd(849, ByteArray(0))) }
                    return@Thread
                }
                started = true
                onEvent(true, "")
                // 848 保活线程：设备对讲会话约 10s 超时，每 8s 重发防停播
                Thread({
                    while (!stopped && !kaStop.get()) {
                        var waited = 0L
                        while (waited < 8000L && !stopped && !kaStop.get()) {
                            try {
                                Thread.sleep(100)
                            } catch (e: InterruptedException) {
                                return@Thread
                            }
                            waited += 100L
                        }
                        if (kaStop.get() || stopped) break
                        val r = QiaoanNative.ovtSendUserData(h, ovtPackCmd(848, ByteArray(0)))
                        if (r < 0) DiagLog.w(TAG, "[乔安] OVT 848 保活重发 ret=$r")
                    }
                }, "qiaoan-ovt-talk-ka").apply {
                    isDaemon = true
                    start()
                }
                // 补发 EnableSpeaker：SDK 开关麦克风时会联动把下行输出置 0，保持现场声照常播放
                if (sleepTalk(stop, 1500)) QiaoanNative.ovtEnableSpeaker(h, true)
                if (sleepTalk(stop, 2500)) QiaoanNative.ovtEnableSpeaker(h, true)
                while (!stop.get() && !stopped) {
                    if (!sleepTalk(stop, 100)) break
                }
            } catch (e: Exception) {
                if (!stopped && !stop.get()) {
                    DiagLog.w(TAG, "[乔安] OVT 对讲异常：${e.message}")
                    onEvent(false, "对讲异常：${e.message ?: "未知错误"}")
                }
            } finally {
                kaStop.set(true)
                talkActive = false
                if (talkStop === stop) talkStop = null
                if (talkKeepaliveStop === kaStop) talkKeepaliveStop = null
                if (started) {
                    val rm = runCatching { QiaoanNative.ovtEnableMic(h, false) }.getOrDefault(-1)
                    val rc = runCatching { QiaoanNative.ovtSendUserData(h, ovtPackCmd(849, ByteArray(0))) }.getOrDefault(-1)
                    DiagLog.i(TAG, "[乔安] OVT 对讲停讲：EnableMicrophone(0) ret=$rm 849 ret=$rc")
                    // 会话仍在且未立即退出时补发 EnableSpeaker 恢复下行（会话销毁中则跳过，避免操作已释放句柄）
                    if (!stopped) {
                        runCatching {
                            Thread.sleep(1000)
                            if (!stopped) QiaoanNative.ovtEnableSpeaker(h, true)
                        }
                    }
                }
                lastTalkStopAt = System.currentTimeMillis()
                onEvent(false, "")
            }
        }, "qiaoan-ovt-talk").apply {
            isDaemon = true
            start()
        }
        talkThread = t
        return true
    }

    // 结束对讲（置停止位并等待收尾握手）
    fun stopTalk() {
        /** 请求结束乔安对讲并等待线程收尾
         *
         * :return: 无
         */
        talkKeepaliveStop?.set(true)
        talkStop?.set(true)
        val t = talkThread
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.join(2500) }
        }
        if (talkThread !== Thread.currentThread()) {
            talkThread = null
        }
    }

    /** 判断会话是否已被取消/停止（供管理器在阻塞启动返回后校验）。 */
    // 发送乔安云台方向命令（0x11001，TUTK/OVT 同码同构；payload=[control,1,0,0]）
    fun sendPtz(h: Int, v: Int): Boolean {
        /** 发送乔安 0x11001 云台控制命令
         *
         * :param h: 水平速度（正右负左，界面固定 ±5）
         * :param v: 垂直速度（正上负下，界面固定 ±5）
         * :return: 是否已受理（会话未就绪返回 false）
         */
        if (stopped) return false
        val control = when {
            h == 0 && v == 0 -> 0
            kotlin.math.abs(h) >= kotlin.math.abs(v) -> if (h > 0) 3 else 6
            else -> if (v > 0) 2 else 1
        }
        val payload = byteArrayOf(control.toByte(), 1, 0, 0)
        // OVT 与 TUTK 用各自句柄发送；OVT 单镜头/球机恒走 handle，TUTK 双镜头云台恒发球机 ch0
        val handle = ovtHandle
        if (handle >= 0) {
            val ret = runCatching {
                QiaoanNative.ovtSendUserData(handle, ovtPackCmd(0x11001, payload))
            }.getOrDefault(-1)
            DiagLog.i(TAG, "[乔安] OVT 云台命令 0x11001 control=$control ret=$ret")
            return ret >= 0
        }
        val ai = ais[0] ?: return false
        val ret = runCatching {
            QiaoanNative.tutkSendIoctrl(ai, 0x11001, payload)
        }.getOrDefault(-1)
        DiagLog.i(TAG, "[乔安] TUTK 云台命令 0x11001 control=$control ai=$ai ret=$ret")
        return ret >= 0
    }

    fun isStopped(): Boolean = stopped

    /** 开始录像：帧级旁路写独立 TS 文件（补参数集，不与直播缓冲竞争）。 */
    fun startRecord(path: String): Boolean = recorder.start(path)

    /** 结束录像，返回原始 TS 文件路径（未在录像返回 null）。 */
    fun stopRecord(): String? = recorder.stop()

    /** 停止直播会话并释放全部资源（幂等）。 */
    fun stop() {
        if (stopped) return
        stopped = true
        runCatching { recorder.stop() }
        DiagLog.i(TAG, "[乔安] 停止直播会话：${device.name}（${device.deviceId}）")
        runCatching { stopTalk() }
        // TUTK：先停音频 769 再停流 767，然后关通道/会话
        if (ais.isNotEmpty()) {
            for ((ch, ai) in ais) {
                runCatching { QiaoanNative.tutkSendIoctrl(ai, 769, leInts(ai, 0)) }
                runCatching { QiaoanNative.tutkSendIoctrl(ai, 767, leInts(ch, 0)) }
            }
            for ((ch, ai) in ais) {
                runCatching { QiaoanNative.tutkStopChannel(ai, sid, ch) }
            }
        }
        if (sid >= 0) {
            runCatching { QiaoanNative.tutkCloseSession(sid) }
            sid = -1
        }
        ais.clear()
        // OVT：停流 769/767 → StopP2P → Terminate/Cleanup
        if (ovtHandle >= 0) {
            val hnd = ovtHandle
            ovtHandle = -1
            runCatching { QiaoanNative.ovtSendUserData(hnd, ovtPackCmd(769, leInts(0, 0))) }
            runCatching { QiaoanNative.ovtSendUserData(hnd, ovtPackCmd(767, leInts(0, 0))) }
            runCatching { QiaoanNative.ovtStopP2P(hnd) }
            runCatching { QiaoanNative.ovtTerminate() }
        }
        synchronized(threads) {
            threads.forEach { runCatching { it.interrupt() } }
            threads.clear()
        }
        runCatching { ovtEncoder?.stop() }
        ovtEncoder = null
        buffer.close()
        runCatching { server.stop() }
        DiagLog.i(TAG, "[乔安] 会话已停止（TUTK 视频=$tutkVideoFrames 音频=$tutkAudioFrames）")
    }
}

/** 乔安直播会话管理器（同一时刻只保留一路）。 */
object QiaoanLiveManager {

    private val lock = Any()
    // 串行化 start/stop 全生命周期：避免旧会话的 ovtTerminate 与新会话的 RtcForappInitiate
    // 并发执行触发 OVT 原生 SIGABRT（v0.3.063 横竖屏快速进出时复现的崩溃根因）
    private val lifecycleLock = Any()
    private var session: QiaoanLiveSession? = null

    /** 启动某设备的乔安直播会话并返回本地 TS URL。 */
    fun start(context: Context, device: AggDevice): String {
        synchronized(lifecycleLock) {
            val s = QiaoanLiveSession(context.applicationContext, device)
            val old: QiaoanLiveSession?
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
    }

    /** 开始当前乔安会话的云对讲（仅当会话对应指定设备）。 */
    fun startTalk(
        device: AggDevice,
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        /** 将启动对讲请求转发给当前直播会话
         *
         * :param device: 当前播放设备
         * :param onEvent: 对讲状态回调
         * :param onLevel: 麦克风电平回调
         * :return: 是否受理
         */
        val s = synchronized(lock) { session }
        if (s == null || !s.matches(device.deviceId)) {
            onEvent(false, "直播会话未就绪")
            return false
        }
        return s.startTalk(onEvent, onLevel)
    }

    // 结束当前乔安会话的对讲
    fun stopTalk() {
        /** 停止当前直播会话的云对讲
         *
         * :return: 无
         */
        synchronized(lock) { session }?.stopTalk()
    }

    /** 发送当前乔安会话的云台方向命令（仅当会话对应指定设备）。 */
    fun sendPtz(deviceId: String, h: Int, v: Int): Boolean {
        val s = synchronized(lock) { session } ?: return false
        if (!s.matches(deviceId)) return false
        return s.sendPtz(h, v)
    }

    /** 开始当前乔安直播会话录像（把本地 TS 字节旁路写入文件）。 */
    fun startRecord(path: String): Boolean {
        val s = synchronized(lock) { session } ?: return false
        return s.startRecord(path)
    }

    /** 结束当前乔安直播会话录像，返回原始 TS 文件路径。 */
    fun stopRecord(): String? {
        val s = synchronized(lock) { session } ?: return null
        return s.stopRecord()
    }

    /** 停止当前乔安直播会话。 */
    fun stop() {
        synchronized(lifecycleLock) {
            val s = synchronized(lock) {
                val cur = session
                session = null
                cur
            }
            runCatching { s?.stop() }
        }
    }
}
