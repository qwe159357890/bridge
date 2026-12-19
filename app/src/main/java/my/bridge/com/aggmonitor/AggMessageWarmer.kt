package my.bridge.com.aggmonitor

import android.content.Context

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ConcurrentHashMap

import my.bridge.com.core.common.DiagLog

private const val TAG = "聚合监控"

/**
 * 告警消息媒体落盘缓存预热器（移植参考项目 client/msg_cache_warmer.py）。
 *
 * 背景：Wosee OSS 签名约 7 天（实测更短）、乔安 OBS 约 90 分钟、大华保留期约 20 分钟，
 * 不立即缓存则过期后永久丢图；本预热器在消息落库后后台串行下载/解密到本地缓存目录。
 *
 * 关键机制：
 * - 单后台线程串行下载，限流 PACE=250ms；快慢双队列（15 分钟内新鲜消息走快车道）；
 * - 单张 120 秒硬超时（子线程 join），卡死不拖垮串行队列；
 * - 失败台账持久化（普通平台累计 3 次不再自动重试；GST 一次失败即定论）；
 * - 30 天保留期清理 + JPEG 魔数校验（坏缓存自动清掉重下）；
 * - 历史缺口扫描 warmMissing（首轮轮询成功后每会话一次）。
 */
object AggMessageWarmer {

    /** 相邻下载间隔（毫秒）：串行限流防打爆云端。 */
    private const val PACE_MS = 250L

    /** 单张下载硬超时（毫秒）：防止原生/网络卡死拖垮串行队列。 */
    private const val DOWNLOAD_TIMEOUT_MS = 120_000L

    /** 失败台账上限：累计失败满 3 次不再自动重试。 */
    const val FAIL_LEDGER_MAX_TRIES = 3

    /** 缓存保留期（天）。 */
    const val CACHE_MAX_AGE_DAYS = 30

    /** 新鲜消息快车道窗口（秒）。 */
    private const val FRESH_WINDOW_SEC = 900L

    /** 事件录像剪辑保留期（天）与目录总量上限（500MB）。 */
    private const val CLIP_MAX_AGE_DAYS = 30
    private const val CLIP_MAX_TOTAL_BYTES = 500L * 1024L * 1024L

    /** 队列任务（携带重试计数，随消息走）。 */
    private data class Task(val msg: AggMessage, val tries: Int = 0)

    /** 预热器实时统计（纯内存读取，供 UI 2 秒刷新，不查库）。 */
    data class WarmStats(
        val pending: Int,
        val total: Int,
        val ok: Int,
        val fail: Int,
        val busy: Boolean,
        val missing: Int,
        val perm: Int,
    )

    /** 管理清理结果（消息条数 / 台账行数 / 文件数）。 */
    data class PurgeResult(val msgs: Int, val ledger: Int, val thumbs: Int)

    /** 深度清理结果（消息条数 / 文件数）。 */
    data class DeepResult(val msgs: Int, val thumbs: Int)

    /** 图片获取结果（本地缓存文件 + 失败原因白话文案）。 */
    data class MediaResult(val file: File?, val reason: String)

    /** 内部下载结果（是否成功 + 是否一次失败即定论 + 是否被前台抢占稍后重试）。 */
    private data class DownloadOutcome(
        val ok: Boolean,
        val permanent: Boolean = false,
        val retryLater: Boolean = false,
    )

    private val lock = Any()

    /** 快车道（新鲜消息优先，抢在服务端删图前拉回本地）。 */
    private val fastQueue = LinkedBlockingQueue<Task>()

    /** 普通队列（历史补齐）。 */
    private val slowQueue = LinkedBlockingQueue<Task>()

    /** 已在队列/已处理过的缓存名（会话内去重）。 */
    private val enqueued = ConcurrentHashMap.newKeySet<String>()

    /** 本会话下载失败的缓存名（不再重试）。 */
    private val failed = ConcurrentHashMap.newKeySet<String>()

    /** 已深度清理的缓存名（队列残留项直接丢弃，防删后又被下回来）。 */
    private val purged = ConcurrentHashMap.newKeySet<String>()

    /** 正在下载中的缓存名（卡片直下与后台预热并发去重，避免同图翻倍下载）。 */
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var workerStarted = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var statTotal = 0

    @Volatile
    private var statOk = 0

    @Volatile
    private var statFail = 0

    @Volatile
    private var lastMissing = 0

    @Volatile
    private var permCache = 0

    @Volatile
    private var permCacheAt = 0L

    /** 刷新台账确认无图数量缓存（节流 2 秒；供 stats 无阻塞读取）。 */
    private fun refreshPermCache(context: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - permCacheAt < 2000L) return
        permCacheAt = now
        permCache = runCatching { AggMessageStore.thumbFailCount(context, 1) }.getOrDefault(permCache)
    }

    /** 取预热队列实时统计（纯内存，不查库，可安全在主线程高频调用）。 */
    fun stats(): WarmStats {
        val pending = fastQueue.size + slowQueue.size
        val total = maxOf(statTotal, statOk + statFail + pending)
        return WarmStats(
            pending = pending,
            total = total,
            ok = statOk,
            fail = statFail,
            busy = pending > 0,
            missing = lastMissing,
            perm = permCache,
        )
    }

    /** 内部：从快/慢队列移除指定缓存名任务并同步扣减计数（清理联动核心）。 */
    private fun purgeQueued(names: Set<String>): Int {
        if (names.isEmpty()) return 0
        var dropped = 0
        val fastKept = ArrayList<Task>()
        val fastAll = ArrayList<Task>()
        fastQueue.drainTo(fastAll)
        for (t in fastAll) {
            val n = AggMessageStore.cacheName(t.msg)
            if (n in names || n in purged) {
                enqueued.remove(n)
                statTotal = maxOf(0, statTotal - 1)
                dropped++
            } else {
                fastKept.add(t)
            }
        }
        if (fastKept.isNotEmpty()) fastQueue.addAll(fastKept)
        val slowKept = ArrayList<Task>()
        val slowAll = ArrayList<Task>()
        slowQueue.drainTo(slowAll)
        for (t in slowAll) {
            val n = AggMessageStore.cacheName(t.msg)
            if (n in names || n in purged) {
                enqueued.remove(n)
                statTotal = maxOf(0, statTotal - 1)
                dropped++
            } else {
                slowKept.add(t)
            }
        }
        if (slowKept.isNotEmpty()) slowQueue.addAll(slowKept)
        return dropped
    }

    /** 内部：清理后重置本轮补图统计（只保留清理后仍排队的任务数，避免旧统计与队列口径错位）。 */
    private fun resetSessionStats(context: Context) {
        val pending = fastQueue.size + slowQueue.size + inFlight.size
        statTotal = pending
        statOk = 0
        statFail = 0
        lastMissing = runCatching { countMissingFiles(context) }.getOrDefault(0)
    }

    /** 内部：重算当前仍缺失缩略图的真实缺口数（清理后联动刷新统计口径）。 */
    private fun countMissingFiles(context: Context): Int {
        var missing = 0
        for (plat in listOf(
            AggPlatform.WOSEE, AggPlatform.QIAOAN, AggPlatform.DAHUA,
            AggPlatform.HEJIAQIN, AggPlatform.XIAOYI,
        )) {
            for (did in AggMessageStore.getDevices(context, plat)) {
                for (m in AggMessageStore.getItems(context, plat, did)) {
                    if (tooOld(m)) continue
                    if (!m.hasMediaHint) continue
                    val name = AggMessageStore.cacheName(m)
                    if (AggPrefs.msgCacheFile(context, name).exists()) continue
                    if (AggPrefs.msgBigCacheFile(context, name).exists()) continue
                    if (AggMessageStore.thumbFailTries(context, name) >= FAIL_LEDGER_MAX_TRIES) continue
                    missing++
                }
            }
        }
        return missing
    }

    /**
     * 消息卡片直下缩略图（可见卡片立即加载，不必排长队等历史补齐）。
     *
     * 与后台预热共用同一套下载/解密/落盘逻辑，并用 inFlight 去重；失败只记本会话
     * failed（GST 一次失败即记满台账），不污染本轮补齐统计。
     *
     * @return true 表示缩略图/大图缓存文件已就绪（可被卡片展示）
     */
    fun fetchCardThumb(context: Context, msg: AggMessage): Boolean {
        if (msg.platform == AggPlatform.QLY || !msg.hasMediaHint) return false
        appContext = context.applicationContext
        val ctx = appContext!!
        val name = AggMessageStore.cacheName(msg)
        if (name in purged) return false
        val thumb = AggPrefs.msgCacheFile(ctx, name)
        if (thumb.exists() && thumb.length() > 0) return true
        val big = AggPrefs.msgBigCacheFile(ctx, name)
        if (big.exists() && big.length() > 0) return true
        if (name in failed) return false
        if (AggMessageStore.thumbFailTries(ctx, name) >= FAIL_LEDGER_MAX_TRIES) return false
        if (!inFlight.add(name)) return false
        try {
            val outcome = runCatching { downloadTask(ctx, msg, name) }
                .getOrElse { e ->
                    DiagLog.w(TAG, "[消息缓存] 卡片直下异常（${msg.platform.label} $name）：${e.message}")
                    DownloadOutcome(ok = false)
                }
            if (outcome.ok) {
                AggMessageStore.thumbFailClear(ctx, name)
                refreshPermCache(ctx)
                return true
            }
            if (outcome.retryLater) {
                // 卡片直下被前台录像抢占：交回预热队列，等 SD 会话空闲后自动重试
                runCatching { enqueue(ctx, listOf(msg)) }
            } else {
                failed.add(name)
                if (outcome.permanent) {
                    AggMessageStore.thumbFailRecord(ctx, name, FAIL_LEDGER_MAX_TRIES)
                    refreshPermCache(ctx, force = true)
                }
            }
            return false
        } finally {
            inFlight.remove(name)
        }
    }

    /** 判断某缓存名本会话是否已失败或已深度清理（供卡片停止轮询等待）。 */
    fun isFailed(cacheName: String): Boolean = cacheName in failed || cacheName in purged

    /** 内部：判断消息是否超过保留期（超期不入队，防清理后重下死循环）。 */
    private fun tooOld(msg: AggMessage, maxAgeDays: Int = CACHE_MAX_AGE_DAYS): Boolean {
        val ts = msg.startTs
        return ts > 0 && ts < System.currentTimeMillis() / 1000 - maxAgeDays * 86400L
    }

    /** 内部：判断消息是否在新鲜窗口内（快车道准入）。 */
    private fun isFresh(msg: AggMessage): Boolean {
        val ts = msg.startTs
        return ts > 0 && ts >= System.currentTimeMillis() / 1000 - FRESH_WINDOW_SEC
    }

    /** 入队一批消息（增量同步/逐设备回调后调用；已缓存/已排队/失败/台账满额自动跳过）。 */
    fun enqueue(context: Context, items: List<AggMessage>, fresh: Boolean = false) {
        if (items.isEmpty()) return
        appContext = context.applicationContext
        val ctx = appContext!!
        var n = 0
        for (m in items) {
            if (m.platform == AggPlatform.QLY) continue
            if (!m.hasMediaHint) continue
            if (tooOld(m)) continue
            val name = AggMessageStore.cacheName(m)
            if (name in enqueued || name in failed || name in purged) continue
            val tries = AggMessageStore.thumbFailTries(ctx, name)
            if (tries >= FAIL_LEDGER_MAX_TRIES) continue
            if (AggPrefs.msgCacheFile(ctx, name).exists()) continue
            if (AggPrefs.msgBigCacheFile(ctx, name).exists()) continue
            enqueued.add(name)
            val task = Task(m)
            if (fresh || isFresh(m)) fastQueue.put(task) else slowQueue.put(task)
            n++
        }
        if (n > 0) {
            statTotal += n
            ensureWorker()
            DiagLog.i(TAG, "[消息缓存] 排队 $n 张缩略图待缓存（队列 ${fastQueue.size + slowQueue.size}）")
        }
    }

    /** 懒启动单实例下载线程。 */
    private fun ensureWorker() {
        synchronized(lock) {
            if (workerStarted) return
            workerStarted = true
        }
        Thread({ workerLoop() }, "agg-msg-warmer").apply {
            isDaemon = true
            start()
        }
    }

    /** 串行下载工作线程：循环体整体兜底，任何异常都不允许杀掉 worker。 */
    private fun workerLoop() {
        while (true) {
            try {
                val task = fastQueue.poll() ?: slowQueue.poll(5, TimeUnit.SECONDS) ?: continue
                val msg = task.msg
                val ctx = appContext ?: continue
                val name = AggMessageStore.cacheName(msg)
                if (name in purged) {
                    // 深度清理后的队列残留：直接跳过并同步扣减本会话总数，避免“剩多于共”
                    enqueued.remove(name)
                    statTotal = maxOf(0, statTotal - 1)
                    continue
                }
                // 卡片正在直下同一张图：让行稍后重试，避免同图并发翻倍
                if (name in inFlight) {
                    if (task.tries < 20) slowQueue.put(task.copy(tries = task.tries + 1))
                    Thread.sleep(PACE_MS)
                    continue
                }
                // 卡片直下已判定失败（会话级）：这里同步记一次失败并结束该任务
                if (name in failed) {
                    enqueued.remove(name)
                    statFail++
                    continue
                }
                val adapter = AggMonitorStore.adapter(msg.platform)
                // 乔安解密依赖适配器在线（自动登录完成前不误标失败，回队尾最多重试 20 次）
                if (msg.platform == AggPlatform.QIAOAN && adapter.state != AggAccountState.ONLINE) {
                    if (task.tries < 20) {
                        slowQueue.put(task.copy(tries = task.tries + 1))
                        Thread.sleep(PACE_MS)
                        continue
                    }
                    DiagLog.w(TAG, "[消息缓存] 缓存下载放弃（乔安适配器长时间未就绪）：${msg.msgId}")
                }
                val outcome = try {
                    inFlight.add(name)
                    runDownloadWithTimeout(ctx, msg, name)
                } finally {
                    inFlight.remove(name)
                }
                if (name in purged) {
                    enqueued.remove(name)
                    statTotal = maxOf(0, statTotal - 1)
                    continue
                }
                if (outcome.ok) {
                    statOk++
                    enqueued.remove(name)
                    AggMessageStore.thumbFailClear(ctx, name)
                } else if (outcome.retryLater) {
                    // 被前台事件录像抢占 SD 会话：不记失败台账，回慢队列稍后重试
                    DiagLog.i(TAG, "[消息缓存] 缩略图被前台录像抢占，稍后重试：$name")
                    if (task.tries < 20) {
                        slowQueue.put(task.copy(tries = task.tries + 1))
                    } else {
                        enqueued.remove(name)
                        failed.add(name)
                        statFail++
                        AggMessageStore.thumbFailRecord(ctx, name)
                    }
                } else {
                    enqueued.remove(name)
                    failed.add(name)
                    statFail++
                    AggMessageStore.thumbFailRecord(
                        ctx, name,
                        tries = if (outcome.permanent) FAIL_LEDGER_MAX_TRIES else null,
                    )
                }
                refreshPermCache(ctx)
            } catch (e: Throwable) {
                DiagLog.w(TAG, "[消息缓存] worker 循环异常（忽略并续跑）：${e.message}")
            } finally {
                runCatching { Thread.sleep(PACE_MS) }
            }
        }
    }

    /** 内部：在子线程执行单张下载并硬超时等待（超时记失败，不阻塞后续队列）。 */
    private fun runDownloadWithTimeout(ctx: Context, msg: AggMessage, name: String): DownloadOutcome {
        val holder = arrayOfNulls<DownloadOutcome>(1)
        val t = Thread({
            holder[0] = runCatching { downloadTask(ctx, msg, name) }
                .getOrElse { e ->
                    DiagLog.w(TAG, "[消息缓存] 下载异常（${msg.platform.label} $name）：${e.message}")
                    DownloadOutcome(ok = false)
                }
        }, "agg-msg-dl")
        t.isDaemon = true
        t.start()
        t.join(DOWNLOAD_TIMEOUT_MS)
        if (t.isAlive) {
            DiagLog.w(TAG, "[消息缓存] 下载超时（${DOWNLOAD_TIMEOUT_MS / 1000} 秒）：${msg.platform.label} $name")
            return DownloadOutcome(ok = false, permanent = msg.platform == AggPlatform.HEJIAQIN && GstCloud.isGstSn(msg.deviceId))
        }
        return holder[0] ?: DownloadOutcome(ok = false)
    }

    /** 内部：按平台策略下载/解密单张缩略图并落盘（乔安/GST 同时写大图缓存）。 */
    private fun downloadTask(ctx: Context, msg: AggMessage, name: String): DownloadOutcome {
        if (name in purged) return DownloadOutcome(ok = false)
        val thumbFile = AggPrefs.msgCacheFile(ctx, name)
        if (thumbFile.exists() && thumbFile.length() > 0) return DownloadOutcome(ok = true)
        val adapter = AggMonitorStore.adapter(msg.platform)
        val isGst = msg.platform == AggPlatform.HEJIAQIN && GstCloud.isGstSn(msg.deviceId)
        var bytes: ByteArray? = null
        var sameAsBig = false
        if (msg.platform == AggPlatform.HEJIAQIN && isGst) {
            val r = runCatching { adapter.fetchMessageThumbnailBytes(ctx, msg, false) }
            if (r.exceptionOrNull() is GstBgCancelledException) {
                return DownloadOutcome(ok = false, retryLater = true)
            }
            bytes = r.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                DiagLog.w(TAG, "[消息缓存] GST SD 缩略图无数据：$name")
                return DownloadOutcome(ok = false, permanent = true)
            }
            sameAsBig = true
        } else if (msg.platform == AggPlatform.DAHUA) {
            bytes = runCatching { adapter.fetchMessageThumbnailBytes(ctx, msg, false) }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                val fresh = runCatching { adapter.refreshMessageMedia(ctx, msg) }.getOrNull()
                if (fresh != null) {
                    bytes = runCatching { adapter.fetchMessageThumbnailBytes(ctx, fresh, false) }.getOrNull()
                }
            }
            if (bytes == null || bytes.isEmpty()) {
                DiagLog.w(TAG, "[消息缓存] 下载失败（大华重签/解密后仍无图）：$name")
                return DownloadOutcome(ok = false)
            }
        } else if (msg.platform == AggPlatform.QIAOAN) {
            bytes = runCatching { adapter.fetchMessageThumbnailBytes(ctx, msg, false) }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                val fresh = runCatching { adapter.refreshMessageMedia(ctx, msg) }.getOrNull()
                if (fresh != null) {
                    bytes = runCatching { adapter.fetchMessageThumbnailBytes(ctx, fresh, false) }.getOrNull()
                }
            }
            if (bytes == null || bytes.isEmpty()) {
                DiagLog.w(TAG, "[消息缓存] 下载失败（乔安重签后仍无图）：$name")
                return DownloadOutcome(ok = false)
            }
            sameAsBig = true
        } else {
            val url = msg.thumbnail.ifBlank { msg.imagePath }
            if (url.isBlank()) {
                DiagLog.w(TAG, "[消息缓存] 消息无图片直链：$name")
                return DownloadOutcome(ok = false)
            }
            bytes = downloadUrl(url)
            if ((bytes == null || bytes.isEmpty()) && msg.platform == AggPlatform.WOSEE) {
                val fresh = runCatching { adapter.refreshMessageMedia(ctx, msg) }.getOrNull()
                if (fresh != null) {
                    val url2 = fresh.thumbnail.ifBlank { fresh.imagePath }
                    if (url2.isNotBlank()) bytes = downloadUrl(url2)
                }
            }
            if (bytes == null || bytes.isEmpty()) {
                DiagLog.w(TAG, "[消息缓存] 下载失败（重签后仍无图，多为服务器已删）：${msg.platform.label} $name")
                return DownloadOutcome(ok = false)
            }
        }
        val data = bytes
        if (data == null || data.isEmpty()) {
            DiagLog.w(TAG, "[消息缓存] 下载结果为空：${msg.platform.label} $name")
            return DownloadOutcome(ok = false, permanent = isGst)
        }
        if (!isJpeg(data)) {
            DiagLog.w(TAG, "[消息缓存] 下载内容不是合法 JPEG：${msg.platform.label} $name（${data.size}B）")
            return DownloadOutcome(ok = false, permanent = isGst)
        }
        if (name in purged) return DownloadOutcome(ok = false)
        return try {
            thumbFile.parentFile?.mkdirs()
            thumbFile.writeBytes(data)
            if (sameAsBig) {
                AggPrefs.msgBigCacheFile(ctx, name).writeBytes(data)
            }
            DiagLog.i(TAG, "[消息缓存] 缩略图已落盘：${msg.platform.label} $name（${data.size}B）")
            DownloadOutcome(ok = true)
        } catch (e: Exception) {
            DiagLog.w(TAG, "[消息缓存] 写缓存文件失败：$name ${e.message}")
            DownloadOutcome(ok = false)
        }
    }

    /** 内部：按直链下载图片字节（信任全部证书客户端，统一 UA）。 */
    private fun downloadUrl(url: String): ByteArray? = runCatching {
        AggHttp.getBytes(url, mapOf("User-Agent" to "Mozilla/5.0"), AggHttp.trustAllClient)
    }.getOrNull()

    /** 内部：校验 JPEG 魔数（FF D8）。 */
    private fun isJpeg(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()

    /** 清理过期缓存文件（30 天保留期 + JPEG 魔数校验），返回删除文件数。 */
    fun cleanupExpired(context: Context, maxAgeDays: Int = CACHE_MAX_AGE_DAYS): Int {
        val dir = AggPrefs.thumbDir(context)
        if (!dir.exists()) return 0
        val cutoff = System.currentTimeMillis() - maxAgeDays * 86400L * 1000L
        var removed = 0
        dir.listFiles()?.forEach { f ->
            try {
                if (!f.isFile) return@forEach
                val stale = f.lastModified() < cutoff
                val corrupt = !hasJpegMagic(f)
                if (stale || corrupt) {
                    if (f.delete()) removed++
                }
            } catch (_: Exception) {
            }
        }
        if (removed > 0) {
            DiagLog.i(TAG, "[消息缓存] 过期缓存清理完成：删除 $removed 个（保留期 $maxAgeDays 天）")
        }
        return removed
    }

    /** 内部：判断文件头部是否为 JPEG 魔数（坏文件直接清掉重下）。 */
    private fun hasJpegMagic(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val b0 = input.read()
            val b1 = input.read()
            b0 == 0xFF && b1 == 0xD8
        }
    }.getOrDefault(false)

    /** 清理事件录像剪辑缓存（30 天保留期 + 目录总量 500MB 上限），返回删除文件数。 */
    fun cleanupClips(
        context: Context,
        maxAgeDays: Int = CLIP_MAX_AGE_DAYS,
        maxTotalBytes: Long = CLIP_MAX_TOTAL_BYTES,
    ): Int {
        val dir = AggPrefs.clipDir(context)
        if (!dir.exists()) return 0
        val cutoff = System.currentTimeMillis() - maxAgeDays * 86400L * 1000L
        var removed = 0
        val remain = mutableListOf<File>()
        dir.listFiles()?.forEach { f ->
            try {
                if (!f.isFile || f.name.endsWith(".tmp")) return@forEach
                if (f.lastModified() < cutoff) {
                    if (f.delete()) removed++
                } else {
                    remain.add(f)
                }
            } catch (_: Exception) {
            }
        }
        var total = remain.sumOf { it.length() }
        if (total > maxTotalBytes) {
            remain.sortBy { it.lastModified() }
            for (f in remain) {
                if (total <= maxTotalBytes) break
                val size = f.length()
                if (f.delete()) {
                    removed++
                    total -= size
                }
            }
        }
        if (removed > 0) {
            DiagLog.i(TAG, "[消息缓存] 事件剪辑清理完成：删除 $removed 个（保留期 $maxAgeDays 天 / 上限 500MB）")
        }
        return removed
    }

    /** 删除某条消息的失败记录与本地缓存文件（大图窗「重新下载」前调用）。 */
    fun resetForRedownload(context: Context, message: AggMessage) {
        val name = AggMessageStore.cacheName(message)
        // 先置 purged 阻挡在途旧任务/队列残留回写，待本次下载完成由 finishRedownload 解除
        purged.add(name)
        failed.remove(name)
        enqueued.remove(name)
        purgeQueued(setOf(name))
        runCatching { AggMessageStore.thumbFailClear(context, name) }
        runCatching { AggPrefs.msgCacheFile(context, name).delete() }
        runCatching { AggPrefs.msgBigCacheFile(context, name).delete() }
        DiagLog.i(TAG, "[消息缓存] 重新下载已清缓存与台账：$name")
    }

    /** 结束一次手动重新下载（解除阻断标记并同步会话记忆，供列表卡片刷新）。 */
    fun finishRedownload(context: Context, message: AggMessage, success: Boolean) {
        val name = AggMessageStore.cacheName(message)
        purged.remove(name)
        if (success) {
            failed.remove(name)
            runCatching { AggMessageStore.thumbFailClear(context, name) }
            refreshPermCache(context, force = true)
        } else {
            failed.add(name)
        }
    }

    /** 标记一次永久失败（GST 无 SD 卡/无录像一次即定论，供大图自动加载失败时调用）。 */
    fun markPermanentFailure(context: Context, message: AggMessage) {
        val name = AggMessageStore.cacheName(message)
        runCatching { AggMessageStore.thumbFailRecord(context, name, FAIL_LEDGER_MAX_TRIES) }
        failed.add(name)
    }

    /** 深度清理失败消息（消息本体 + 台账 + 残留缓存 + 会话记忆四处联动）。 */
    fun purgeLedgerMsgs(context: Context, minTries: Int): PurgeResult {
        val names = AggMessageStore.thumbFailNames(context, minTries)
        val (nMsgs, hit) = AggMessageStore.deleteMsgsByCacheNames(context, names)
        var nFiles = 0
        for (name in hit) {
            if (AggPrefs.msgCacheFile(context, name).delete()) nFiles++
            if (AggPrefs.msgBigCacheFile(context, name).delete()) nFiles++
        }
        for (name in hit) {
            enqueued.remove(name)
            failed.remove(name)
            purged.add(name)
        }
        val dropped = purgeQueued(hit.toSet())
        if (hit.isNotEmpty()) resetSessionStats(context)
        refreshPermCache(context, force = true)
        DiagLog.i(
            TAG,
            "[消息缓存] 台账清理完成：删除消息 $nMsgs 条、台账 ${hit.size} 行、残留缓存 $nFiles 张、丢弃队列残留 $dropped 项（最少失败 $minTries 次）",
        )
        return PurgeResult(nMsgs, hit.size, nFiles)
    }

    /** 按保留天数深度清理（库行、缓存文件、台账、会话记忆、队列残留五处联动，锚点同步抬升）。 */
    fun deepCleanup(context: Context, days: Int): DeepResult {
        val (nMsgs, names) = AggMessageStore.deleteOlderThan(context, days)
        var nFiles = 0
        for (name in names) {
            if (AggPrefs.msgCacheFile(context, name).delete()) nFiles++
            if (AggPrefs.msgBigCacheFile(context, name).delete()) nFiles++
        }
        for (name in names) {
            enqueued.remove(name)
            failed.remove(name)
            purged.add(name)
        }
        // 关键：清掉队列里已删除消息的残留任务并重置统计，避免“剩 N 张 / 共 M 张”出现 N>M
        val dropped = purgeQueued(names.toSet())
        if (nMsgs > 0) resetSessionStats(context)
        refreshPermCache(context, force = true)
        DiagLog.i(
            TAG,
            "[消息缓存] 深度清理完成：删除 ${days} 天前消息 $nMsgs 条、缓存 $nFiles 张、丢弃队列残留 $dropped 项、剩余缺口 $lastMissing 张（水位线已抬到截止点）",
        )
        return DeepResult(nMsgs, nFiles)
    }

    /**
     * 历史缺口补齐（每会话一次，首轮轮询成功后调用）。
     *
     * 扫描本地库缺图历史消息入队；Wosee缺图先按最旧时刻批量重签回写存储。
     */
    fun warmMissing(context: Context): Int {
        appContext = context.applicationContext
        val ctx = appContext!!
        val todo = mutableListOf<AggMessage>()
        AggMessageStore.thumbFailCleanup(ctx, CACHE_MAX_AGE_DAYS)
        var missingCount = 0
        for (plat in listOf(
            AggPlatform.WOSEE, AggPlatform.QIAOAN, AggPlatform.DAHUA,
            AggPlatform.HEJIAQIN, AggPlatform.XIAOYI,
        )) {
            for (did in AggMessageStore.getDevices(ctx, plat)) {
                var missing = mutableListOf<AggMessage>()
                for (m in AggMessageStore.getItems(ctx, plat, did)) {
                    if (tooOld(m)) continue
                    if (!m.hasMediaHint) continue
                    val name = AggMessageStore.cacheName(m)
                    if (name in enqueued || name in failed) continue
                    if (AggMessageStore.thumbFailTries(ctx, name) >= FAIL_LEDGER_MAX_TRIES) continue
                    if (AggPrefs.msgCacheFile(ctx, name).exists()) continue
                    if (AggPrefs.msgBigCacheFile(ctx, name).exists()) continue
                    missing.add(m)
                }
                missingCount += missing.size
                if (plat == AggPlatform.WOSEE && missing.isNotEmpty()) {
                    missing = woseeBulkRefresh(ctx, did, missing).toMutableList()
                }
                todo.addAll(missing)
            }
        }
        lastMissing = missingCount
        refreshPermCache(ctx, force = true)
        if (todo.isNotEmpty()) enqueue(ctx, todo)
        DiagLog.i(TAG, "[消息缓存] 历史补齐扫描完成：排队 ${todo.size} 张（缺口 $missingCount 张）")
        return todo.size
    }

    /** 内部：Wosee缺图按最旧时刻批量重签一次，新 URL 原位回写存储后返回可继续下载的列表。 */
    private fun woseeBulkRefresh(ctx: Context, deviceId: String, missing: List<AggMessage>): List<AggMessage> {
        return try {
            val adapter = AggMonitorStore.adapter(AggPlatform.WOSEE) as? WoseeAdapter ?: return missing
            val oldest = missing.minOf { it.startTs }
            val urlMap = adapter.bulkRefreshUrls(ctx, deviceId, oldest)
            if (urlMap.isEmpty()) return missing
            val kept = mutableListOf<AggMessage>()
            for (m in missing) {
                val fresh = urlMap[m.msgId] ?: continue
                val thumb = fresh.first.ifBlank { fresh.second }
                val path = fresh.second
                AggMessageStore.updateItem(
                    ctx, AggPlatform.WOSEE, deviceId, m.msgId,
                    mapOf("thumbnail" to thumb, "image_path" to path),
                )
                kept.add(m.copy(thumbnail = thumb, imagePath = path))
            }
            DiagLog.i(TAG, "[消息缓存] Wosee批量重签：${kept.size} 条缺图消息拿到新签名")
            kept
        } catch (e: Exception) {
            DiagLog.w(TAG, "[消息缓存] Wosee批量重签失败（回退单条直下）：${e.message}")
            missing
        }
    }

    /**
     * 大图查看器加载原图（阻塞调用，需在 IO 线程执行）。
     *
     * 优先本地 _big.jpg 缓存；未命中按平台策略获取（乔安解密 / GST SD 回放 / 直链下载），
     * 成功后写 _big.jpg（缩略图缺则一并补写），失败返回白话原因供 UI 展示。
     */
    fun fetchBigImage(context: Context, message: AggMessage): MediaResult {
        val name = AggMessageStore.cacheName(message)
        val bigFile = AggPrefs.msgBigCacheFile(context, name)
        if (bigFile.exists() && bigFile.length() > 0) return MediaResult(bigFile, "")
        val adapter = AggMonitorStore.adapter(message.platform)
        var working = message
        var sameAsThumb = false
        var failReason = ""
        // 单次尝试：按平台策略取原图字节（失败写 failReason）
        fun attempt(): ByteArray? {
            return try {
                when {
                    working.platform == AggPlatform.HEJIAQIN && GstCloud.isGstSn(working.deviceId) -> {
                        sameAsThumb = true
                        val b = adapter.fetchMessageThumbnailBytes(context, working, true)
                        if (b == null || b.isEmpty()) {
                            markPermanentFailure(context, working)
                            failReason = "未找到该事件对应的 SD 卡缩略图（可能该时段无录像或未插卡）"
                        }
                        b
                    }
                    working.platform == AggPlatform.QIAOAN -> {
                        sameAsThumb = true
                        val b = adapter.fetchMessageThumbnailBytes(context, working, true)
                        if (b == null || b.isEmpty()) failReason = "签名已过期，重签后仍无图"
                        b
                    }
                    working.platform == AggPlatform.DAHUA -> {
                        sameAsThumb = false
                        val b = adapter.fetchMessageThumbnailBytes(context, working, true)
                        if (b == null || b.isEmpty()) failReason = "图片解密失败（设备密钥不匹配或加密版本变化）"
                        b
                    }
                    else -> {
                        val url = working.imagePath.ifBlank { working.thumbnail }
                        if (url.isBlank()) {
                            failReason = "消息未携带图片直链"
                            null
                        } else {
                            try {
                                val b = AggHttp.getBytes(
                                    url, mapOf("User-Agent" to "Mozilla/5.0"), AggHttp.trustAllClient,
                                )
                                if (b.isEmpty()) {
                                    failReason = "原图下载失败"
                                    null
                                } else {
                                    b
                                }
                            } catch (e: Exception) {
                                failReason = classifyMediaFailure(e.message ?: "")
                                null
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                failReason = classifyMediaFailure(e.message ?: "")
                null
            }
        }
        var bytes: ByteArray? = attempt()
        // URL 过期重签一次再取（Wosee/乔安/大华/小翼；与参考端 _fetch_msg_big 对齐并补齐小翼/乔安自动重签）
        val retryRefresh = setOf(
            AggPlatform.WOSEE, AggPlatform.QIAOAN, AggPlatform.DAHUA, AggPlatform.XIAOYI,
        )
        if ((bytes == null || bytes.isEmpty()) && message.platform in retryRefresh) {
            val fresh = runCatching { adapter.refreshMessageMedia(context, working) }.getOrNull()
            if (fresh != null) {
                working = fresh
                AggMessageStore.updateItem(
                    context, message.platform, message.deviceId, message.msgId,
                    mapOf("thumbnail" to fresh.thumbnail, "image_path" to fresh.imagePath),
                )
                failReason = ""
                bytes = attempt()
            }
        }
        val data = bytes
        if (data == null || data.isEmpty()) {
            return MediaResult(null, failReason.ifBlank { "原图加载失败，点「重新下载」重试" })
        }
        if (!isJpeg(data)) {
            return MediaResult(null, "图片数据异常（非 JPEG），点「重新下载」重试")
        }
        return try {
            bigFile.parentFile?.mkdirs()
            bigFile.writeBytes(data)
            // 无论平台是否同源，原图成功后同步补写缩略图缓存（缺失或损坏时用原图兜底）
            val thumb = AggPrefs.msgCacheFile(context, name)
            val thumbValid = runCatching { hasJpegMagic(thumb) }.getOrDefault(false)
            if (sameAsThumb || !thumbValid) thumb.writeBytes(data)
            MediaResult(bigFile, "")
        } catch (e: Exception) {
            MediaResult(null, "缓存写入失败：${e.message}")
        }
    }

    /** 内部：把下载异常翻译为白话失败原因（404 已删除 / 403 签名过期 / 其他）。 */
    private fun classifyMediaFailure(raw: String): String = when {
        raw.contains("404") -> "服务器已删除该图片，无法找回（服务端保留期极短）"
        raw.contains("403") || raw.contains("Expired") -> "签名已过期，点「重新下载」重试"
        else -> raw.ifBlank { "原图加载失败" }
    }
}
