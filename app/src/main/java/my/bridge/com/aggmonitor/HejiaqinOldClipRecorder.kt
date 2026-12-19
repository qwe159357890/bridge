package my.bridge.com.aggmonitor

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.text.SimpleDateFormat

import my.bridge.com.core.common.DiagLog

private const val TAG = "聚合监控"

/**
 * 和家亲老款 CM2P-S 告警事件录像剪辑器（移植自参考项目 client/hejiaqin/clip.py +
 * scripts/hejiaqin_test/pc_alarm_card_clip.py + pc_tf_playback_view.py）。
 *
 * 链路：告警 vStartTime/vEndTime（±5s）→ getDeviceTFInfo 查 SD 卡录像分段 →
 * closeTFLiveTransfer/getTFLiveAddress/playTFLive(seek) 开回放会话 → 按 TS 视频 PTS
 * 计数拉取原始 TS 字节 → 本地 TS 缓存（应用内 ExoPlayer 直接播放，免 ffmpeg 转封装）。
 *
 * 与参考端一致的负缓存：无卡 5 分钟 TTL、单条确认无录像本会话不再重试；全局串行。
 */
object HejiaqinOldClipRecorder {

    /** 事件前后各补的秒数（与 App/脚本一致）。 */
    private const val CLIP_PAD = 5.0

    /** 单次剪辑最多回放会话数（防死循环）。 */
    private const val MAX_SESSIONS = 30

    /** 会话无内容时垫待毫秒数。 */
    private const val SESSION_GAP_SLEEP_MS = 2000L

    /** 上游读超时（秒）：健康流持续有数据，3 秒无数据视为停滞。 */
    private const val STALL_READ_TIMEOUT_S = 3L

    /** 全局串行锁：SD 卡回放为设备单路资源。 */
    private val serialLock = Any()

    /** 无卡负缓存：SN -> 解禁时间毫秒。 */
    private val noCardUntil = ConcurrentHashMap<String, Long>()

    /** 无录像单条负缓存：msg_id 集合（本会话内不再重试）。 */
    private val clipFailed = ConcurrentHashMap.newKeySet<String>()

    /** 流式拉取客户端（短读超时识别停滞）。 */
    private val streamClient: OkHttpClient by lazy {
        AggHttp.trustAllClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(STALL_READ_TIMEOUT_S, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** 内部：SD 卡录像分段（秒）。 */
    private data class Segment(val start: Long, val end: Long)

    /** 计算某条老款告警事件录像缓存路径（TS 文件，按 msgId + 事件起始时分秒）。 */
    fun clipFile(context: Context, message: AggMessage): File {
        val safe = AggMessageStore.cacheName(message).ifBlank { "unknown" }
        val hhmmss = if (message.vStart > 0) {
            runCatching { SimpleDateFormat("HHmmss", Locale.US).format(Date(message.vStart)) }.getOrDefault("000000")
        } else {
            "000000"
        }
        return File(AggPrefs.clipDir(context), "clip_${safe}_${hhmmss}.ts")
    }

    /**
     * 拉取并缓存老款 CM2P-S 告警事件录像（阻塞调用，须在 IO 线程执行）。
     *
     * @param context 应用上下文
     * @param jwt 该设备区域 JWT
     * @param dcs 该设备区域 DCS 基址
     * @param sn 设备 SN
     * @param userId 账号手机号（userId）
     * @param message 告警消息（vStart/vEnd 毫秒）
     * @param progress 进度回调 (已拉秒数, 需拉秒数)
     * @return (缓存文件或 null, 失败说明)
     */
    fun fetch(
        context: Context,
        jwt: String,
        dcs: String,
        sn: String,
        userId: String,
        message: AggMessage,
        progress: ((Double, Double) -> Unit)? = null,
    ): Pair<File?, String> {
        val mid = message.msgId
        if (mid in clipFailed) return null to "该时段已确认不在 SD 卡录像范围内"
        if (System.currentTimeMillis() < (noCardUntil[sn] ?: 0L)) {
            return null to "未检测到 SD 卡（请确认摄像头已插卡）"
        }
        val cache = clipFile(context, message)
        if (cache.exists() && cache.length() > 0) {
            val dur = ((message.vEnd - message.vStart).coerceAtLeast(1000L)) / 1000.0
            progress?.invoke(dur, dur)
            DiagLog.i(TAG, "[和家亲] 老款事件录像命中缓存：${cache.name}（${cache.length()}B）")
            return cache to ""
        }
        val vStart = message.vStart
        val vEnd = message.vEnd
        if (vStart <= 0 || vEnd <= vStart) return null to "该告警缺少事件录像时段信息"
        if (jwt.isBlank() || dcs.isBlank()) return null to "和家亲区域签名不可用（请重新登录）"
        val base = dcs.trimEnd('/')
        val headers = linkedMapOf(
            "AuthorizationJwtoken" to jwt,
            "macId" to sn,
            "User-Agent" to "okhttp/4.11.0",
        )
        val tmp = File(cache.parentFile, cache.name + ".tmp.ts")
        synchronized(serialLock) {
            if (cache.exists() && cache.length() > 0) return cache to ""
            try {
                val segs = querySegments(base, sn, headers)
                if (segs.isEmpty()) {
                    noCardUntil[sn] = System.currentTimeMillis() + 300_000L
                    return null to "未检测到 SD 卡录像（请确认摄像头已插卡且录像功能开启）"
                }
                val recStart = segs.first().start
                val segEnd = segs.last().end
                var evStart = vStart / 1000.0 - CLIP_PAD
                var evEnd = minOf(vEnd / 1000.0 + CLIP_PAD, segEnd.toDouble())
                evStart = maxOf(evStart, recStart.toDouble())
                val dur = evEnd - evStart
                if (dur <= 1.0) {
                    clipFailed.add(mid)
                    return null to "该时段不在 SD 卡录像范围内（已被覆盖或录像未开始）"
                }
                tmp.delete()
                var got = 0.0
                var pos = evStart
                var rounds = 0
                try {
                    FileOutputStream(tmp).use { fout ->
                        while (got < dur && pos < segEnd && rounds < MAX_SESSIONS) {
                            rounds++
                            val url = openSession(base, sn, userId, headers, pos.toInt())
                            if (url.isNullOrBlank()) {
                                DiagLog.w(TAG, "[和家亲] 老款事件录像会话开启失败，垫待后重试（第 $rounds 轮）")
                                Thread.sleep(SESSION_GAP_SLEEP_MS)
                                continue
                            }
                            val advanced = consumeUntil(url, fout, dur - got, got, dur, progress)
                            if (advanced <= 0.5) {
                                DiagLog.i(TAG, "[和家亲] 老款事件录像会话无内容，垫待 ${SESSION_GAP_SLEEP_MS}ms 重试（第 $rounds 轮）")
                                Thread.sleep(SESSION_GAP_SLEEP_MS)
                                continue
                            }
                            got += advanced
                            pos += advanced
                            progress?.invoke(got, dur)
                            DiagLog.i(TAG, "[和家亲] 老款事件录像已拉 ${"%.1f".format(got)}/${"%.1f".format(dur)}s（第 $rounds 轮）")
                        }
                    }
                } finally {
                    closeTF(base, sn, userId, headers)
                }
                if (got < minOf(3.0, dur)) {
                    tmp.delete()
                    return null to "该时段录像不可用（SD 卡可能已循环覆盖）"
                }
                if (tmp.length() <= 0L) {
                    tmp.delete()
                    return null to "事件录像内容为空"
                }
                if (cache.exists()) cache.delete()
                if (!tmp.renameTo(cache)) {
                    tmp.copyTo(cache, overwrite = true)
                    tmp.delete()
                }
                DiagLog.i(
                    TAG,
                    "[和家亲] 老款事件录像已生成：${cache.name}（${cache.length()}B，内容 ${"%.1f".format(got)}s，$rounds 段会话）",
                )
                return cache to ""
            } catch (e: Exception) {
                runCatching { tmp.delete() }
                DiagLog.w(TAG, "[和家亲] 老款事件录像拉取失败：${message.msgId} ${e.message}")
                return null to "拉取失败：${e.message}"
            }
        }
    }

    /** 内部：查询 SD 卡录像分段（getDeviceTFInfo，参数必须为秒）。 */
    private fun querySegments(base: String, sn: String, headers: Map<String, String>): List<Segment> {
        val now = System.currentTimeMillis() / 1000
        val body = "macId=${urlEnc(sn)}&startTime=${now - 86400}&endTime=$now"
        val text = AggHttp.postBody(
            "$base/dcs/device/getDeviceTFInfo", body,
            headers = headers,
            httpClient = AggHttp.trustAllClient,
            contentType = "application/x-www-form-urlencoded",
        )
        val d = JSONObject(text)
        val data = d.optJSONObject("data") ?: return emptyList()
        val arr = data.optJSONArray("record_list") ?: return emptyList()
        val out = mutableListOf<Segment>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val s = o.optLong("start_time", 0L)
            val e = o.optLong("end_time", 0L)
            if (s > 0 && e > s) out.add(Segment(s, e))
        }
        out.sortBy { it.start }
        if (out.isEmpty()) DiagLog.w(TAG, "[和家亲] getDeviceTFInfo 无有效分段：${text.take(160)}")
        return out
    }

    /** 内部：释放旧回放会话（失败忽略）。 */
    private fun closeTF(base: String, sn: String, userId: String, headers: Map<String, String>) {
        runCatching {
            val body = "macId=${urlEnc(sn)}&userId=${urlEnc(userId)}"
            AggHttp.postBody(
                "$base/dcs/device/closeTFLiveTransfer", body,
                headers = headers,
                httpClient = AggHttp.trustAllClient,
                contentType = "application/x-www-form-urlencoded",
            )
        }
    }

    /** 内部：开启回放会话并 seek 到指定秒位置，返回上游 _REC0 流地址。 */
    private fun openSession(
        base: String,
        sn: String,
        userId: String,
        headers: Map<String, String>,
        posSec: Int,
    ): String? {
        closeTF(base, sn, userId, headers)
        val addrUrl = "$base/dcs/device/getTFLiveAddress?macId=${urlEnc(sn)}&userId=${urlEnc(userId)}"
        val addrText = AggHttp.get(addrUrl, headers, AggHttp.trustAllClient)
        val addr = JSONObject(addrText)
        val data = addr.optJSONObject("data") ?: return null
        val url = data.optString("flv_url").ifBlank { data.optString("url") }
        if (url.isBlank()) {
            DiagLog.w(TAG, "[和家亲] getTFLiveAddress 无流地址：${addrText.take(160)}")
            return null
        }
        val playBody = "macId=${urlEnc(sn)}&userId=${urlEnc(userId)}&startTime=$posSec"
        val playText = AggHttp.postBody(
            "$base/dcs/device/playTFLive", playBody,
            headers = headers,
            httpClient = AggHttp.trustAllClient,
            contentType = "application/x-www-form-urlencoded",
        )
        DiagLog.i(TAG, "[和家亲] 老款事件录像会话 seek=${posSec}s：${playText.take(80)}")
        return url
    }

    /**
     * 内部：消费一个上游 TS 回放流直到内容秒数满足 need。
     *
     * @return 本会话实际推进的内容秒数（按视频 PTS 90kHz 计算）
     */
    private fun consumeUntil(
        url: String,
        fout: FileOutputStream,
        need: Double,
        baseGot: Double,
        totalDur: Double,
        progress: ((Double, Double) -> Unit)?,
    ): Double {
        var ptsBase: Long? = null
        var ptsLast: Long? = null
        var lastReport = 0.0
        var pending = ByteArray(0)
        val req = Request.Builder().url(url).get().build()
        try {
            streamClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    DiagLog.w(TAG, "[和家亲] 老款回放上游 HTTP ${resp.code}")
                    return 0.0
                }
                val body = resp.body ?: return 0.0
                val input = body.byteStream()
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = try {
                        input.read(buf)
                    } catch (e: SocketTimeoutException) {
                        break
                    } catch (e: Exception) {
                        if (e is InterruptedException) throw e
                        break
                    }
                    if (n <= 0) break
                    fout.write(buf, 0, n)
                    pending = appendBytes(pending, buf, n)
                    val (pts, consumed) = extractPts(pending)
                    if (consumed > 0) pending = pending.copyOfRange(consumed, pending.size)
                    if (pts != null) {
                        if (ptsBase == null) ptsBase = pts
                        ptsLast = pts
                        val cur = (ptsLast - ptsBase) / 90000.0
                        if (cur >= need) return cur
                        if (cur - lastReport >= 1.0) {
                            lastReport = cur
                            runCatching { progress?.invoke(baseGot + cur, totalDur) }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            DiagLog.w(TAG, "[和家亲] 老款回放会话异常：${e.message}")
        }
        val base = ptsBase
        val last = ptsLast
        return if (base == null || last == null) 0.0 else maxOf(0.0, (last - base) / 90000.0)
    }

    /** 内部：追加字节缓冲（保持原有剩余对齐数据）。 */
    private fun appendBytes(old: ByteArray, extra: ByteArray, len: Int): ByteArray {
        val out = ByteArray(old.size + len)
        System.arraycopy(old, 0, out, 0, old.size)
        System.arraycopy(extra, 0, out, old.size, len)
        return out
    }

    /**
     * 内部：解析 TS 188 字节包中的视频 PTS（完整移植参考脚本 extract_pts）。
     *
     * @return (本次新解析到的最大 PTS 或 null, 可安全丢弃的字节数)
     */
    private fun extractPts(buf: ByteArray): Pair<Long?, Int> {
        var maxPts: Long? = null
        var pos = 0
        var consumed = 0
        val n = buf.size
        while (true) {
            var idx = -1
            var i = pos
            while (i < n) {
                if (buf[i] == 0x47.toByte()) {
                    idx = i
                    break
                }
                i++
            }
            if (idx < 0 || idx + 188 > n) {
                consumed = pos
                break
            }
            if (idx + 188 < n && buf[idx + 188] != 0x47.toByte()) {
                pos = idx + 1
                continue
            }
            val pusi = (buf[idx + 1].toInt() ushr 6) and 1
            val afFlag = (buf[idx + 3].toInt() ushr 5) and 1
            var off = 4
            if (afFlag == 1) off += 1 + (buf[idx + 4].toInt() and 0xFF)
            val payloadLen = 188 - off
            if (pusi == 1 && payloadLen > 14) {
                val ps = idx + off
                if (buf[ps] == 0.toByte() && buf[ps + 1] == 0.toByte() && buf[ps + 2] == 1.toByte()) {
                    val streamId = buf[ps + 3].toInt() and 0xFF
                    if (streamId in 0xE0..0xEF && (buf[ps + 7].toInt() and 0x80) != 0) {
                        val p0 = buf[ps + 9].toInt() and 0xFF
                        val p1 = buf[ps + 10].toInt() and 0xFF
                        val p2 = buf[ps + 11].toInt() and 0xFF
                        val p3 = buf[ps + 12].toInt() and 0xFF
                        val p4 = buf[ps + 13].toInt() and 0xFF
                        val pts = (((p0 ushr 1) and 0x07).toLong() shl 30) or
                            (p1.toLong() shl 22) or
                            (((p2 ushr 1) and 0x7F).toLong() shl 15) or
                            (p3.toLong() shl 7) or
                            (p4 ushr 1).toLong()
                        maxPts = if (maxPts == null) pts else maxOf(maxPts, pts)
                    }
                }
            }
            pos = idx + 188
            consumed = pos
        }
        return maxPts to consumed
    }

    /** 内部：URL 编码（空格编码为 %20）。 */
    private fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
