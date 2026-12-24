package my.bridge.com.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.bridge.com.core.common.DiagLog
import java.io.File
import java.util.Locale
import kotlin.random.Random
import kotlin.math.abs

/**
 * 播放器的音轨/字幕轨道选项。
 *
 * 直接保留 Media3 的 [TrackGroup] 与轨内下标，供用户点击时精确切换。
 *
 * @param group 轨道组
 * @param trackIndex 组内轨道下标
 * @param label 展示名称
 * @param selected 当前是否选中
 * @param isSubtitle 是否字幕轨（false 表示音轨）
 */
data class PlayerTrackOption(
    val group: TrackGroup,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean,
    val isSubtitle: Boolean,
)

/**
 * 全局播放器控制器。
 *
 * 借鉴 MyPurePlayer 的播放状态机：单一 ExoPlayer 实例 + 全局 StateFlow，
 * 队列播放、上下集、播放顺序、倍速、字幕轨道、进度记忆、外部视频打开都从这里走。
 * 界面层只读状态与调用方法，不直接操作 ExoPlayer，避免多处状态打架。
 */
object PlayerPlayback {

    private const val TAG = "播放器内核"
    private const val POSITION_TICK_MS = 250L
    private const val HISTORY_SAVE_INTERVAL_MS = 8_000L
    private const val RESUME_MIN_MS = 5_000L
    private const val RESUME_END_MARGIN_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var appContext: Context? = null
    private var player: ExoPlayer? = null
    private var tickerJob: Job? = null
    private var lastHistorySaveAt = 0L
    private var ephemeral = false
    private val queue = ArrayList<PlayerVideoItem>()
    private var externalSubtitle: Triple<Uri, String, String>? = null
    private var firstFrameSeen = false

    private val _state = MutableStateFlow(PlayerPlaybackState())
    private val _positionMs = MutableStateFlow(0L)
    private val _queue = MutableStateFlow<List<PlayerVideoItem>>(emptyList())
    private val _subtitleTracks = MutableStateFlow<List<PlayerTrackOption>>(emptyList())
    private val _audioTracks = MutableStateFlow<List<PlayerTrackOption>>(emptyList())
    private val _notice = MutableStateFlow<String?>(null)

    /** 播放器主状态流。 */
    val state: StateFlow<PlayerPlaybackState> = _state.asStateFlow()

    /** 播放位置流，独立于主状态避免高频重组。 */
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    /** 当前播放队列。 */
    val queueFlow: StateFlow<List<PlayerVideoItem>> = _queue.asStateFlow()

    /** 可用字幕轨道列表。 */
    val subtitleTracks: StateFlow<List<PlayerTrackOption>> = _subtitleTracks.asStateFlow()

    /** 可用音轨列表。 */
    val audioTracks: StateFlow<List<PlayerTrackOption>> = _audioTracks.asStateFlow()

    /** 一次性顶部提示（续播位置、切字幕成功等）。 */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /**
     * 初始化播放器上下文并创建 ExoPlayer，幂等。
     *
     * @param context 任意上下文，内部使用 applicationContext
     */
    fun init(context: Context) {
        val app = context.applicationContext
        if (appContext === app && player != null) return
        appContext = app
        PlayerStore.init(app)
        if (player == null) {
            val instance = ExoPlayer.Builder(app).build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
                addListener(listener)
            }
            player = instance
            ensureTicker()
        }
        DiagLog.i(TAG, "播放器初始化完成")
    }

    /**
     * 获取底层 ExoPlayer 实例，供 PlayerView 绑定。
     *
     * @return ExoPlayer 实例，未初始化时为 null
     */
    fun exoPlayer(): ExoPlayer? = player

    /**
     * 播放一组视频队列。
     *
     * @param items 队列条目
     * @param startIndex 起始下标
     * @param ephemeral 是否外部临时打开（不写历史、不续播）
     */
    fun play(items: List<PlayerVideoItem>, startIndex: Int, ephemeral: Boolean = false) {
        if (items.isEmpty()) return
        queue.clear()
        queue.addAll(items)
        this.ephemeral = ephemeral
        _queue.value = queue.toList()
        externalSubtitle = null
        // 新队列使用设置页的默认播放顺序；播放页内可临时切换当前队列的模式
        val defaultMode = PlayerStore.settings.value.playMode
        _state.update { it.copy(playMode = defaultMode) }
        playAt(startIndex.coerceIn(0, items.lastIndex), fromUser = true)
    }

    /**
     * 播放单条视频（清空队列只保留自己）。
     *
     * @param item 视频条目
     * @param ephemeral 是否临时播放
     */
    fun playSingle(item: PlayerVideoItem, ephemeral: Boolean = false) {
        play(listOf(item), 0, ephemeral)
    }

    /**
     * 播放队列中指定下标的条目。
     *
     * @param index 队列下标
     * @param fromUser 是否用户主动切换：主动切换时重置手动朝向
     */
    fun playAt(index: Int, fromUser: Boolean = false) {
        val instance = player ?: return
        val item = queue.getOrNull(index) ?: return
        // 切集前先把上一条的进度落盘，避免只剩新条目记录；不是同一条时清掉上一条手动挂载的外挂字幕
        if (!ephemeral && _state.value.item != null) saveHistory(force = true)
        if (_state.value.item?.id != item.id) externalSubtitle = null
        firstFrameSeen = false
        val autoSub = if (PlayerStore.settings.value.autoSubtitle) discoverSubtitle(item) else null
        val resumedPosition = if (!ephemeral && PlayerStore.settings.value.rememberProgress) {
            val history = PlayerStore.findHistory(item)
            val total = history?.durationMs?.takeIf { it > 0L } ?: item.durationMs
            val pos = history?.positionMs ?: 0L
            val usable = pos >= RESUME_MIN_MS && (total <= 0L || pos < total - RESUME_END_MARGIN_MS)
            if (usable) pos else 0L
        } else 0L
        val mediaItem = buildMediaItem(item, autoSub)
        _state.update {
            it.copy(
                item = item,
                queueIndex = index,
                queueSize = queue.size,
                durationMs = item.durationMs,
                preparing = true,
                buffering = false,
                ended = false,
                error = null,
                subtitleName = autoSub?.first ?: externalSubtitle?.second ?: "",
                subtitleEnabled = true,
                videoWidth = item.width,
                videoHeight = item.height,
                orientationLock = if (fromUser) 0 else it.orientationLock,
            )
        }
        _positionMs.value = resumedPosition
        if (resumedPosition > 0L) {
            playerNotice("已从 ${PlayerFormats.formatDuration(resumedPosition)} 继续播放")
        }
        if (item.source == PlayerSource.STREAM && isRtspUrl(item.uri)) {
            instance.setMediaSource(RtspMediaSource.Factory().createMediaSource(mediaItem))
        } else {
            instance.setMediaItem(mediaItem)
        }
        if (resumedPosition > 0L) instance.seekTo(resumedPosition)
        instance.prepare()
        instance.playWhenReady = true
        DiagLog.i(TAG, "开始播放：${item.title}（${item.source}，续播=${resumedPosition}ms）")
    }

    /**
     * 切换播放/暂停。
     */
    fun togglePlay() {
        val instance = player ?: return
        val current = _state.value
        if (current.error != null) {
            playAt(current.queueIndex.coerceAtLeast(0))
            return
        }
        if (current.ended) {
            instance.seekTo(0L)
            instance.playWhenReady = true
            _state.update { it.copy(ended = false, playing = true) }
            return
        }
        if (instance.isPlaying) {
            instance.pause()
        } else {
            instance.play()
        }
    }

    /**
     * 暂停播放并保存进度。
     */
    fun pause() {
        player?.pause()
        saveHistory(force = true)
    }

    /**
     * 跳转到指定位置。
     *
     * @param ms 目标毫秒数
     */
    fun seekTo(ms: Long) {
        val instance = player ?: return
        val duration = _state.value.durationMs
        val target = if (duration > 0L) ms.coerceIn(0L, duration) else ms.coerceAtLeast(0L)
        instance.seekTo(target)
        _positionMs.value = target
    }

    /**
     * 播放上一集。
     */
    fun previous() {
        val current = _state.value
        if (current.queueIndex > 0) {
            playAt(current.queueIndex - 1, fromUser = true)
        } else if (current.playMode == PlayerPlayModes.REPEAT_ALL && queue.isNotEmpty()) {
            playAt(queue.lastIndex, fromUser = true)
        }
    }

    /**
     * 播放下一集。
     */
    fun next() {
        val current = _state.value
        if (queue.isEmpty()) return
        val mode = current.playMode
        val nextIndex = when (mode) {
            PlayerPlayModes.REPEAT_ONE -> current.queueIndex
            PlayerPlayModes.REPEAT_ALL -> (current.queueIndex + 1) % queue.size
            PlayerPlayModes.SHUFFLE -> randomNextIndex(current.queueIndex)
            else -> current.queueIndex + 1
        }
        if (nextIndex in queue.indices) {
            playAt(nextIndex, fromUser = true)
        }
    }

    /**
     * 设置播放倍速。
     *
     * @param rate 倍速，范围 0.25 ~ 4.0
     */
    fun setRate(rate: Float) {
        val value = rate.coerceIn(0.25f, 4f)
        player?.setPlaybackSpeed(value)
        _state.update { it.copy(playbackRate = value) }
    }

    /**
     * 设置静音状态。
     *
     * @param muted 是否静音
     */
    fun setMuted(muted: Boolean) {
        player?.volume = if (muted) 0f else 1f
        _state.update { it.copy(muted = muted) }
    }

    /**
     * 切换静音状态。
     */
    fun toggleMute() {
        setMuted(!_state.value.muted)
    }

    /**
     * 设置画面比例模式。
     *
     * @param mode 0 适应 / 1 填充 / 2 裁剪
     */
    fun setResizeMode(mode: Int) {
        _state.update { it.copy(resizeMode = mode.coerceIn(0, 2)) }
    }

    /**
     * 设置手动朝向锁定。
     *
     * @param mode 0 自动 / 1 横屏 / 2 竖屏
     */
    fun setOrientationLock(mode: Int) {
        _state.update { it.copy(orientationLock = mode.coerceIn(0, 2)) }
    }

    /**
     * 设置当前队列播放顺序。
     *
     * @param mode 播放顺序常量
     */
    fun setPlayMode(mode: Int) {
        _state.update { it.copy(playMode = mode) }
    }

    /**
     * 开关字幕显示。
     *
     * @param enabled 是否启用字幕
     */
    fun setSubtitleEnabled(enabled: Boolean) {
        val instance = player ?: return
        val params = instance.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
            .build()
        instance.trackSelectionParameters = params
        _state.update { it.copy(subtitleEnabled = enabled) }
    }

    /**
     * 选择某条字幕轨道。
     *
     * @param option 轨道选项
     */
    fun selectSubtitleTrack(option: PlayerTrackOption) {
        val instance = player ?: return
        val params = instance.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(option.group, option.trackIndex))
            .build()
        instance.trackSelectionParameters = params
        _state.update { it.copy(subtitleEnabled = true, subtitleName = option.label) }
        refreshTracks()
    }

    /**
     * 选择某条音轨。
     *
     * @param option 轨道选项
     */
    fun selectAudioTrack(option: PlayerTrackOption) {
        val instance = player ?: return
        val params = instance.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(option.group, option.trackIndex))
            .build()
        instance.trackSelectionParameters = params
        refreshTracks()
    }

    /**
     * 关闭全部字幕。
     */
    fun disableSubtitles() {
        setSubtitleEnabled(false)
        refreshTracks()
    }

    /**
     * 挂载用户手动选择的外挂字幕文件（SAF 返回的 content://）。
     *
     * @param uri 字幕文件 URI
     * @param fileName 字幕文件名
     * @param mime 字幕 MIME 类型
     */
    fun setExternalSubtitle(uri: Uri, fileName: String, mime: String) {
        externalSubtitle = Triple(uri, fileName, mime)
        val item = _state.value.item ?: return
        val instance = player ?: return
        val position = instance.currentPosition
        val playing = instance.playWhenReady
        val mediaItem = buildMediaItem(item, null)
        if (item.source == PlayerSource.STREAM && isRtspUrl(item.uri)) {
            instance.setMediaSource(RtspMediaSource.Factory().createMediaSource(mediaItem))
        } else {
            instance.setMediaItem(mediaItem)
        }
        instance.seekTo(position)
        instance.prepare()
        instance.playWhenReady = playing
        _state.update { it.copy(subtitleEnabled = true, subtitleName = fileName) }
        playerNotice("已加载字幕：$fileName")
    }

    /**
     * 重新加载当前视频（错误重试）。
     */
    fun retry() {
        val index = _state.value.queueIndex
        if (index >= 0) playAt(index)
    }

    /**
     * 离开播放页：保存进度并暂停。
     */
    fun onScreenLeave() {
        saveHistory(force = true)
        player?.pause()
    }

    /**
     * 彻底释放播放器资源。
     *
     * 退出播放器工具或外部播放 Activity 时调用，避免解码器与 Surface 泄漏。
     */
    fun release() {
        saveHistory(force = true)
        tickerJob?.cancel()
        tickerJob = null
        val instance = player
        player = null
        instance?.removeListener(listener)
        runCatching { instance?.release() }
        queue.clear()
        ephemeral = false
        externalSubtitle = null
        _queue.value = emptyList()
        _positionMs.value = 0L
        _subtitleTracks.value = emptyList()
        _audioTracks.value = emptyList()
        _state.value = PlayerPlaybackState()
        DiagLog.i(TAG, "播放器已释放")
    }

    /**
     * 取走一次性提示，界面消费后清空。
     *
     * @return 提示文案，没有则返回 null
     */
    fun consumeNotice(): String? {
        val value = _notice.value
        if (value != null) _notice.value = null
        return value
    }

    /**
     * 当前列表所选视频的使用进度比例。
     *
     * @param item 视频条目
     * @return 0f ~ 1f 的进度比例
     */
    fun historyProgress(item: PlayerVideoItem): Float {
        val entry = PlayerStore.findHistory(item) ?: return 0f
        val total = entry.durationMs.takeIf { it > 0L } ?: item.durationMs
        if (total <= 0L) return 0f
        return (entry.positionMs.toFloat() / total).coerceIn(0f, 1f)
    }

    /**
     * 设置一次性提示。
     *
     * @param text 提示文案
     */
    private fun playerNotice(text: String) {
        if (text.isNotBlank()) _notice.value = text
    }

    /**
     * 根据视频与自动字幕构建播放器 MediaItem。
     *
     * @param item 视频条目
     * @param autoSub 自动发现的外挂字幕（文件名、路径）
     * @return 构建好的 MediaItem
     */
    private fun buildMediaItem(item: PlayerVideoItem, autoSub: Pair<String, String>?): MediaItem {
        val builder = MediaItem.Builder()
            .setUri(item.uri)
            .setMediaId(item.id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).build())
        if (item.source == PlayerSource.STREAM) {
            val lower = item.uri.lowercase(Locale.ROOT)
            if (lower.contains(".m3u8")) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        val subtitles = ArrayList<MediaItem.SubtitleConfiguration>()
        if (autoSub != null) {
            subtitles.add(
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(autoSub.second)))
                    .setMimeType(PlayerFormats.subtitleMimeOf(autoSub.first))
                    .setLanguage("zh")
                    .setLabel(autoSub.first)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build(),
            )
        }
        externalSubtitle?.let { (uri, name, mime) ->
            subtitles.add(
                MediaItem.SubtitleConfiguration.Builder(uri)
                    .setMimeType(mime)
                    .setLanguage("zh")
                    .setLabel(name)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build(),
            )
        }
        if (subtitles.isNotEmpty()) builder.setSubtitleConfigurations(subtitles)
        return builder.build()
    }

    /**
     * 在本地视频同目录自动查找同名外挂字幕。
     *
     * @param item 本地视频条目
     * @return 字幕文件名与绝对路径；没有找到返回 null
     */
    private fun discoverSubtitle(item: PlayerVideoItem): Pair<String, String>? {
        val path = item.localPath ?: return null
        val video = File(path)
        val dir = video.parentFile ?: return null
        val candidates = runCatching { dir.listFiles() }.getOrNull() ?: return null
        return candidates
            .asSequence()
            .filter { it.isFile && !it.name.equals(video.name, ignoreCase = true) }
            .filter { PlayerFormats.isSubtitle(it.name) && PlayerFormats.matchesVideo(video.name, it.name) }
            .sortedBy { PlayerFormats.subtitlePriority(video.name, it.name) }
            .map { it.name to it.absolutePath }
            .firstOrNull()
    }

    /**
     * 判断地址是否为 RTSP 协议。
     *
     * @param url 播放地址
     * @return 是否 RTSP
     */
    private fun isRtspUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.startsWith("rtsp://") || lower.startsWith("rtsps://")
    }

    /**
     * 计算随机播放的下一集下标。
     *
     * @param currentIndex 当前下标
     * @return 下一集下标
     */
    private fun randomNextIndex(currentIndex: Int): Int {
        if (queue.size <= 1) return currentIndex
        var candidate = currentIndex
        while (candidate == currentIndex) {
            candidate = Random.nextInt(queue.size)
        }
        return candidate
    }

    /**
     * 保存当前播放进度到历史记录。
     *
     * @param force 是否强制写盘
     */
    private fun saveHistory(force: Boolean) {
        if (ephemeral) return
        val instance = player ?: return
        val item = _state.value.item ?: return
        val pos = instance.currentPosition
        val duration = _state.value.durationMs.takeIf { it > 0L } ?: instance.duration
        if (item.source == PlayerSource.STREAM && duration <= 0L && pos < PlayerStore.MIN_HISTORY_POSITION_MS) return
        val now = System.currentTimeMillis()
        if (!force && abs(now - lastHistorySaveAt) < HISTORY_SAVE_INTERVAL_MS) return
        lastHistorySaveAt = now
        if (duration > 0L) _state.update { it.copy(durationMs = duration) }
        PlayerStore.recordHistory(item, pos, duration)
    }

    /**
     * 启动进度轮询任务，每 250ms 更新一次进度与时长。
     */
    private fun ensureTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (true) {
                delay(POSITION_TICK_MS)
                val instance = player ?: continue
                val pos = instance.currentPosition.coerceAtLeast(0L)
                _positionMs.value = pos
                val duration = instance.duration
                if (duration > 0L && duration != _state.value.durationMs) {
                    _state.update { it.copy(durationMs = duration) }
                }
                if (instance.isPlaying && !ephemeral) {
                    saveHistory(force = false)
                }
            }
        }
    }

    /**
     * 刷新字幕与音轨列表。
     */
    private fun refreshTracks() {
        val instance = player ?: return
        val tracks: Tracks = instance.currentTracks
        val subtitleList = ArrayList<PlayerTrackOption>()
        val audioList = ArrayList<PlayerTrackOption>()
        for (group in tracks.groups) {
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val label = format.label
                    ?: format.language?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
                    ?: format.id
                    ?: "轨道 ${i + 1}"
                val option = PlayerTrackOption(
                    group = group.mediaTrackGroup,
                    trackIndex = i,
                    label = label,
                    selected = group.isTrackSelected(i),
                    isSubtitle = group.type == C.TRACK_TYPE_TEXT,
                )
                when (group.type) {
                    C.TRACK_TYPE_TEXT -> subtitleList.add(option)
                    C.TRACK_TYPE_AUDIO -> audioList.add(option)
                }
            }
        }
        _subtitleTracks.value = subtitleList
        _audioTracks.value = audioList
        val selectedSubtitle = subtitleList.firstOrNull { it.selected }?.label
        if (selectedSubtitle != null && selectedSubtitle != _state.value.subtitleName) {
            _state.update { it.copy(subtitleName = selectedSubtitle) }
        }
    }

    /** ExoPlayer 事件监听。 */
    private val listener = object : Player.Listener {

        /**
         * 播放状态变化时同步缓冲/结束/准备状态。
         *
         * @param playbackState 新的播放状态
         */
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.update { it.copy(buffering = true) }
                }

                Player.STATE_READY -> {
                    _state.update { it.copy(buffering = false, preparing = false) }
                }

                Player.STATE_ENDED -> {
                    _state.update { it.copy(buffering = false, preparing = false, ended = true) }
                    handleEnded()
                }

                Player.STATE_IDLE -> {
                    _state.update { it.copy(buffering = false) }
                }
            }
        }

        /**
         * 播放/暂停变化时同步状态。
         *
         * @param isPlaying 当前是否正在播放
         */
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying) }
            // 切台过程中 preparing 为 true：旧条目的进度已在 playAt 开头落盘，
            // 此时保存会把旧位置记到新条目上，因此跳过
            if (!isPlaying && !_state.value.preparing) saveHistory(force = true)
        }

        /**
         * 首帧渲染后结束起播等待，避免加载圈滞留。
         */
        override fun onRenderedFirstFrame() {
            firstFrameSeen = true
            _state.update { it.copy(preparing = false, buffering = false) }
        }

        /**
         * 视频尺寸变化时更新宽高，用于自动横竖屏判断。
         *
         * @param videoSize 新的视频尺寸
         */
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _state.update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
            }
        }

        /**
         * 轨道变化时刷新字幕/音轨列表。
         *
         * @param tracks 当前轨道集合
         */
        override fun onTracksChanged(tracks: Tracks) {
            refreshTracks()
        }

        /**
         * 播放出错时转为中文错误文案并落盘诊断日志。
         *
         * @param error 播放异常
         */
        override fun onPlayerError(error: PlaybackException) {
            DiagLog.e(TAG, "播放失败 code=${error.errorCodeName} ${error.message}", error)
            _state.update {
                it.copy(
                    playing = false,
                    buffering = false,
                    preparing = false,
                    error = "无法播放该视频（${error.errorCodeName}）",
                )
            }
        }
    }

    /**
     * 处理播放结束后的自动下一集逻辑。
     */
    private fun handleEnded() {
        val current = _state.value
        val settings = PlayerStore.settings.value
        if (!settings.autoNext) return
        when (current.playMode) {
            PlayerPlayModes.REPEAT_ONE -> {
                player?.seekTo(0L)
                player?.playWhenReady = true
                _state.update { it.copy(ended = false) }
            }

            PlayerPlayModes.REPEAT_ALL -> {
                if (queue.isNotEmpty()) playAt((current.queueIndex + 1) % queue.size, fromUser = true)
            }

            PlayerPlayModes.SHUFFLE -> {
                if (queue.size > 1) playAt(randomNextIndex(current.queueIndex), fromUser = true)
            }

            else -> {
                val next = current.queueIndex + 1
                if (next in queue.indices) playAt(next, fromUser = true)
            }
        }
    }
}
