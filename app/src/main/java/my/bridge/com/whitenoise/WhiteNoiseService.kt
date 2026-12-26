package my.bridge.com.whitenoise

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.core.app.NotificationCompat
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult

import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

import my.bridge.com.MainActivity
import my.bridge.com.R
import my.bridge.com.core.common.DiagLog

/**
 * 白噪音后台播放服务（Media3 MediaSessionService，与收音机同一套音频通知路线）。
 *
 * - 使用 [SimpleBasePlayer] 把白噪音播放状态适配给 Media3，由 Media3 托管前台媒体通知
 *   （MediaStyle + 系统媒体会话）：通知栏/锁屏/耳机蓝牙显示「播放/暂停」标准按钮，
 *   并通过自定义布局额外提供「■ 停止」按钮（与收音机一致）；
 * - 暂停（页面/通知/媒体会话）只暂停音频并保留暂停态通知，再次点播放恢复；
 * - 停止（通知自定义按钮/页面停止/定时结束/划掉任务）停止播放并彻底退出服务与通知；
 * - 音频焦点丢失打断等待期间保持服务与「已暂停」通知，自动恢复后恢复播放。
 */
class WhiteNoiseService : MediaSessionService() {

    companion object {
        private const val TAG = "白噪音服务"
        private const val NOTIFICATION_ID = 1002

        /** 媒体通知「■ 停止」自定义命令动作名。 */
        const val ACTION_STOP = "my.bridge.com.whitenoise.ACTION_STOP"

        /** 媒体通知「定时」自定义命令动作名（快速开启/取消 45 分钟睡眠定时）。 */
        const val ACTION_TIMER = "my.bridge.com.whitenoise.ACTION_TIMER"

        /** 通知点击跳转打开白噪音页的 Intent 附加标记。 */
        const val EXTRA_OPEN_WHITE_NOISE = "open_white_noise_page"

        @Volatile
        private var instance: WhiteNoiseService? = null

        // 启动前台媒体服务
        /**
         * 启动白噪音前台媒体服务（从主线程调用；失败仅记录日志不抛出）
         *
         * @param context 任意上下文（内部使用 applicationContext）
         */
        fun start(context: Context) {
            val app = context.applicationContext
            runCatching {
                app.startService(Intent(app, WhiteNoiseService::class.java))
                DiagLog.i(TAG, "[服务] 已请求启动")
            }.onFailure {
                DiagLog.w(TAG, "[服务] 启动失败：${it.message}")
            }
        }

        // 停止媒体服务
        /**
         * 停止白噪音媒体服务并移除通知（触发 onDestroy 释放会话）
         *
         * @param context 任意上下文（内部使用 applicationContext）
         */
        fun stop(context: Context) {
            val app = context.applicationContext
            runCatching {
                app.stopService(Intent(app, WhiteNoiseService::class.java))
            }.onFailure {
                DiagLog.w(TAG, "[服务] 停止失败：${it.message}")
            }
        }

        // 刷新媒体通知
        /**
         * 请求刷新自定义按钮布局与媒体通知（服务存在时异步执行）
         */
        fun refresh() {
            val svc = instance ?: return
            svc.mainHandler.post { svc.refreshInternal() }
        }

        // 查询服务是否存活
        /**
         * 查询白噪音媒体服务实例是否存活
         *
         * @return 服务存活返回 true
         */
        fun isAlive(): Boolean = instance != null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var mediaPlayer: WhiteNoiseMediaPlayer? = null

    // 服务创建
    /**
     * 服务创建：配置 Media3 媒体通知提供者，创建白噪音播放器适配器与 MediaSession
     */
    override fun onCreate() {
        super.onCreate()
        instance = this
        WhiteNoiseController.ensureInitialized(applicationContext)
        setMediaNotificationProvider(WhiteNoiseNotificationProvider(applicationContext))
        val player = WhiteNoiseMediaPlayer()
        mediaPlayer = player
        val session = MediaSession.Builder(this, player)
            .setSessionActivity(openWhiteNoisePendingIntent())
            .setCallback(sessionCallback)
            .setCustomLayout(buildCustomLayout())
            .build()
        mediaSession = session
        addSession(session)
        // 观察控制器关键状态变化（播放态/声场内容/场景），驱动会话状态与通知刷新
        serviceScope.launch {
            WhiteNoiseController.state
                .map {
                    NotificationKey(
                        playing = it.playing,
                        items = it.items,
                        sceneId = it.sceneId,
                        hasTimer = it.timerEndAt != null,
                    )
                }
                .distinctUntilChanged()
                .collect {
                    player.refresh()
                    refreshInternal()
                }
        }
        mainHandler.post { refreshInternal() }
        DiagLog.i(TAG, "[服务] onCreate 完成（Media3 MediaSessionService + 停止自定义按钮）")
    }

    // 获取媒体会话
    /**
     * 返回当前媒体会话给 Media3 控制器连接
     *
     * @param controllerInfo 控制器信息
     * @return 媒体会话或 null
     */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    // 处理服务启动命令
    /**
     * 交由 Media3 处理通知动作/媒体按钮命令并记录日志
     *
     * @param intent 启动意图
     * @param flags 启动标志
     * @param startId 启动 ID
     * @return 服务的启动模式
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        DiagLog.i(TAG, "[服务] onStartCommand action=${intent?.action}")
        return result
    }

    // 划掉最近任务时停止播放
    /**
     * 最近任务被划掉时停止白噪音播放并退出服务，避免僵尸音频
     *
     * @param rootIntent 根意图
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        DiagLog.i(TAG, "[服务] 最近任务被划掉，停止白噪音播放")
        WhiteNoiseController.stopFromService()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    // 服务销毁清理
    /**
     * 服务销毁：移除并释放 MediaSession，收敛播放器适配器
     */
    override fun onDestroy() {
        DiagLog.i(TAG, "[服务] onDestroy")
        instance = null
        serviceScope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        val session = mediaSession
        mediaSession = null
        if (session != null) {
            runCatching { removeSession(session) }
            runCatching { session.release() }
        }
        mediaPlayer = null
        super.onDestroy()
    }

    // 刷新会话与通知
    /**
     * 同步自定义停止按钮布局并请求 Media3 刷新通知
     */
    private fun refreshInternal() {
        val session = mediaSession ?: return
        mediaPlayer?.refresh()
        runCatching { session.setCustomLayout(buildCustomLayout()) }
        runCatching { onUpdateNotification(session) }
    }

    // 构造通知自定义按钮
    /**
     * 构造媒体通知自定义布局按钮：与收音机一致的两个附加按钮——「定时」+「■ 停止」
     * （播放/暂停由 Media3 根据播放器状态自动生成；ColorOS 等系统媒体卡片按
     * 「标准三键 + 自定义动作」渲染，必须保留两个自定义动作才能完整显示停止按钮）
     *
     * @return 自定义按钮列表
     */
    private fun buildCustomLayout(): List<CommandButton> {
        val hasTimer = WhiteNoiseController.state.value.timerEndAt != null
        val timerButton = CommandButton.Builder()
            .setSessionCommand(SessionCommand(ACTION_TIMER, Bundle.EMPTY))
            .setIconResId(R.drawable.ic_radio_timer)
            .setDisplayName(if (hasTimer) "取消定时" else "定时 45 分钟")
            .build()
        val stopButton = CommandButton.Builder()
            .setSessionCommand(SessionCommand(ACTION_STOP, Bundle.EMPTY))
            .setIconResId(R.drawable.ic_radio_stop)
            .setDisplayName("停止")
            .build()
        return listOf(timerButton, stopButton)
    }

    // 构造通知点击跳转
    /**
     * 构造打开白噪音页的 PendingIntent
     *
     * @return PendingIntent
     */
    private fun openWhiteNoisePendingIntent(): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(this, NOTIFICATION_ID, openWhiteNoiseIntent(this), flags)
    }

    /** 媒体会话回调。 */
    private val sessionCallback = object : MediaSession.Callback {

        // 连接时声明停止自定义命令
        /**
         * 允许系统媒体中心/蓝牙/耳机连接，并注册「停止」自定义命令
         *
         * @param session 媒体会话
         * @param controller 控制器信息
         * @return 连接结果
         */
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(ACTION_TIMER, Bundle.EMPTY))
                .add(SessionCommand(ACTION_STOP, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        // 处理停止自定义命令
        /**
         * 处理通知栏「■ 停止」自定义命令：停止播放、取消定时并退出服务
         *
         * @param session 媒体会话
         * @param controller 控制器信息
         * @param command 自定义命令
         * @param extras 附加参数
         * @return 处理结果
         */
        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            command: SessionCommand,
            extras: Bundle,
        ): ListenableFuture<SessionResult> {
            DiagLog.i(TAG, "[服务] 自定义命令：${command.customAction}")
            when (command.customAction) {
                ACTION_STOP -> WhiteNoiseController.stopFromService()
                ACTION_TIMER -> {
                    if (WhiteNoiseController.state.value.timerEndAt != null) {
                        WhiteNoiseController.cancelTimer()
                    } else {
                        WhiteNoiseController.setTimerMinutes(WhiteNoiseModels.SLEEP_TIMER_MINUTES)
                    }
                    refreshInternal()
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        // 系统请求媒体恢复
        /**
         * 系统媒体恢复时返回当前白噪音媒体项（不自动播放）
         *
         * @param session 媒体会话
         * @param controller 控制器信息
         * @return 媒体项与起始位置
         */
        override fun onPlaybackResumption(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            DiagLog.i(TAG, "[服务] 系统请求媒体恢复")
            val items = listOf(buildWhiteNoiseMediaItem(WhiteNoiseController.state.value))
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(items, 0, 0L),
            )
        }

        // 连接后刷新通知
        /**
         * 控制器连接后刷新通知与停止按钮布局
         *
         * @param session 媒体会话
         * @param controller 控制器信息
         */
        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            refreshInternal()
        }
    }
}

// 通知刷新关注的控制器状态键
/**
 * 媒体通知刷新关注的最小状态集合（播放态、声场内容、场景、是否设定了定时）
 *
 * @param playing 是否正在播放
 * @param items 当前声场声音列表
 * @param sceneId 当前场景标识
 * @param hasTimer 是否设置了睡眠定时
 */
private data class NotificationKey(
    val playing: Boolean,
    val items: List<MixItem>,
    val sceneId: String,
    val hasTimer: Boolean,
)

// 构造打开白噪音页 Intent
/**
 * 构造点击通知或媒体会话后打开白噪音页的 Intent
 *
 * @param context 上下文
 * @return 跳转 MainActivity 的 Intent
 */
private fun openWhiteNoiseIntent(context: Context): Intent {
    return Intent(context, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        putExtra(WhiteNoiseService.EXTRA_OPEN_WHITE_NOISE, true)
    }
}

// 构造白噪音媒体元数据
/**
 * 依据当前白噪音状态构造 Media3 媒体元数据（标题、副标题）
 *
 * @param state 当前白噪音状态
 * @return 媒体元数据
 */
private fun buildWhiteNoiseMetadata(state: WhiteNoiseState): MediaMetadata {
    val sceneName = WhiteNoiseController.findSceneName(state.sceneId)
    val summary = WhiteNoiseModels.summarizeItems(state.items)
    val subtitle = if (sceneName.isNotBlank()) "$sceneName · $summary" else summary
    return MediaMetadata.Builder()
        .setTitle("白噪音混音")
        .setArtist(subtitle)
        .setAlbumTitle("声境 · 白噪音混音台")
        .build()
}

// 构造白噪音媒体项
/**
 * 构造白噪音当前媒体项（携带标题/副标题元数据）
 *
 * @param state 当前白噪音状态
 * @return Media3 媒体项
 */
private fun buildWhiteNoiseMediaItem(state: WhiteNoiseState): MediaItem {
    val metadata = buildWhiteNoiseMetadata(state)
    return MediaItem.Builder()
        .setMediaId("white_noise")
        .setMediaMetadata(metadata)
        .build()
}

/**
 * 白噪音 Media3 播放器适配器。
 *
 * 将 [WhiteNoiseController] 的播放状态（播放/暂停/声场摘要）适配为 Media3 [Player] 状态，
 * 使 Media3 的媒体通知自动渲染「播放/暂停」按钮；系统/通知的播放暂停与停止命令
 * 转发给控制器（暂停保留暂停态通知，停止彻底退出）。
 */
private class WhiteNoiseMediaPlayer : SimpleBasePlayer(Looper.getMainLooper()) {

    // 构建当前播放器状态
    /**
     * 根据白噪音控制器状态构建 Media3 Player 状态（命令、播放态、媒体项与元数据）
     *
     * @return 播放器状态
     */
    override fun getState(): State {
        val state = WhiteNoiseController.state.value
        val metadata = buildWhiteNoiseMetadata(state)
        val mediaItem = buildWhiteNoiseMediaItem(state)
        val itemData = MediaItemData.Builder("white_noise")
            .setMediaItem(mediaItem)
            .setMediaMetadata(metadata)
            .setIsSeekable(false)
            .setIsDynamic(true)
            .build()
        val commands = Player.Commands.Builder()
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_STOP)
            .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_GET_TIMELINE)
            .add(Player.COMMAND_GET_METADATA)
            .build()
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(state.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(Player.STATE_READY)
            .setPlaylist(listOf(itemData))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(0L)
            .setIsLoading(false)
            .setVolume(1f)
            .setRepeatMode(Player.REPEAT_MODE_OFF)
            .setShuffleModeEnabled(false)
            .build()
    }

    // 通知状态变化
    /**
     * 请求 Media3 重新读取播放器状态并刷新会话/通知
     */
    fun refresh() {
        invalidateState()
    }

    // 处理播放/暂停命令
    /**
     * 处理系统/通知的播放或暂停命令（暂停保留暂停通知，不退出服务）
     *
     * @param playWhenReady 目标播放状态
     * @return 完成 Future
     */
    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        DiagLog.i(TAG_MEDIA, "[播放器] 收到${if (playWhenReady) "播放" else "暂停"}命令")
        if (playWhenReady) {
            WhiteNoiseController.resumeFromService()
        } else {
            WhiteNoiseController.pauseFromService()
        }
        invalidateState()
        return Futures.immediateFuture(null)
    }

    // 处理停止命令
    /**
     * 处理系统/媒体会话的停止命令（停止播放并退出服务）
     *
     * @return 完成 Future
     */
    override fun handleStop(): ListenableFuture<*> {
        DiagLog.i(TAG_MEDIA, "[播放器] 收到停止命令")
        WhiteNoiseController.stopFromService()
        invalidateState()
        return Futures.immediateFuture(null)
    }

    // 处理准备命令
    /**
     * 准备命令直接刷新状态（白噪音音频由原生引擎常驻实时合成）
     *
     * @return 完成 Future
     */
    override fun handlePrepare(): ListenableFuture<*> {
        invalidateState()
        return Futures.immediateFuture(null)
    }

    // 处理释放命令
    /**
     * 释放命令返回完成（引擎生命周期由控制器管理）
     *
     * @return 完成 Future
     */
    override fun handleRelease(): ListenableFuture<*> {
        return Futures.immediateFuture(null)
    }

    companion object {
        private const val TAG_MEDIA = "白噪音服务"
    }
}

/**
 * 白噪音媒体通知提供者。
 *
 * 复用 Media3 默认媒体通知（频道、MediaStyle、播放/暂停等标准按钮与自定义布局按钮），
 * 覆盖标题与正文为白噪音当前状态；通知 ID 固定 1002，渠道 ID 保持 `white_noise_playback`。
 *
 * @param context 应用上下文
 */
class WhiteNoiseNotificationProvider(
    context: Context,
) : DefaultMediaNotificationProvider(
    context,
    object : NotificationIdProvider {
        // 返回固定通知 ID
        /**
         * 返回白噪音通知 ID
         *
         * @param session 媒体会话
         * @return 通知 ID
         */
        override fun getNotificationId(session: MediaSession): Int = 1002
    },
    "white_noise_playback",
    R.string.white_noise_notification_channel_name,
) {

    init {
        setSmallIcon(R.drawable.ic_whitenoise)
    }

    // 通知标题
    /**
     * 获取通知标题（按播放/暂停状态显示「正在播放」或「已暂停」）
     *
     * @param metadata 媒体元数据
     * @return 标题
     */
    override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence {
        val state = WhiteNoiseController.state.value
        return if (state.playing) "白噪音混音 · 正在播放" else "白噪音混音 · 已暂停"
    }

    // 通知正文
    /**
     * 获取通知正文（当前场景 + 声音摘要）
     *
     * @param metadata 媒体元数据
     * @return 正文
     */
    override fun getNotificationContentText(metadata: MediaMetadata): CharSequence {
        val state = WhiteNoiseController.state.value
        val sceneName = WhiteNoiseController.findSceneName(state.sceneId)
        val summary = WhiteNoiseModels.summarizeItems(state.items)
        return if (sceneName.isNotBlank()) "$sceneName · $summary" else summary
    }

    // 通知按钮列表
    /**
     * 覆盖媒体通知按钮列表：仅保留「播放/暂停」与「■ 停止」两个按钮
     *
     * 即使控制器下发的自定义布局为空，也强制追加停止按钮，避免通知缺少停止入口；
     * 同时不输出上一首/下一首按钮（白噪音无切歌语义）。
     *
     * @param session 媒体会话
     * @param playerCommands 播放器可用命令
     * @param customLayout 会话自定义布局
     * @param showPauseButton 是否显示暂停图标（播放中为 true）
     * @return 通知按钮列表
     */
    override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        customLayout: ImmutableList<CommandButton>,
        showPauseButton: Boolean,
    ): ImmutableList<CommandButton> {
        val base = super.getMediaButtons(session, playerCommands, customLayout, showPauseButton)
        val filtered = ArrayList<CommandButton>(3)
        for (button in base) {
            val action = button.sessionCommand?.customAction
            // 过滤偶发的上一首/下一首占位，只保留播放暂停 + 定时 + 停止（与收音机的 5 键结构对应）
            if (button.playerCommand == Player.COMMAND_PLAY_PAUSE ||
                action == WhiteNoiseService.ACTION_TIMER ||
                action == WhiteNoiseService.ACTION_STOP
            ) {
                filtered.add(button)
            }
        }
        val hasTimer = filtered.any { it.sessionCommand?.customAction == WhiteNoiseService.ACTION_TIMER }
        val hasStop = filtered.any { it.sessionCommand?.customAction == WhiteNoiseService.ACTION_STOP }
        if (!hasTimer) {
            val hasTimerSet = WhiteNoiseController.state.value.timerEndAt != null
            filtered.add(
                CommandButton.Builder()
                    .setSessionCommand(SessionCommand(WhiteNoiseService.ACTION_TIMER, Bundle.EMPTY))
                    .setIconResId(R.drawable.ic_radio_timer)
                    .setDisplayName(if (hasTimerSet) "取消定时" else "定时 45 分钟")
                    .build(),
            )
        }
        if (!hasStop) {
            filtered.add(
                CommandButton.Builder()
                    .setSessionCommand(SessionCommand(WhiteNoiseService.ACTION_STOP, Bundle.EMPTY))
                    .setIconResId(R.drawable.ic_radio_stop)
                    .setDisplayName("停止")
                    .build(),
            )
        }
        return ImmutableList.copyOf(filtered)
    }

    // 通知紧凑视图按钮
    /**
     * 覆盖紧凑视图索引：把「播放/暂停」「定时」「■ 停止」都放进通知紧凑视图，
     * 保证折叠/系统媒体卡片上都能直接看到并点击停止（与收音机一致的 5 动作结构）
     *
     * @param mediaSession 媒体会话
     * @param mediaButtons 通知按钮列表
     * @param builder 通知构造器
     * @param actionFactory 媒体动作工厂
     * @return 紧凑视图按钮索引数组
     */
    override fun addNotificationActions(
        mediaSession: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        builder: NotificationCompat.Builder,
        actionFactory: MediaNotification.ActionFactory,
    ): IntArray {
        super.addNotificationActions(mediaSession, mediaButtons, builder, actionFactory)
        val indices = ArrayList<Int>(3)
        for (index in 0 until mediaButtons.size) {
            val button = mediaButtons[index]
            val action = button.sessionCommand?.customAction
            if (button.playerCommand == Player.COMMAND_PLAY_PAUSE ||
                action == WhiteNoiseService.ACTION_TIMER ||
                action == WhiteNoiseService.ACTION_STOP
            ) {
                if (indices.size < 3) indices.add(index)
            }
        }
        if (indices.isEmpty()) return intArrayOf(0)
        return indices.toIntArray()
    }
}
