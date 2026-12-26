package my.bridge.com.whitenoise

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock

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
import my.bridge.com.radio.RadioController

/**
 * 白噪音混音台控制器（状态机唯一入口）。
 *
 * 负责：
 * - 初始化与本地持久化恢复（声场声音、总音量、静音、漂移、当前场景、自定义场景）；
 * - 播放/暂停/停止状态机，协调 [WhiteNoiseEngine]、前台服务 [WhiteNoiseService] 与音频焦点；
 * - 声音增删、光球位置更新、场景切换（含安眠场景自动 45 分钟定时）、随机组合；
 * - 自定义场景保存/删除（最多 12 个、名称最多 16 字、重复组合检测）；
 * - 定时关闭（15/30/45/60/90 分钟，到期前 5 秒渐隐后停止）；
 * - 漂移模式（20fps 绕中心公转，拖动中的光球暂停漂移）；
 * - 分享混音摘要到剪贴板；
 * - 与收音机/视频播放器互斥（开始播放时暂停收音机，视频打开时页面调用 [pauseIfPlaying]）。
 *
 * 所有状态变更集中在主线程调度器，保证 UI 与引擎目标值一致。
 */
object WhiteNoiseController {

    private const val TAG = "白噪音"
    private const val DRIFT_TICK_MS = 50L
    private const val DRIFT_PERSIST_TICKS = 40
    private const val TIMER_TICK_MS = 500L
    private const val TIMER_FADE_MS = 5_000L
    private const val PERSIST_DEBOUNCE_MS = 350L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(WhiteNoiseState())
    private val _toast = MutableStateFlow<WhiteNoiseToast?>(null)
    private val _levels = MutableStateFlow(WhiteNoiseLevels())

    /** 页面状态流。 */
    val state: StateFlow<WhiteNoiseState> = _state.asStateFlow()

    /** 轻提示事件流（带自增令牌）。 */
    val toast: StateFlow<WhiteNoiseToast?> = _toast.asStateFlow()

    /** 声场实时电平流（由音频线程回调驱动）。 */
    val levels: StateFlow<WhiteNoiseLevels> = _levels.asStateFlow()

    private var appContext: Context? = null
    private var engine: WhiteNoiseEngine? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var initialized = false
    private var timerJob: Job? = null
    private var driftJob: Job? = null
    private var persistJob: Job? = null
    private var streamLoadJob: Job? = null
    private var sessionGeneration = 0L
    private var toastNonce = 0L
    private var fadeFactor = 1f
    private var draggingId: String? = null
    private var interruptionPending = false
    private var ducked = false
    private var autoResumeJob: Job? = null
    private var lastAutoResumeAttemptAt = 0L

    /**
     * 音频焦点变化监听（对齐收音机退避/抢占/自动恢复路线）：
     * - LOSS / LOSS_TRANSIENT：让出焦点并暂停音频（保留前台服务与通知），启动「其它音频结束」监听，
     *   检测到安静约 1.4 秒后自动恢复；
     * - LOSS_TRANSIENT_CAN_DUCK：不暂停，仅压低主音量到 20%，焦点恢复后还原；
     * - GAIN：若处于打断等待则尝试自动恢复，否则恢复被压低的音量。
     */
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> handleFocusLost(change)

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> handleFocusDuck()

            AudioManager.AUDIOFOCUS_GAIN -> handleFocusGain()
        }
    }

    // 初始化控制器
    /**
     * 初始化控制器并恢复本地混音配置与自定义场景（幂等）
     *
     * @param context 任意上下文（内部使用 applicationContext）
     */
    fun ensureInitialized(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (initialized) return
        initialized = true
        audioManager = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val engineInstance = WhiteNoiseEngine()
        engine = engineInstance
        engineInstance.onLevels = { tracks, master ->
            _levels.value = WhiteNoiseLevels(master = master, tracks = tracks)
        }
        val loaded = WhiteNoisePrefs.loadMix(app)
        val myScenes = WhiteNoisePrefs.loadMyScenes(app)
        val items = loaded?.items ?: emptyList()
        val volume = loaded?.masterVolume ?: WhiteNoiseModels.DEFAULT_VOLUME
        val muted = loaded?.muted ?: false
        val drift = loaded?.drift ?: false
        val sceneId = loaded?.sceneId.orEmpty()
        val validSceneId = if (findScene(sceneId, myScenes) != null) sceneId else ""
        _state.value = WhiteNoiseState(
            initialized = true,
            items = items,
            playing = false,
            masterVolume = volume,
            muted = muted,
            drift = drift,
            sceneId = validSceneId,
            myScenes = myScenes,
        )
        engineInstance.setMaster(volume, muted)
        DiagLog.i(
            TAG,
            "[状态] 初始化完成：声音=${items.size} 场景=${validSceneId.ifBlank { "无" }} " +
                "音量=${(volume * 100).toInt()} 静音=$muted 漂移=$drift 自定义场景=${myScenes.size}",
        )
    }

    // 进入白噪音页
    /**
     * 进入白噪音页：确保初始化，并在后台预热噪声库与溪流采样
     *
     * @param context 任意上下文
     */
    fun enter(context: Context) {
        ensureInitialized(context)
        val app = appContext ?: return
        val needStream = _state.value.items.any { it.id == "stream" }
        val generation = ++sessionGeneration
        scope.launch(Dispatchers.IO) {
            engine?.warmup()
            if (needStream && generation == sessionGeneration && engine?.streamSample() == null) {
                val sample = WhiteNoiseStreamLoader.load(app)
                if (sample != null && generation == sessionGeneration) {
                    engine?.setStreamSample(sample)
                }
            }
            // 预热期间用户已离开页面且未在播放（且不在打断等待）：立刻释放刚生成的内存资源，避免退出后残留
            if (generation != sessionGeneration && !_state.value.playing && !interruptionPending) {
                engine?.releaseAudioResources()
                WhiteNoiseStreamLoader.clear()
            }
        }
    }

    // 离开白噪音页
    /**
     * 离开白噪音页：未在播放时释放全部音频资源（引擎线程/噪声库/混响/溪流采样/定时任务）；
     * 播放中仅保存配置并保持后台播放（由前台服务与通知栏继续控制）
     */
    fun leave() {
        sessionGeneration += 1
        persistJob?.cancel()
        persistJob = null
        persistNow()
        _levels.value = WhiteNoiseLevels()
        if (_state.value.playing) {
            DiagLog.i(TAG, "[状态] 离开白噪音页，后台播放保持：playing=true")
            return
        }
        if (interruptionPending) {
            DiagLog.i(TAG, "[状态] 离开白噪音页，音频打断等待自动恢复中，保留后台服务与资源")
            return
        }
        streamLoadJob?.cancel()
        streamLoadJob = null
        timerJob?.cancel()
        timerJob = null
        stopDrift()
        fadeFactor = 1f
        abandonAudioFocus()
        appContext?.let { WhiteNoiseService.stop(it) }
        _state.update {
            it.copy(
                playing = false,
                sessionActive = false,
                timerEndAt = null,
                timerRemainingMs = 0L,
                timerMinutes = 0,
                timerAuto = false,
            )
        }
        engine?.releaseAudioResources()
        WhiteNoiseStreamLoader.clear()
        DiagLog.i(TAG, "[状态] 离开白噪音页且未在播放，已释放全部音频资源与通知")
    }

    // 切换播放/暂停
    /**
     * 播放/暂停切换；无声音时自动应用默认「专注」场景并播放
     */
    fun togglePlay() {
        if (_state.value.playing) {
            pauseInternal(showToast = false)
        } else {
            play()
        }
    }

    // 开始播放
    /**
     * 开始播放当前声场（申请音频焦点、暂停收音机、启动引擎与前台服务）
     */
    fun play() {
        val app = appContext ?: return
        if (_state.value.playing) return
        if (_state.value.items.isEmpty()) {
            val scene = findScene(WhiteNoiseModels.DEFAULT_SCENE_ID, _state.value.myScenes) ?: return
            _state.update { it.copy(items = scene.items, sceneId = scene.id) }
            schedulePersist()
        }
        if (!requestAudioFocus()) {
            emitToast("无法获取音频焦点，请检查是否被其它应用占用")
            return
        }
        clearInterruption()
        ducked = false
        startPlaybackInternal(app)
        DiagLog.i(TAG, "[播放] 开始播放：${describeCurrentMix()}")
        WhiteNoiseService.refresh()
    }

    // 开始播放内部实现
    /**
     * 在已获得音频焦点后启动播放（状态置为播放、启动服务/引擎/漂移/定时并刷新通知）
     *
     * @param app 应用上下文
     */
    private fun startPlaybackInternal(app: Context) {
        RadioController.pauseIfPlaying()
        fadeFactor = 1f
        _state.update { it.copy(playing = true, sessionActive = true) }
        pushMaster()
        if (WhiteNoiseService.isAlive()) {
            WhiteNoiseService.refresh()
        } else {
            WhiteNoiseService.start(app)
        }
        startDriftIfNeeded()
        startTimerTickerIfNeeded()
        syncEngine()
    }

    // 处理音频焦点丢失（其它应用抢占）
    /**
     * 音频焦点丢失/短暂丢失：让出音频并暂停引擎，保留前台服务与暂停态通知，
     * 启动「其它音频结束」监听，安静约 1.4 秒后自动恢复播放（不抢占其它应用）
     *
     * @param change 焦点变化类型（AUDIOFOCUS_LOSS / AUDIOFOCUS_LOSS_TRANSIENT）
     */
    private fun handleFocusLost(change: Int) {
        if (!_state.value.playing) return
        DiagLog.i(TAG, "[焦点] 音频焦点丢失（change=$change），暂停并等待其它音频结束自动恢复")
        interruptionPending = true
        ducked = false
        fadeFactor = 1f
        _state.update { it.copy(playing = false) }
        engine?.pause()
        stopDrift()
        _levels.value = WhiteNoiseLevels()
        // 保留前台服务与媒体通知（切换为「已暂停」），等待自动恢复
        WhiteNoiseService.refresh()
        startAutoResumeWatcher()
    }

    // 处理其它音频请求压低音量（duck）
    /**
     * 其它音频（导航播报/提示音）请求暂时压低音量：不暂停，主音量降到 20%
     */
    private fun handleFocusDuck() {
        if (!_state.value.playing) return
        ducked = true
        DiagLog.i(TAG, "[焦点] 其它音频请求压低音量（duck 到 20%）")
        pushMaster()
    }

    // 处理音频焦点恢复
    /**
     * 音频焦点恢复：打断等待中则尝试自动恢复播放；否则还原被压低的音量
     */
    private fun handleFocusGain() {
        if (interruptionPending && !_state.value.playing) {
            DiagLog.i(TAG, "[焦点] 音频焦点恢复，尝试自动恢复播放")
            attemptAutoResume()
            return
        }
        ducked = false
        pushMaster()
    }

    // 启动其它音频结束监听
    /**
     * 打断挂起期间每 700ms 检查系统音频状态，安静约 1.4 秒后触发自动恢复（对齐收音机实现）
     */
    private fun startAutoResumeWatcher() {
        if (autoResumeJob?.isActive == true) return
        autoResumeJob = scope.launch {
            DiagLog.i(TAG, "[焦点] 启动干扰结束监听（等待其它音频停止）")
            var quietTicks = 0
            while (true) {
                if (!interruptionPending || _state.value.playing) break
                delay(700L)
                if (!interruptionPending || _state.value.playing) break
                val app = appContext ?: break
                val manager = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val callActive = manager != null && manager.mode != AudioManager.MODE_NORMAL
                val musicActive = runCatching { manager?.isMusicActive == true }.getOrDefault(false)
                if (!callActive && !musicActive) {
                    quietTicks += 1
                    if (quietTicks >= 2 && SystemClock.elapsedRealtime() - lastAutoResumeAttemptAt >= 3000L) {
                        quietTicks = 0
                        lastAutoResumeAttemptAt = SystemClock.elapsedRealtime()
                        DiagLog.i(TAG, "[焦点] 其它音频已停止约 1.4 秒，尝试自动恢复")
                        attemptAutoResume()
                    }
                } else {
                    quietTicks = 0
                }
            }
            DiagLog.i(TAG, "[焦点] 自动恢复监听结束")
        }
    }

    // 尝试自动恢复播放
    /**
     * 申请音频焦点成功后自动恢复播放（失败时保持打断等待由监听循环重试）
     */
    private fun attemptAutoResume() {
        if (!interruptionPending || _state.value.playing) return
        if (_state.value.items.isEmpty()) {
            clearInterruption()
            return
        }
        if (!requestAudioFocus()) {
            DiagLog.w(TAG, "[焦点] 自动恢复申请焦点失败，继续等待其它音频结束")
            return
        }
        val app = appContext ?: return
        clearInterruption()
        ducked = false
        startPlaybackInternal(app)
        DiagLog.i(TAG, "[焦点] 其它音频已结束，白噪音已自动恢复播放：${describeCurrentMix()}")
        WhiteNoiseService.refresh()
    }

    // 清理打断等待状态
    /**
     * 结束打断挂起并取消「其它音频结束」监听协程
     */
    private fun clearInterruption() {
        if (interruptionPending) {
            DiagLog.i(TAG, "[焦点] 结束打断等待")
        }
        interruptionPending = false
        autoResumeJob?.cancel()
        autoResumeJob = null
    }

    // 暂停播放（公开）
    /**
     * 暂停播放（保留暂停态媒体通知供再次播放，停止请调用 [stop]）
     */
    fun pause() {
        pauseInternal(showToast = false)
    }

    // 暂停内部实现
    /**
     * 暂停播放内部实现：暂停引擎、归还音频焦点、停止漂移并清理电平
     *
     * @param showToast 是否弹出提示
     * @param reason 提示文案与日志原因
     * @param keepSession true 保留媒体会话与暂停态通知（暂停后可再播放）；false 同时退出服务与通知
     */
    private fun pauseInternal(showToast: Boolean, reason: String? = null, keepSession: Boolean = true) {
        if (!_state.value.playing) return
        clearInterruption()
        ducked = false
        _state.update { it.copy(playing = false, sessionActive = keepSession) }
        fadeFactor = 1f
        engine?.pause()
        stopDrift()
        _levels.value = WhiteNoiseLevels()
        abandonAudioFocus()
        if (keepSession) {
            WhiteNoiseService.refresh()
        } else {
            appContext?.let { WhiteNoiseService.stop(it) }
        }
        DiagLog.i(TAG, "[播放] 已暂停${if (reason != null) "（$reason）" else ""}（保留通知=$keepSession）")
        if (showToast && reason != null) emitToast(reason)
    }

    // 其它音频页面抢占时暂停
    /**
     * 其它音频页面（如视频播放器）打开时暂停白噪音并移除通知
     */
    fun pauseIfPlaying() {
        if (_state.value.playing) pauseInternal(showToast = false, keepSession = false)
    }

    // 通知栏暂停
    /**
     * 前台服务/通知栏触发暂停（保留暂停态通知，再次点击播放恢复）
     */
    fun pauseFromService() {
        pauseInternal(showToast = false, keepSession = true)
    }

    // 通知栏播放
    /**
     * 前台服务/通知栏触发继续播放
     */
    fun resumeFromService() {
        play()
    }

    // 页面顶部停止按钮
    /**
     * 停止播放并取消定时（页面顶部「停止」按钮触发，弹出提示）
     */
    fun stop() {
        val s = _state.value
        if (!s.playing && s.timerEndAt == null && !s.sessionActive) return
        haltPlayback()
        emitToast("已停止播放")
    }

    // 通知栏停止 / 定时结束
    /**
     * 停止播放并取消定时（由通知栏停止、任务划掉、定时到点触发）
     */
    fun stopFromService() {
        haltPlayback()
    }

    // 停止播放并清理定时
    /**
     * 停止播放、取消定时并退出前台服务
     */
    private fun haltPlayback() {
        clearInterruption()
        ducked = false
        sessionGeneration += 1
        streamLoadJob?.cancel()
        streamLoadJob = null
        pauseInternal(showToast = false, keepSession = false)
        timerJob?.cancel()
        timerJob = null
        fadeFactor = 1f
        persistJob?.cancel()
        persistJob = null
        persistNow()
        _state.update {
            it.copy(
                playing = false,
                sessionActive = false,
                timerEndAt = null,
                timerRemainingMs = 0L,
                timerMinutes = 0,
                timerAuto = false,
            )
        }
        appContext?.let { WhiteNoiseService.stop(it) }
        engine?.releaseAudioResources()
        WhiteNoiseStreamLoader.clear()
        DiagLog.i(TAG, "[播放] 已停止并清理定时与全部音频资源")
    }

    // 同步引擎轨道
    /**
     * 把当前声场声音同步到实时合成引擎（播放中按需启动引擎；溪流采样后台加载）
     */
    private fun syncEngine() {
        val app = appContext ?: return
        val items = _state.value.items
        val specs = items.mapNotNull { item ->
            val meta = WhiteNoiseModels.sound(item.id) ?: return@mapNotNull null
            SynthTrackSpec(item.id, meta.level, meta.wet, item.x, item.y)
        }
        val engineInstance = engine ?: return
        engineInstance.syncTracks(specs)
        engineInstance.setMaster(_state.value.masterVolume * fadeFactor, _state.value.muted)
        if (items.any { it.id == "stream" } && engineInstance.streamSample() == null) {
            loadStreamSampleAsync(app)
        }
        if (_state.value.playing) engineInstance.start()
    }

    // 后台加载溪流采样
    /**
     * 在后台线程加载内置溪流采样并注入引擎（并发去重，失败提示）
     *
     * @param app 应用上下文
     */
    private fun loadStreamSampleAsync(app: Context) {
        if (streamLoadJob?.isActive == true) return
        if (_state.value.items.none { it.id == "stream" }) return
        val generation = sessionGeneration
        streamLoadJob = scope.launch {
            val sample = withContext(Dispatchers.IO) { WhiteNoiseStreamLoader.load(app) }
            val stillNeeded = generation == sessionGeneration &&
                _state.value.items.any { it.id == "stream" }
            if (sample != null && stillNeeded) {
                engine?.setStreamSample(sample)
                return@launch
            }
            if (generation != sessionGeneration && !_state.value.playing && !interruptionPending) {
                engine?.setStreamSample(null)
                WhiteNoiseStreamLoader.clear()
            } else if (sample == null && stillNeeded) {
                emitToast("溪流音源加载失败")
            }
        }
    }

    // 推送主音量到引擎
    /**
     * 按当前总音量、静音与定时渐隐系数更新引擎主输出
     */
    private fun pushMaster() {
        val s = _state.value
        val duckScale = if (ducked) 0.2f else 1f
        engine?.setMaster(s.masterVolume * fadeFactor * duckScale, s.muted)
    }

    // 切换静音
    /**
     * 切换静音状态并持久化
     */
    fun toggleMute() {
        val next = !_state.value.muted
        _state.update { it.copy(muted = next) }
        pushMaster()
        schedulePersist()
        emitToast(if (next) "已静音" else "已取消静音")
    }

    // 设置总音量
    /**
     * 更新总音量（0~1）并实时应用到引擎
     *
     * @param volume 目标音量（0~1）
     */
    fun setMasterVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        if (clamped == _state.value.masterVolume) return
        _state.update { it.copy(masterVolume = clamped) }
        pushMaster()
        schedulePersist()
    }

    // 立即保存混音配置
    /**
     * 立即把当前混音配置写入本地持久化
     */
    fun commitMix() {
        persistNow()
    }

    // 延迟保存混音配置
    /**
     * 防抖保存混音配置（拖动/音量调整等连续变化 350ms 后落盘）
     */
    private fun schedulePersist() {
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(PERSIST_DEBOUNCE_MS)
            persistNow()
        }
    }

    // 保存混音配置
    /**
     * 将当前声场声音、总音量、静音、漂移、场景标识写入本地持久化
     */
    private fun persistNow() {
        val app = appContext ?: return
        val s = _state.value
        WhiteNoisePrefs.saveMix(app, s.items, s.masterVolume, s.muted, s.drift, s.sceneId)
    }

    // 加入声音
    /**
     * 把指定声音加入声场（随机落在中环位置；已存在或达到 16 路上限则忽略/提示）
     *
     * @param id 声音标识
     */
    fun addSound(id: String) {
        if (!WhiteNoiseModels.isValidSound(id)) return
        val s = _state.value
        if (s.items.any { it.id == id }) return
        if (s.items.size >= WhiteNoiseModels.MAX_TRACKS) {
            emitToast("最多同时播放 ${WhiteNoiseModels.MAX_TRACKS} 路声音")
            return
        }
        val angle = Random.nextDouble(0.0, PI * 2)
        val radius = Random.nextDouble(0.42, 0.72)
        val item = MixItem(id, (cos(angle) * radius).toFloat(), (sin(angle) * radius).toFloat())
        _state.update { it.copy(items = it.items + item, sceneId = "") }
        syncEngine()
        schedulePersist()
        WhiteNoiseService.refresh()
        DiagLog.i(TAG, "[声场] 加入声音：$id（当前 ${_state.value.items.size} 路）")
    }

    // 移除声音
    /**
     * 把指定声音从声场移除（播放中则淡出移除）
     *
     * @param id 声音标识
     */
    fun removeSound(id: String) {
        val s = _state.value
        if (s.items.none { it.id == id }) return
        _state.update { it.copy(items = it.items.filter { it.id != id }, sceneId = "") }
        syncEngine()
        schedulePersist()
        WhiteNoiseService.refresh()
        DiagLog.i(TAG, "[声场] 移除声音：$id（剩余 ${_state.value.items.size} 路）")
    }

    // 清空声场
    /**
     * 清空全部声音并持久化
     */
    fun clearAll() {
        if (_state.value.items.isEmpty()) return
        _state.update { it.copy(items = emptyList(), sceneId = "") }
        syncEngine()
        schedulePersist()
        WhiteNoiseService.refresh()
        emitToast("已清空全部声音")
        DiagLog.i(TAG, "[声场] 已清空全部声音")
    }

    // 更新光球位置
    /**
     * 更新单个光球的声场位置（裁剪到单位圆内并同步引擎目标值）
     *
     * @param id 声音标识
     * @param x 归一化横坐标
     * @param y 归一化纵坐标
     */
    fun updatePosition(id: String, x: Float, y: Float) {
        val (cx, cy) = WhiteNoiseModels.clampToField(x, y)
        val items = _state.value.items
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return
        val updated = items.toMutableList()
        updated[index] = MixItem(id, cx, cy)
        _state.update { it.copy(items = updated, sceneId = "") }
        engine?.updatePosition(id, cx, cy)
        schedulePersist()
    }

    // 标记拖动开始/结束
    /**
     * 标记正在拖动的光球（漂移时跳过该光球；松手后触发落盘）
     *
     * @param id 声音标识；null 表示拖动结束
     */
    fun setDragging(id: String?) {
        draggingId = id
        if (id == null) schedulePersist()
    }

    // 切换漂移模式
    /**
     * 开关漂移模式（开启且播放中时启动 20fps 公转）
     */
    fun toggleDrift() {
        val next = !_state.value.drift
        _state.update { it.copy(drift = next) }
        if (next) {
            startDriftIfNeeded()
            emitToast("漂移已开启")
        } else {
            stopDrift()
            emitToast("漂移已关闭")
        }
        schedulePersist()
    }

    // 启动漂移任务
    /**
     * 按需启动漂移公转协程（仅在播放且开启漂移时运行）
     */
    private fun startDriftIfNeeded() {
        if (!_state.value.drift || !_state.value.playing) return
        if (driftJob?.isActive == true) return
        driftJob = scope.launch {
            var tick = 0
            while (true) {
                delay(DRIFT_TICK_MS)
                if (!_state.value.playing || !_state.value.drift) break
                val items = _state.value.items
                if (items.isEmpty()) continue
                val step = (DRIFT_TICK_MS / 1000f)
                val updated = items.map { item ->
                    if (item.id == draggingId) return@map item
                    val angle = WhiteNoiseModels.driftOmega(item.id) * step
                    val c = cos(angle)
                    val s = sin(angle)
                    val nx = item.x * c - item.y * s
                    val ny = item.x * s + item.y * c
                    val (cx, cy) = WhiteNoiseModels.clampToField(nx, ny)
                    engine?.updatePosition(item.id, cx, cy)
                    MixItem(item.id, cx, cy)
                }
                _state.update { it.copy(items = updated) }
                tick += 1
                if (tick % DRIFT_PERSIST_TICKS == 0) persistNow()
            }
        }
    }

    // 停止漂移任务
    /**
     * 取消漂移公转协程
     */
    private fun stopDrift() {
        driftJob?.cancel()
        driftJob = null
    }

    // 应用场景
    /**
     * 切换到指定预设或自定义场景（若无声音则播放；安眠场景自动开启 45 分钟定时）
     *
     * @param sceneId 场景标识
     */
    fun applyScene(sceneId: String) {
        val s = _state.value
        val scene = findScene(sceneId, s.myScenes) ?: return
        val wasPlaying = s.playing
        val timerWasAuto = s.timerAuto
        _state.update { it.copy(items = scene.items, sceneId = scene.id) }
        if (scene.sleep) {
            if (s.timerEndAt == null) {
                setTimerMinutes(WhiteNoiseModels.SLEEP_TIMER_MINUTES, auto = true, silent = true)
                emitToast("安眠场景已开启 ${WhiteNoiseModels.SLEEP_TIMER_MINUTES} 分钟定时")
            }
        } else if (timerWasAuto) {
            cancelTimer()
        }
        schedulePersist()
        if (!wasPlaying) {
            play()
        } else {
            syncEngine()
            WhiteNoiseService.refresh()
        }
        DiagLog.i(TAG, "[场景] 切换场景：${scene.name}（${scene.items.size} 路）")
    }

    // 生成随机组合并播放
    /**
     * 按参考规则生成随机组合并立即应用播放
     */
    fun applyRandom() {
        val s = _state.value
        val scene = WhiteNoiseModels.buildRandomScene()
        val wasPlaying = s.playing
        _state.update { it.copy(items = scene.items, sceneId = "random") }
        if (s.timerAuto) cancelTimer()
        schedulePersist()
        if (!wasPlaying) {
            play()
        } else {
            syncEngine()
            WhiteNoiseService.refresh()
        }
        emitToast("已生成随机组合")
        DiagLog.i(TAG, "[场景] 随机组合：${scene.subtitle}")
    }

    // 保存当前混音为自定义场景
    /**
     * 保存当前声场为自定义场景（校验名称、数量上限与重复组合）
     *
     * @param name 场景名称
     * @return 保存成功返回 true
     */
    fun saveCurrentScene(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) {
            emitToast("请输入场景名称")
            return false
        }
        if (clean.length > WhiteNoiseModels.MAX_SCENE_NAME) {
            emitToast("场景名称最多 ${WhiteNoiseModels.MAX_SCENE_NAME} 字")
            return false
        }
        val s = _state.value
        if (s.items.isEmpty()) {
            emitToast("请先添加声音再保存场景")
            return false
        }
        if (s.myScenes.size >= WhiteNoiseModels.MAX_MY_SCENES) {
            emitToast("自定义场景最多 ${WhiteNoiseModels.MAX_MY_SCENES} 个")
            return false
        }
        val duplicated = WhiteNoiseModels.presets.any { WhiteNoiseModels.isSameMix(it.items, s.items) } ||
            s.myScenes.any { WhiteNoiseModels.isSameMix(it.items, s.items) }
        if (duplicated) {
            emitToast("该组合已存在")
            return false
        }
        val scene = WhiteNoiseScene(
            id = "mine_${System.currentTimeMillis()}",
            name = clean,
            subtitle = WhiteNoiseModels.summarizeItems(s.items),
            items = s.items,
            builtIn = false,
            emoji = "✨",
        )
        val nextScenes = s.myScenes + scene
        _state.update { it.copy(myScenes = nextScenes, sceneId = scene.id) }
        appContext?.let { WhiteNoisePrefs.saveMyScenes(it, nextScenes) }
        schedulePersist()
        emitToast("已保存场景「$clean」")
        DiagLog.i(TAG, "[场景] 保存自定义场景：$clean（共 ${nextScenes.size} 个）")
        return true
    }

    // 删除自定义场景
    /**
     * 删除指定自定义场景（若为当前场景则仅取消选中，不改变声场内容）
     *
     * @param sceneId 场景标识
     */
    fun deleteScene(sceneId: String) {
        val s = _state.value
        val target = s.myScenes.firstOrNull { it.id == sceneId } ?: return
        val nextScenes = s.myScenes.filter { it.id != sceneId }
        val nextSceneId = if (s.sceneId == sceneId) "" else s.sceneId
        _state.update { it.copy(myScenes = nextScenes, sceneId = nextSceneId) }
        appContext?.let { WhiteNoisePrefs.saveMyScenes(it, nextScenes) }
        schedulePersist()
        emitToast("已删除场景「${target.name}」")
        DiagLog.i(TAG, "[场景] 删除自定义场景：${target.name}")
    }

    // 设置定时关闭
    /**
     * 设置定时关闭分钟数（0 表示取消）
     *
     * @param minutes 分钟数（15/30/45/60/90，0 取消）
     * @param auto 是否由安眠场景自动设置
     * @param silent 是否不弹提示
     */
    fun setTimerMinutes(minutes: Int, auto: Boolean = false, silent: Boolean = false) {
        if (minutes <= 0) {
            cancelTimer()
            return
        }
        val duration = minutes * 60_000L
        val endAt = System.currentTimeMillis() + duration
        fadeFactor = 1f
        pushMaster()
        _state.update {
            it.copy(
                timerEndAt = endAt,
                timerRemainingMs = duration,
                timerMinutes = minutes,
                timerAuto = auto,
            )
        }
        startTimerJob()
        if (!silent) emitToast("$minutes 分钟后自动停止播放")
        WhiteNoiseService.refresh()
        DiagLog.i(TAG, "[定时] 设置定时：$minutes 分钟${if (auto) "（安眠场景自动）" else ""}")
    }

    // 取消定时
    /**
     * 取消当前定时并恢复主音量
     */
    fun cancelTimer() {
        val hadTimer = _state.value.timerEndAt != null
        timerJob?.cancel()
        timerJob = null
        fadeFactor = 1f
        pushMaster()
        _state.update {
            it.copy(timerEndAt = null, timerRemainingMs = 0L, timerMinutes = 0, timerAuto = false)
        }
        if (hadTimer) {
            emitToast("已取消定时")
            WhiteNoiseService.refresh()
            DiagLog.i(TAG, "[定时] 已取消定时")
        }
    }

    // 按需启动定时轮询
    /**
     * 定时存在且轮询任务未运行时启动定时轮询协程
     */
    private fun startTimerTickerIfNeeded() {
        if (_state.value.timerEndAt == null) return
        if (timerJob?.isActive == true) return
        startTimerJob()
    }

    // 启动定时轮询任务
    /**
     * 启动每 500ms 刷新剩余时间的定时协程；到期前 5 秒渐隐主音量，到点停止播放
     */
    private fun startTimerJob() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (true) {
                val endAt = _state.value.timerEndAt ?: break
                val remain = endAt - System.currentTimeMillis()
                if (remain <= 0L) {
                    _state.update {
                        it.copy(timerEndAt = null, timerRemainingMs = 0L, timerMinutes = 0, timerAuto = false)
                    }
                    timerJob = null
                    fadeFactor = 1f
                    haltPlayback()
                    emitToast("定时结束，已停止播放")
                    DiagLog.i(TAG, "[定时] 定时到点，已停止播放")
                    break
                }
                _state.update { it.copy(timerRemainingMs = remain) }
                val nextFade = if (remain <= TIMER_FADE_MS) {
                    (remain.toFloat() / TIMER_FADE_MS).coerceIn(0f, 1f)
                } else {
                    1f
                }
                if (nextFade != fadeFactor) {
                    fadeFactor = nextFade
                    pushMaster()
                }
                delay(TIMER_TICK_MS)
            }
        }
    }

    // 复制混音摘要
    /**
     * 生成当前混音文字摘要并写入系统剪贴板
     */
    fun shareMix() {
        val app = appContext ?: return
        val s = _state.value
        val sceneName = findSceneName(s.sceneId).ifBlank { "自定义混音" }
        val sounds = s.items.joinToString("、") { item ->
            val name = WhiteNoiseModels.sound(item.id)?.name ?: item.id
            "$name ${WhiteNoiseModels.fieldPercent(item.x, item.y)}%"
        }.ifBlank { "无" }
        val text = buildString {
            append("声境 · 白噪音混音\n")
            append("场景：").append(sceneName).append("\n")
            append("总音量：").append((s.masterVolume * 100).toInt()).append("%")
            if (s.muted) append("（静音）")
            append("\n")
            append("声音：").append(sounds)
            if (s.drift) append("\n漂移：开启")
            if (s.timerRemainingMs > 0L) {
                append("\n定时：").append(formatRemaining(s.timerRemainingMs)).append(" 后停止")
            }
        }
        runCatching {
            val manager = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            manager?.setPrimaryClip(ClipData.newPlainText("白噪音混音", text))
            emitToast("已复制当前混音摘要")
        }.onFailure {
            emitToast("复制失败：${it.message}")
        }
    }

    // 按标识查找场景
    /**
     * 按标识查找预设或自定义场景
     *
     * @param sceneId 场景标识
     * @param myScenes 自定义场景列表（默认取当前状态）
     * @return 场景对象；找不到返回 null
     */
    fun findScene(sceneId: String, myScenes: List<WhiteNoiseScene> = _state.value.myScenes): WhiteNoiseScene? {
        if (sceneId.isBlank()) return null
        return WhiteNoiseModels.presets.firstOrNull { it.id == sceneId }
            ?: myScenes.firstOrNull { it.id == sceneId }
    }

    // 查找场景名称
    /**
     * 根据场景标识查找展示名称
     *
     * @param sceneId 场景标识
     * @return 场景名称；未匹配返回空串
     */
    fun findSceneName(sceneId: String): String {
        if (sceneId == "random") return "随机组合"
        return findScene(sceneId)?.name.orEmpty()
    }

    // 格式化剩余时间
    /**
     * 将剩余毫秒格式化为 mm:ss
     *
     * @param remainMs 剩余毫秒
     * @return mm:ss 文本
     */
    fun formatRemaining(remainMs: Long): String {
        val totalSeconds = ((remainMs + 999L) / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return "%02d:%02d".format(minutes, seconds)
    }

    // 申请音频焦点
    /**
     * 申请音频焦点（API 26+ 使用 AudioFocusRequest，旧版本使用兼容接口）
     *
     * @return 获得焦点返回 true
     */
    private fun requestAudioFocus(): Boolean {
        val manager = audioManager ?: return true
        val granted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val request = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                audioFocusRequest = request
                manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                manager.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        }.getOrDefault(false)
        hasAudioFocus = granted
        DiagLog.i(TAG, "[焦点] 申请音频焦点：${if (granted) "成功" else "失败"}")
        return granted
    }

    // 归还音频焦点
    /**
     * 归还音频焦点（未持有焦点时忽略）
     */
    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        hasAudioFocus = false
        runCatching {
            val manager = audioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { manager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(focusListener)
            }
        }
        DiagLog.i(TAG, "[焦点] 已归还音频焦点")
    }

    // 构造当前混音描述
    /**
     * 生成用于日志的当前混音描述文本
     *
     * @return 混音描述
     */
    private fun describeCurrentMix(): String {
        val s = _state.value
        val sceneName = findSceneName(s.sceneId).ifBlank { "自定义" }
        return "场景=$sceneName 声音=${WhiteNoiseModels.summarizeItems(s.items)} 音量=${(s.masterVolume * 100).toInt()}% 静音=${s.muted}"
    }

    // 发送轻提示
    /**
     * 发送一条轻提示事件（自增令牌保证重复文案可再次展示）
     *
     * @param message 提示文案
     */
    private fun emitToast(message: String) {
        toastNonce += 1
        _toast.value = WhiteNoiseToast(message, toastNonce)
    }
}
