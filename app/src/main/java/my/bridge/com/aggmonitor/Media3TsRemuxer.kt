package my.bridge.com.aggmonitor

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.io.RandomAccessFile
import java.io.ByteArrayOutputStream

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.ts.TsExtractor

import my.bridge.com.core.common.DiagLog

private const val REMUX_TAG = "聚合监控[直播录像]"

/**
 * 基于 Media3 TsExtractor 的 TS→MP4 无损重封装器。
 *
 * 背景：一加 9 Pro 等设备的系统 MediaExtractor 无法识别本应用 MPEG-TS 中的 HEVC 视频轨，
 * 旧逻辑只重封装出纯音频 MP4（表现为“有声音无画面/不能播放”）。Media3 的 TsExtractor
 * 与 ExoPlayer 直播播放使用同一套 TS/HEVC 解析逻辑，可稳定拆出 H.264/H.265 视频与 AAC 音频。
 *
 * 实现：ExtractorOutput/TrackOutput 收集每轨 Format 与样本，MediaFormatUtil 转成系统 MediaFormat，
 * 由 MediaMuxer 直接写 MP4；时间戳统一归零并强制单调；首个视频样本强制标记关键帧。
 */
class Media3TsRemuxer(private val ts: File, private val mp4: File) {

    /** 读取本地文件的 DataReader（RandomAccessFile 支持 seek）。 */
    private class RafDataReader(private val raf: RandomAccessFile) : DataReader {
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            raf.read(buffer, offset, length)
    }

    /** 单个轨道的样本写入器。 */
    private class TrackWriter(
        val id: Int,
        val type: Int,
        val owner: Output,
    ) : TrackOutput {

        var format: Format? = null
        var outTrack: Int = -1
        var sampleCount = 0
        var keyCount = 0
        var clamped = 0
        var firstPts = -1L
        var lastPts = -1L

        private var pending = ByteArray(1024 * 1024)
        private var pendingSize = 0
        private val buffered = mutableListOf<PendingSample>()

        private data class PendingSample(
            val timeUs: Long,
            val key: Boolean,
            val data: ByteArray,
        )

        /** 是否视频轨。 */
        fun isVideo(): Boolean = format?.sampleMimeType?.startsWith("video/") == true

        override fun format(format: Format) {
            this.format = format
            DiagLog.i(
                REMUX_TAG,
                "[Media3重封装] 轨道[$id] type=$type mime=${format.sampleMimeType} " +
                    "${format.width}x${format.height} sr=${format.sampleRate} ch=${format.channelCount} " +
                    "csd=${format.initializationData.map { it.size }}",
            )
            owner.ensureStarted()
        }

        override fun sampleData(
            input: DataReader,
            length: Int,
            allowEndOfInput: Boolean,
            sampleDataPart: Int,
        ): Int {
            if (length <= 0) return 0
            ensureCapacity(length)
            val n = input.read(pending, pendingSize, length)
            if (n > 0) pendingSize += n
            return n
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            if (length <= 0) return
            ensureCapacity(length)
            data.readBytes(pending, pendingSize, length)
            pendingSize += length
        }

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) {
            val key = (flags and C.BUFFER_FLAG_KEY_FRAME) != 0
            // Media3 约定：样本数据位于已写入数据的末尾往前 offset 处，长度 size；
            // 末尾 offset 字节属于后续样本，必须保留（H265Reader 会先整段 sampleData 再逐个 sampleMetadata）。
            val tailKeep = offset.coerceIn(0, pendingSize)
            val sampleEnd = pendingSize - tailKeep
            val sampleSize = size.coerceIn(0, sampleEnd)
            val sampleStart = sampleEnd - sampleSize
            owner.ensureStarted()
            if (owner.started) {
                owner.onSample(this, timeUs, key, pending, sampleStart, sampleSize)
            } else {
                // 极少数情况样本早于 endTracks 到达：先缓存，起轨后补写
                buffered.add(PendingSample(timeUs, key, pending.copyOfRange(sampleStart, sampleEnd)))
            }
            if (tailKeep > 0) {
                System.arraycopy(pending, sampleEnd, pending, 0, tailKeep)
            }
            pendingSize = tailKeep
        }

        /** 起轨后补写提前到达的缓存样本。 */
        fun flushBuffered() {
            if (buffered.isEmpty()) return
            for (s in buffered) owner.onSample(this, s.timeUs, s.key, s.data, 0, s.data.size)
            buffered.clear()
        }

        /** 保证内部缓冲容量足够。 */
        private fun ensureCapacity(extra: Int) {
            if (pendingSize + extra <= pending.size) return
            var cap = pending.size
            while (cap < pendingSize + extra) cap *= 2
            pending = pending.copyOf(cap)
        }
    }

    /** ExtractorOutput 实现：收集轨道并在 endTracks 时创建/启动 MediaMuxer。 */
    private class Output(private val mp4: File) : ExtractorOutput {
        private val writers = linkedMapOf<Int, TrackWriter>()
        private var muxer: MediaMuxer? = null
        var started = false
        private var basePts = -1L
        private var videoTrack: TrackWriter? = null
        private var audioTrack: TrackWriter? = null
        private val muxBuf = ByteBuffer.allocate(4 * 1024 * 1024)
        private val info = MediaCodec.BufferInfo()

        override fun track(id: Int, type: Int): TrackOutput {
            val w = TrackWriter(id, type, this)
            writers[id] = w
            return w
        }

        override fun endTracks() {
            // TsExtractor 会在 format() 回调之前先调 endTracks()，因此这里只尝试启动，
            // 真正建轨/启动 muxer 由 ensureStarted() 在全部轨道 format 就绪后执行。
            ensureStarted()
        }

        /** 等所有已知音视频轨的 Format 就绪后再创建并启动 MediaMuxer（MediaMuxer 启动后不能再 addTrack）。 */
        fun ensureStarted(force: Boolean = false) {
            if (started) return
            if (!force) {
                val awaiting = writers.values.any {
                    it.format == null && (it.type == C.TRACK_TYPE_VIDEO || it.type == C.TRACK_TYPE_AUDIO)
                }
                if (awaiting) return
            }
            if (writers.values.none { it.format != null }) return
            val m = MediaMuxer(mp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            for (w in writers.values) {
                val fmt = w.format ?: continue
                val mime = fmt.sampleMimeType.orEmpty()
                if (!(mime.startsWith("video/") || mime.startsWith("audio/"))) {
                    DiagLog.i(REMUX_TAG, "[Media3重封装] 忽略非音视频轨：$mime")
                    continue
                }
                val mf = try {
                    MediaFormatUtil.createMediaFormatFromFormat(fmt)
                } catch (e: Exception) {
                    DiagLog.w(REMUX_TAG, "[Media3重封装] 轨道[$mime]转 MediaFormat 失败：${e.message}")
                    continue
                }
                if (mime == "video/hevc" || mime == "video/avc") {
                    fixVideoCsd(mf, fmt, mime)
                }
                val outIdx = m.addTrack(mf)
                w.outTrack = outIdx
                if (mime.startsWith("video/") && videoTrack == null) videoTrack = w
                if (mime.startsWith("audio/") && audioTrack == null) audioTrack = w
                DiagLog.i(REMUX_TAG, "[Media3重封装] 已添加轨道：$mime -> muxTrack=$outIdx fmt=$mf")
            }
            if (videoTrack == null && audioTrack == null) {
                DiagLog.w(REMUX_TAG, "[Media3重封装] 未发现可用音视频轨")
                return
            }
            m.start()
            started = true
            DiagLog.i(REMUX_TAG, "[Media3重封装] MediaMuxer 已启动（视频轨=${videoTrack?.format?.sampleMimeType} 音频轨=${audioTrack?.format?.sampleMimeType}）")
            for (w in writers.values) w.flushBuffered()
        }

        override fun seekMap(seekMap: SeekMap) {
            // 本地文件重封装不需要 seek 映射
        }

        /**
         * 修正视频轨 CSD：Media3 对 HEVC 常把 VPS/SPS/PPS 合并在一个 csd-0 里，
         * 系统 MediaMuxer 需要 HEVC 的 csd-0/1/2 分别放 VPS/SPS/PPS（AVC 为 SPS/PPS）。
         */
        private fun fixVideoCsd(mf: MediaFormat, fmt: Format, mime: String) {
            val nals = splitInitializationNals(fmt)
            if (nals.isEmpty()) return
            if (mime == "video/hevc") {
                var vps: ByteArray? = null
                var sps: ByteArray? = null
                var pps: ByteArray? = null
                for (n in nals) {
                    val h = nalHeaderOffset(n)
                    if (h < 0 || h + 1 >= n.size) continue
                    val t = ((n[h].toInt() and 0xFF) shr 1) and 0x3F
                    when (t) {
                        32 -> vps = normalizeNalAnnexB4(n, h)
                        33 -> sps = normalizeNalAnnexB4(n, h)
                        34 -> pps = normalizeNalAnnexB4(n, h)
                    }
                }
                if (vps != null && sps != null && pps != null) {
                    // AOSP MPEG4Writer::makeHEVCCodecSpecificData 从 csd-0 读取全部参数集：
                    // 必须以 4 字节起始码开头，且 VPS+SPS+PPS 按顺序拼接在同一个 csd-0 中，
                    // 它会据此构造 hvcC box；拆成 csd-0/1/2 会因缺少 SPS/PPS 导致视频轨 codec=none。
                    val combined = concatBytes(vps, sps, pps)
                    mf.setByteBuffer("csd-0", ByteBuffer.wrap(combined))
                    DiagLog.i(
                        REMUX_TAG,
                        "[Media3重封装] HEVC CSD 合并写入 csd-0：VPS=${vps.size}B SPS=${sps.size}B PPS=${pps.size}B 总计=${combined.size}B",
                    )
                } else {
                    DiagLog.w(
                        REMUX_TAG,
                        "[Media3重封装] HEVC CSD 参数集不完整：VPS=${vps?.size} SPS=${sps?.size} PPS=${pps?.size}",
                    )
                }
            } else {
                var sps: ByteArray? = null
                var pps: ByteArray? = null
                for (n in nals) {
                    val h = nalHeaderOffset(n)
                    if (h < 0 || h >= n.size) continue
                    val t = n[h].toInt() and 0x1F
                    if (t == 7 && sps == null) sps = normalizeNalAnnexB4(n, h)
                    if (t == 8 && pps == null) pps = normalizeNalAnnexB4(n, h)
                }
                if (sps != null && pps != null) {
                    // 同理 AVC 的 makeAVCCodecSpecificData 也从 csd-0 读取 SPS+PPS 拼接数据
                    val combined = concatBytes(sps, pps)
                    mf.setByteBuffer("csd-0", ByteBuffer.wrap(combined))
                    DiagLog.i(
                        REMUX_TAG,
                        "[Media3重封装] AVC CSD 合并写入 csd-0：SPS=${sps.size}B PPS=${pps.size}B 总计=${combined.size}B",
                    )
                }
            }
        }

        /** 拼接多个字节数组。 */
        private fun concatBytes(vararg parts: ByteArray): ByteArray {
            val total = parts.sumOf { it.size }
            val out = ByteArray(total)
            var pos = 0
            for (p in parts) {
                System.arraycopy(p, 0, out, pos, p.size)
                pos += p.size
            }
            return out
        }

        /** 返回 NAL 头（NAL header 首字节）在数组中的下标；支持 3/4 字节起始码与无起始码。 */
        private fun nalHeaderOffset(n: ByteArray): Int {
            if (n.size >= 4 && n[0].toInt() == 0 && n[1].toInt() == 0 && n[2].toInt() == 0 && n[3].toInt() == 1) return 4
            if (n.size >= 3 && n[0].toInt() == 0 && n[1].toInt() == 0 && n[2].toInt() == 1) return 3
            return 0
        }

        /** 把单个 NAL 统一成 4 字节 Annex-B 起始码（MediaMuxer 的 addMultipleLengthPrefixedSamples 按 4 字节处理）。 */
        private fun normalizeNalAnnexB4(n: ByteArray, headerOffset: Int): ByteArray {
            var rawLen = n.size - headerOffset
            // Media3 H265Reader 提取参数集时会把下一个起始码的首个 0x00 带入 NAL 尾部；
            // 尾部零字节不属于 RBSP（RBSP 以 rbsp_trailing_bits 的非零字节结尾），需剔除，
            // 否则 hvcC 中的 PPS 会比码流内 PPS 多一字节，部分手机硬件解码器会解析异常卡死。
            while (rawLen > 0 && n[headerOffset + rawLen - 1].toInt() == 0) rawLen--
            val out = ByteArray(4 + rawLen)
            out[3] = 1
            if (rawLen > 0) System.arraycopy(n, headerOffset, out, 4, rawLen)
            return out
        }

        /** 把 Format.initializationData 拆成单个 NAL 单元（按 Annex B 起始码切分，保留起始码）。 */
        private fun splitInitializationNals(fmt: Format): List<ByteArray> {
            val out = mutableListOf<ByteArray>()
            for (arr in fmt.initializationData) {
                if (arr.isEmpty()) continue
                var start = -1
                var i = 0
                while (i + 3 <= arr.size) {
                    val sc3 = (arr[i].toInt() and 0xFF) == 0 &&
                        (arr[i + 1].toInt() and 0xFF) == 0 &&
                        (arr[i + 2].toInt() and 0xFF) == 1
                    val sc4 = i + 4 <= arr.size &&
                        (arr[i].toInt() and 0xFF) == 0 &&
                        (arr[i + 1].toInt() and 0xFF) == 0 &&
                        (arr[i + 2].toInt() and 0xFF) == 0 &&
                        (arr[i + 3].toInt() and 0xFF) == 1
                    if (sc3 || sc4) {
                        if (start >= 0) out.add(arr.copyOfRange(start, i))
                        start = i
                        i += if (sc3) 3 else 4
                    } else {
                        i++
                    }
                }
                if (start >= 0) {
                    out.add(arr.copyOfRange(start, arr.size))
                } else {
                    // 没有起始码时按 4 字节长度前缀拆分，统一转为 4 字节 Annex-B
                    var p = 0
                    var ok = true
                    val tmp = mutableListOf<ByteArray>()
                    while (p + 4 <= arr.size) {
                        val len = ((arr[p].toInt() and 0xFF) shl 24) or
                            ((arr[p + 1].toInt() and 0xFF) shl 16) or
                            ((arr[p + 2].toInt() and 0xFF) shl 8) or
                            (arr[p + 3].toInt() and 0xFF)
                        if (len <= 0 || p + 4 + len > arr.size) {
                            ok = false
                            break
                        }
                        val nal = ByteArray(4 + len)
                        nal[3] = 1
                        System.arraycopy(arr, p + 4, nal, 4, len)
                        tmp.add(nal)
                        p += 4 + len
                    }
                    if (ok && p == arr.size && tmp.isNotEmpty()) {
                        out.addAll(tmp)
                    } else {
                        out.add(arr)
                    }
                }
            }
            return out
        }

        /**
         * 把 Annex-B 视频样本中的 3 字节起始码统一成 4 字节起始码。
         * 系统 MediaMuxer 的 addMultipleLengthPrefixedSamples 按 4 字节起始码计算 NAL 长度，
         * 3 字节起始码会导致长度计算错误并触发 MPEG4Writer 原生崩溃。
         */
        private fun normalizeAnnexB4(data: ByteArray, offset: Int, size: Int): ByteArray {
            val out = ByteArrayOutputStream(size + 64)
            var i = offset
            val end = offset + size
            while (i < end) {
                if (i + 3 < end && data[i].toInt() == 0 && data[i + 1].toInt() == 0 &&
                    data[i + 2].toInt() == 0 && data[i + 3].toInt() == 1
                ) {
                    out.write(0)
                    out.write(0)
                    out.write(0)
                    out.write(1)
                    i += 4
                } else if (i + 2 < end && data[i].toInt() == 0 && data[i + 1].toInt() == 0 &&
                    data[i + 2].toInt() == 1
                ) {
                    out.write(0)
                    out.write(0)
                    out.write(0)
                    out.write(1)
                    i += 3
                } else {
                    out.write(data[i].toInt())
                    i++
                }
            }
            return out.toByteArray()
        }

        /** 写一个样本到 MediaMuxer（时间戳归零 + 单调修正 + 首视频帧强制关键帧）。 */
        fun onSample(w: TrackWriter, timeUs: Long, key: Boolean, data: ByteArray, offset: Int, size: Int) {
            val m = muxer ?: return
            if (!started || w.outTrack < 0 || size <= 0) return
            var pts = timeUs
            if (basePts < 0) basePts = pts
            pts -= basePts
            if (pts < 0) pts = 0
            if (pts <= w.lastPts) {
                pts = w.lastPts + 1
                w.clamped++
            }
            w.lastPts = pts
            if (w.firstPts < 0) w.firstPts = pts
            val forceKey = w.isVideo() && w.sampleCount == 0
            val isKey = key || forceKey
            if (isKey) w.keyCount++
            var src = data
            var srcOff = offset
            var srcSize = size
            if (w.isVideo()) {
                val norm = normalizeAnnexB4(data, offset, size)
                if (norm.isNotEmpty()) {
                    src = norm
                    srcOff = 0
                    srcSize = norm.size
                }
            }
            if (srcSize > muxBuf.capacity()) {
                DiagLog.w(REMUX_TAG, "[Media3重封装] 样本过大（$srcSize B），丢弃")
                return
            }
            muxBuf.clear()
            muxBuf.put(src, srcOff, srcSize)
            muxBuf.flip()
            info.offset = 0
            info.size = srcSize
            info.presentationTimeUs = pts
            info.flags = if (isKey) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            try {
                m.writeSampleData(w.outTrack, muxBuf, info)
                w.sampleCount++
            } catch (e: Exception) {
                DiagLog.w(REMUX_TAG, "[Media3重封装] 写样本失败（track=${w.format?.sampleMimeType}）：${e.message}")
            }
        }

        /** 收尾：停止 muxer 并返回是否成功（要求至少一个视频样本）。 */
        fun finish(): Boolean {
            ensureStarted(force = true)
            val v = videoTrack
            val a = audioTrack
            DiagLog.i(
                REMUX_TAG,
                "[Media3重封装] 统计：视频=${v?.sampleCount ?: 0}（关键帧=${v?.keyCount ?: 0} " +
                    "PTS=${v?.firstPts ?: -1}..${v?.lastPts ?: -1}us 修正=${v?.clamped ?: 0}） " +
                    "音频=${a?.sampleCount ?: 0}（PTS=${a?.firstPts ?: -1}..${a?.lastPts ?: -1}us）",
            )
            val ok = started && (v?.sampleCount ?: 0) > 0
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            muxer = null
            started = false
            return ok
        }
    }

    /**
     * 执行重封装。
     *
     * @return 成功返回 true（MP4 已写出且含视频样本）；失败返回 false
     */
    fun remux(): Boolean {
        var raf: RandomAccessFile? = null
        val extractor = TsExtractor()
        val output = Output(mp4)
        try {
            DiagLog.i(REMUX_TAG, "[Media3重封装] 开始：${ts.name}（${ts.length()}B）")
            raf = RandomAccessFile(ts, "r")
            var input = DefaultExtractorInput(RafDataReader(raf), 0, ts.length())
            extractor.init(output)
            val holder = PositionHolder()
            var loops = 0
            while (loops++ < 2_000_000) {
                val result = extractor.read(input, holder)
                if (result == Extractor.RESULT_END_OF_INPUT) break
                if (result == Extractor.RESULT_SEEK) {
                    raf.seek(holder.position)
                    input = DefaultExtractorInput(RafDataReader(raf), holder.position, ts.length())
                }
            }
            val ok = output.finish()
            if (!ok) {
                DiagLog.w(REMUX_TAG, "[Media3重封装] 失败（无有效视频样本）")
            } else {
                DiagLog.i(REMUX_TAG, "[Media3重封装] 成功：${mp4.name}（${mp4.length()}B）")
            }
            return ok && mp4.exists() && mp4.length() > 0
        } catch (e: Exception) {
            DiagLog.w(REMUX_TAG, "[Media3重封装] 异常：${e.javaClass.simpleName}: ${e.message}")
            runCatching { output.finish() }
            return false
        } finally {
            runCatching { extractor.release() }
            runCatching { raf?.close() }
        }
    }
}
