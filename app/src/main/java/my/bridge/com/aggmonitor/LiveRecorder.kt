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
        val ok = runCatching { remuxTsToMp4(ts, mp4) }.getOrDefault(false)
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
            extractor.setDataSource(ts.absolutePath)
            val trackCount = extractor.trackCount
            var vIdx = -1
            var aIdx = -1
            var vOut = -1
            var aOut = -1
            val m = MediaMuxer(mp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            for (i in 0 until trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                when {
                    mime.startsWith("video/") && vIdx < 0 -> {
                        vIdx = i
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
            if (vOut < 0 && aOut < 0) return false
            m.start()
            val buf = java.nio.ByteBuffer.allocate(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                val trackIdx = extractor.sampleTrackIndex
                val outIdx = if (trackIdx == vIdx) vOut else if (trackIdx == aIdx) aOut else -1
                if (outIdx >= 0) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = extractor.sampleFlags
                    m.writeSampleData(outIdx, buf, info)
                }
                extractor.advance()
            }
            m.stop()
            return true
        } catch (e: Exception) {
            DiagLog.w(LIVE_RECORD_TAG, "[直播录像] TS→MP4 重封装异常：${e.message}")
            return false
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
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
            m.audioEnabled = false
            out = os
            muxer = m
            activePath = path
            audioOn = false
            audioBaseMs = null
            audioIdx = 0
            lastVideoTs = 0L
            videoFrames = 0
            audioFrames = 0
            DiagLog.i(LIVE_RECORD_TAG, "[直播录像] 启动旁路录像：$path（H264=$videoH264）")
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
            } else {
                m.writeVideo(payload, f6, isKey)
            }
            videoFrames++
            if (videoFrames == 1) {
                DiagLog.i(LIVE_RECORD_TAG, "[直播录像] 首个关键帧已写入（${payload.size}B）")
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
            if (!audioOn) {
                m.enableAudio(true)
                audioOn = true
            }
            if (audioBaseMs == null) audioBaseMs = f6Ms
            m.writeAudioAdts(audioBaseMs!!, audioIdx, adts, frameTicks)
            audioIdx++
            audioFrames++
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
                "[直播录像] 结束旁路录像：$path（视频 $videoFrames 帧，音频 $audioFrames 包）",
            )
        }
        runCatching { os?.flush() }
        runCatching { os?.close() }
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
