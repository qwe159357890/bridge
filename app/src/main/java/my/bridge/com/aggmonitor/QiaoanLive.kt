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
                c.queueInputBuffer(inIdx, 0, 0, elapsedMs * 1000, 0)
            } else {
                val ib = c.getInputBuffer(inIdx)
                if (ib != null) {
                    ib.clear()
                    val n = minOf(ib.capacity(), i420.size)
                    ib.put(i420, 0, n)
                    c.queueInputBuffer(inIdx, 0, n, elapsedMs * 1000, 0)
                } else {
                    c.queueInputBuffer(inIdx, 0, 0, elapsedMs * 1000, 0)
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

    private fun elapsedMs(): Long = (System.nanoTime() - sessionStartNs) / 1_000_000L

    /** 同步建立直播会话并返回本地 TS 播放地址。 */
    fun start(): String {
        sessionStartNs = System.nanoTime()
        try {
            QiaoanNative.ensureLoaded()
            val adapter = AggMonitorStore.adapter(AggPlatform.QIAOAN) as? QiaoanAdapter
                ?: throw IllegalStateException("乔安适配器不可用")
            val p = adapter.liveParams(context, device)
            DiagLog.i(
                TAG,
                "[乔安] 开始建立直播会话：${device.name}（uid=${p.uid} 通道=${p.selectedChannel} " +
                    "类型=${if (p.p2pType == 1) "OVT/JaRTC" else "TUTK"}）",
            )
            return if (p.p2pType == 1) startOvt(p) else startTutk(p)
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    // ===================== TUTK 老款 =====================

    /** 启动 TUTK 老款取流（双镜头自动开 ch0+ch1，取选定通道视频 + ch0 音频）。 */
    private fun startTutk(p: QiaoanAdapter.QiaoanLiveParams): String {
        val license = context.assets.open("qiaoan_tutk_license.key")
            .bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        val initRet = QiaoanNative.tutkInit(license)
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
        val channels = if (device.deviceId.contains("#")) listOf(0, 1) else listOf(0)
        for (ch in channels) {
            val ai = QiaoanNative.tutkOpenChannel(sid, ch, "admin", p.pwd)
            if (ai < 0) {
                DiagLog.w(TAG, "[乔安] TUTK 打开 ch$ch 失败 ret=$ai，跳过该通道")
                continue
            }
            ais[ch] = ai
            DiagLog.i(TAG, "[乔安] TUTK ch$ch 已打开 ai=$ai，发送启流命令序列")
            QiaoanNative.tutkSendIoctrl(ai, 66336, leInts(ch, 1))
            Thread.sleep(120)
            QiaoanNative.tutkSendIoctrl(ai, 511, leInts(ch, 0))
            Thread.sleep(120)
            QiaoanNative.tutkSendIoctrl(ai, 768, leInts(ai, 0))
            Thread.sleep(120)
        }
        if (ais.isEmpty()) throw IllegalStateException("TUTK 所有 AV 通道打开失败")
        val selectedCh = if (ais.containsKey(p.selectedChannel)) p.selectedChannel else ais.keys.first()
        muxer.audioEnabled = ais.containsKey(0)
        val port = server.start()
        val url = "http://127.0.0.1:$port/live.ts"
        DiagLog.i(
            TAG,
            "[乔安] TUTK 启流完成：通道=${ais.keys.toList()} 选定=ch$selectedCh 音频=${muxer.audioEnabled} 本地地址=$url",
        )
        for ((ch, ai) in ais) {
            startThread("qiaoan-tutk-v$ch") { tutkVideoLoop(ai, ch, ch == selectedCh) }
            if (ch == 0) startThread("qiaoan-tutk-a$ch") { tutkAudioLoop(ai) }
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

    /** TUTK 视频收帧循环（H.264 AnnexB 直接写 TS）。 */
    private fun tutkVideoLoop(ai: Int, ch: Int, selected: Boolean) {
        val buf = ByteArray(4 * 1024 * 1024)
        var errors = 0
        var firstLogged = false
        while (!stopped) {
            val n = QiaoanNative.tutkRecvFrame(ai, buf)
            if (n > 0) {
                errors = 0
                if (selected) {
                    val data = buf.copyOf(n)
                    val key = isH264KeyFrame(data)
                    if (!firstLogged) {
                        firstLogged = true
                        DiagLog.i(TAG, "[乔安] TUTK 首个视频帧 ch$ch 大小=${n}B key=$key")
                    }
                    tutkVideoFrames++
                    muxer.writeVideo(data, elapsedMs(), key)
                    if (tutkVideoFrames % 200 == 0) {
                        DiagLog.i(TAG, "[乔安] TUTK 收流中：视频帧=$tutkVideoFrames 音频帧=$tutkAudioFrames")
                    }
                }
            } else if (n == -300) {
                try {
                    Thread.sleep(10)
                } catch (e: InterruptedException) {
                    break
                }
            } else if (n == -301) {
                if (!stopped) DiagLog.w(TAG, "[乔安] TUTK ch$ch 连接断开(-301)")
                break
            } else {
                if (errors == 0) DiagLog.w(TAG, "[乔安] TUTK 收帧返回异常 ret=$n（ch$ch，忽略重试）")
                errors++
                try {
                    Thread.sleep(10)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }
    }

    /** TUTK 音频收帧循环（ch0 的 AAC-ADTS 拆帧写 TS）。 */
    private fun tutkAudioLoop(ai: Int) {
        val buf = ByteArray(4096)
        while (!stopped) {
            val n = QiaoanNative.tutkRecvAudio(ai, buf)
            if (n > 0) {
                var off = 0
                while (off + 7 <= n) {
                    if (buf[off] != 0xFF.toByte()) break
                    if ((buf[off + 1].toInt() and 0xF0) != 0xF0) break
                    val flen = ((buf[off + 3].toInt() and 0x03) shl 11) or
                        ((buf[off + 4].toInt() and 0xFF) shl 3) or
                        ((buf[off + 5].toInt() and 0xE0) shr 5)
                    if (flen < 7 || off + flen > n) break
                    val frame = buf.copyOfRange(off, off + flen)
                    if (tutkAudioBase == null) tutkAudioBase = elapsedMs()
                    muxer.writeAudioAdts(tutkAudioBase!!, tutkAudioIdx, frame)
                    tutkAudioIdx++
                    tutkAudioFrames++
                    off += flen
                }
            } else if (n == -300) {
                try {
                    Thread.sleep(10)
                } catch (e: InterruptedException) {
                    break
                }
            } else if (n == -301) {
                break
            } else {
                try {
                    Thread.sleep(10)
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
        val initRet = QiaoanNative.ovtInit(certDir.absolutePath, logDir.absolutePath)
        if (initRet != 0) throw IllegalStateException("OVT 初始化失败 ret=$initRet")
        val handle = QiaoanNative.ovtStartP2P(p.uid, p.pwd)
        if (handle < 0) throw IllegalStateException("OVT StartP2P 失败 ret=$handle")
        ovtHandle = handle
        DiagLog.i(TAG, "[乔安] OVT StartP2P 成功 handle=$handle，等待接收就绪")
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
        QiaoanNative.ovtEnableSpeaker(handle, false)
        QiaoanNative.ovtEnableMic(handle, false)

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
        val enc = I420H264Encoder(w, h, muxer)
        ovtEncoder = enc
        enc.encode(frameBuf, w, h, elapsedMs())
        val port = server.start()
        val url = "http://127.0.0.1:$port/live.ts"
        DiagLog.i(TAG, "[乔安] OVT 本地地址=$url")
        startThread("qiaoan-ovt") { ovtReadLoop(frameBuf, meta) }
        return url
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
                    ovtEncoder = I420H264Encoder(w, h, muxer)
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

    /** 停止直播会话并释放全部资源（幂等）。 */
    fun stop() {
        if (stopped) return
        stopped = true
        DiagLog.i(TAG, "[乔安] 停止直播会话：${device.name}（${device.deviceId}）")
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
    private var session: QiaoanLiveSession? = null

    /** 启动某设备的乔安直播会话并返回本地 TS URL。 */
    fun start(context: Context, device: AggDevice): String {
        synchronized(lock) {
            runCatching { session?.stop() }
            session = null
            val s = QiaoanLiveSession(context.applicationContext, device)
            val url = s.start()
            session = s
            return url
        }
    }

    /** 停止当前乔安直播会话。 */
    fun stop() {
        synchronized(lock) {
            runCatching { session?.stop() }
            session = null
        }
    }
}
