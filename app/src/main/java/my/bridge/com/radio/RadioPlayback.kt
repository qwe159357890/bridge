package my.bridge.com.radio

import java.util.concurrent.TimeUnit

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

import my.bridge.com.core.common.DiagLog
import my.bridge.com.player.PlayerPlayback

/**
 * 收音机播放内核（ExoPlayer 单例 + 多源自愈 + 持久化源健康 + 网络自愈 + ICY）。
 *
 * 行为对齐定档原型与全量优化设计文档：
 * - OkHttpDataSource 携带浏览器 UA、不设置 Referer、请求 ICY 元数据，支持 HTTP/HTTPS 与 HLS/MP3；
 * - 选源先试用户指定源，再按「健康源优先」顺序回退；源健康持久化（重启仍生效）；
 * - 12 秒起播看门狗；2 分钟内同一流源失败超过 2 次标记不健康；
 * - 全部流源失败上抛控制器自动换台，连续 5 台失败停止；
 * - 暂停超过 30 秒恢复时重新连接直播点；
 * - 网络断开提示并保持调谐态，网络恢复自动重连；
 * - 播放稳定 3 秒后后台预探测下一台首选源；提供手动单源测速；
 * - 音频焦点由 ExoPlayer 统一申请，拔耳机 noisy 自动暂停；
 * - 前台服务 [RadioPlaybackService] 托管 MediaSession 与通知；
 * - 启动收音机前暂停视频播放器，避免叠音。
 */
object RadioPlayback {

    private const val TAG = "收音机播放"
    private const val START_TIMEOUT_MS = 12_000L
    private const val PAUSE_REFRESH_MS = 30_000L
    private const val PRE_PROBE_DELAY_MS = 3_000L
    private const val PROBE_TIMEOUT_MS = 3_000
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var appContext: Context? = null
    private var player: ExoPlayer? = null
    private var watchdogJob: Job? = null
    private var watchdogGeneration = 0L
    private var preProbeJob: Job? = null
    private var probeGeneration = 0L

    private var currentStation: RadioStation? = null
    private var attemptOrder: List<Pair<Int, RadioSource>> = emptyList()
    private var attemptPos = 0
    private var preferredSourceIndex = 0
    private var switching = false
    private var playingNotified = false
    private var lastEmittedStatus: RadioStatus? = null
    private var pausedAtMs = 0L
    private var pendingSourceChanged = false
    private var currentVolume = 0.8f
    private var currentTrackTitle: String? = null
    private var attemptStartedAtMs = 0L
    private var networkDown = false
    private var interruptionPending = false
    private var userPauseRequested = false
    private var autoResumeWaitingFocus = false
    private var lastAutoResumeAttemptAt = 0L
    private var lastPlayWhenReadyReason = 0
    private var autoResumeJob: Job? = null

    private var onStatus: ((RadioStatus) -> Unit)? = null
    private var onStarted: ((RadioStation, Int, String) -> Unit)? = null
    private var onStationFailed: ((RadioStation) -> Unit)? = null
    private var onNotice: ((String) -> Unit)? = null
    private var onTrackTitle: ((String?) -> Unit)? = null
    private var onAutoResumeRequested: (() -> Unit)? = null
    private var nextStationProvider: (() -> RadioStation?)? = null

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(PROBE_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(PROBE_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    // 配置播放回调
    /**
     * 配置收音机播放上下文与状态回调
     *
     * @param context 应用上下文（内部使用 applicationContext）
     * @param onStatus 播放状态变化回调
     * @param onStarted 实际开始出声回调（用于写入最近收听）
     * @param onStationFailed 当前电台全部流源失败回调
     * @param onNotice 面向用户的轻提示文案回调
     * @param onTrackTitle ICY 曲名变化回调（null 表示清空）
     * @param onAutoResumeRequested 音频打断结束、需要控制器尝试自动恢复的回调
     * @param nextStationProvider 下一台预探测目标提供者
     */
    fun configure(
        context: Context,
        onStatus: (RadioStatus) -> Unit,
        onStarted: (RadioStation, Int, String) -> Unit,
        onStationFailed: (RadioStation) -> Unit,
        onNotice: (String) -> Unit,
        onTrackTitle: (String?) -> Unit,
        onAutoResumeRequested: () -> Unit,
        nextStationProvider: () -> RadioStation?,
    ) {
        appContext = context.applicationContext
        this.onStatus = onStatus
        this.onStarted = onStarted
        this.onStationFailed = onStationFailed
        this.onNotice = onNotice
        this.onTrackTitle = onTrackTitle
        this.onAutoResumeRequested = onAutoResumeRequested
        this.nextStationProvider = nextStationProvider
    }

    // 确保播放器实例已创建
    /**
     * 懒创建 ExoPlayer 实例（幂等）
     *
     * 自定义渲染器工厂串联响度统一与音波采集处理器；OkHttp 数据源携带浏览器 UA 与 ICY 请求头，
     * 不设置 Referer；媒体源工厂支持 HLS 与 MP3 直播流。
     *
     * @return ExoPlayer 实例；上下文未配置或创建失败返回 null
     */
    private fun ensurePlayer(): ExoPlayer? {
        player?.let { return it }
        val app = appContext ?: return null
        RadioSourceHealthStore.init(app)
        RadioAudioConfig.loudnessEnabled = RadioPrefs.loadLoudnessEnabled(app)
        return runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
            val headers = mapOf(
                "User-Agent" to BROWSER_UA,
                IcyHeaders.REQUEST_HEADER_ENABLE_METADATA_NAME to
                    IcyHeaders.REQUEST_HEADER_ENABLE_METADATA_VALUE,
            )
            val dataSourceFactory = OkHttpDataSource.Factory(client)
                .setDefaultRequestProperties(headers)
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            val instance = ExoPlayer.Builder(app, RadioRenderersFactory(app))
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
            instance.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            instance.setHandleAudioBecomingNoisy(true)
            instance.volume = currentVolume
            instance.addListener(listener)
            player = instance
            DiagLog.i(TAG, "[播放] ExoPlayer 初始化完成（响度统一=${RadioAudioConfig.loudnessEnabled}）")
            instance
        }.onFailure {
            DiagLog.e(TAG, "[播放] ExoPlayer 初始化失败：${it.message}", it)
        }.getOrNull()
    }

    // 为前台服务确保播放器存在
    /**
     * 为前台媒体服务获取或创建播放器实例
     *
     * @return ExoPlayer 实例；失败返回 null
     */
    fun ensurePlayerForService(): ExoPlayer? = ensurePlayer()

    // 获取原始播放器
    /**
     * 获取当前原始 ExoPlayer 实例（供服务包装 MediaSession 使用）
     *
     * @return 播放器或 null
     */
    fun rawPlayer(): ExoPlayer? = player

    // 获取当前电台
    /**
     * 获取引擎当前正在播放/连接的电台
     *
     * @return 电台或 null
     */
    fun currentStation(): RadioStation? = currentStation

    // 获取当前 ICY 曲名
    /**
     * 获取当前 ICY 曲名
     *
     * @return 曲名或 null
     */
    fun currentTrackTitle(): String? = currentTrackTitle

    // 是否处于活动播放流程
    /**
     * 引擎是否处于播放/连接/暂停的活动流程（含当前电台）
     *
     * @return 活跃返回 true
     */
    fun isActive(): Boolean = currentStation != null

    // 开始播放电台
    /**
     * 开始播放指定电台
     *
     * 按「指定流源 → 健康备用源 → 不健康备用源」构建尝试列表，拉起前台媒体服务，
     * 进入调谐状态并连接第一个流源。
     *
     * @param station 目标电台
     * @param preferredSourceIndex 用户选定或默认的流源下标
     * @param volume 当前音量（0~100）
     */
    fun play(station: RadioStation, preferredSourceIndex: Int, volume: Int) {
        playInternal(station, preferredSourceIndex, volume, fromAutoResume = false)
    }

    // 内部开始播放
    /**
     * 开始播放实现（区分用户/普通播放与音频打断自动恢复）
     *
     * @param station 目标电台
     * @param preferredSourceIndex 首选流源下标
     * @param volume 当前音量（0~100）
     * @param fromAutoResume 是否来自打断后的自动恢复
     */
    private fun playInternal(
        station: RadioStation,
        preferredSourceIndex: Int,
        volume: Int,
        fromAutoResume: Boolean,
    ) {
        setVolume(volume)
        val p = ensurePlayer()
        val app = appContext
        if (p == null || app == null) {
            onStationFailed?.invoke(station)
            return
        }
        if (fromAutoResume) {
            userPauseRequested = false
        } else {
            resetInterruptionState("开始播放")
        }
        // 拉起前台服务（失败不阻断页内播放，仅记录日志）
        RadioPlaybackService.start(app)
        // 与视频播放器互斥：开始收音机前暂停视频播放
        PlayerPlayback.pause()
        cancelWatchdog()
        cancelPreProbe()
        currentStation = station
        this.preferredSourceIndex = preferredSourceIndex.coerceIn(
            0,
            (station.sources.size - 1).coerceAtLeast(0),
        )
        pendingSourceChanged = false
        networkDown = false
        attemptOrder = buildAttemptOrder(station, this.preferredSourceIndex)
        attemptPos = 0
        playingNotified = false
        pausedAtMs = 0L
        updateTrackTitle(null)
        if (attemptOrder.isEmpty()) {
            DiagLog.w(TAG, "[播放] 电台没有可用流源：${station.name}")
            onStationFailed?.invoke(station)
            return
        }
        DiagLog.i(
            TAG,
            "[播放] 开始播放「${station.name}」，尝试顺序：${attemptOrder.joinToString { it.second.label }}" +
                if (fromAutoResume) "（打断后自动恢复）" else "",
        )
        lastEmittedStatus = null
        notifyStatus(RadioStatus.CONNECTING)
        RadioNetworkMonitor.start(
            app,
            onLost = { handleNetworkLost() },
            onAvailable = { handleNetworkAvailable() },
        )
        RadioPlaybackService.refreshNotification()
        attemptCurrentSource()
    }

    // 构建流源尝试顺序
    /**
     * 构建流源尝试顺序（指定源优先，其余按持久化健康度排序）
     *
     * @param station 电台
     * @param preferred 首选流源下标
     * @return 流源下标与流源对象的顺序列表
     */
    private fun buildAttemptOrder(
        station: RadioStation,
        preferred: Int,
    ): List<Pair<Int, RadioSource>> {
        if (station.sources.isEmpty()) return emptyList()
        val pref = preferred.coerceIn(0, station.sources.lastIndex)
        val rest = station.sources.indices.filter { it != pref }
        val healthy = rest.filter { !RadioSourceHealthStore.isUnhealthy(station.sources[it].url) }
        val unhealthy = rest.filter { RadioSourceHealthStore.isUnhealthy(station.sources[it].url) }
        return (listOf(pref) + healthy + unhealthy).map { index -> index to station.sources[index] }
    }

    // 尝试当前流源
    /**
     * 连接当前尝试列表中的流源
     *
     * 切换期间屏蔽播放器回调中间状态，完成设置后打上起播时间并启动看门狗。
     */
    private fun attemptCurrentSource() {
        val station = currentStation ?: return
        val p = player ?: return
        val pair = attemptOrder.getOrNull(attemptPos)
        if (pair == null) {
            onStationFailed?.invoke(station)
            return
        }
        val (_, source) = pair
        cancelWatchdog()
        cancelPreProbe()
        updateTrackTitle(null)
        RadioAudioTap.reset()
        switching = true
        val setupResult = runCatching {
            p.stop()
            p.clearMediaItems()
            p.setMediaItem(buildMediaItem(station, source))
        }
        switching = false
        if (setupResult.isFailure) {
            DiagLog.e(TAG, "[播放] 设置流源异常：${setupResult.exceptionOrNull()?.message}", setupResult.exceptionOrNull())
            handleSourceFailure("设置流源异常")
            return
        }
        attemptStartedAtMs = SystemClock.elapsedRealtime()
        val startResult = runCatching {
            p.prepare()
            p.playWhenReady = true
        }
        if (startResult.isFailure) {
            DiagLog.e(TAG, "[播放] 启动流源异常：${startResult.exceptionOrNull()?.message}", startResult.exceptionOrNull())
            handleSourceFailure("启动流源异常")
            return
        }
        DiagLog.i(
            TAG,
            "[播放] 尝试流源 ${attemptPos + 1}/${attemptOrder.size}：${station.name} · " +
                "${source.label}（${source.format}）${source.url.take(96)}",
        )
        startWatchdog()
        RadioPlaybackService.refreshNotification()
    }

    // 构建播放媒体项
    /**
     * 根据电台与流源构建 MediaItem（显式声明 HLS/MP3 类型并写入展示元数据）
     *
     * @param station 电台
     * @param source 流源
     * @return 构建好的 MediaItem
     */
    private fun buildMediaItem(station: RadioStation, source: RadioSource): MediaItem {
        val builder = MediaItem.Builder()
            .setUri(source.url)
            .setMediaId("${station.id}#${source.url}")
        val badge = RadioCatalog.frequencyBadge(station, RadioBands.ALL)
        val freqText = if (badge.unit == "频道") "频道 ${badge.value}" else "${badge.unit} ${badge.value}"
        val metadata = MediaMetadata.Builder()
            .setTitle(station.name)
            .setDisplayTitle(station.name)
            .setArtist("$freqText · ${station.region} · ${station.category}")
            .setAlbumTitle("Bridge 收音机 · ${source.label}")
            .build()
        builder.setMediaMetadata(metadata)
        val lowerUrl = source.url.lowercase()
        val mime = when {
            source.format.equals("HLS", ignoreCase = true) || lowerUrl.contains(".m3u8") ->
                MimeTypes.APPLICATION_M3U8

            source.format.equals("MP3", ignoreCase = true) || lowerUrl.contains(".mp3") ->
                MimeTypes.AUDIO_MPEG

            else -> null
        }
        if (mime != null) builder.setMimeType(mime)
        return builder.build()
    }

    // 启动起播看门狗
    /**
     * 启动 12 秒起播看门狗，超时按流源失败处理
     */
    private fun startWatchdog() {
        cancelWatchdog()
        val generation = ++watchdogGeneration
        val station = currentStation
        val source = attemptOrder.getOrNull(attemptPos)?.second
        watchdogJob = scope.launch {
            delay(START_TIMEOUT_MS)
            if (generation != watchdogGeneration) return@launch
            if (switching) return@launch
            if (autoResumeWaitingFocus) {
                DiagLog.w(
                    TAG,
                    "[看门狗] 自动恢复起播超时（焦点可能暂未获准），回到暂停等待重试：${station?.name}",
                )
                autoResumeWaitingFocus = false
                val p = player
                if (p != null) {
                    switching = true
                    runCatching {
                        p.stop()
                        p.clearMediaItems()
                    }
                    switching = false
                }
                playingNotified = false
                lastEmittedStatus = null
                notifyStatus(RadioStatus.PAUSED)
                return@launch
            }
            if (lastEmittedStatus == RadioStatus.CONNECTING) {
                DiagLog.w(TAG, "[看门狗] 起播超时 12 秒：${station?.name} · ${source?.label}")
                handleSourceFailure("起播超时")
            }
        }
    }

    // 取消起播看门狗
    /**
     * 取消当前起播看门狗并递增代际，避免旧任务误触发
     */
    private fun cancelWatchdog() {
        watchdogGeneration += 1
        watchdogJob?.cancel()
        watchdogJob = null
    }

    // 取消下一台预探测
    /**
     * 取消尚未执行的下一台预探测任务
     */
    private fun cancelPreProbe() {
        probeGeneration += 1
        preProbeJob?.cancel()
        preProbeJob = null
    }

    // 安排下一台预探测
    /**
     * 播放稳定 3 秒后静默探测当前列表下一台的首选流源
     */
    private fun schedulePreProbe() {
        cancelPreProbe()
        val generation = ++probeGeneration
        val station = currentStation ?: return
        preProbeJob = scope.launch {
            delay(PRE_PROBE_DELAY_MS)
            if (generation != probeGeneration) return@launch
            if (currentStation?.id != station.id) return@launch
            if (lastEmittedStatus != RadioStatus.PLAYING) return@launch
            val next = nextStationProvider?.invoke() ?: return@launch
            val url = next.sources.firstOrNull()?.url ?: return@launch
            val result = withContext(Dispatchers.IO) { probeUrl(url) }
            if (result.ok) {
                RadioSourceHealthStore.recordSuccess(url, result.latencyMs)
                DiagLog.i(TAG, "[预探测] 下一台「${next.name}」首选源可用：${result.latencyMs}ms")
            } else {
                RadioSourceHealthStore.recordFailure(url, "预探测：${result.message}")
                DiagLog.w(TAG, "[预探测] 下一台「${next.name}」首选源不可用：${result.message}")
            }
        }
    }

    // 手动测速单个流源
    /**
     * 手动测速单个流源并回写健康/延迟缓存
     *
     * @param url 流源地址
     * @param callback 测速结果回调（主线程）
     */
    fun measureSource(url: String, callback: (RadioProbeResult) -> Unit) {
        scope.launch {
            if (url.isBlank()) {
                callback(RadioProbeResult(url, false, false, -1, "空地址"))
                return@launch
            }
            val result = withContext(Dispatchers.IO) { probeUrl(url) }
            if (result.ok) {
                RadioSourceHealthStore.recordSuccess(url, result.latencyMs)
                DiagLog.i(TAG, "[测速] ${url.take(72)} → ${result.latencyMs}ms")
            } else {
                RadioSourceHealthStore.recordFailure(url, "测速：${result.message}")
                DiagLog.w(TAG, "[测速] ${url.take(72)} → ${result.message}")
            }
            callback(result)
        }
    }

    // 探测单个地址
    /**
     * 对目标地址发起 Range 0-1023 探测并统计首字节延迟
     *
     * @param url 目标地址
     * @return 探测结果
     */
    private fun probeUrl(url: String): RadioProbeResult {
        val started = SystemClock.elapsedRealtime()
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_UA)
                .header("Range", "bytes=0-1023")
                .build()
            probeClient.newCall(request).execute().use { response ->
                val latency = (SystemClock.elapsedRealtime() - started).toInt().coerceAtLeast(0)
                if (!response.isSuccessful) {
                    return RadioProbeResult(url, false, false, latency, "HTTP ${response.code}")
                }
                // 读取少量字节确认数据可到达
                response.body?.byteStream()?.read(ByteArray(64))
                RadioProbeResult(url, false, true, latency, "${latency}ms")
            }
        }.getOrElse {
            RadioProbeResult(url, false, false, -1, it.message?.take(40) ?: "超时")
        }
    }

    // 处理流源失败并回退
    /**
     * 处理当前流源失败：记录持久化健康、清理播放器并回退下一源或上抛失败
     *
     * @param reason 失败原因（用于日志）
     */
    private fun handleSourceFailure(reason: String) {
        val station = currentStation ?: return
        if (lastEmittedStatus == RadioStatus.PAUSED || lastEmittedStatus == RadioStatus.STOPPED) {
            return
        }
        val pair = attemptOrder.getOrNull(attemptPos)
        if (pair == null) {
            onStationFailed?.invoke(station)
            return
        }
        val source = pair.second
        autoResumeWaitingFocus = false
        cancelWatchdog()
        cancelPreProbe()
        RadioSourceHealthStore.recordFailure(source.url, reason)
        updateTrackTitle(null)
        DiagLog.w(
            TAG,
            "[播放] 流源失败：${station.name} · ${source.label}（$reason），" +
                "进度 ${attemptPos + 1}/${attemptOrder.size}",
        )
        val p = player
        if (p != null) {
            switching = true
            runCatching {
                p.stop()
                p.clearMediaItems()
            }
            switching = false
        }
        playingNotified = false
        if (attemptPos + 1 < attemptOrder.size) {
            if (attemptPos == 0) {
                onNotice?.invoke("主源不可用，已切换备用源")
            }
            attemptPos += 1
            notifyStatus(RadioStatus.CONNECTING)
            RadioPlaybackService.refreshNotification()
            attemptCurrentSource()
        } else {
            RadioAudioTap.reset()
            DiagLog.w(TAG, "[播放] 电台全部流源失败：${station.name}")
            onStationFailed?.invoke(station)
        }
    }

    // 处理网络断开
    /**
     * 网络断开时停止解码并保持调谐态，等待网络恢复后自动重连
     */
    private fun handleNetworkLost() {
        val station = currentStation ?: return
        val status = lastEmittedStatus
        if (status != RadioStatus.PLAYING && status != RadioStatus.CONNECTING) return
        if (networkDown) return
        networkDown = true
        DiagLog.w(TAG, "[网络] 播放中断：${station.name}，等待网络恢复")
        cancelWatchdog()
        cancelPreProbe()
        val p = player
        if (p != null) {
            switching = true
            runCatching {
                p.stop()
                p.clearMediaItems()
            }
            switching = false
        }
        playingNotified = false
        RadioAudioTap.reset()
        updateTrackTitle(null)
        lastEmittedStatus = null
        notifyStatus(RadioStatus.CONNECTING)
        onNotice?.invoke("网络已断开，等待恢复")
        RadioPlaybackService.refreshNotification()
    }

    // 处理网络恢复
    /**
     * 网络恢复后对当前电台当前首选源重新连接
     */
    private fun handleNetworkAvailable() {
        if (!networkDown) return
        val station = currentStation
        if (station == null) {
            networkDown = false
            return
        }
        if (lastEmittedStatus != RadioStatus.CONNECTING) {
            networkDown = false
            return
        }
        networkDown = false
        DiagLog.i(TAG, "[网络] 已恢复，重新连接：${station.name}")
        cancelWatchdog()
        attemptOrder = buildAttemptOrder(station, preferredSourceIndex)
        attemptPos = 0
        attemptCurrentSource()
        onNotice?.invoke("网络已恢复，正在重连")
    }

    // 重置打断挂起状态
    /**
     * 清理音频打断挂起状态与自动恢复监听
     *
     * @param reason 结束原因（用于日志）
     */
    private fun resetInterruptionState(reason: String) {
        if (interruptionPending) {
            DiagLog.i(TAG, "[焦点] 结束打断挂起：$reason")
        }
        interruptionPending = false
        autoResumeWaitingFocus = false
        stopAutoResumeWatcher()
    }

    // 取消自动恢复监听
    /**
     * 取消后台自动恢复监听协程
     */
    private fun stopAutoResumeWatcher() {
        autoResumeJob?.cancel()
        autoResumeJob = null
    }

    // 启动自动恢复监听
    /**
     * 打断挂起期间监听其它音频是否停止，安静约 1.4 秒后请求控制器自动恢复
     */
    private fun startAutoResumeWatcher() {
        if (autoResumeJob?.isActive == true) return
        autoResumeJob = scope.launch {
            DiagLog.i(TAG, "[焦点] 启动干扰结束监听（等待其它音频停止）")
            var quietTicks = 0
            while (true) {
                if (!interruptionPending || currentStation == null) break
                delay(700L)
                if (!interruptionPending || currentStation == null) break
                if (lastEmittedStatus != RadioStatus.PAUSED) {
                    quietTicks = 0
                    continue
                }
                val app = appContext ?: break
                val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val callActive = am != null && am.mode != AudioManager.MODE_NORMAL
                val musicActive = runCatching { am?.isMusicActive == true }.getOrDefault(false)
                if (!callActive && !musicActive) {
                    quietTicks += 1
                    if (quietTicks >= 2 &&
                        SystemClock.elapsedRealtime() - lastAutoResumeAttemptAt >= 3000L
                    ) {
                        quietTicks = 0
                        lastAutoResumeAttemptAt = SystemClock.elapsedRealtime()
                        DiagLog.i(TAG, "[焦点] 其它音频已停止约 1.4 秒，请求自动恢复")
                        onAutoResumeRequested?.invoke()
                    }
                } else {
                    quietTicks = 0
                }
            }
            DiagLog.i(TAG, "[焦点] 自动恢复监听结束")
        }
    }

    // 是否可自动恢复
    /**
     * 判断当前是否满足打断后自动恢复条件
     *
     * @return 可自动恢复返回 true
     */
    fun canAutoResume(): Boolean =
        interruptionPending &&
            lastEmittedStatus == RadioStatus.PAUSED &&
            currentStation != null &&
            !userPauseRequested &&
            !autoResumeWaitingFocus

    // 打断结束后自动恢复播放
    /**
     * 其它音频结束后自动恢复播放（短暂停直接续播，超过 30 秒或换源则回直播点重连）
     *
     * @param station 当前电台
     * @param preferredSourceIndex 当前首选流源下标
     * @param volume 当前音量（0~100）
     */
    fun resumeAfterInterruption(station: RadioStation, preferredSourceIndex: Int, volume: Int) {
        if (!canAutoResume()) return
        setVolume(volume)
        val p = player
        val now = SystemClock.elapsedRealtime()
        val pausedTooLong = pausedAtMs == 0L || now - pausedAtMs > PAUSE_REFRESH_MS
        val needReconnect = p == null ||
            currentStation?.id != station.id ||
            pendingSourceChanged ||
            pausedTooLong ||
            attemptOrder.isEmpty() ||
            p.currentMediaItem == null
        if (needReconnect) {
            DiagLog.i(
                TAG,
                "[焦点] 自动恢复需重新连接：${station.name}（暂停=${if (pausedAtMs > 0L) now - pausedAtMs else -1L}ms）",
            )
            autoResumeWaitingFocus = true
            playInternal(station, preferredSourceIndex, volume, fromAutoResume = true)
            return
        }
        DiagLog.i(TAG, "[焦点] 自动恢复直接续播：${station.name}")
        userPauseRequested = false
        playingNotified = false
        pausedAtMs = 0L
        networkDown = false
        appContext?.let { app ->
            RadioNetworkMonitor.start(
                app,
                onLost = { handleNetworkLost() },
                onAvailable = { handleNetworkAvailable() },
            )
        }
        runCatching { p?.play() }.onFailure {
            DiagLog.e(TAG, "[焦点] 自动恢复异常：${it.message}", it)
        }
    }

    // 暂停播放
    /**
     * 暂停当前播放或连接中的电台（用户或应用主动暂停，会取消打断自动恢复）
     */
    fun pause() {
        userPauseRequested = true
        resetInterruptionState("主动暂停")
        cancelWatchdog()
        cancelPreProbe()
        playingNotified = false
        pausedAtMs = SystemClock.elapsedRealtime()
        networkDown = false
        RadioNetworkMonitor.stop()
        val p = player
        if (p != null) {
            runCatching { p.pause() }
        }
        notifyStatus(RadioStatus.PAUSED)
        RadioPlaybackService.refreshNotification()
    }

    // 恢复播放
    /**
     * 恢复暂停的电台播放
     *
     * 同一电台、未切换流源且暂停不超过 30 秒时直接继续播放；
     * 否则重新连接当前选中的流源，回到直播最新位置。
     *
     * @param station 目标电台
     * @param preferredSourceIndex 当前选中流源下标
     * @param volume 当前音量（0~100）
     */
    fun resume(station: RadioStation, preferredSourceIndex: Int, volume: Int) {
        userPauseRequested = false
        resetInterruptionState("手动恢复播放")
        setVolume(volume)
        val p = player
        val now = SystemClock.elapsedRealtime()
        val sameStation = currentStation?.id == station.id && p != null
        val pausedTooLong = pausedAtMs == 0L || now - pausedAtMs > PAUSE_REFRESH_MS
        val needReconnect = !sameStation || pendingSourceChanged || pausedTooLong || attemptOrder.isEmpty()
        if (needReconnect) {
            DiagLog.i(
                TAG,
                "[播放] 恢复播放需重新连接（同台=$sameStation 选源变化=$pendingSourceChanged " +
                    "暂停=${if (pausedAtMs > 0L) now - pausedAtMs else -1L}ms）",
            )
            play(station, preferredSourceIndex, volume)
            return
        }
        DiagLog.i(TAG, "[播放] 从暂停恢复：${station.name}")
        playingNotified = false
        pausedAtMs = 0L
        notifyStatus(RadioStatus.CONNECTING)
        appContext?.let { app ->
            RadioNetworkMonitor.start(
                app,
                onLost = { handleNetworkLost() },
                onAvailable = { handleNetworkAvailable() },
            )
        }
        startWatchdog()
        runCatching { p?.play() }.onFailure {
            DiagLog.e(TAG, "[播放] 恢复播放异常：${it.message}", it)
            handleSourceFailure("恢复播放异常")
        }
        RadioPlaybackService.refreshNotification()
    }

    // 暂停时更新首选流源
    /**
     * 暂停状态下更新当前电台的首选流源（恢复时按新流源重新连接）
     *
     * @param stationId 电台标识
     * @param sourceIndex 新的流源下标
     */
    fun updatePreferredSource(stationId: String, sourceIndex: Int) {
        if (currentStation?.id != stationId) return
        preferredSourceIndex = sourceIndex
        pendingSourceChanged = true
    }

    // 调台防抖时中断旧音频
    /**
     * 调台防抖期间中止旧音频输出（保留服务与会话，不触发界面暂停态）
     *
     * 用于旋钮/上一台/下一台连续调台：先停止旧台解码并取消看门狗/预探测，
     * 待防抖结束后由新的 [play] 接管播放。
     */
    fun interruptForTuning() {
        cancelWatchdog()
        cancelPreProbe()
        val p = player
        if (p != null) {
            switching = true
            runCatching { p.stop() }
            switching = false
        }
        playingNotified = false
        pausedAtMs = 0L
        networkDown = false
        updateTrackTitle(null)
        RadioAudioTap.reset()
    }

    // 设置音量
    /**
     * 设置播放器音量
     *
     * @param volume 音量（0~100）
     */
    fun setVolume(volume: Int) {
        currentVolume = volume.coerceIn(0, 100) / 100f
        player?.volume = currentVolume
    }

    // 停止播放
    /**
     * 停止播放并清空当前媒体项（保留播放器实例供快速重启）
     */
    fun stop() {
        userPauseRequested = false
        resetInterruptionState("停止播放")
        cancelWatchdog()
        cancelPreProbe()
        RadioNetworkMonitor.stop()
        networkDown = false
        val p = player
        if (p != null) {
            switching = true
            runCatching {
                p.stop()
                p.clearMediaItems()
            }
            switching = false
        }
        currentStation = null
        attemptOrder = emptyList()
        attemptPos = 0
        playingNotified = false
        pausedAtMs = 0L
        pendingSourceChanged = false
        lastEmittedStatus = null
        updateTrackTitle(null)
        RadioAudioTap.reset()
    }

    // 彻底释放播放器
    /**
     * 释放 ExoPlayer 与全部监听（服务销毁/明确停止时调用）
     */
    fun release() {
        userPauseRequested = false
        resetInterruptionState("释放播放器")
        cancelWatchdog()
        cancelPreProbe()
        RadioNetworkMonitor.stop()
        val p = player
        player = null
        if (p != null) {
            switching = true
            runCatching { p.removeListener(listener) }
            runCatching { p.release() }
            switching = false
        }
        currentStation = null
        attemptOrder = emptyList()
        attemptPos = 0
        playingNotified = false
        pausedAtMs = 0L
        pendingSourceChanged = false
        lastEmittedStatus = null
        networkDown = false
        updateTrackTitle(null)
        RadioAudioTap.reset()
        DiagLog.i(TAG, "[播放] 播放器已释放")
    }

    // 服务销毁时收敛播放状态
    /**
     * 前台服务销毁时收敛播放器与状态（若仍在播则停止并抛出 STOPPED）
     */
    fun onServiceDestroyed() {
        val active = currentStation != null ||
            lastEmittedStatus == RadioStatus.PLAYING ||
            lastEmittedStatus == RadioStatus.CONNECTING ||
            lastEmittedStatus == RadioStatus.PAUSED
        if (active) {
            DiagLog.w(TAG, "[播放] 服务被销毁，停止当前播放")
            resetInterruptionState("服务销毁")
            cancelWatchdog()
            cancelPreProbe()
            RadioNetworkMonitor.stop()
            val p = player
            if (p != null) {
                switching = true
                runCatching {
                    p.stop()
                    p.clearMediaItems()
                }
                switching = false
            }
            currentStation = null
            attemptOrder = emptyList()
            attemptPos = 0
            playingNotified = false
            pausedAtMs = 0L
            pendingSourceChanged = false
            networkDown = false
            updateTrackTitle(null)
            RadioAudioTap.reset()
            lastEmittedStatus = null
            notifyStatus(RadioStatus.STOPPED)
        }
        release()
    }

    // 准备系统续听媒体项
    /**
     * 为系统媒体恢复准备上次电台的 MediaItem 并采用该台为当前播放目标
     *
     * @param station 电台
     * @param preferredSourceIndex 首选流源下标
     * @param volume 音量（0~100）
     * @return MediaItem；无流源或播放器创建失败返回 null
     */
    fun prepareResumption(
        station: RadioStation,
        preferredSourceIndex: Int,
        volume: Int,
    ): MediaItem? {
        setVolume(volume)
        val p = ensurePlayer()
        val app = appContext
        if (p == null || app == null) return null
        if (station.sources.isEmpty()) return null
        cancelWatchdog()
        cancelPreProbe()
        currentStation = station
        this.preferredSourceIndex = preferredSourceIndex.coerceIn(0, station.sources.lastIndex)
        pendingSourceChanged = false
        networkDown = false
        attemptOrder = buildAttemptOrder(station, this.preferredSourceIndex)
        attemptPos = 0
        playingNotified = false
        pausedAtMs = 0L
        lastEmittedStatus = null
        updateTrackTitle(null)
        attemptStartedAtMs = SystemClock.elapsedRealtime()
        RadioNetworkMonitor.start(
            app,
            onLost = { handleNetworkLost() },
            onAvailable = { handleNetworkAvailable() },
        )
        val source = attemptOrder.firstOrNull()?.second ?: return null
        DiagLog.i(TAG, "[播放] 准备系统续听：${station.name} · ${source.label}")
        return buildMediaItem(station, source)
    }

    // 更新 ICY 曲名
    /**
     * 更新当前曲名并在变化时通知界面与刷新通知
     *
     * @param title 新曲名（null 表示清空）
     */
    private fun updateTrackTitle(title: String?) {
        val normalized = title?.trim()?.takeIf { it.isNotEmpty() }
        if (normalized == currentTrackTitle) return
        currentTrackTitle = normalized
        onTrackTitle?.invoke(normalized)
        RadioPlaybackService.refreshNotification()
    }

    // 通知播放状态变化
    /**
     * 去重后向上抛出播放状态变化
     *
     * @param status 新状态
     */
    private fun notifyStatus(status: RadioStatus) {
        if (lastEmittedStatus == status) return
        lastEmittedStatus = status
        onStatus?.invoke(status)
        RadioPlaybackService.refreshNotification()
    }

    /** ExoPlayer 播放事件监听。 */
    private val listener = object : Player.Listener {

        // 处理播放状态变化
        /**
         * 播放状态变化时处理直播流结束等异常
         *
         * @param playbackState 新的播放状态
         */
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (switching) return
            if (playbackState == Player.STATE_ENDED) {
                val status = lastEmittedStatus
                if (status == RadioStatus.PLAYING || status == RadioStatus.CONNECTING) {
                    DiagLog.w(TAG, "[播放] 直播流意外结束，按流源失败处理")
                    handleSourceFailure("流结束")
                }
            }
        }

        // 处理 playWhenReady 变化（区分焦点丢失/拔耳机/用户暂停）
        /**
         * 记录并处理播放就绪状态变化原因，音频焦点丢失时标记打断挂起并启动自动恢复监听
         *
         * @param playWhenReady 是否请求播放
         * @param reason 变化原因
         */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            lastPlayWhenReadyReason = reason
            if (!playWhenReady) {
                when (reason) {
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> {
                        DiagLog.i(TAG, "[焦点] 音频焦点丢失，ExoPlayer 暂停播放")
                        if (!userPauseRequested && currentStation != null && !interruptionPending) {
                            cancelWatchdog()
                            cancelPreProbe()
                            playingNotified = false
                            pausedAtMs = SystemClock.elapsedRealtime()
                            interruptionPending = true
                            if (lastEmittedStatus != RadioStatus.PAUSED) {
                                notifyStatus(RadioStatus.PAUSED)
                            }
                            DiagLog.i(
                                TAG,
                                "[焦点] 标记打断待自动恢复：${currentStation?.name}",
                            )
                            startAutoResumeWatcher()
                        }
                    }

                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> {
                        DiagLog.i(TAG, "[焦点] 耳机/蓝牙断开，暂停播放（不自动恢复）")
                    }

                    Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> {
                        DiagLog.i(TAG, "[焦点] 用户请求暂停")
                    }
                }
            } else if (interruptionPending) {
                DiagLog.i(TAG, "[焦点] 播放请求已恢复（reason=$reason）")
            }
        }

        // 处理播放/暂停变化
        /**
         * 播放状态变为播放/暂停时同步标记、记录源成功并抛出状态
         *
         * @param isPlaying 当前是否正在出声
         */
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (switching) return
            val p = player ?: return
            if (isPlaying) {
                if (!playingNotified) {
                    playingNotified = true
                    cancelWatchdog()
                    networkDown = false
                    if (interruptionPending) {
                        DiagLog.i(TAG, "[焦点] 播放已恢复，结束打断挂起")
                    }
                    interruptionPending = false
                    autoResumeWaitingFocus = false
                    stopAutoResumeWatcher()
                    val pair = attemptOrder.getOrNull(attemptPos)
                    pair?.second?.let { source ->
                        RadioSourceHealthStore.recordSuccess(source.url, -1)
                    }
                    notifyStatus(RadioStatus.PLAYING)
                    currentStation?.let { station ->
                        DiagLog.i(TAG, "[播放] 已开始出声：${station.name}")
                        onStarted?.invoke(
                            station,
                            pair?.first ?: preferredSourceIndex,
                            pair?.second?.url ?: "",
                        )
                    }
                    schedulePreProbe()
                    RadioPlaybackService.refreshNotification()
                }
            } else if (p.playbackState == Player.STATE_READY && !p.playWhenReady) {
                if (lastEmittedStatus == RadioStatus.PLAYING || lastEmittedStatus == RadioStatus.CONNECTING) {
                    pausedAtMs = SystemClock.elapsedRealtime()
                    playingNotified = false
                    notifyStatus(RadioStatus.PAUSED)
                }
            }
        }

        // 处理播放错误
        /**
         * 播放出错时记录日志并进入流源失败回退流程
         *
         * @param error 播放异常
         */
        override fun onPlayerError(error: PlaybackException) {
            if (switching) return
            val status = lastEmittedStatus
            DiagLog.e(
                TAG,
                "[播放] 播放错误：${error.errorCodeName} ${error.message}（状态=$status）",
                error,
            )
            if (status == RadioStatus.PAUSED || status == RadioStatus.STOPPED) return
            if (status == RadioStatus.PLAYING || status == RadioStatus.CONNECTING) {
                handleSourceFailure(describeError(error))
            }
        }

        // 处理多种元数据（含 ICY 曲名）
        /**
         * 从 ICY 元数据中提取正在播放曲名并更新展示
         *
         * @param metadata 播放器元数据
         */
        override fun onMetadata(metadata: Metadata) {
            var title: String? = null
            for (index in 0 until metadata.length()) {
                val entry = metadata.get(index)
                if (entry is IcyInfo) {
                    val candidate = entry.title?.trim()
                    if (!candidate.isNullOrEmpty()) title = candidate
                }
            }
            if (title != null) {
                DiagLog.i(TAG, "[播放] ICY 曲名：$title")
                updateTrackTitle(title)
            }
        }
    }

    // 将播放错误转为中文提示
    /**
     * 将 PlaybackException 归类为中文原因摘要
     *
     * @param error 播放异常
     * @return 中文原因
     */
    private fun describeError(error: PlaybackException): String {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            -> "网络异常"

            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "服务器拒绝或不存在（HTTP 异常）"
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> "流格式不支持"
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "流地址不存在"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            -> "音频解码失败"

            else -> "${error.errorCodeName}: ${error.message}"
        }
    }
}
