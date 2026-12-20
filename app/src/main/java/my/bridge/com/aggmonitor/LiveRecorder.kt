package my.bridge.com.aggmonitor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import my.bridge.com.core.common.DiagLog

private const val LIVE_RECORD_TAG = "聚合监控[直播录像]"

/**
 * 聚合监控直播录像通用工具（六平台共用）。
 *
 * - 录像先以 MPEG-TS 落盘（各平台本地 TS 复用器旁路写出，或旧款和家亲直录 TS 字节）；
 * - 收尾时尝试用 MediaExtractor + MediaMuxer 无损重封装为 MP4；失败保留 TS 文件；
 * - 若文件是 FLV 头则改为 .flv 扩展名返回（旧款和家亲直播券可能返回 FLV 流）。
 */
object LiveRecorder {

    /**
     * 生成一条新的录像文件路径（应用外部 Movies 目录，TS 容器）。
     *
     * @param context 应用上下文
     * @param device 设备模型
     * @return 录像文件绝对路径（目录不存在时自动创建）
     */
    fun newPath(context: Context, device: AggDevice): String {
        val dir = MediaStorage.defaultRecordDir(context)
        val model = device.model.ifBlank { "camera" }.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val sn = device.deviceId.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return File(dir, "${device.platform.id}_${model}_${sn}_$ts.ts").absolutePath
    }

    /**
     * 录像收尾并发布到设置页所选目录（未选择则保留默认目录）。
     *
     * @param context 应用上下文
     * @param rawPath 录制产生的原始文件路径
     * @return 最终可展示路径；无有效数据返回 null
     */
    fun finalizeAndPublish(context: Context, rawPath: String): String? {
        val finalPath = finalizeFile(rawPath) ?: return null
        return MediaStorage.publishRecord(context, finalPath)
    }

    /**
     * 录像收尾：按文件内容决定最终容器。
     *
     * - 空文件：删除并返回 null；
     * - FLV 头（"FLV"）：重命名为 .flv 返回；
     * - MPEG-TS：尝试无损重封装为 MP4，失败保留 TS 文件并返回 TS 路径。
     *
     * @param tsPath 录制产生的原始文件路径
     * @return 最终文件路径（MP4/TS/FLV）；无有效数据返回 null
     */
    fun finalizeFile(tsPath: String): String? {
        val ts = File(tsPath)
        if (!ts.exists() || ts.length() <= 0) {
            runCatching { if (ts.exists()) ts.delete() }
            DiagLog.w(LIVE_RECORD_TAG, "[直播录像] 未收到有效数据，已删除空文件：$tsPath")
            return null
        }
        if (isFlvFile(ts)) {
            val flv = File(tsPath.substringBeforeLast('.') + ".flv")
            val ok = runCatching { ts.renameTo(flv) }.getOrDefault(false)
            if (ok) {
                DiagLog.i(LIVE_RECORD_TAG, "[直播录像] 检测到 FLV 流，保存为：${flv.absolutePath}")
                return flv.absolutePath
            }
            return tsPath
        }
        val mp4 = File(tsPath.substringBeforeLast('.') + ".mp4")
        val ok = runCatching { Media3TsRemuxer(ts, mp4).remux() }.getOrDefault(false)
        if (ok && mp4.exists() && mp4.length() > 0) {
            runCatching { ts.delete() }
            DiagLog.i(LIVE_RECORD_TAG, "[直播录像] 已重封装为 MP4：${mp4.absolutePath}（${mp4.length()}B）")
            return mp4.absolutePath
        }
        runCatching { if (mp4.exists()) mp4.delete() }
        DiagLog.w(LIVE_RECORD_TAG, "[直播录像] MP4 重封装失败，保留 TS 文件：$tsPath（${ts.length()}B）")
        return tsPath
    }

    /** 判断文件头是否为 FLV 魔数（前 3 字节 "FLV"）。 */
    private fun isFlvFile(file: File): Boolean {
        return runCatching {
            file.inputStream().use { ins ->
                val head = ByteArray(3)
                val n = ins.read(head)
                n >= 3 && head[0] == 'F'.code.toByte() &&
                    head[1] == 'L'.code.toByte() && head[2] == 'V'.code.toByte()
            }
        }.getOrDefault(false)
    }

    /** 内部：用 MediaExtractor/MediaMuxer 把 TS 重封装为 MP4（成功返回 true）。 */
    private fun remuxTsToMp4(ts: File, mp4: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            DiagLog.i(LIVE_RECORD_TAG, "[直播录像] 开始 TS→MP4 重封装：${ts.name}（${ts.length()}B）")
            extractor.setDataSource(ts.absolutePath)
            val trackCount = extractor.trackCount
            DiagLog.i(LIVE_RECORD_TAG, "[直播录像] MediaExtractor 识别轨道数=$trackCount")
            var vIdx = -1
            var aIdx = -1
            var vOut = -1
            var aOut = -1
            var vMime = ""
            var vFmt: MediaFormat? = null
            val m = MediaMuxer(mp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            for (i in 0 until trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val w = fmt.getInteger(MediaFormat.KEY_WIDTH, 0)
                val h = fmt.getInteger(MediaFormat.KEY_HEIGHT, 0)
                val dur = fmt.getLong(MediaFormat.KEY_DURATION, 0L)
                val csd0 = fmt.containsKey("csd-0")
                val csd1 = fmt.containsKey("csd-1")
                val csd2 = fmt.containsKey("csd-2")
                DiagLog.i(
                    LIVE_RECORD_TAG,
                    "[直播录像] 轨道[$i] mime=$mime ${w}x$h 时长=${dur}us csd=($csd0,$csd1,$csd2)",
                )
                when {
                    mime.startsWith("video/") && vIdx < 0 -> {
                        vIdx = i
                        vMime = mime
                        vFmt = fmt
                        extractor.selectTrack(i)
                        vOut = m.addTrack(fmt)
                    }
                    mime.startsWith("audio/") && aIdx < 0 -> {
                        aIdx = i
                        extractor.selectTrack(i)
                        aOut = m.addTrack(fmt)
                    }
                }
            }
            if (vOut < 0) {
                DiagLog.w(LIVE_RECORD_TAG, "[直播录像] 未识别到视频轨，放弃 MP4 重封装（保留 TS）")
                return false
            }
            if (aOut < 0) {
                DiagLog.w(LIVE_RECORD_TAG, "[直播录像] 未识别到音频轨，仅按纯视频重封装")
            }
            m.start()
            val buf = java.nio.ByteBuffer.allocate(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var vSamples = 0
            var aSamples = 0
            var vKeys = 0
            var clamped = 0
            var basePts = -1L
            var lastVPts = Long.MIN_VALUE
            var lastAPts = Long.MIN_VALUE
            var firstVPts = -1L
            var lastVPtsSeen = -1L
            var firstAPts = -1L
            var lastAPtsSeen = -1L
            while (true) {
                buf.clear()
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                val trackIdx = extractor.sampleTrackIndex
                val isVideo = trackIdx == vIdx
                val isAudio = trackIdx == aIdx
                val outIdx = if (isVideo) vOut else if (isAudio) aOut else -1
                if (outIdx >= 0) {
                    var pts = extractor.sampleTime
                    if (pts < 0) pts = 0
                    // 统一把首个样本时间戳归一化到 0，避免 MP4 起始时间非零导致部分播放器时长/解码异常
                    if (basePts < 0) basePts = pts
                    pts -= basePts
                    if (isVideo) {
                        if (pts <= lastVPts) {
                            pts = lastVPts + 1
                            clamped++
                        }
                        lastVPts = pts
                        if (firstVPts < 0) firstVPts = pts
                        lastVPtsSeen = pts
                    } else if (isAudio) {
                        if (pts <= lastAPts) {
                            pts = lastAPts + 1
                            clamped++
                        }
                        lastAPts = pts
                        if (firstAPts < 0) firstAPts = pts
                        lastAPtsSeen = pts
                    }
                    val key = if (isVideo) {
                        val detected = detectVideoKeyframe(buf, size, vMime)
                        // 首个视频样本强制标记关键帧，保证 MP4 至少有一个同步样本
                        val forced = vSamples == 0
                        if (detected || forced) vKeys++
                        detected || forced || ((extractor.sampleFlags and 1) != 0)
                    } else {
                        (extractor.sampleFlags and 1) != 0
                    }
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = pts
                    info.flags = if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    m.writeSampleData(outIdx, buf, info)
                    if (isVideo) vSamples++ else if (isAudio) aSamples++
                }
                extractor.advance()
            }
            DiagLog.i(
                LIVE_RECORD_TAG,
                "[直播录像] 读取样本：视频=$vSamples（关键帧=$vKeys，PTS=${firstVPts}..${lastVPtsSeen}us）" +
                    " 音频=$aSamples（PTS=${firstAPts}..${lastAPtsSeen}us） 时间戳回退修正=$clamped",
            )
            if (vSamples == 0) {
                DiagLog.w(LIVE_RECORD_TAG, "[直播录像] 视频样本数为 0，放弃 MP4 重封装（保留 TS）")
                return false
            }
            m.stop()
            DiagLog.i(LIVE_RECORD_TAG, "[直播录像] MP4 写入完成：${mp4.name}（${mp4.length()}B）")
            return true
        } catch (e: Exception) {
            DiagLog.w(LIVE_RECORD_TAG, "[直播录像] TS→MP4 重封装异常：${e.javaClass.simpleName}: ${e.message}")
            return false
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /** 检测视频样本是否关键帧（支持 Annex B 起始码与长度前缀两种 NAL 封装）。 */
    private fun detectVideoKeyframe(buf: java.nio.ByteBuffer, size: Int, mime: String): Boolean {
        if (size < 4) return false
        val data = ByteArray(size)
        val dup = buf.duplicate()
        dup.position(0)
        dup.get(data, 0, size)
        // 先按 Annex B（00 00 01 / 00 00 00 01）扫描
        var i = 0
        while (i + 4 < size) {
            if ((data[i].toInt() and 0xFF) == 0 && (data[i + 1].toInt() and 0xFF) == 0) {
                val b2 = data[i + 2].toInt() and 0xFF
                val sc3 = b2 == 1
                val sc4 = b2 == 0 && (data[i + 3].toInt() and 0xFF) == 1
                if (sc3 || sc4) {
                    val h = i + (if (sc3) 3 else 4)
                    if (h < size) {
                        val b0 = data[h].toInt() and 0xFF
                        if (mime == "video/avc") {
                            if ((b0 and 0x1F) == 5) return true
                        } else if (mime == "video/hevc") {
                            val t = (b0 shr 1) and 0x3F
                            if (t in 16..21) return true
                        }
                    }
                    i = h
                    continue
                }
            }
            i++
        }
        // 再按长度前缀（AVCC/HVCC）检查首个 NAL
        if (size >= 5) {
            val len = ((data[0].toInt() and 0xFF) shl 24) or
                ((data[1].toInt() and 0xFF) shl 16) or
                ((data[2].toInt() and 0xFF) shl 8) or
                (data[3].toInt() and 0xFF)
            if (len in 1..(size - 4)) {
                val b0 = data[4].toInt() and 0xFF
                if (mime == "video/avc" && (b0 and 0x1F) == 5) return true
                if (mime == "video/hevc") {
                    val t = (b0 shr 1) and 0x3F
                    if (t in 16..21) return true
                }
            }
        }
        return false
    }
}

/**
 * 直播帧级旁路录像器（六平台本地 TS 会话共用，解决“从半路切 TS 导致录像黑屏”和“写文件阻塞播放”）。
 *
 * 工作方式：
 * - 会话启动即创建本对象，持续从每帧视频缓存 VPS/SPS/PPS（H.265）或 SPS/PPS（H.264）；
 * - 开始录像时新建独立 `GstTsMuxer` + 缓冲文件输出流，等到下一个关键帧才开始写入，
 *   并把缓存的参数集补到首个关键帧前，保证录像文件自带 PAT/PMT 与解码配置；
 * - 音频只转发 ADTS 帧，首帧到达时启用录像 PMT 音频轨；
 * - 文件写入使用 256KB 缓冲，不在直播缓冲锁内做磁盘 IO，避免与 ExoPlayer 拉流竞争造成卡顿。
 */
class LiveFrameRecorder(private val videoH264: Boolean) {

    private val lock = Any()
    private var out: BufferedOutputStream? = null
    private var muxer: GstTsMuxer? = null
    private var activePath: String? = null

    /** 最近一次见到的参数集（含起始码），用于补到录像首个关键帧前。 */
    private var vps: ByteArray? = null
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null

    private var audioOn = false
    private var videoStartTs = 0L
    private var audioBaseMs: Long? = null
    private var audioIdx = 0
    private var lastVideoTs = 0L
    private var videoFrames = 0
    private var audioFrames = 0

    /** 当前是否正在录像。 */
    val isRecording: Boolean get() = synchronized(lock) { muxer != null }

    /**
     * 开始录像：打开缓冲文件并创建独立 TS 复用器（等下一个关键帧真正起写）。
     *
     * @param path 输出文件路径
     * @return 是否成功开始
     */
    fun start(path: String): Boolean {
        synchronized(lock) {
            if (muxer != null) return false
            val os = try {
                BufferedOutputStream(FileOutputStream(path), 256 * 1024)
            } catch (e: Exception) {
                DiagLog.w(LIVE_RECORD_TAG, "[直播录像] 打开录像文件失败：${e.message}")
                return false
            }
            val m = GstTsMuxer(null, videoH264) { bytes -> runCatching { os.write(bytes) } }
            // PMT 从首个关键帧起就声明音频轨（即使首帧音频稍后才到），保证重封装能识别音频轨
            m.audioEnabled = true
            out = os
            muxer = m
            activePath = path
            audioOn = true
            videoStartTs = 0L
            audioBaseMs = null
            audioIdx = 0
            lastVideoTs = 0L
            videoFrames = 0
            audioFrames = 0
            DiagLog.i(
                LIVE_RECORD_TAG,
                "[直播录像] 启动旁路录像：$path（H264=$videoH264，已缓存参数集 VPS=${vps?.size ?: 0}B SPS=${sps?.size ?: 0}B PPS=${pps?.size ?: 0}B）",
            )
            return true
        }
    }

    /**
     * 处理一帧视频：始终更新参数集缓存；录像中则写入独立复用器。
     *
     * @param payload Annex B 裸帧（H.264 或 H.265）
     * @param tsMs 帧时间戳（毫秒）
     * @param isKey 是否关键帧
     */
    fun onVideoFrame(payload: ByteArray, tsMs: Long, isKey: Boolean) {
        synchronized(lock) {
            val nals = parseNals(payload)
            for (n in nals) {
                when (nalClass(n.type)) {
                    0 -> vps = payload.copyOfRange(n.start, n.end)
                    1 -> sps = payload.copyOfRange(n.start, n.end)
                    2 -> pps = payload.copyOfRange(n.start, n.end)
                }
            }
            val m = muxer ?: return
            var f6 = tsMs
            if (f6 <= lastVideoTs) f6 = lastVideoTs + 33L
            lastVideoTs = f6
            if (!m.isStarted) {
                if (!isKey) return
                val data = withParamSets(nals, payload)
                m.writeVideo(data, f6, true)
                videoStartTs = f6
                DiagLog.i(
                    LIVE_RECORD_TAG,
                    "[直播录像] 首个关键帧已写入：ts=${f6}ms 原帧=${payload.size}B 补参数后=${data.size}B " +
                        "NAL类型=${nals.map { it.type }} 缓存VPS=${vps?.size ?: 0}B SPS=${sps?.size ?: 0}B PPS=${pps?.size ?: 0}B",
                )
            } else {
                m.writeVideo(payload, f6, isKey)
            }
            videoFrames++
            if (videoFrames > 1 && videoFrames % 200 == 0) {
                DiagLog.i(
                    LIVE_RECORD_TAG,
                    "[直播录像] 写入进度：视频=$videoFrames 帧 音频=$audioFrames 包 最近视频ts=${f6}ms 最近音频ts=${audioBaseMs ?: 0}ms",
                )
            }
        }
    }

    /**
     * 处理一帧 ADTS 音频：录像视频已起写后转发到独立复用器（首帧自动启用音频轨）。
     *
     * @param f6Ms 音频帧时间戳（毫秒）
     * @param adts ADTS 音频帧
     * @param frameTicks 每帧 90kHz 时长（默认 11520）
     */
    fun onAudioAdts(f6Ms: Long, adts: ByteArray, frameTicks: Long = 11520L) {
        synchronized(lock) {
            val m = muxer ?: return
            if (!m.isStarted) return
            if (audioFrames == 0) {
                DiagLog.i(LIVE_RECORD_TAG, "[直播录像] 首个音频帧到达：ts=${f6Ms}ms ADTS=${adts.size}B，开始写录像音频")
            }
            if (audioBaseMs == null) audioBaseMs = maxOf(f6Ms, videoStartTs)
            m.writeAudioAdts(audioBaseMs!!, audioIdx, adts, frameTicks)
            audioIdx++
            audioFrames++
            if (audioFrames > 1 && audioFrames % 500 == 0) {
                DiagLog.i(
                    LIVE_RECORD_TAG,
                    "[直播录像] 音频写入进度：$audioFrames 包 最近ts=${f6Ms}ms 视频=$videoFrames 帧",
                )
            }
        }
    }

    /**
     * 停止录像：刷盘并关闭文件。
     *
     * @return 原始 TS 文件路径；未在录像返回 null
     */
    fun stop(): String? {
        var os: BufferedOutputStream? = null
        var path: String? = null
        synchronized(lock) {
            os = out
            path = activePath
            out = null
            muxer = null
            activePath = null
            DiagLog.i(
                LIVE_RECORD_TAG,
                "[直播录像] 结束旁路录像：$path（视频 $videoFrames 帧，音频 $audioFrames 包，" +
                    "视频ts=${lastVideoTs}ms 音频base=${audioBaseMs ?: 0}ms 音频帧=$audioIdx）",
            )
        }
        runCatching { os?.flush() }
        runCatching { os?.close() }
        if (path != null) {
            val f = File(path)
            DiagLog.i(LIVE_RECORD_TAG, "[直播录像] 原始 TS 落盘：${f.name}（${f.length()}B）")
        }
        return path
    }

    /** NAL 单元位置（类型 + 含起始码的起止下标，避免每帧复制全部载荷）。 */
    private data class NalUnit(val type: Int, val start: Int, val end: Int)

    /** 返回参数集类别：0=VPS、1=SPS、2=PPS、-1=其它。 */
    private fun nalClass(type: Int): Int {
        return if (videoH264) {
            when (type) {
                7 -> 1
                8 -> 2
                else -> -1
            }
        } else {
            when (type) {
                32 -> 0
                33 -> 1
                34 -> 2
                else -> -1
            }
        }
    }

    /** 扫描 Annex B 起始码拆出所有 NAL 单元。 */
    private fun parseNals(payload: ByteArray): List<NalUnit> {
        val out = mutableListOf<NalUnit>()
        var i = 0
        while (i + 3 < payload.size) {
            val b0 = payload[i].toInt() and 0xFF
            val b1 = payload[i + 1].toInt() and 0xFF
            val b2 = payload[i + 2].toInt() and 0xFF
            val sc3 = b0 == 0 && b1 == 0 && b2 == 1
            val sc4 = b0 == 0 && b1 == 0 && b2 == 0 && i + 3 < payload.size &&
                (payload[i + 3].toInt() and 0xFF) == 1
            if (!sc3 && !sc4) {
                i++
                continue
            }
            val scLen = if (sc3) 3 else 4
            val header = i + scLen
            if (header >= payload.size) break
            var j = header + 1
            while (j + 2 < payload.size) {
                val c0 = payload[j].toInt() and 0xFF
                val c1 = payload[j + 1].toInt() and 0xFF
                val c2 = payload[j + 2].toInt() and 0xFF
                val nsc3 = c0 == 0 && c1 == 0 && c2 == 1
                val nsc4 = c0 == 0 && c1 == 0 && c2 == 0 && j + 3 < payload.size &&
                    (payload[j + 3].toInt() and 0xFF) == 1
                if (nsc3 || nsc4) break
                j++
            }
            val end = if (j + 2 >= payload.size) payload.size else j
            val first = payload[header].toInt() and 0xFF
            val type = if (videoH264) first and 0x1F else (first shr 1) and 0x3F
            out.add(NalUnit(type, i, end))
            i = end
        }
        return out
    }

    /** 若首个关键帧缺少参数集，则把缓存参数集补在前面。 */
    private fun withParamSets(nals: List<NalUnit>, payload: ByteArray): ByteArray {
        val present = nals.map { it.type }.toSet()
        val prefix = ByteArrayOutputStream()
        if (videoH264) {
            if (7 !in present) sps?.let { prefix.write(it) }
            if (8 !in present) pps?.let { prefix.write(it) }
        } else {
            if (32 !in present) vps?.let { prefix.write(it) }
            if (33 !in present) sps?.let { prefix.write(it) }
            if (34 !in present) pps?.let { prefix.write(it) }
        }
        if (prefix.size() == 0) return payload
        prefix.write(payload)
        return prefix.toByteArray()
    }
}
