package my.bridge.com.aggmonitor

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference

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
        // GST-G360-CM 实测分辨率 2304x1296（参考项目 DEFAULT_W/DEFAULT_H）
        val width = 2304
        val height = 1296
        var reader: ImageReader? = null
        var codec: MediaCodec? = null
        var ht: HandlerThread? = null
        val lastJpeg = AtomicReference<ByteArray?>(null)
        val released = java.util.concurrent.atomic.AtomicBoolean(false)
        try {
            reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 3)
            ht = HandlerThread("gst-hevc-decode").apply { start() }
            reader.setOnImageAvailableListener({ r ->
                if (released.get()) return@setOnImageAvailableListener
                val img = runCatching { r.acquireNextImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val jpg = imageToJpeg(img)
                    if (jpg != null && jpg.isNotEmpty()) lastJpeg.set(jpg)
                } catch (e: Exception) {
                    DiagLog.w(TAG, "[GST] HEVC 解码图像转 JPEG 失败：${e.message}")
                } finally {
                    runCatching { img.close() }
                }
            }, Handler(ht.looper))

            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height)
            val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_HEVC)
            c.configure(fmt, reader.surface, null, 0)
            c.start()
            codec = c
            DiagLog.i(TAG, "[GST] HEVC 解码器已启动，送入前 ${idx + 1} 帧")

            val info = MediaCodec.BufferInfo()
            var lastPtsUs = 0L
            val targetPtsUs = frames.getOrNull(idx)?.ts?.times(1000L) ?: 0L
            // 仅把目标帧渲染到 ImageReader Surface，其余帧只解码不渲染：
            // 避免逐帧 YUV→JPEG 转换堵塞 ImageReader 队列，导致输入缓冲耗尽与收尾竞态
            for (i in 0..idx) {
                val frame = frames[i]
                val ptsUs = frame.ts * 1000L
                lastPtsUs = ptsUs
                val inIdx = c.dequeueInputBuffer(10000)
                if (inIdx < 0) {
                    DiagLog.w(TAG, "[GST] HEVC 解码输入缓冲不足，跳过第 $i 帧")
                    continue
                }
                val ib = c.getInputBuffer(inIdx) ?: continue
                ib.clear()
                if (frame.payload.size > ib.capacity()) {
                    DiagLog.w(TAG, "[GST] HEVC 帧过大（${frame.payload.size} > ${ib.capacity()}），无法送入解码器")
                    c.queueInputBuffer(inIdx, 0, 0, ptsUs, 0)
                    continue
                }
                ib.put(frame.payload)
                c.queueInputBuffer(inIdx, 0, frame.payload.size, ptsUs, 0)
                // 边送边排空输出，避免解码器缓冲区堵住
                while (true) {
                    val outIdx = c.dequeueOutputBuffer(info, 0)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        DiagLog.i(TAG, "[GST] HEVC 解码输出格式：${c.outputFormat}")
                        continue
                    }
                    if (outIdx >= 0) {
                        val render = info.presentationTimeUs >= targetPtsUs - 20_000L
                        c.releaseOutputBuffer(outIdx, render)
                    } else {
                        break
                    }
                }
            }
            // 送 EOS 冲刷解码器，确保目标帧输出到 ImageReader
            val eosIdx = c.dequeueInputBuffer(10000)
            if (eosIdx >= 0) {
                c.queueInputBuffer(eosIdx, 0, 0, lastPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            val deadline = System.currentTimeMillis() + 5000
            var gotEos = false
            while (System.currentTimeMillis() < deadline && !gotEos) {
                val outIdx = c.dequeueOutputBuffer(info, 200)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {}
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        DiagLog.i(TAG, "[GST] HEVC 解码输出格式变化：${c.outputFormat}")
                    }
                    outIdx >= 0 -> {
                        val render = info.presentationTimeUs >= targetPtsUs - 20_000L
                        c.releaseOutputBuffer(outIdx, render)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) gotEos = true
                    }
                }
            }
            // 等待 ImageReader 回调把最后一帧回调完成（EOS 后给 HandlerThread 留出处理时间）
            Thread.sleep(250)
            val waitUntil = System.currentTimeMillis() + 1500
            var last = lastJpeg.get()
            while (last == null && System.currentTimeMillis() < waitUntil) {
                Thread.sleep(50)
                last = lastJpeg.get()
            }
            Thread.sleep(200)
            last = lastJpeg.get() ?: last
            return last
        } catch (e: Exception) {
            DiagLog.e(TAG, "[GST] HEVC 解码缩略图异常：${e.message}", e)
            return null
        } finally {
            // 严格串行收尾，避免 MediaCodec / ImageReader 跨线程并发释放触发原生崩溃：
            // ① 停止回调并等待处理线程完全退出（回调内可能仍在读 Image 平面）
            released.set(true)
            runCatching { reader?.setOnImageAvailableListener(null, null) }
            val thread = ht
            runCatching { thread?.quitSafely() }
            if (thread != null && thread !== Thread.currentThread()) {
                runCatching { thread.join(3000) }
            }
            // ② 先释放队列里未消费的 Image，给解码器腾出输出缓冲
            drainImages(reader)
            // ③ 解码器仍在 ImageReader 的 Surface 有效期内停止并释放
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            // ④ 再清一次残留 Image 后关闭 ImageReader
            drainImages(reader)
            runCatching { reader?.close() }
        }
    }

    /** 清空并关闭 ImageReader 队列中尚未消费的 Image，避免关闭时仍有缓冲区被原生持有。 */
    private fun drainImages(reader: ImageReader?) {
        /** 逐个取出并关闭未消费的 Image（最多防死循环 8 张）
         *
         * :param reader: ImageReader 实例（可为空）
         * :return: 无
         */
        val r = reader ?: return
        for (i in 0 until 8) {
            val img = runCatching { r.acquireNextImage() }.getOrNull() ?: break
            runCatching { img.close() }
        }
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
