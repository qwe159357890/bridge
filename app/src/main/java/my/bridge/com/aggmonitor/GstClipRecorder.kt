package my.bridge.com.aggmonitor

import java.io.File
import java.util.Date
import java.util.Locale
import java.io.FileOutputStream
import java.text.SimpleDateFormat

import org.json.JSONObject

import my.bridge.com.core.common.DiagLog

private const val TAG = "聚合监控[GST]"

/**
 * GST-G360-CM 事件录像剪辑器（移植自参考项目 gst_sd_remote.fetch_clip）。
 *
 * 流程：解析事件起止区间 → relay 登录 → ClientCmd f1=1 回放 → 收集 HEVC 帧与
 * A-law 音频 → 复用直播同款 GstTsMuxer/GstAudioEncoder 写入本地 MPEG-TS 文件
 * （含 AAC 音频），供应用内 ExoPlayer 直接播放。
 *
 * 与缩略图共用 GstSdThumbnail.sdLock 全局串行，避免同设备并发回放被设备拒绝。
 */
object GstClipRecorder {

    /** 单段录像最长等待上限（毫秒），防止回放异常时无限阻塞。 */
    private const val MAX_WAIT_LIMIT_MS = 180_000L

    /** 计算事件录像缓存文件（按事件 msg_id 与事件起始时分秒命名）。 */
    fun clipFile(context: android.content.Context, message: AggMessage): File {
        val safe = AggMessageStore.cacheName(message).ifBlank { "unknown" }
        val hhmmss = if (message.vStart > 0) {
            runCatching { SimpleDateFormat("HHmmss", Locale.US).format(Date(message.vStart)) }.getOrDefault("000000")
        } else {
            "000000"
        }
        return File(AggPrefs.clipDir(context), "gst_clip_${safe}_${hhmmss}.ts")
    }

    /**
     * 拉取并缓存某条 GST 告警的事件录像（阻塞调用，需在 IO 线程执行）。
     *
     * @param context 应用上下文
     * @param message GST 告警消息（需带 msgId；vStart/vEnd 缺失时会回查时间轴）
     * @param progress 可选进度回调 (已拉秒数, 需拉秒数)
     * @return (缓存文件或 null, 失败说明；成功为空串)
     */
    fun fetch(
        context: android.content.Context,
        message: AggMessage,
        progress: ((Double, Double) -> Unit)? = null,
    ): Pair<File?, String> {
        GstSdThumbnail.requestBgCancel()
        try {
        return synchronized(GstSdThumbnail.sdLock) {
        GstSdThumbnail.clearBgCancel()
        val cache = clipFile(context, message)
        if (cache.exists() && cache.length() > 0) {
            DiagLog.i(TAG, "[GST] 事件录像命中缓存：${cache.name}（${cache.length()}B）")
            val dur = ((message.vEnd - message.vStart).coerceAtLeast(1000L)) / 1000.0
            progress?.invoke(dur, dur)
            return cache to ""
        }
        val resolved = if (message.vStart > 0 && message.vEnd > message.vStart) {
            message.vStart to message.vEnd
        } else {
            GstCloud.resolveEventRange(context, message)
        }
        val startMs = resolved.first
        val endMs = resolved.second
        if (startMs <= 0 || endMs <= startMs) return null to "该告警缺少可回放的录像时间范围"
        val need = ((endMs - startMs) / 1000.0).coerceAtLeast(1.0)
        progress?.invoke(0.0, need)
        val maxWaitMs = maxOf(12_000L, (need * 2).toLong() * 1000L + 10_000L).coerceAtMost(MAX_WAIT_LIMIT_MS)
        val tone = runCatching { GstCloud.getToken(context) }.getOrElse { e ->
            DiagLog.w(TAG, "[GST] 事件录像获取 token 失败：${e.message}")
            return null to "和家亲登录态不可用，无法拉取事件录像"
        }
        if (tone.isBlank()) return null to "和家亲登录态不可用，无法拉取事件录像"
        val opened = runCatching { GstRelay.openRelaySocket(tone) }.getOrElse { e ->
            DiagLog.w(TAG, "[GST] 事件录像 relay 连接失败：${e.message}")
            return null to "relay 连接失败：${e.message}"
        }
        val sock = opened.first
        val cid = opened.second
        val tmp = File(cache.parentFile, cache.name + ".tmp")
        var out: FileOutputStream? = null
        var encoder: GstAudioEncoder? = null
        try {
            tmp.parentFile?.mkdirs()
            val os = FileOutputStream(tmp)
            out = os
            val mux = GstTsMuxer(null, false) { bytes -> runCatching { os.write(bytes) } }
            val enc = GstAudioEncoder(mux)
            val audioOk = enc.start()
            if (audioOk) {
                encoder = enc
                mux.audioEnabled = true
            } else {
                mux.audioEnabled = false
            }
            val payload = JSONObject()
                .put("hd_sd", 1)
                .put("start_time", startMs)
                .put("end_time", endMs)
                .toString()
            DiagLog.i(
                TAG,
                "[GST] 事件录像回放开始：event=${message.msgId} 范围=$startMs~$endMs（${"%.1f".format(need)}s）cid=$cid",
            )
            GstRelay.send(sock, GstRelay.buildClientCmdFrame(1, cid, payload))
            val t0 = System.currentTimeMillis()
            var lastPing = t0
            var lastRx = 0L
            var firstVideoMs: Long? = null
            var lastVideoMs = 0L
            var videoFrames = 0
            var audioPackets = 0
            var endSeenAt = 0L
            var playError = ""
            while (System.currentTimeMillis() - t0 < maxWaitMs) {
                val now = System.currentTimeMillis()
                if (now - lastPing >= 15_000L) {
                    runCatching { GstRelay.send(sock, GstRelay.buildPingFrame()) }
                    lastPing = now
                }
                if (videoFrames > 0 && lastVideoMs > endMs) {
                    if (endSeenAt == 0L) endSeenAt = now
                    if (now - endSeenAt >= 800L) break
                }
                if (videoFrames > 0 && lastRx > 0 && now - lastRx >= 3000L) {
                    DiagLog.i(TAG, "[GST] 事件录像回放流空闲 3s，提前结束收集")
                    break
                }
                val body = GstRelay.readFrame(sock, 500) ?: continue
                val top = GstPb.fieldsMap(body)
                if (top.containsKey(8)) {
                    val sc = GstRelay.parseServerCmd(body)
                    if (sc != null) {
                        if (sc.type == 30 && sc.msg.contains("start_play") && videoFrames == 0) {
                            playError = "设备拒绝开播: ${sc.msg}"
                            DiagLog.w(TAG, "[GST] $playError")
                            break
                        }
                        DiagLog.w(
                            TAG,
                            "[GST] 事件录像回放期间 ServerCmd type=${sc.type} error=${sc.errorCode} msg=${sc.msg.take(120)}",
                        )
                    }
                    continue
                }
                if (!top.containsKey(5)) continue
                val mp = GstRelay.extractMediaPackage(body) ?: continue
                if (mp.type == 2 && mp.payload.isNotEmpty()) {
                    lastRx = now
                    val ts = mp.f10 ?: (startMs + (mp.f6 ?: 0L))
                    lastVideoMs = maxOf(lastVideoMs, ts)
                    val key = isKeyFrame(mp.payload)
                    if (mux.isStarted || key) {
                        if (firstVideoMs == null) firstVideoMs = ts
                        mux.writeVideo(mp.payload, ts, key)
                        videoFrames++
                        val done = ((ts - startMs) / 1000.0).coerceIn(0.0, need)
                        progress?.invoke(done, need)
                    }
                } else if (mp.type == 1 && mp.payload.isNotEmpty() && audioOk && mux.isStarted) {
                    lastRx = now
                    val offMs = mp.f6 ?: 0L
                    val absMs = startMs + offMs
                    val base = firstVideoMs
                    if (base == null || absMs >= base) {
                        enc.feed(mp.payload, absMs)
                        audioPackets++
                    }
                }
            }
            // 给音频编码线程留出排空队列的时间，再停止编码器
            Thread.sleep(400)
            runCatching { encoder?.stop() }
            encoder = null
            os.flush()
            os.close()
            out = null
            if (videoFrames == 0) {
                tmp.delete()
                return null to playError.ifBlank { "未找到该时段的 SD 卡录像（可能未插卡或该时段无录像）" }
            }
            if (tmp.length() <= 0) {
                tmp.delete()
                return null to "事件录像内容为空"
            }
            if (cache.exists()) cache.delete()
            if (!tmp.renameTo(cache)) {
                tmp.copyTo(cache, overwrite = true)
                tmp.delete()
            }
            progress?.invoke(need, need)
            DiagLog.i(
                TAG,
                "[GST] 事件录像已生成：event=${message.msgId} 视频帧=$videoFrames 音频包=$audioPackets " +
                    "大小=${cache.length()}B 文件=${cache.name}",
            )
            cache to ""
        } catch (e: Exception) {
            DiagLog.w(TAG, "[GST] 事件录像拉取失败：event=${message.msgId} ${e.message}")
            runCatching { tmp.delete() }
            null to "拉取事件录像失败：${e.message}"
        } finally {
            runCatching { encoder?.stop() }
            runCatching { out?.close() }
            runCatching { GstRelay.stopPlayback(sock, cid, drain = true) }
            runCatching { sock.close() }
        }
        }
        } finally {
            GstSdThumbnail.clearBgCancel()
        }
    }

    /** 判断 HEVC AnnexB 帧是否包含关键帧/参数集（VPS/SPS/PPS 或 IRAP 类型 16..23）。 */
    private fun isKeyFrame(payload: ByteArray): Boolean {
        var i = 0
        val n = payload.size
        while (i + 3 < n) {
            if (payload[i].toInt() == 0 && payload[i + 1].toInt() == 0) {
                var scLen = 0
                if (payload[i + 2].toInt() == 1) {
                    scLen = 3
                } else if (payload[i + 2].toInt() == 0 && payload[i + 3].toInt() == 1) {
                    scLen = 4
                }
                if (scLen > 0) {
                    val hIdx = i + scLen
                    if (hIdx < n) {
                        val type = (payload[hIdx].toInt() and 0xFF) shr 1
                        if (type in 16..23 || type in 32..34) return true
                    }
                    i = hIdx
                    continue
                }
            }
            i++
        }
        return false
    }
}
