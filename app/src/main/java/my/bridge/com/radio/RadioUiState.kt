package my.bridge.com.radio

import kotlin.random.Random

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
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
import kotlinx.coroutines.withContext

import my.bridge.com.core.common.DiagLog

/**
 * 收音机页面显示开关（项目状态驱动覆盖层惯例）。
 *
 * 工具页宫格点击置为 true，MainScreen 以全屏覆盖层方式组合 [RadioPage]；
 * 通知点击也通过 MainActivity 置为 true；页内返回键与顶栏返回按钮置回 false。
 * 页面关闭不会停止后台播放。
 */
object RadioUiState {
    /** 是否显示收音机页。 */
    var showPage by mutableStateOf(false)
}

/**
 * 收音机页面控制器。
 *
 * 对齐定档原型交互并承载全量优化：状态机独立于页面组合生命周期，
 * 负责选台/筛选/收藏/最近/随机听/睡眠定时/源切换/目录更新/自定义电台/导入导出/搜索历史；
 * 播放与后台服务由 [RadioPlayback]、[RadioPlaybackService] 负责。
 */
object RadioController {

    private const val TAG = "收音机"
    private const val PAGE_SIZE = 60
    private const val MAX_CONSECUTIVE_FAILURES = 5
    private const val MAX_SEARCH_HISTORY = 10

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(RadioState())
    private val _toast = MutableStateFlow<RadioToast?>(null)

    /** 页面状态流。 */
    val state: StateFlow<RadioState> = _state.asStateFlow()

    /** 轻提示事件流（带自增令牌）。 */
    val toast: StateFlow<RadioToast?> = _toast.asStateFlow()

    private var appContext: Context? = null
    private var initialized = false
    private var lastSuccessSources: Map<String, String> = emptyMap()
    private var sleepJob: Job? = null
    private var pendingPlayJob: Job? = null
    private var consecutiveFailures = 0
    private var toastNonce = 0L

    // 确保控制器已初始化
    /**
     * 初始化控制器（加载目录、持久化、健康缓存与播放回调；幂等）
     *
     * 供收音机页与前台媒体服务共同调用；首次初始化会恢复选中电台、收藏、
     * 最近收听、音量、选源、搜索历史、响度开关与未过期睡眠定时。
     *
     * @param context 任意上下文，内部使用 applicationContext
     */
    fun ensureInitialized(context: Context) {
        val app = context.applicationContext
        appContext = app
        RadioCatalog.load(app)
        RadioSourceHealthStore.init(app)
        val loudness = RadioPrefs.loadLoudnessEnabled(app)
        RadioAudioConfig.loudnessEnabled = loudness
        RadioPlayback.configure(
            context = app,
            onStatus = { status -> _state.update { it.copy(status = status) } },
            onStarted = { station, sourceIndex, sourceUrl ->
                handlePlaybackStarted(station, sourceIndex, sourceUrl)
            },
            onStationFailed = { station -> handleStationFailed(station) },
            onNotice = { message -> emitToast(message) },
            onTrackTitle = { title -> _state.update { it.copy(currentTrackTitle = title) } },
            onAutoResumeRequested = { handleAutoResumeRequested() },
            nextStationProvider = { nextStationForProbe() },
        )
        if (initialized) return
        val catalog = RadioCatalog.load(app)
        val defaultSelected = catalog.init.selected
            .takeIf { RadioCatalog.station(it) != null }
            ?: catalog.stations.firstOrNull()?.id
            ?: ""
        val selected = RadioPrefs.loadSelectedId(app)
            ?.takeIf { RadioCatalog.station(it) != null }
            ?: defaultSelected
        val favorites = (RadioPrefs.loadFavorites(app) ?: catalog.init.favorites)
            .filter { RadioCatalog.station(it) != null }
            .distinct()
        val now = System.currentTimeMillis()
        val recent = RadioPrefs.loadRecent(app)
            ?: catalog.init.recent.mapIndexed { index, id ->
                val offset = if (index == 0) 10 * 60 * 1000L else 26 * 60 * 60 * 1000L
                RadioRecentEntry(id, now - offset)
            }.filter { RadioCatalog.station(it.id) != null }
        val volume = RadioPrefs.loadVolume(app) ?: 80
        val sourceIndex = RadioPrefs.loadSourceIndex(app)
        lastSuccessSources = RadioPrefs.loadLastSuccessSources(app)
        _state.value = RadioState(
            catalogReady = true,
            selectedId = selected,
            status = RadioStatus.IDLE,
            volume = volume,
            favorites = favorites,
            recent = recent,
            sourceIndex = sourceIndex,
            catalogUpdatedAt = catalog.updatedAt,
            catalogCount = catalog.stations.size,
            catalogSource = RadioCatalog.sourceLabel(),
            customCount = RadioCatalog.customStationCount(),
            loudnessEnabled = loudness,
            searchHistory = RadioPrefs.loadSearchHistory(app),
        )
        initialized = true
        DiagLog.i(
            TAG,
            "[状态] 初始化完成：选中=${RadioCatalog.stationOrDefault(selected).name} " +
                "收藏=${favorites.size} 最近=${recent.size} 音量=$volume 目录来源=${RadioCatalog.sourceLabel()}",
        )
        restoreSleepTimer(app)
    }

    // 进入收音机页面
    /**
     * 进入收音机页：确保初始化并按需触发目录静默检查
     *
     * 不再重置播放状态，也不在离开页面时停止后台播放。
     *
     * @param context 任意上下文
     */
    fun enter(context: Context) {
        ensureInitialized(context)
        val app = appContext ?: return
        if (RadioCatalogUpdater.shouldAutoCheck(app)) {
            checkCatalogUpdate(manual = false)
        }
    }

    // 离开收音机页面
    /**
     * 离开收音机页（仅记录日志，后台播放与通知继续保留）
     */
    fun leave() {
        _toast.value = null
        DiagLog.i(TAG, "[状态] 离开收音机页，后台播放保持：status=${_state.value.status}")
    }

    // 恢复睡眠定时
    /**
     * 启动时恢复未过期的睡眠定时；已过期则清理
     *
     * @param app 应用上下文
     */
    private fun restoreSleepTimer(app: Context) {
        val saved = RadioPrefs.loadSleepTimer(app) ?: return
        val (endAt, minutes) = saved
        val remain = endAt - System.currentTimeMillis()
        if (remain > 0L) {
            _state.update {
                it.copy(
                    sleepMinutes = minutes,
                    sleepEndAt = endAt,
                    sleepRemainingMs = remain,
                )
            }
            startSleepTicker()
            DiagLog.i(TAG, "[定时] 已恢复睡眠定时：剩余 ${(remain / 1000L)} 秒")
        } else {
            RadioPrefs.clearSleepTimer(app)
            DiagLog.i(TAG, "[定时] 上次睡眠定时已过期，已清理")
        }
    }

    // 处理播放开始
    /**
     * 播放真正开始出声时：重置连续失败计数、写入最近收听并记住本次成功流源
     *
     * @param station 当前开始播放的电台
     * @param sourceIndex 实际播放成功的流源下标
     * @param sourceUrl 实际播放成功的流源 URL
     */
    private fun handlePlaybackStarted(station: RadioStation, sourceIndex: Int, sourceUrl: String) {
        consecutiveFailures = 0
        addRecent(station.id)
        if (sourceIndex !in station.sources.indices) return
        val url = sourceUrl.ifBlank { station.sources[sourceIndex].url }
        if (url.isBlank()) return
        val previousIndex = _state.value.sourceIndex[station.id]
        val previousUrl = lastSuccessSources[station.id]
        if (previousIndex == sourceIndex && previousUrl == url) return
        val newSourceMap = _state.value.sourceIndex + (station.id to sourceIndex)
        val newLastMap = lastSuccessSources + (station.id to url)
        lastSuccessSources = newLastMap
        _state.update { it.copy(sourceIndex = newSourceMap) }
        appContext?.let { app ->
            RadioPrefs.saveSourceIndex(app, newSourceMap)
            RadioPrefs.saveLastSuccessSources(app, newLastMap)
        }
        DiagLog.i(
            TAG,
            "[源记忆] 「${station.name}」成功后记住流源：${station.sources[sourceIndex].label}（下标=$sourceIndex）",
        )
        RadioPlaybackService.refreshNotification()
    }

    // 计算电台首选流源下标
    /**
     * 计算电台播放时应优先尝试的流源下标（上次成功源 > 手动选源 > 默认主源）
     *
     * @param station 目标电台
     * @return 首选流源下标
     */
    private fun preferredSourceIndex(station: RadioStation): Int {
        val lastUrl = lastSuccessSources[station.id]
        if (!lastUrl.isNullOrBlank()) {
            val index = station.sources.indexOfFirst { it.url == lastUrl }
            if (index >= 0) return index
        }
        return RadioCatalog.sourceIndexOf(station, _state.value.sourceIndex)
    }

    // 处理其它音频结束后的自动恢复请求
    /**
     * 音频打断结束监听回调：尝试自动恢复上次被打断的收音机播放
     */
    private fun handleAutoResumeRequested() {
        val s = _state.value
        if (s.status != RadioStatus.PAUSED) return
        if (!RadioPlayback.canAutoResume()) return
        val station = currentStation()
        val sourceIndex = preferredSourceIndex(station)
        DiagLog.i(TAG, "[焦点] 其它音频已停止，自动恢复播放：${station.name}")
        RadioPlayback.resumeAfterInterruption(station, sourceIndex, s.volume)
    }

    // 处理电台全部流源失败
    /**
     * 处理当前电台全部流源失败：累计连续失败并自动切下一台或停止
     *
     * @param station 失败的电台
     */
    private fun handleStationFailed(station: RadioStation) {
        if (station.id.isEmpty()) return
        consecutiveFailures += 1
        DiagLog.w(
            TAG,
            "[自愈] 电台全部流源失败：${station.name}（连续失败 $consecutiveFailures/$MAX_CONSECUTIVE_FAILURES 台）",
        )
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            consecutiveFailures = 0
            haltPlaybackInternal(clearSleep = true, stopService = true)
            emitToast("连续多台电台无法播放，已停止")
            return
        }
        val list = RadioCatalog.visibleStations(_state.value)
        if (list.isEmpty()) {
            haltPlaybackInternal(clearSleep = true, stopService = true)
            emitToast("「${station.name}」无法播放")
            return
        }
        val index = list.indexOfFirst { it.id == station.id }
        val nextIndex = ((if (index >= 0) index else 0) + 1) % list.size
        val next = list[nextIndex]
        if (next.id == station.id) {
            haltPlaybackInternal(clearSleep = true, stopService = true)
            emitToast("「${station.name}」无法播放，请稍后重试")
            return
        }
        _state.update { it.copy(selectedId = next.id, status = RadioStatus.CONNECTING) }
        ensureSelectedRendered()
        persistSelected(next.id)
        emitToast("「${station.name}」无法播放，已自动切到下一台")
        startPlaybackInternal(next)
    }

    // 内部开始播放
    /**
     * 按当前选中流源开始播放指定电台（不修改选中电台）
     *
     * @param station 目标电台
     */
    private fun startPlaybackInternal(station: RadioStation) {
        cancelPendingPlayback()
        val s = _state.value
        val sourceIndex = preferredSourceIndex(station)
        _state.update { it.copy(status = RadioStatus.CONNECTING) }
        RadioPlayback.play(station, sourceIndex, s.volume)
    }

    // 延迟起播（调台防抖）
    /**
     * 延迟一小段时间后开始播放，用于调台连续操作防抖
     *
     * @param station 目标电台
     */
    private fun schedulePlayback(station: RadioStation) {
        cancelPendingPlayback()
        // 调台防抖期间先中止旧音频（保留服务与会话），避免选中已切换但旧台仍出声
        RadioPlayback.interruptForTuning()
        _state.update { it.copy(status = RadioStatus.CONNECTING) }
        pendingPlayJob = scope.launch {
            delay(280L)
            pendingPlayJob = null
            val s = _state.value
            if (s.status != RadioStatus.CONNECTING || s.selectedId != station.id) return@launch
            startPlaybackInternal(station)
        }
    }

    // 取消待执行的延迟起播
    /**
     * 取消尚未执行的延迟起播任务
     */
    private fun cancelPendingPlayback() {
        pendingPlayJob?.cancel()
        pendingPlayJob = null
    }

    // 获取当前选中电台
    /**
     * 获取当前选中的电台对象
     *
     * @return 电台对象（找不到时回退目录第一台）
     */
    private fun currentStation(): RadioStation =
        RadioCatalog.stationOrDefault(_state.value.selectedId)

    // 持久化选中电台
    /**
     * 保存当前选中电台标识
     *
     * @param id 电台标识
     */
    private fun persistSelected(id: String) {
        appContext?.let { RadioPrefs.saveSelectedId(it, id) }
    }

    // 记录最近收听
    /**
     * 写入最近收听列表（去重、置顶、最多保留 30 条）
     *
     * @param id 电台标识
     */
    private fun addRecent(id: String) {
        if (id.isEmpty()) return
        val now = System.currentTimeMillis()
        val cleaned = _state.value.recent.filter { it.id != id }
        val next = (listOf(RadioRecentEntry(id, now)) + cleaned).take(30)
        _state.update { it.copy(recent = next) }
        appContext?.let { RadioPrefs.saveRecent(it, next) }
    }

    // 播放电台（列表点击/随机听）
    /**
     * 播放指定电台（用户主动点选列表或随机听）
     *
     * @param station 目标电台
     */
    fun playStation(station: RadioStation) {
        val s = _state.value
        if (station.id == s.selectedId && s.status == RadioStatus.PLAYING) return
        consecutiveFailures = 0
        recordSearchHistory()
        _state.update { it.copy(selectedId = station.id) }
        ensureSelectedRendered()
        persistSelected(station.id)
        startPlaybackInternal(station)
    }

    // 调台选中电台
    /**
     * 旋钮/上一台/下一台/频段切台时选中电台
     *
     * @param station 目标电台
     */
    private fun selectForTune(station: RadioStation) {
        val s = _state.value
        val keepPlaying = s.status == RadioStatus.PLAYING || s.status == RadioStatus.CONNECTING
        if (station.id == s.selectedId && !keepPlaying) return
        consecutiveFailures = 0
        val nextStatus = when {
            keepPlaying -> RadioStatus.CONNECTING
            s.status == RadioStatus.STOPPED -> RadioStatus.IDLE
            else -> s.status
        }
        _state.update { it.copy(selectedId = station.id, status = nextStatus) }
        ensureSelectedRendered()
        persistSelected(station.id)
        if (keepPlaying) schedulePlayback(station)
    }

    // 按旋钮位置调台
    /**
     * 按调台旋钮位置（0~1）在当前可见列表中选择电台
     *
     * @param position 旋钮归一化位置
     */
    fun tuneToPosition(position: Float) {
        val list = RadioCatalog.visibleStations(_state.value)
        if (list.isEmpty()) return
        val clamped = position.coerceIn(0f, 1f)
        val index = (clamped * (list.size - 1)).toDouble()
            .let { kotlin.math.round(it).toInt() }
            .coerceIn(0, list.size - 1)
        val station = list[index]
        if (station.id != _state.value.selectedId) selectForTune(station)
    }

    // 上一台/下一台
    /**
     * 在当前可见列表中前后切换电台（首尾循环）
     *
     * @param direction 1 为下一台，-1 为上一台
     */
    fun stepStation(direction: Int) {
        val list = RadioCatalog.visibleStations(_state.value)
        if (list.isEmpty()) {
            emitToast("当前列表没有电台")
            return
        }
        var index = list.indexOfFirst { it.id == _state.value.selectedId }
        if (index < 0) index = if (direction > 0) -1 else 0
        val nextIndex = ((index + direction) % list.size + list.size) % list.size
        selectForTune(list[nextIndex])
    }

    // 切换频段档
    /**
     * 切换频段档（全部 / FM 调频 / AM 中波 / 频道）
     *
     * @param band 目标频段档
     */
    fun setBand(band: String) {
        val before = _state.value
        if (before.band == band) return
        val wasPlaying = before.status == RadioStatus.PLAYING || before.status == RadioStatus.CONNECTING
        var next = before.copy(band = band, listLimit = PAGE_SIZE)
        if (next.tab != RadioTab.TUNE) next = next.copy(tab = RadioTab.TUNE)
        val list = RadioCatalog.visibleStations(next)
        var selectedStation: RadioStation? = null
        if (band != RadioBands.ALL && list.isNotEmpty()) {
            if (list.none { it.id == next.selectedId }) {
                val first = list[0]
                next = next.copy(selectedId = first.id)
                selectedStation = first
                if (!wasPlaying && next.status == RadioStatus.STOPPED) {
                    next = next.copy(status = RadioStatus.IDLE)
                }
            }
        }
        if (selectedStation != null && wasPlaying) {
            next = next.copy(status = RadioStatus.CONNECTING)
        }
        _state.value = next
        selectedStation?.let { persistSelected(it.id) }
        if (selectedStation != null && wasPlaying) {
            consecutiveFailures = 0
            schedulePlayback(selectedStation)
        }
    }

    // 切换底部标签
    /**
     * 切换底部标签页（选台 / 唱片架 / 最近）
     *
     * @param tab 目标标签
     */
    fun setTab(tab: RadioTab) {
        if (_state.value.tab == tab) return
        _state.update { it.copy(tab = tab, listLimit = PAGE_SIZE) }
    }

    // 切换精选/全部范围
    /**
     * 切换选台范围（精选 / 全部）
     *
     * @param scope 目标范围
     */
    fun setScope(scope: RadioScope) {
        if (_state.value.scope == scope) return
        _state.update { it.copy(scope = scope, listLimit = PAGE_SIZE) }
    }

    // 选择地区筛选
    /**
     * 选择地区筛选；选择具体地区时自动切到「全部」范围
     *
     * @param region 地区名或「全部」
     */
    fun setRegion(region: String) {
        _state.update {
            it.copy(
                region = region,
                scope = if (region != "全部" && it.scope == RadioScope.FEATURED) {
                    RadioScope.ALL
                } else {
                    it.scope
                },
                listLimit = PAGE_SIZE,
            )
        }
    }

    // 选择类别筛选
    /**
     * 选择类别筛选；选择具体类别时自动切到「全部」范围
     *
     * @param category 类别名或「全部」
     */
    fun setCategory(category: String) {
        _state.update {
            it.copy(
                category = category,
                scope = if (category != "全部" && it.scope == RadioScope.FEATURED) {
                    RadioScope.ALL
                } else {
                    it.scope
                },
                listLimit = PAGE_SIZE,
            )
        }
    }

    // 更新搜索关键词
    /**
     * 更新搜索关键词；输入非空关键词时自动切到「全部」范围
     *
     * @param keyword 搜索关键词
     */
    fun setKeyword(keyword: String) {
        _state.update {
            it.copy(
                keyword = keyword,
                scope = if (keyword.trim().isNotEmpty() && it.scope == RadioScope.FEATURED) {
                    RadioScope.ALL
                } else {
                    it.scope
                },
                listLimit = PAGE_SIZE,
            )
        }
    }

    // 清空搜索关键词
    /**
     * 清空搜索关键词并重置分页
     */
    fun clearKeyword() {
        _state.update { it.copy(keyword = "", listLimit = PAGE_SIZE) }
    }

    // 记录搜索历史
    /**
     * 将当前搜索关键词写入搜索历史（去重置顶，最多 10 条）
     */
    fun recordSearchHistory() {
        val keyword = _state.value.keyword.trim()
        if (keyword.isEmpty()) return
        addSearchHistory(keyword)
    }

    // 写入单条搜索历史
    /**
     * 写入指定关键词到搜索历史
     *
     * @param keyword 关键词
     */
    fun addSearchHistory(keyword: String) {
        val text = keyword.trim()
        if (text.isEmpty()) return
        val next = (listOf(text) + _state.value.searchHistory.filter { it != text })
            .take(MAX_SEARCH_HISTORY)
        _state.update { it.copy(searchHistory = next) }
        appContext?.let { RadioPrefs.saveSearchHistory(it, next) }
    }

    // 点击搜索历史
    /**
     * 应用搜索历史关键词并重新记录置顶
     *
     * @param keyword 历史关键词
     */
    fun applySearchHistory(keyword: String) {
        setKeyword(keyword)
        addSearchHistory(keyword)
    }

    // 清空搜索历史
    /**
     * 清空搜索历史
     */
    fun clearSearchHistory() {
        _state.update { it.copy(searchHistory = emptyList()) }
        appContext?.let { RadioPrefs.saveSearchHistory(it, emptyList()) }
        emitToast("已清除搜索历史")
    }

    // 加载更多电台
    /**
     * 列表分页加载更多（每次增加 60 台渲染数量）
     */
    fun loadMore() {
        _state.update { it.copy(listLimit = it.listLimit + PAGE_SIZE) }
    }

    // 设置音量
    /**
     * 实时更新音量（拖动旋钮/滚轮/方向键）
     *
     * @param volume 音量（0~100）
     */
    fun setVolume(volume: Int) {
        val value = volume.coerceIn(0, 100)
        if (value == _state.value.volume) return
        _state.update { it.copy(volume = value) }
        RadioPlayback.setVolume(value)
    }

    // 调整音量并持久化
    /**
     * 按步进调整音量并立即写入本地持久化（滚轮/方向键使用）
     *
     * @param delta 音量变化量（正数增大、负数减小）
     */
    fun changeVolumeBy(delta: Int) {
        setVolume(_state.value.volume + delta)
        commitVolume()
    }

    // 提交音量到持久化
    /**
     * 将当前音量写入本地持久化（拖动结束/滚轮/方向键后调用）
     */
    fun commitVolume() {
        val volume = _state.value.volume
        appContext?.let { RadioPrefs.saveVolume(it, volume) }
    }

    // 收藏或取消收藏
    /**
     * 切换电台收藏状态并轻提示
     *
     * @param id 电台标识
     */
    fun toggleFav(id: String) {
        if (id.isEmpty()) return
        val favorites = _state.value.favorites
        val added = id !in favorites
        val next = if (added) listOf(id) + favorites else favorites.filter { it != id }
        _state.update { it.copy(favorites = next) }
        appContext?.let { RadioPrefs.saveFavorites(it, next) }
        emitToast(if (added) "已收藏到唱片架" else "已从唱片架移出")
        RadioPlaybackService.refreshNotification()
    }

    // 随机听
    /**
     * 在当前可见列表中随机播放一台电台（尽量避开当前电台）
     */
    fun shuffle() {
        val list = RadioCatalog.visibleStations(_state.value)
        if (list.isEmpty()) {
            emitToast("当前列表没有电台")
            return
        }
        var candidates = list.filter { it.id != _state.value.selectedId }
        if (candidates.isEmpty()) candidates = list
        val pick = candidates[Random.nextInt(candidates.size)]
        playStation(pick)
        emitToast("随机调到「${pick.name}」")
    }

    // 切换播放/暂停
    /**
     * 播放/暂停/开机：播放中暂停，连接中暂停，暂停中恢复，待机/停止时开始播放
     */
    fun togglePlay() {
        val s = _state.value
        when (s.status) {
            RadioStatus.PLAYING, RadioStatus.CONNECTING -> {
                cancelPendingPlayback()
                RadioPlayback.pause()
                _state.update { it.copy(status = RadioStatus.PAUSED) }
            }

            RadioStatus.PAUSED -> {
                val station = currentStation()
                val sourceIndex = preferredSourceIndex(station)
                _state.update { it.copy(status = RadioStatus.CONNECTING) }
                RadioPlayback.resume(station, sourceIndex, s.volume)
            }

            else -> {
                consecutiveFailures = 0
                startPlaybackInternal(currentStation())
            }
        }
    }

    // 其他音频页面抢占时暂停
    /**
     * 其它音频页面（如视频播放器）占用音频时暂停收音机
     *
     * 仅处理正在播放或连接中的状态，暂停后保留当前电台与选源供恢复。
     */
    fun pauseIfPlaying() {
        val status = _state.value.status
        if (status != RadioStatus.PLAYING && status != RadioStatus.CONNECTING) return
        cancelPendingPlayback()
        RadioPlayback.pause()
        _state.update { it.copy(status = RadioStatus.PAUSED) }
    }

    // 停止播放
    /**
     * 停止播放并取消睡眠定时；待机态点击仅提示当前未在播放
     */
    fun stop() {
        if (_state.value.status == RadioStatus.IDLE) {
            emitToast("当前未在播放")
            return
        }
        haltPlaybackInternal(clearSleep = true, stopService = true)
    }

    // 服务侧/通知停止
    /**
     * 由前台服务、通知栏或系统媒体控制触发停止（不弹“当前未在播放”）
     *
     * 停止播放、取消睡眠定时、撤通知并退出服务。
     */
    fun stopFromService() {
        haltPlaybackInternal(clearSleep = true, stopService = true)
    }

    // 内部停止收敛
    /**
     * 停止播放并收敛服务/定时/状态
     *
     * @param clearSleep 是否同时取消睡眠定时
     * @param stopService 是否停止前台媒体服务
     */
    private fun haltPlaybackInternal(clearSleep: Boolean, stopService: Boolean) {
        cancelPendingPlayback()
        consecutiveFailures = 0
        RadioPlayback.stop()
        if (stopService) {
            appContext?.let { RadioPlaybackService.stop(it) }
        }
        if (clearSleep) {
            cancelSleep()
            appContext?.let { RadioPrefs.clearSleepTimer(it) }
        }
        _state.update {
            it.copy(
                status = RadioStatus.STOPPED,
                sleepMinutes = if (clearSleep) 0 else it.sleepMinutes,
                sleepEndAt = if (clearSleep) null else it.sleepEndAt,
                sleepRemainingMs = if (clearSleep) 0L else it.sleepRemainingMs,
                currentTrackTitle = null,
            )
        }
    }

    // 选择流源
    /**
     * 切换当前电台的流源
     *
     * @param index 流源下标
     * @return 是否发生了切换（false 表示本来就是该流源）
     */
    fun selectSource(index: Int): Boolean {
        val s = _state.value
        val station = currentStation()
        if (index !in station.sources.indices) return false
        val currentIndex = RadioCatalog.sourceIndexOf(station, s.sourceIndex)
        if (currentIndex == index) return false
        val source = station.sources[index]
        val newMap = s.sourceIndex + (station.id to index)
        val newLastMap = lastSuccessSources + (station.id to source.url)
        lastSuccessSources = newLastMap
        val keepPlaying = s.status == RadioStatus.PLAYING || s.status == RadioStatus.CONNECTING
        _state.update { it.copy(sourceIndex = newMap) }
        appContext?.let {
            RadioPrefs.saveSourceIndex(it, newMap)
            RadioPrefs.saveLastSuccessSources(it, newLastMap)
        }
        consecutiveFailures = 0
        if (keepPlaying) {
            startPlaybackInternal(station)
        } else {
            RadioPlayback.updatePreferredSource(station.id, index)
            RadioPlaybackService.refreshNotification()
        }
        emitToast("已切换到「${source.label} · ${source.format}」")
        return true
    }

    // 设置睡眠定时
    /**
     * 设置或取消睡眠定时（服务级协程 + 持久化）
     *
     * @param minutes 分钟数（0 表示关闭）
     */
    fun setSleepTimer(minutes: Int) {
        val app = appContext
        if (minutes <= 0) {
            cancelSleep()
            app?.let { RadioPrefs.clearSleepTimer(it) }
            _state.update {
                it.copy(sleepMinutes = 0, sleepEndAt = null, sleepRemainingMs = 0L)
            }
            emitToast("已取消睡眠定时")
            RadioPlaybackService.refreshNotification()
            return
        }
        val duration = minutes * 60_000L
        val endAt = System.currentTimeMillis() + duration
        app?.let { RadioPrefs.saveSleepTimer(it, endAt, minutes) }
        _state.update {
            it.copy(sleepMinutes = minutes, sleepEndAt = endAt, sleepRemainingMs = duration)
        }
        startSleepTicker()
        emitToast("$minutes 分钟后自动停止播放")
        RadioPlaybackService.refreshNotification()
    }

    // 启动睡眠定时轮询
    /**
     * 启动每秒刷新睡眠定时剩余时间的协程任务
     *
     * 到点后停止播放、清除持久化并提示「定时到了，晚安」。
     */
    private fun startSleepTicker() {
        cancelSleep()
        sleepJob = scope.launch {
            var lastNotifiedMinute = -1L
            while (true) {
                val endAt = _state.value.sleepEndAt ?: break
                val remain = endAt - System.currentTimeMillis()
                if (remain <= 0L) {
                    val wasActive = _state.value.status == RadioStatus.PLAYING ||
                        _state.value.status == RadioStatus.CONNECTING ||
                        _state.value.status == RadioStatus.PAUSED
                    cancelSleep()
                    appContext?.let { RadioPrefs.clearSleepTimer(it) }
                    if (wasActive) {
                        cancelPendingPlayback()
                        consecutiveFailures = 0
                        RadioPlayback.stop()
                        appContext?.let { RadioPlaybackService.stop(it) }
                        _state.update {
                            it.copy(
                                status = RadioStatus.STOPPED,
                                sleepMinutes = 0,
                                sleepEndAt = null,
                                sleepRemainingMs = 0L,
                                currentTrackTitle = null,
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(sleepMinutes = 0, sleepEndAt = null, sleepRemainingMs = 0L)
                        }
                    }
                    DiagLog.i(TAG, "[定时] 睡眠定时到点，已停止播放")
                    emitToast("定时到了，晚安")
                    RadioPlaybackService.refreshNotification()
                    break
                }
                _state.update { it.copy(sleepRemainingMs = remain) }
                val remainMinute = ((remain + 59_999L) / 60_000L).coerceAtLeast(1L)
                if (remainMinute != lastNotifiedMinute) {
                    lastNotifiedMinute = remainMinute
                    RadioPlaybackService.refreshNotification()
                }
                delay(1000L)
            }
        }
    }

    // 取消睡眠定时任务
    /**
     * 取消睡眠定时轮询协程
     */
    private fun cancelSleep() {
        sleepJob?.cancel()
        sleepJob = null
    }

    // 设置响度统一开关
    /**
     * 开关响度统一并持久化（实时生效）
     *
     * @param enabled 是否开启
     */
    fun setLoudnessEnabled(enabled: Boolean) {
        if (_state.value.loudnessEnabled == enabled) return
        RadioAudioConfig.loudnessEnabled = enabled
        _state.update { it.copy(loudnessEnabled = enabled) }
        appContext?.let { RadioPrefs.saveLoudnessEnabled(it, enabled) }
        emitToast(if (enabled) "响度统一已开启" else "响度统一已关闭")
    }

    // 测速当前电台全部流源
    /**
     * 并发测速当前电台全部流源并更新测速结果
     */
    fun measureCurrentStationSources() {
        val station = currentStation()
        val urls = station.sources.map { it.url }.filter { it.isNotBlank() }
        if (urls.isEmpty()) return
        _state.update { s ->
            val pending = urls.associateWith { url ->
                RadioProbeResult(url, probing = true, ok = false, latencyMs = -1, message = "测速中")
            }
            s.copy(sourceProbes = s.sourceProbes + pending)
        }
        urls.forEach { url ->
            RadioPlayback.measureSource(url) { result ->
                _state.update { s ->
                    s.copy(sourceProbes = s.sourceProbes + (url to result))
                }
            }
        }
        emitToast("开始测速 ${urls.size} 个流源")
    }

    // 设置流源按延迟排序
    /**
     * 切换流源管理列表按测速延迟排序
     *
     * @param enabled 是否按延迟排序
     */
    fun setSourceSortByLatency(enabled: Boolean) {
        _state.update { it.copy(sourceSortByLatency = enabled) }
    }

    // 清除源健康与测速缓存
    /**
     * 清除持久化源健康/测速缓存与当前测速结果
     */
    fun clearSourceHealthCache() {
        RadioSourceHealthStore.clearAll()
        lastSuccessSources = emptyMap()
        appContext?.let { app ->
            RadioPrefs.saveLastSuccessSources(app, emptyMap())
            RadioPrefs.saveSourceIndex(app, emptyMap())
        }
        _state.update { it.copy(sourceProbes = emptyMap(), sourceIndex = emptyMap()) }
        emitToast("已清除测速、源健康与上次成功源记忆")
    }

    // 检查电台目录更新
    /**
     * 检查远程电台目录并更新本地缓存（失败回退现有目录）
     *
     * @param manual 是否手动触发（手动失败/已最新时提示；自动静默）
     */
    fun checkCatalogUpdate(manual: Boolean) {
        val app = appContext ?: return
        if (!manual && !RadioCatalogUpdater.shouldAutoCheck(app)) return
        if (_state.value.catalogChecking) return
        _state.update {
            it.copy(
                catalogChecking = true,
                catalogMessage = if (manual) "正在检查目录更新…" else it.catalogMessage,
            )
        }
        scope.launch {
            val currentUpdatedAt = RadioCatalog.data()?.updatedAt ?: ""
            val result = RadioCatalogUpdater.checkAndUpdate(app, manual, currentUpdatedAt)
            RadioPrefs.saveCatalogLastCheck(app, System.currentTimeMillis())
            if (!result.updated) {
                _state.update { it.copy(catalogChecking = false, catalogMessage = result.message) }
                if (manual) emitToast(result.message)
                return@launch
            }
            val reloaded = RadioCatalog.reload(app)
            val selectedExists = RadioCatalog.station(_state.value.selectedId) != null
            if (!selectedExists) {
                val status = _state.value.status
                if (status == RadioStatus.PLAYING ||
                    status == RadioStatus.CONNECTING ||
                    status == RadioStatus.PAUSED
                ) {
                    haltPlaybackInternal(clearSleep = false, stopService = true)
                }
                val fallback = reloaded.stations.firstOrNull()
                if (fallback != null) persistSelected(fallback.id)
                _state.update {
                    it.copy(
                        selectedId = fallback?.id ?: "",
                        catalogChecking = false,
                        catalogMessage = result.message,
                        catalogUpdatedAt = reloaded.updatedAt,
                        catalogCount = reloaded.stations.size,
                        catalogSource = RadioCatalog.sourceLabel(),
                        customCount = RadioCatalog.customStationCount(),
                        favorites = it.favorites.filter { id -> RadioCatalog.station(id) != null },
                        recent = it.recent.filter { entry -> RadioCatalog.station(entry.id) != null },
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        catalogChecking = false,
                        catalogMessage = result.message,
                        catalogUpdatedAt = reloaded.updatedAt,
                        catalogCount = reloaded.stations.size,
                        catalogSource = RadioCatalog.sourceLabel(),
                        customCount = RadioCatalog.customStationCount(),
                        favorites = it.favorites.filter { id -> RadioCatalog.station(id) != null },
                        recent = it.recent.filter { entry -> RadioCatalog.station(entry.id) != null },
                    )
                }
            }
            emitToast(result.message)
        }
    }

    // 获取自定义电台列表
    /**
     * 获取当前有效的自定义电台列表
     *
     * @return 自定义电台列表
     */
    fun customStations(): List<RadioStation> =
        RadioCatalog.data()?.stations?.filter { it.isCustom } ?: emptyList()

    // 保存自定义电台
    /**
     * 新增或编辑自定义电台（校验、持久化并重新加载目录）
     *
     * @param originalId 原电台标识（新增传 null）
     * @param name 台名
     * @param region 地区
     * @param category 类别
     * @param freqs 频率列表
     * @param sources 流源列表
     * @return 是否保存成功
     */
    fun saveCustomStation(
        originalId: String?,
        name: String,
        region: String,
        category: String,
        freqs: List<RadioFreq>,
        sources: List<RadioSource>,
    ): Boolean {
        val app = appContext ?: return false
        val cleanName = name.trim()
        val cleanSources = sources.mapIndexed { index, source ->
            val url = source.url.trim()
            source.copy(
                label = source.label.trim().ifBlank { "自定义源" },
                format = source.format.trim().ifBlank { RadioCustomStations.inferFormat(url) },
                url = url,
                tag = if (index == 0) "主源" else "备用",
            )
        }.filter { it.url.isNotBlank() }
        val error = RadioCustomStations.validate(cleanName, cleanSources)
        if (error != null) {
            emitToast(error)
            return false
        }
        val existing = originalId?.let { RadioCatalog.station(it) }
        val station = RadioStation(
            id = existing?.id ?: RadioCustomStations.newId(),
            name = cleanName,
            freqs = freqs,
            region = region.ifBlank { "其他" },
            city = "",
            category = category.ifBlank { "其他" },
            curated = false,
            sources = cleanSources,
            order = 0,
            channel = "",
            origin = "custom",
        )
        val list = customStations().filter { it.id != station.id } + station
        if (!RadioCustomStations.save(app, list)) {
            emitToast("保存自定义电台失败")
            return false
        }
        val editingPlaying = originalId != null &&
            originalId == _state.value.selectedId &&
            (_state.value.status == RadioStatus.PLAYING ||
                _state.value.status == RadioStatus.CONNECTING ||
                _state.value.status == RadioStatus.PAUSED)
        if (editingPlaying) {
            haltPlaybackInternal(clearSleep = false, stopService = true)
        }
        val reloaded = RadioCatalog.reload(app)
        reloadCatalogState(reloaded)
        val activeStatus = _state.value.status
        val playingOther = activeStatus == RadioStatus.PLAYING ||
            activeStatus == RadioStatus.CONNECTING ||
            activeStatus == RadioStatus.PAUSED
        if (originalId == null && !editingPlaying && !playingOther) {
            _state.update { it.copy(selectedId = station.id) }
            persistSelected(station.id)
            ensureSelectedRendered()
        }
        emitToast(if (originalId == null) "已添加自定义电台" else "已保存修改")
        return true
    }

    // 删除自定义电台
    /**
     * 删除指定自定义电台（若为当前选中台则回退首台并按需停止播放）
     *
     * @param id 电台标识
     * @return 是否删除成功
     */
    fun deleteCustomStation(id: String): Boolean {
        val app = appContext ?: return false
        val list = customStations().filter { it.id != id }
        if (!RadioCustomStations.save(app, list)) {
            emitToast("删除自定义电台失败")
            return false
        }
        val wasSelected = _state.value.selectedId == id
        if (wasSelected) {
            val status = _state.value.status
            if (status == RadioStatus.PLAYING ||
                status == RadioStatus.CONNECTING ||
                status == RadioStatus.PAUSED
            ) {
                haltPlaybackInternal(clearSleep = false, stopService = true)
            }
        }
        val reloaded = RadioCatalog.reload(app)
        val favorites = _state.value.favorites.filter { it != id && RadioCatalog.station(it) != null }
        val recent = _state.value.recent.filter { it.id != id && RadioCatalog.station(it.id) != null }
        app?.let {
            RadioPrefs.saveFavorites(it, favorites)
            RadioPrefs.saveRecent(it, recent)
        }
        val fallback = if (wasSelected) reloaded.stations.firstOrNull() else null
        if (fallback != null) persistSelected(fallback.id)
        _state.update {
            it.copy(
                selectedId = fallback?.id ?: it.selectedId,
                favorites = favorites,
                recent = recent,
                catalogUpdatedAt = reloaded.updatedAt,
                catalogCount = reloaded.stations.size,
                catalogSource = RadioCatalog.sourceLabel(),
                customCount = RadioCatalog.customStationCount(),
            )
        }
        emitToast("已删除自定义电台")
        return true
    }

    // 同步目录信息到状态
    /**
     * 重新加载目录后同步目录元信息与收藏/最近有效性
     *
     * @param reloaded 重新加载的目录
     */
    private fun reloadCatalogState(reloaded: RadioCatalogData) {
        val favorites = _state.value.favorites.filter { RadioCatalog.station(it) != null }
        val recent = _state.value.recent.filter { RadioCatalog.station(it.id) != null }
        val selectedExists = RadioCatalog.station(_state.value.selectedId) != null
        _state.update {
            it.copy(
                selectedId = if (selectedExists) it.selectedId else reloaded.stations.firstOrNull()?.id ?: "",
                favorites = favorites,
                recent = recent,
                catalogUpdatedAt = reloaded.updatedAt,
                catalogCount = reloaded.stations.size,
                catalogSource = RadioCatalog.sourceLabel(),
                customCount = RadioCatalog.customStationCount(),
            )
        }
    }

    // 导入播放列表
    /**
     * 从 SAF Uri 导入 M3U/PLS 播放列表为自定义电台
     *
     * @param uri 文档 Uri
     */
    fun importPlaylist(uri: Uri) {
        val app = appContext ?: return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = uri.lastPathSegment ?: "playlist.m3u"
                    val text = RadioPlaylistIo.readText(app, uri)
                    RadioPlaylistIo.parse(text, name)
                }
            }
            result.onSuccess { parsed ->
                if (parsed.stations.isEmpty()) {
                    emitToast("未解析到有效电台（跳过 ${parsed.skipped} 条）")
                    return@onSuccess
                }
                val existing = customStations().toMutableList()
                val keys = existing.map { it.name.lowercase() + "|" + (it.sources.firstOrNull()?.url ?: "") }.toMutableSet()
                var added = 0
                parsed.stations.forEach { station ->
                    val key = station.name.lowercase() + "|" + (station.sources.firstOrNull()?.url ?: "")
                    if (keys.add(key)) {
                        existing.add(station)
                        added += 1
                    }
                }
                if (!RadioCustomStations.save(app, existing)) {
                    emitToast("导入失败：无法保存自定义电台")
                    return@onSuccess
                }
                val reloaded = RadioCatalog.reload(app)
                reloadCatalogState(reloaded)
                val skipped = parsed.stations.size - added + parsed.skipped
                emitToast("新增 $added 台，跳过 $skipped 条重复/无效")
                DiagLog.i(TAG, "[导入] 新增 $added 台，跳过 $skipped 条")
            }.onFailure {
                DiagLog.w(TAG, "[导入] 失败：${it.message}")
                emitToast("导入失败：请确认文件为有效的 M3U/PLS 播放列表")
            }
        }
    }

    // 导出播放列表
    /**
     * 将收藏与自定义电台导出为 M3U 文件到 SAF Uri
     *
     * @param uri 目标文档 Uri
     */
    fun exportPlaylist(uri: Uri) {
        val app = appContext ?: return
        val favorites = _state.value.favorites.mapNotNull { RadioCatalog.station(it) }
        val custom = customStations()
        val list = (favorites + custom).distinctBy { it.id }
        if (list.isEmpty()) {
            emitToast("没有可导出的电台（收藏或自定义电台为空）")
            return
        }
        scope.launch {
            val success = withContext(Dispatchers.IO) {
                RadioPlaylistIo.writeText(app, uri, RadioPlaylistIo.buildM3u(list))
            }
            emitToast(if (success) "已导出 ${list.size} 台到 M3U" else "导出失败")
        }
    }

    // 准备系统续听
    /**
     * 为系统媒体恢复准备上次电台的播放项并同步引擎
     *
     * @return MediaItem；失败返回 null
     */
    fun prepareResumption(): MediaItem? {
        val s = _state.value
        val station = RadioCatalog.stationOrDefault(s.selectedId)
        val sourceIndex = preferredSourceIndex(station)
        return RadioPlayback.prepareResumption(station, sourceIndex, s.volume)
    }

    // 获取预探测下一台
    /**
     * 获取当前可见列表中当前播放电台的下一台（用于后台预探测）
     *
     * @return 下一台电台；无可用下一台返回 null
     */
    private fun nextStationForProbe(): RadioStation? {
        val s = _state.value
        val list = RadioCatalog.visibleStations(s)
        if (list.isEmpty()) return null
        val currentId = RadioPlayback.currentStation()?.id ?: s.selectedId
        val index = list.indexOfFirst { it.id == currentId }
        if (index < 0) return list.firstOrNull()?.takeIf { it.id != currentId }
        val next = list[(index + 1) % list.size]
        return next.takeIf { it.id != currentId }
    }

    // 确保选中电台已渲染
    /**
     * 若当前选中电台超出已渲染分页数量，则扩大分页使其可见
     */
    private fun ensureSelectedRendered() {
        val s = _state.value
        if (s.tab != RadioTab.TUNE) return
        val list = RadioCatalog.visibleStations(s)
        val index = list.indexOfFirst { it.id == s.selectedId }
        if (index >= s.listLimit) {
            val page = (index + 1 + PAGE_SIZE - 1) / PAGE_SIZE
            _state.update { it.copy(listLimit = page * PAGE_SIZE) }
        }
    }

    // 发送轻提示
    /**
     * 发送一条轻提示事件（自增令牌保证重复文案可再次展示）
     *
     * @param message 提示文案
     */
    private fun emitToast(message: String) {
        toastNonce += 1
        _toast.value = RadioToast(message, toastNonce)
    }
}
