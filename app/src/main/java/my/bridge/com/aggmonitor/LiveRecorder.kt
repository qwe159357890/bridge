package my.bridge.com.aggmonitor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Environment
import java.io.File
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
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        val dir = File(base, "聚合监控/录像").apply { mkdirs() }
        val model = device.model.ifBlank { "camera" }.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val sn = device.deviceId.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return File(dir, "${device.platform.id}_${model}_${sn}_$ts.ts").absolutePath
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
