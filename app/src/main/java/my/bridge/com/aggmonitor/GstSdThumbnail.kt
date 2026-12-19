package my.bridge.com.aggmonitor

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private const val TAG = "聚合监控[GST]"

/** GST 后台缩略图被前台事件录像抢占时抛出的可重试异常（不记失败台账）。 */
class GstBgCancelledException : RuntimeException("GST 后台缩略图被前台事件录像抢占")

/**
 * GST-G360-CM SD 卡远程回放截取缩略图（移植自参考项目 gst_sd_remote.fetch_thumbnail）。
 *
 * 与参考项目的差异：PC 端用 ffmpeg 把 HEVC 帧截成 JPG；Android 端无 ffmpeg，
 * 改用 MediaCodec HEVC 解码器 + ImageReader 取帧，再转 NV21 用 YuvImage 压缩为 JPEG。
 */
object GstSdThumbnail {

    /** SD 回放收到的一帧视频（ts 为帧绝对毫秒时间戳，payload 为 HEVC AnnexB 帧）。 */
    private data class SdFrame(val ts: Long, val payload: ByteArray)

    /** 全局串行锁：同一设备并发回放会被拒绝（start_play:false），缩略图与事件录像必须共用串行执行。 */
    internal val sdLock = Any()

    /** 事件录像抢占比特：前台点看录像时置位，后台缩略图回放循环检测到后主动让出会话。 */
    @Volatile
    private var bgCancelRequested = false

    /** 前台请求抢占 SD 回放会话（事件录像即将进入串行锁）。 */
    internal fun requestBgCancel() {
        bgCancelRequested = true
    }

    /** 清除抢占标记（拿到串行锁或录像结束后调用）。 */
    internal fun clearBgCancel() {
        bgCancelRequested = false
    }

    /** 清除某事件的失败标记（手动重新下载时调用；当前失败定论由预热器持久台账负责）。 */
    fun invalidate(msgId: String) {
        DiagLog.i(TAG, "[GST] 清除事件缩略图失败标记：$msgId")
    }

    /**
     * 为一条 GST 告警消息生成缩略图 JPEG 字节（阻塞调用，需在 IO 线程执行）。
     *
     * 流程：解析事件起止区间 → relay 登录 → 发送 SD 回放命令收集到目标时间帧 →
     * HEVC 解码选中帧 → 转 JPEG → 停止回放并断开连接。
     */
    fun fetch(context: Context, message: AggMessage): ByteArray = synchronized(sdLock) {
        if (bgCancelRequested) throw GstBgCancelledException()
        val (targetMs, endMs) = GstCloud.resolveEventRange(context, message)
        if (targetMs <= 0) throw IllegalStateException("GST 事件时间无效")
        DiagLog.i(
            TAG,
            "[GST] 缩略图生成开始：event=${message.msgId} target=$targetMs end=$endMs 设备=${message.deviceId}",
        )
        val frames = collectPlaybackFrames(context, targetMs, endMs)
        if (frames.isEmpty()) {
            throw IllegalStateException("GST 回放未收到视频帧（可能该时段无录像或未插卡）")
        }
        var idx = 0
        var best = Long.MAX_VALUE
        frames.forEachIndexed { i, f ->
            val d = kotlin.math.abs(f.ts - targetMs)
            if (d < best) {
                best = d
                idx = i
            }
        }
        DiagLog.i(
            TAG,
            "[GST] 回放收到 ${frames.size} 帧，选中第 $idx 帧（ts=${frames[idx].ts} 目标=$targetMs 差=${best}ms）",
        )
        val jpeg = decodeHevcToJpeg(frames, idx)
            ?: throw IllegalStateException("GST 缩略图 HEVC 解码失败")
        if (jpeg.isEmpty()) throw IllegalStateException("GST 缩略图 JPEG 为空")
        DiagLog.i(TAG, "[GST] 缩略图生成成功：event=${message.msgId} 大小=${jpeg.size}B")
        jpeg
    }

    /** 建立 relay 会话并执行一次 SD 回放，收集到目标时间帧（含）为止。 */
    private fun collectPlaybackFrames(context: Context, targetMs: Long, eventEndMs: Long): List<SdFrame> {
        val token = GstCloud.getToken(context)
        val (sock, cid) = GstRelay.openRelaySocket(token)
        val playbackEnd = maxOf(targetMs + 500, eventEndMs)
        val frames = mutableListOf<SdFrame>()
        var playError = ""
        try {
            val payload = JSONObject()
                .put("hd_sd", 1)
                .put("start_time", targetMs)
                .put("end_time", playbackEnd)
                .toString()
            DiagLog.i(TAG, "[GST] 发送 SD 回放命令：$payload（cid=$cid）")
            GstRelay.send(sock, GstRelay.buildClientCmdFrame(1, cid, payload))
            val t0 = System.currentTimeMillis()
            var lastPing = t0
            var lastRx = 0L
            while (System.currentTimeMillis() - t0 < 8000) {
                if (bgCancelRequested) throw GstBgCancelledException()
                val now = System.currentTimeMillis()
                if (now - lastPing >= 15000) {
                    runCatching { GstRelay.send(sock, GstRelay.buildPingFrame()) }
                    lastPing = now
                }
                if (frames.isNotEmpty() && lastRx > 0 && now - lastRx >= 3000) {
                    DiagLog.i(TAG, "[GST] 回放流空闲 3s，提前结束收集")
                    break
                }
                val body = GstRelay.readFrame(sock, 1000) ?: continue
                val top = GstPb.fieldsMap(body)
                if (top.containsKey(8)) {
                    val sc = GstRelay.parseServerCmd(body)
                    if (sc != null) {
                        if (sc.type == 30 && sc.msg.contains("start_play") && frames.isEmpty()) {
                            playError = "设备拒绝开播: ${sc.msg}"
                            DiagLog.w(TAG, "[GST] $playError")
                            break
                        }
                        DiagLog.w(
                            TAG,
                            "[GST] 回放期间 ServerCmd type=${sc.type} error=${sc.errorCode} msg=${sc.msg.take(120)}",
                        )
                    }
                    continue
                }
                if (!top.containsKey(5)) continue
                val mp = GstRelay.extractMediaPackage(body) ?: continue
                if (mp.type != 2 || mp.payload.isEmpty()) continue
                val ts = mp.f10 ?: (targetMs + (mp.f6 ?: 0L))
                if (ts > playbackEnd) continue
                lastRx = System.currentTimeMillis()
                frames.add(SdFrame(ts, mp.payload))
                if (ts >= targetMs) break
            }
        } finally {
            GstRelay.stopPlayback(sock, cid, drain = true)
            runCatching { sock.close() }
        }
        if (frames.isEmpty()) {
            throw IllegalStateException(playError.ifBlank { "GST 回放未收到视频帧（可能该时段无录像或未插卡）" })
        }
        DiagLog.i(TAG, "[GST] SD 回放收集完成：${frames.size} 帧（目标=$targetMs）")
        return frames
    }

    /**
     * 用 MediaCodec HEVC 解码器解码前 idx+1 帧，取最后一帧（对应第 idx 帧）转 JPEG。
     */
    private fun decodeHevcToJpeg(frames: List<SdFrame>, idx: Int): ByteArray? {
        // 优先系统软件 HEVC 解码器（避开该机型硬件解码器收尾原生崩溃），再回退默认解码器；
        // 均走 ByteBuffer 输出，不使用 Surface/ImageReader。
        val names = mutableListOf<String?>()
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    info.supportedTypes.any {
                        it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                    }
                }
                .map { it.name }
                .filter {
                    it.contains(".android.hevc.decoder", ignoreCase = true) ||
                        it.contains(".google.hevc.decoder", ignoreCase = true)
                }
                .forEach { if (it !in names) names.add(it) }
        }
        names.add(null)
        for (name in names) {
            val jpg = runCatching { decodeWithCodec(name, frames, idx) }
                .onFailure { e ->
                    DiagLog.w(TAG, "[GST] HEVC 解码器 ${name ?: "默认"} 异常：${e.message}")
                }
                .getOrNull()
            if (jpg != null && jpg.isNotEmpty()) return jpg
        }
        DiagLog.w(TAG, "[GST] HEVC 解码失败（已尝试解码器：$names）")
        return null
    }

    /** 用指定解码器以 ByteBuffer 模式解码 HEVC 并取目标帧 JPEG（不经 Surface/ImageReader）。 */
    private fun decodeWithCodec(codecName: String?, frames: List<SdFrame>, idx: Int): ByteArray? {
        /** ByteBuffer 模式 HEVC 解码前 idx+1 帧并截取最接近目标时间戳的一帧
         *
         * :param codecName: 解码器名称，null 表示按 MIME 选默认
         * :param frames: SD 回放视频帧列表
         * :param idx: 目标帧下标
         * :return: 目标帧 JPEG 字节，未取到返回 null
         */
        val width = 2304
        val height = 1296
        var codec: MediaCodec? = null
        try {
            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height)
            val c = if (codecName == null) {
                MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_HEVC)
            } else {
                MediaCodec.createByCodecName(codecName)
            }
            // 不再使用 Surface + ImageReader + HandlerThread：
            // 该机型上 Surface 渲染/跨线程关闭在收尾时稳定触发原生崩溃；改走 ByteBuffer 输出，
            // 在本线程直接 dequeueOutputBuffer 取帧转 JPEG，彻底去掉异步回调与并发释放。
            c.configure(fmt, null, null, 0)
            c.start()
            codec = c
            DiagLog.i(TAG, "[GST] HEVC 解码器已启动（ByteBuffer 输出 ${c.name}），送入前 ${idx + 1} 帧")

            val info = MediaCodec.BufferInfo()
            val targetPtsUs = frames.getOrNull(idx)?.ts?.times(1000L) ?: 0L
            var outFmt: MediaFormat = fmt
            var lastPtsUs = 0L
            var jpeg: ByteArray? = null
            var eosReached = false
            var imgErrLogged = false

            // 泵出当前可取的输出缓冲；命中目标帧即时转 JPEG
            fun pump(timeoutUs: Long): Boolean {
                /** 取出一批输出缓冲并在目标帧上转换 JPEG
                 *
                 * :param timeoutUs: 首次 dequeueOutputBuffer 等待微秒数（后续以 0 连续排空）
                 * :return: 是否已拿到目标帧 JPEG
                 */
                while (true) {
                    val outIdx = runCatching { c.dequeueOutputBuffer(info, timeoutUs) }.getOrNull() ?: break
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        outFmt = c.outputFormat
                        DiagLog.i(TAG, "[GST] HEVC 解码输出格式：$outFmt")
                        continue
                    }
                    if (outIdx < 0) break
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (jpeg == null && info.size > 0 && info.presentationTimeUs >= targetPtsUs - 20_000L) {
                        val jpg = extractOutputJpeg(c, outIdx, outFmt, width, height)
                        if (jpg != null && jpg.isNotEmpty()) jpeg = jpg
                        else if (!imgErrLogged) {
                            imgErrLogged = true
                            DiagLog.w(TAG, "[GST] HEVC 输出帧转 JPEG 失败（输出格式=$outFmt）")
                        }
                    }
                    runCatching { c.releaseOutputBuffer(outIdx, false) }
                    if (eos) {
                        eosReached = true
                        break
                    }
                }
                return jpeg != null
            }

            for (i in 0..idx) {
                val frame = frames[i]
                val ptsUs = frame.ts * 1000L
                lastPtsUs = ptsUs
                // 输入缓冲暂不可用时先泵出输出释放缓冲并短暂重试，避免整段丢帧
                var inIdx = -1
                var tries = 0
                while (inIdx < 0 && tries < 40) {
                    pump(0)
                    if (jpeg != null) break
                    inIdx = runCatching { c.dequeueInputBuffer(5_000) }.getOrDefault(-1)
                    tries++
                }
                if (jpeg != null) break
                if (inIdx < 0) {
                    DiagLog.w(TAG, "[GST] HEVC 解码输入缓冲不足，跳过第 $i 帧")
                    continue
                }
                val ib = c.getInputBuffer(inIdx)
                if (ib == null) {
                    runCatching { c.queueInputBuffer(inIdx, 0, 0, ptsUs, 0) }
                    continue
                }
                ib.clear()
                if (frame.payload.size > ib.capacity()) {
                    DiagLog.w(TAG, "[GST] HEVC 帧过大（${frame.payload.size} > ${ib.capacity()}），无法送入解码器")
                    runCatching { c.queueInputBuffer(inIdx, 0, 0, ptsUs, 0) }
                    continue
                }
                ib.put(frame.payload)
                runCatching { c.queueInputBuffer(inIdx, 0, frame.payload.size, ptsUs, 0) }
                pump(0)
                if (jpeg != null) break
            }
            if (jpeg == null && !eosReached) {
                // 送 EOS 冲刷解码器，取出剩余输出里的目标帧
                val eosIdx = runCatching { c.dequeueInputBuffer(10_000) }.getOrDefault(-1)
                if (eosIdx >= 0) {
                    runCatching {
                        c.queueInputBuffer(eosIdx, 0, 0, lastPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                }
                val deadline = System.currentTimeMillis() + 5000
                while (jpeg == null && !eosReached && System.currentTimeMillis() < deadline) {
                    pump(200)
                }
            }
            if (jpeg == null) DiagLog.w(TAG, "[GST] HEVC 解码未取得目标帧（${c.name}）")
            return jpeg
        } finally {
            // 无 Surface/ImageReader/回调线程，收尾只需同步停止并释放解码器
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    // 将解码器输出帧转 JPEG：优先 getOutputImage；不支持时按 YUV420 SemiPlanar 原始缓冲兜底
    private fun extractOutputJpeg(
        codec: MediaCodec,
        outIdx: Int,
        outFmt: MediaFormat,
        defaultW: Int,
        defaultH: Int,
    ): ByteArray? {
        /** 把指定输出索引的帧转成 JPEG 字节
         *
         * :param codec: MediaCodec 实例
         * :param outIdx: 输出缓冲索引
         * :param outFmt: 当前输出 MediaFormat
         * :param defaultW: 默认宽度
         * :param defaultH: 默认高度
         * :return: JPEG 字节，失败返回 null
         */
        val img = runCatching { codec.getOutputImage(outIdx) }.getOrNull()
        if (img != null) return imageToJpeg(img)
        // 兜底：部分硬件解码器 ByteBuffer 输出为 NV12（COLOR_FormatYUV420SemiPlanar）
        val color = runCatching { outFmt.getInteger(MediaFormat.KEY_COLOR_FORMAT) }.getOrNull()
        if (color != MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) return null
        val buf = runCatching { codec.getOutputBuffer(outIdx) }.getOrNull() ?: return null
        val w = runCatching { outFmt.getInteger(MediaFormat.KEY_WIDTH) }.getOrNull() ?: defaultW
        val h = runCatching { outFmt.getInteger(MediaFormat.KEY_HEIGHT) }.getOrNull() ?: defaultH
        val stride = runCatching { outFmt.getInteger("stride") }.getOrNull() ?: w
        val sliceH = runCatching { outFmt.getInteger("slice-height") }.getOrNull() ?: h
        buf.rewind()
        val data = ByteArray(buf.remaining())
        buf.get(data)
        val nv21 = ByteArray(w * h * 3 / 2)
        var pos = 0
        for (row in 0 until h) {
            val base = row * stride
            for (col in 0 until w) {
                nv21[pos++] = if (base + col < data.size) data[base + col] else 0
            }
        }
        val uvBase = stride * sliceH
        for (row in 0 until h / 2) {
            val base = uvBase + row * stride
            for (col in 0 until w / 2) {
                val i = base + col * 2
                if (i + 1 < data.size) {
                    nv21[pos++] = data[i + 1] // NV12 的 V 在奇数字节，转 NV21 需 V 在前
                    nv21[pos++] = data[i]
                } else {
                    nv21[pos++] = 0
                    nv21[pos++] = 0
                }
            }
        }
        val yuv = YuvImage(nv21, ImageFormat.NV21, w, h, null)
        val out = ByteArrayOutputStream()
        val ok = yuv.compressToJpeg(Rect(0, 0, w, h), 82, out)
        return if (ok) out.toByteArray() else null
    }

    /** YUV_420_888 图像转 NV21 后压缩为 JPEG。 */
    private fun imageToJpeg(image: Image, quality: Int = 82): ByteArray? {
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0) return null
        val planes = image.planes
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride
        val nv21 = ByteArray(w * h * 3 / 2)
        var pos = 0
        for (row in 0 until h) {
            val base = row * yRowStride
            for (col in 0 until w) {
                nv21[pos++] = yBuf.get(base + col * yPixStride)
            }
        }
        val cw = w / 2
        val ch = h / 2
        for (row in 0 until ch) {
            val uBase = row * uRowStride
            val vBase = row * vRowStride
            for (col in 0 until cw) {
                nv21[pos++] = vBuf.get(vBase + col * vPixStride)
                nv21[pos++] = uBuf.get(uBase + col * uPixStride)
            }
        }
        val yuv = YuvImage(nv21, ImageFormat.NV21, w, h, null)
        val out = ByteArrayOutputStream()
        val ok = yuv.compressToJpeg(Rect(0, 0, w, h), quality, out)
        return if (ok) out.toByteArray() else null
    }
}
