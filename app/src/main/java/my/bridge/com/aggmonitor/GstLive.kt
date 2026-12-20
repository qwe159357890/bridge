package my.bridge.com.aggmonitor

import android.content.Context
import android.media.AudioFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import my.bridge.com.core.common.DiagLog
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket

private const val TAG = "聚合监控[GST]"

/** 线程安全字节流缓冲：TS 复用器写入，本地 HTTP 服务读取（单播放器场景）。 */
class GstStreamBuffer {

    private val lock = Object()
    private val queue = ArrayDeque<ByteArray>()
    @Volatile
    private var closed = false

    /** 录像旁路输出流（带 256KB 缓冲，避免磁盘写入阻塞直播缓冲锁；同一时刻仅一路录像）。 */
    private var recOut: java.io.BufferedOutputStream? = null

    /** 当前录像文件路径（startRecording 记录，stopRecording 返回）。 */
    private var recPath: String? = null

    /** 追加一段 TS 字节并唤醒等待读取的 HTTP 线程；录像中同时旁路写入文件。 */
    fun add(data: ByteArray) {
        if (data.isEmpty()) return
        synchronized(lock) {
            if (closed) return
            queue.addLast(data)
            recOut?.let { os -> runCatching { os.write(data) } }
            lock.notifyAll()
        }
    }

    /**
     * 开始录像：把后续 TS 字节旁路写入指定文件。
     *
     * @param path 输出文件路径（.ts）
     * @return 是否成功开始录像
     */
    fun startRecording(path: String): Boolean {
        synchronized(lock) {
            if (closed || recOut != null) return false
            val os = try {
                java.io.BufferedOutputStream(java.io.FileOutputStream(path), 256 * 1024)
            } catch (e: Exception) {
                return false
            }
            recOut = os
            recPath = path
            return true
        }
    }

    /**
     * 结束录像：关闭旁路文件并返回文件路径。
     *
     * @return 原始录像文件路径；未在录像返回 null
     */
    fun stopRecording(): String? {
        var os: java.io.BufferedOutputStream? = null
        var path: String? = null
        synchronized(lock) {
            os = recOut
            path = recPath
            recOut = null
            recPath = null
        }
        if (path == null) return null
        runCatching { os?.flush() }
        runCatching { os?.close() }
        return path
    }

    /** 读取一段可用数据（阻塞最多 timeoutMs；关闭且无数据返回 null）。 */
    fun read(timeoutMs: Long): ByteArray? {
        synchronized(lock) {
            if (queue.isEmpty() && !closed) {
                runCatching { lock.wait(timeoutMs) }
            }
            if (queue.isNotEmpty()) return queue.removeFirst()
            return null
        }
    }

    /** 判断缓冲是否已关闭。 */
    fun isClosed(): Boolean = closed

    /** 关闭缓冲：唤醒所有等待线程，并收尾未关闭的录像旁路文件。 */
    fun close() {
        var os: java.io.BufferedOutputStream? = null
        synchronized(lock) {
            closed = true
            queue.clear()
            os = recOut
            recOut = null
            recPath = null
            lock.notifyAll()
        }
        runCatching { os?.flush() }
        runCatching { os?.close() }
    }
}

/**
 * 本地 MPEG-TS HTTP 服务（仅监听 127.0.0.1 随机端口）。
 *
 * ExoPlayer 通过 http://127.0.0.1:<port>/live.ts 拉取实时 TS 流，
 * 等价于参考项目 gst_live_vlc.start_http_server。
 */
class GstLocalTsServer(private val buffer: GstStreamBuffer) {

    private var serverSocket: ServerSocket? = null
    @Volatile
    private var stopped = false
    private var acceptThread: Thread? = null

    /** 启动服务并返回实际监听端口。 */
    fun start(): Int {
        val ss = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        val port = ss.localPort
        acceptThread = Thread({
            while (!stopped) {
                try {
                    val client = ss.accept()
                    Thread({ handleClient(client) }, "gst-ts-client").apply {
                        isDaemon = true
                        start()
                    }
                } catch (e: Exception) {
                    if (!stopped) DiagLog.w(TAG, "[GST] 本地 TS 服务 accept 异常：${e.message}")
                }
            }
        }, "gst-ts-accept").apply {
            isDaemon = true
            start()
        }
        DiagLog.i(TAG, "[GST] 本地 TS HTTP 服务已启动：127.0.0.1:$port")
        return port
    }

    /** 处理单个播放器连接：读取 HTTP 请求头后持续下发 TS 字节。 */
    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 3000
            val input = socket.getInputStream()
            val out = socket.getOutputStream()
            val header = StringBuilder()
            var last4 = 0
            while (header.length < 8192) {
                val b = input.read()
                if (b < 0) break
                header.append(b.toChar())
                last4 = (last4 shl 8) or (b and 0xFF)
                if (last4 == 0x0D0A0D0A) break
            }
            val firstLine = header.lineSequence().firstOrNull().orEmpty().trim()
            DiagLog.i(TAG, "[GST] 播放器接入请求：$firstLine")
            socket.soTimeout = 0
            out.write(
                ("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\n" +
                    "Cache-Control: no-cache\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
            )
            out.flush()
            while (!stopped) {
                val chunk = buffer.read(1000)
                if (chunk != null && chunk.isNotEmpty()) {
                    out.write(chunk)
                    out.flush()
                } else if (buffer.isClosed()) {
                    break
                }
            }
            DiagLog.i(TAG, "[GST] 播放器连接结束")
        } catch (e: Exception) {
            DiagLog.i(TAG, "[GST] 播放器连接断开：${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    /** 停止服务并释放监听端口。 */
    fun stop() {
        stopped = true
        runCatching { serverSocket?.close() }
        serverSocket = null
    }
}

/**
 * 轻量 MPEG-TS 复用器（逐行移植参考项目 gst_live_vlc.TsMuxer）。
 *
 * 视频 PTS = TS_OFFSET + (f6 - 首个关键帧 f6) * 90；
 * 音频 PTS = 音频首帧 PTS + (AAC 帧序号 - 1) * 11520（1024 样本 @8kHz = 128ms，含编码前置延迟补偿）；
 * PAT/PMT 每 0.5 秒重复下发，保证后接入播放器及时拿到节目表。
 */
class GstTsMuxer(
    private val buffer: GstStreamBuffer?,
    private val videoH264: Boolean = false,
    private val sink: ((ByteArray) -> Unit)? = null,
) {

    /** 输出一段复用后的 TS 字节（本地直播进缓冲；事件录像写文件）。 */
    private fun emit(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        if (sink != null) {
            sink.invoke(bytes)
        } else {
            buffer?.add(bytes)
        }
    }

    @Volatile
    var audioEnabled: Boolean = true

    /** 动态开关音频轨：已开始复用后若状态变化则立即强制重发 PAT/PMT。 */
    fun enableAudio(on: Boolean) {
        synchronized(lock) {
            if (audioEnabled == on) return
            audioEnabled = on
            if (started) emitPsiLocked(true)
        }
    }

    private val lock = Any()
    private val ccMap = mutableMapOf<Int, Int>()

    @Volatile
    private var started = false

    private var vBaseMs: Long = 0
    private var lastVPts: Long = -1
    private var lastAPts: Long = -1
    private var lastPsiNs: Long = 0

    val isStarted: Boolean get() = started

    /** 90kHz 时间戳 5 字节编码（PES 头）。 */
    private fun ptsBytes(ptsIn: Long): ByteArray {
        val pts = ptsIn and 0x1FFFFFFFFL
        return byteArrayOf(
            (0x21 or (((pts shr 29) and 0x0EL).toInt())).toByte(),
            ((pts shr 22) and 0xFF).toByte(),
            (0x01 or (((pts shr 14) and 0xFEL).toInt())).toByte(),
            ((pts shr 7) and 0xFF).toByte(),
            (0x01 or (((pts shl 1) and 0xFEL).toInt())).toByte(),
        )
    }

    /** PCR 6 字节编码（扩展位固定 0）。 */
    private fun pcrBytes(ptsIn: Long): ByteArray {
        val base = ptsIn and 0x1FFFFFFFFL
        return byteArrayOf(
            ((base shr 25) and 0xFF).toByte(),
            ((base shr 17) and 0xFF).toByte(),
            ((base shr 9) and 0xFF).toByte(),
            ((base shr 1) and 0xFF).toByte(),
            ((((base and 1) shl 7) or 0x7EL).toInt()).toByte(),
            0x00,
        )
    }

    /** 计算 MPEG-2 CRC32（PAT/PMT 校验）。 */
    private fun mpegCrc32(data: ByteArray): Long {
        var crc = 0xFFFFFFFFL
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF).toLong() shl 24)
            repeat(8) {
                crc = if ((crc and 0x80000000L) != 0L) {
                    ((crc shl 1) xor 0x04C11DB7L) and 0xFFFFFFFFL
                } else {
                    (crc shl 1) and 0xFFFFFFFFL
                }
            }
        }
        return crc
    }

    /** 构造 PAT 段（节目 1 → PMT PID 0x1000）。 */
    private fun patSection(): ByteArray {
        val sec = byteArrayOf(
            0x00, 0xB0.toByte(), 0x0D, 0x00, 0x01, 0xC1.toByte(),
            0x00, 0x00, 0x00, 0x01, 0xF0.toByte(), 0x00,
        )
        val crc = mpegCrc32(sec)
        return sec + byteArrayOf(
            ((crc shr 24) and 0xFF).toByte(),
            ((crc shr 16) and 0xFF).toByte(),
            ((crc shr 8) and 0xFF).toByte(),
            (crc and 0xFF).toByte(),
        )
    }

    /** 构造 PMT 段（HEVC 视频 PID 0x100；音频开关开启时含 AAC 音频 PID 0x101）。 */
    private fun pmtSection(): ByteArray {
        val body = ByteArrayOutputStream()
        // 固定头部：program_number=1 / version / section / PCR_PID=0x100 / program_info_length=0
        body.write(byteArrayOf(0x00, 0x01, 0xC1.toByte(), 0x00, 0x00, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00))
        if (videoH264) {
            // H.264 视频流条目（stream_type=0x1B）
            body.write(byteArrayOf(0x1B, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00))
        } else {
            // HEVC 视频流条目 + HEVC registration descriptor
            body.write(
                byteArrayOf(
                    0x24, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x06, 0x05, 0x04,
                    'H'.code.toByte(), 'E'.code.toByte(), 'V'.code.toByte(), 'C'.code.toByte(),
                )
            )
        }
        if (audioEnabled) {
            // AAC 音频流条目（ADTS）
            body.write(byteArrayOf(0x0F, 0xE1.toByte(), 0x01, 0xF0.toByte(), 0x00))
        }
        val content = body.toByteArray()
        val sectionLength = content.size + 4
        val sec = ByteArrayOutputStream()
        sec.write(0x02)
        sec.write(0xB0 or ((sectionLength shr 8) and 0x0F))
        sec.write(sectionLength and 0xFF)
        sec.write(content)
        val crc = mpegCrc32(sec.toByteArray())
        sec.write(((crc shr 24) and 0xFF).toInt())
        sec.write(((crc shr 16) and 0xFF).toInt())
        sec.write(((crc shr 8) and 0xFF).toInt())
        sec.write((crc and 0xFF).toInt())
        return sec.toByteArray()
    }

    /** 构造单个 188 字节 TS 包，返回 (包字节, 消费载荷长度)。 */
    private fun buildPacket(
        pid: Int,
        pusi: Int,
        cc: Int,
        payload: ByteArray,
        offset: Int,
        len: Int,
        pcrPts: Long?,
        rai: Boolean,
    ): Pair<ByteArray, Int> {
        val pidHi = (pusi shl 6) or ((pid shr 8) and 0x1F)
        val pidLo = pid and 0xFF
        if (pcrPts == null && len >= 184) {
            val pkt = ByteArray(188)
            pkt[0] = 0x47
            pkt[1] = pidHi.toByte()
            pkt[2] = pidLo.toByte()
            pkt[3] = (0x10 or cc).toByte()
            System.arraycopy(payload, offset, pkt, 4, 184)
            return pkt to 184
        }
        val out = ByteArrayOutputStream()
        out.write(0x47)
        out.write(pidHi)
        out.write(pidLo)
        if (pcrPts != null) {
            val space = 176
            val chunk = minOf(len, space)
            val extra = space - chunk
            val afLen = 7 + extra
            out.write(0x30 or cc)
            out.write(afLen)
            out.write(0x10 or (if (rai) 0x40 else 0))
            out.write(pcrBytes(pcrPts))
            repeat(extra) { out.write(0xFF) }
            out.write(payload, offset, chunk)
            return out.toByteArray() to chunk
        }
        val afLen = 183 - len
        out.write(0x30 or cc)
        out.write(afLen)
        if (afLen >= 1) {
            out.write(0x00)
            repeat(afLen - 1) { out.write(0xFF) }
        }
        out.write(payload, offset, len)
        return out.toByteArray() to len
    }

    /** 把完整 PES 切成若干 TS 包写入缓冲。 */
    private fun writePesLocked(pid: Int, pes: ByteArray, pcrPts: Long?, rai: Boolean) {
        val out = ByteArrayOutputStream()
        var cc = ccMap[pid] ?: 0
        var off = 0
        var first = true
        val total = pes.size
        while (off < total) {
            val (pkt, used) = buildPacket(
                pid,
                if (first) 1 else 0,
                cc,
                pes,
                off,
                total - off,
                if (first) pcrPts else null,
                rai,
            )
            out.write(pkt)
            off += used
            first = false
            cc = (cc + 1) and 0x0F
            if (used <= 0) break
        }
        ccMap[pid] = cc
        emit(out.toByteArray())
    }

    /** 按间隔发送 PAT/PMT（force=true 立即发送）。 */
    private fun emitPsiLocked(force: Boolean) {
        val now = System.nanoTime()
        if (!force && now - lastPsiNs < 500_000_000L) return
        lastPsiNs = now
        val out = ByteArrayOutputStream()
        val tables = listOf(0x0000 to patSection(), 0x1000 to pmtSection())
        for ((pid, sec) in tables) {
            val cc = ccMap[pid] ?: 0
            val pkt = ByteArray(188)
            pkt[0] = 0x47
            pkt[1] = (0x40 or ((pid shr 8) and 0x1F)).toByte()
            pkt[2] = (pid and 0xFF).toByte()
            pkt[3] = (0x10 or cc).toByte()
            pkt[4] = 0x00
            System.arraycopy(sec, 0, pkt, 5, minOf(sec.size, 183))
            for (i in 5 + sec.size until 188) pkt[i] = 0xFF.toByte()
            ccMap[pid] = (cc + 1) and 0x0F
            out.write(pkt)
        }
        emit(out.toByteArray())
    }

    /** 按首个关键帧基准把 relay f6 毫秒时间戳换算为输出 90kHz PTS。 */
    private fun ptsOfMs(f6Ms: Long): Long =
        126000L + Math.round((f6Ms - vBaseMs) * 90.0)

    /** 写入一帧 HEVC AnnexB 视频到 TS。 */
    fun writeVideo(payload: ByteArray, f6Ms: Long, isKey: Boolean) {
        synchronized(lock) {
            if (!started) {
                if (!isKey) return
                vBaseMs = f6Ms
                started = true
            }
            var pts = ptsOfMs(f6Ms)
            if (pts <= lastVPts) pts = lastVPts + 1
            lastVPts = pts
            emitPsiLocked(false)
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte(), 0x00, 0x00, 0x80.toByte(), 0x80.toByte(), 0x05))
            out.write(ptsBytes(pts))
            if (videoH264) {
                // H.264 每帧前插入 AUD（类型 9）帮助 ExoPlayer H264Reader 切分访问单元
                out.write(byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x09, 0xF0.toByte()))
            }
            out.write(payload)
            writePesLocked(0x100, out.toByteArray(), pts, isKey)
        }
    }

    /** 写入一帧 ADTS AAC 音频到 TS（index 为 AAC 帧序号，从 0 开始；frameTicks 为每帧 90kHz 时长）。 */
    fun writeAudioAdts(aBaseMs: Long, index: Int, adts: ByteArray, frameTicks: Long = 11520L) {
        synchronized(lock) {
            if (!started || !audioEnabled) return
            var pts = ptsOfMs(aBaseMs) + (index - 1).toLong() * frameTicks
            if (pts <= lastAPts) pts = lastAPts + 1
            lastAPts = pts
            emitPsiLocked(false)
            val pesLen = 8 + adts.size
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0x00, 0x00, 0x01, 0xC0.toByte()))
            out.write((pesLen shr 8) and 0xFF)
            out.write(pesLen and 0xFF)
            out.write(byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x05))
            out.write(ptsBytes(pts))
            out.write(adts)
            writePesLocked(0x101, out.toByteArray(), null, false)
        }
    }
}

/**
 * 音频编码器：relay G.711 A-law → PCM16 → MediaCodec AAC-LC → ADTS → TsMuxer。
 *
 * 对齐参考项目 AudioEncoder（ffmpeg A-law→ADTS AAC 8000Hz mono）的时序：
 * 首帧记录 aBaseMs，编码输出逐帧写 ADTS，PTS 由 TsMuxer 按帧序号计算。
 */
class GstAudioEncoder(private val muxer: GstTsMuxer) {

    /** 每编码出一帧 ADTS 后的旁路回调（录像复用，参数：首帧基准毫秒 / 帧序号 / ADTS 字节）。 */
    var onAdts: ((Long, Int, ByteArray) -> Unit)? = null

    private val queue = LinkedBlockingQueue<Pair<ByteArray, Long>>()
    @Volatile
    private var running = true
    @Volatile
    private var aBaseMs: Long? = null
    private var codec: MediaCodec? = null
    private var thread: Thread? = null
    private var aCount = 0
    private var sampleRate = 8000
    private var channels = 1

    /** 同步初始化并启动编码线程（失败返回 false，调用方降级为纯视频）。 */
    fun start(): Boolean {
        return try {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 8000, 1)
            fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 48000)
            fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096)
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            codec = c
            thread = Thread({ loop(c) }, "gst-aac-encoder").apply {
                isDaemon = true
                start()
            }
            DiagLog.i(TAG, "[GST] 音频编码器已启动（A-law→AAC 8000Hz mono）")
            true
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] 音频编码器启动失败，将降级为纯视频：${e.message}")
            runCatching { codec?.release() }
            codec = null
            false
        }
    }

    /** 送入一帧 A-law 载荷（muxer 已启动后才调用）。 */
    fun feed(payload: ByteArray, f6Ms: Long) {
        if (!running || codec == null) return
        if (aBaseMs == null) aBaseMs = f6Ms
        if (queue.size >= 300) queue.poll()
        queue.offer(payload to f6Ms)
    }

    /** A-law 解码为 PCM16 小端字节（标准 G.711 解码）。 */
    private fun alawToPcm16(payload: ByteArray): ByteArray {
        val out = ByteArray(payload.size * 2)
        var p = 0
        for (b in payload) {
            val a = (b.toInt() and 0xFF) xor 0x55
            var t = (a and 0x0F) shl 4
            val seg = (a and 0x70) shr 4
            when (seg) {
                0 -> t += 8
                1 -> t += 0x108
                else -> {
                    t += 0x108
                    t = t shl (seg - 1)
                }
            }
            val sample = if ((a and 0x80) != 0) t else -t
            out[p++] = (sample and 0xFF).toByte()
            out[p++] = ((sample shr 8) and 0xFF).toByte()
        }
        return out
    }

    /** 组装 ADTS 头（MPEG-4 AAC-LC，动态采样率/声道）。 */
    private fun buildAdts(raw: ByteArray): ByteArray {
        val freqIdx = when (sampleRate) {
            96000 -> 0; 88200 -> 1; 64000 -> 2; 48000 -> 3; 44100 -> 4; 32000 -> 5
            24000 -> 6; 22050 -> 7; 16000 -> 8; 12000 -> 9; 11025 -> 10; 8000 -> 11
            7350 -> 12; else -> 11
        }
        val chanCfg = if (channels > 0) channels else 1
        val frameLen = 7 + raw.size
        val h = ByteArray(7)
        val profile = 1 // AAC LC object type(2) - 1
        h[0] = 0xFF.toByte()
        h[1] = 0xF1.toByte()
        h[2] = ((profile shl 6) or (freqIdx shl 2) or ((chanCfg shr 2) and 1)).toByte()
        h[3] = (((chanCfg and 3) shl 6) or ((frameLen shr 11) and 3)).toByte()
        h[4] = ((frameLen shr 3) and 0xFF).toByte()
        h[5] = (((frameLen and 7) shl 5) or 0x1F).toByte()
        h[6] = 0xFC.toByte()
        return h + raw
    }

    /** 编码线程主循环：取 A-law → 送解码 PCM → 排空 AAC 输出 → 写 TS。 */
    private fun loop(c: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        var inPts = 0L
        try {
            while (running) {
                val item = queue.poll(30, TimeUnit.MILLISECONDS)
                if (item != null) {
                    val pcm = alawToPcm16(item.first)
                    val inIdx = c.dequeueInputBuffer(10000)
                    if (inIdx >= 0) {
                        val ib = c.getInputBuffer(inIdx)
                        if (ib != null) {
                            ib.clear()
                            val n = minOf(ib.capacity(), pcm.size)
                            ib.put(pcm, 0, n)
                            c.queueInputBuffer(inIdx, 0, n, inPts, 0)
                            inPts += item.first.size * 125L // 8kHz 单声道：每个采样 125us
                        }
                    } else {
                        // 输入缓冲暂不可用：放回队列下次再试，避免丢帧
                        queue.offer(item)
                        Thread.sleep(5)
                    }
                }
                while (true) {
                    val outIdx = c.dequeueOutputBuffer(info, 0)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        break
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val of = c.outputFormat
                        sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE, 8000)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1)
                        DiagLog.i(TAG, "[GST] 音频编码输出格式：${sampleRate}Hz ${channels}ch")
                    } else if (outIdx >= 0) {
                        val ob = c.getOutputBuffer(outIdx)
                        val size = info.size
                        if (ob != null && size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            val raw = ByteArray(size)
                            ob.position(info.offset)
                            ob.get(raw, 0, size)
                            val base = aBaseMs
                            if (base != null) {
                                val adts = buildAdts(raw)
                                muxer.writeAudioAdts(base, aCount, adts)
                                onAdts?.invoke(base, aCount, adts)
                                aCount++
                            }
                        }
                        c.releaseOutputBuffer(outIdx, false)
                    } else {
                        break
                    }
                }
            }
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] 音频编码线程异常：${e.message}")
        } finally {
            runCatching { c.stop() }
            runCatching { c.release() }
            DiagLog.i(TAG, "[GST] 音频编码器已停止（累计编码 $aCount 帧）")
        }
    }

    /** 停止编码线程并释放 MediaCodec。 */
    fun stop() {
        if (!running) return
        running = false
        thread?.interrupt()
        runCatching { thread?.join(1500) }
        thread = null
        codec = null
        queue.clear()
    }
}

/**
 * GST-G360-CM 实时直播会话：relay 拉流 → 自研 TS 复用 → 本地 HTTP → ExoPlayer。
 */
class GstLiveSession(private val context: Context, private val device: AggDevice) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer)
    private val recorder = LiveFrameRecorder(videoH264 = false)
    @Volatile
    private var sock: SSLSocket? = null
    @Volatile
    private var stopped = false
    private var encoder: GstAudioEncoder? = null
    private var readThread: Thread? = null

    /** 同步建立 relay 直播连接并启动本地 TS 服务，返回本地播放 URL；失败抛异常。 */
    fun start(): String {
        try {
            val token = GstCloud.getToken(context)
            val cid = GstRelay.localCid
            val relay = GstRelay.pickRelay(token)
            DiagLog.i(
                TAG,
                "[GST] 直播建链：relay=${relay.ip}:${relay.port} channel=${relay.channel} cid=$cid 设备=${device.name}（SN=${device.deviceId}）",
            )
            val s = GstRelay.openLive(token, cid, relay)
            sock = s
            val enc = GstAudioEncoder(muxer)
            enc.onAdts = { base, idx, adts -> recorder.onAudioAdts(base + idx * 128L, adts) }
            if (enc.start()) {
                encoder = enc
                muxer.audioEnabled = true
            } else {
                muxer.audioEnabled = false
            }
            val port = server.start()
            val url = "http://127.0.0.1:$port/live.ts"
            DiagLog.i(TAG, "[GST] 直播本地 TS 地址：$url")
            readThread = Thread({ readLoop(s) }, "gst-live-reader").apply {
                isDaemon = true
                start()
            }
            return url
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    /** 持续读取 relay MediaPackage：视频写 TS，音频送 AAC 编码器；15s 心跳，8s 无数据判中断。 */
    private fun readLoop(s: SSLSocket) {
        var lastPing = System.currentTimeMillis()
        var lastData = lastPing
        var lastF6V: Long? = null
        var lastF6A: Long? = null
        var vn = 0
        var an = 0
        var lastLogVn = 0
        try {
            while (!stopped) {
                val body = GstRelay.readFrame(s, 1000)
                val now = System.currentTimeMillis()
                if (now - lastPing >= 15000) {
                    runCatching { GstRelay.send(s, GstRelay.buildPingFrame()) }
                    lastPing = now
                }
                if (stopped) break
                if (body == null) {
                    if (now - lastData > 8000) throw IllegalStateException("设备直播流中断（长时间无数据）")
                    continue
                }
                val mp = GstRelay.extractMediaPackage(body) ?: continue
                val payload = mp.payload
                if (mp.type == 2 && payload.isNotEmpty()) {
                    lastData = now
                    val isKey = mp.f3 == 1 && mp.f11 == 1
                    val f6 = mp.f6 ?: ((lastF6V ?: 0L) + 50)
                    lastF6V = f6
                    if (!muxer.isStarted && !isKey) continue
                    muxer.writeVideo(payload, f6, isKey)
                    recorder.onVideoFrame(payload, f6, isKey)
                    vn++
                } else if (mp.type == 1 && payload.isNotEmpty()) {
                    lastData = now
                    val f6 = mp.f6 ?: ((lastF6A ?: 0L) + 40)
                    lastF6A = f6
                    if (muxer.isStarted) {
                        encoder?.feed(payload, f6)
                        an++
                    }
                }
                if (vn > 0 && vn / 200 > lastLogVn / 200) {
                    lastLogVn = vn
                    DiagLog.i(TAG, "[GST] 直播转发中：视频 $vn 帧 / 音频 $an 帧")
                }
            }
        } catch (e: Exception) {
            if (!stopped) {
                DiagLog.e(TAG, "[GST] 直播读流异常：${e.message}", e)
            }
        } finally {
            DiagLog.i(TAG, "[GST] 直播读流结束：视频 $vn 帧 / 音频 $an 帧")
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

    /** 停止直播会话并释放 relay/编码器/本地服务资源（幂等）。 */
    fun stop() {
        if (stopped) return
        stopped = true
        runCatching { recorder.stop() }
        DiagLog.i(TAG, "[GST] 停止直播会话：${device.name}（${device.deviceId}）")
        runCatching { sock?.close() }
        buffer.close()
        runCatching { encoder?.stop() }
        runCatching { server.stop() }
        runCatching { readThread?.interrupt() }
    }
}

/** GST 直播会话管理器（同一时刻只保留一路本地转发会话）。 */
object GstLiveManager {

    private val lock = Any()
    private var session: GstLiveSession? = null

    /** 启动某设备的 GST 直播会话并返回本地 TS URL（会先停掉旧会话）。 */
    fun start(context: Context, device: AggDevice): String {
        val s = GstLiveSession(context.applicationContext, device)
        val old: GstLiveSession?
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

    /** 开始当前 GST 直播会话录像（把本地 TS 字节旁路写入文件）。 */
    fun startRecord(path: String): Boolean {
        val s = synchronized(lock) { session } ?: return false
        return s.startRecord(path)
    }

    /** 结束当前 GST 直播会话录像，返回原始 TS 文件路径。 */
    fun stopRecord(): String? {
        val s = synchronized(lock) { session } ?: return null
        return s.stopRecord()
    }

    /** 停止当前 GST 直播会话。 */
    fun stop() {
        val s = synchronized(lock) {
            val cur = session
            session = null
            cur
        }
        runCatching { s?.stop() }
    }
}
