package my.bridge.com.radio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

import my.bridge.com.MainActivity
import my.bridge.com.R
import my.bridge.com.core.common.DiagLog

/**
 * 收音机后台播放服务（Media3 MediaSessionService）。
 *
 * 托管同一进程内的 ExoPlayer（[RadioPlayback]）与 MediaSession：
 * - 播放/连接/暂停时由 Media3 自动维护前台通知与媒体会话；
 * - 通知栏/锁屏/耳机/蓝牙媒体按键可播放/暂停、上一台、下一台、停止、收藏；
 * - 点击通知跳转 MainActivity 并打开收音机页；
 * - 划掉最近任务时停止播放并退出服务；
 * - 服务销毁时收敛播放器与通知，避免僵尸音频与通知残留。
 */
class RadioPlaybackService : MediaSessionService() {

    companion object {
        private const val TAG = "收音机服务"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "radio_playback"
        const val EXTRA_OPEN_RADIO = "open_radio_page"
        const val ACTION_TOGGLE_FAVORITE = "my.bridge.com.radio.ACTION_TOGGLE_FAVORITE"
        const val ACTION_STOP = "my.bridge.com.radio.ACTION_STOP"

        @Volatile
        private var instance: RadioPlaybackService? = null

        // 启动服务
        /**
         * 启动收音机前台媒体服务（从 UI 主线程调用；失败不抛出）
         *
         * @param context 任意上下文（内部使用 applicationContext）
         */
        fun start(context: Context) {
            val app = context.applicationContext
            runCatching {
                app.startService(Intent(app, RadioPlaybackService::class.java))
                DiagLog.i(TAG, "[服务] 已请求启动")
            }.onFailure {
                DiagLog.w(TAG, "[服务] 启动失败：${it.message}")
            }
        }

        // 停止服务
        /**
         * 停止收音机媒体服务（触发 onDestroy 清理会话与播放器）
         *
         * @param context 任意上下文（内部使用 applicationContext）
         */
        fun stop(context: Context) {
            val app = context.applicationContext
            runCatching {
                app.stopService(Intent(app, RadioPlaybackService::class.java))
                DiagLog.i(TAG, "[服务] 已请求停止")
            }.onFailure {
                DiagLog.w(TAG, "[服务] 停止失败：${it.message}")
            }
        }

        // 刷新通知与自定义按钮
        /**
         * 请求刷新媒体通知（主线程异步执行）
         */
        fun refreshNotification() {
            val svc = instance ?: return
            svc.mainHandler.post { svc.refreshInternal() }
        }

        // 构造打开收音机页的 Intent
        /**
         * 构造点击通知打开收音机页的 Intent
         *
         * @param context 上下文
         * @return 跳转 MainActivity 的 Intent
         */
        fun openRadioIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(EXTRA_OPEN_RADIO, true)
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSession: MediaSession? = null
    private var playerWrapper: RadioPlayerWrapper? = null

    // 服务创建
    /**
     * 服务创建：初始化控制器、通知渠道与 MediaSession
     */
    override fun onCreate() {
        super.onCreate()
        instance = this
        RadioController.ensureInitialized(applicationContext)
        setMediaNotificationProvider(RadioNotificationProvider(applicationContext))
        val raw = RadioPlayback.ensurePlayerForService()
        if (raw == null) {
            DiagLog.e(TAG, "[服务] 播放器不可用，无法创建 MediaSession")
            return
        }
        val wrapper = RadioPlayerWrapper(raw)
        playerWrapper = wrapper
        val session = MediaSession.Builder(this, wrapper)
            .setSessionActivity(openRadioPendingIntent())
            .setCallback(sessionCallback)
            .setCustomLayout(buildCustomLayout())
            .build()
        mediaSession = session
        addSession(session)
        DiagLog.i(TAG, "[服务] onCreate 完成，MediaSession 已创建")
        mainHandler.post { refreshInternal() }
    }

    // 获取媒体会话
    /**
     * 返回当前媒体会话给 Media3 控制器连接
     *
     * @param controllerInfo 控制器信息
     * @return 媒体会话或 null
     */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    // 处理服务启动命令
    /**
     * 处理服务启动命令并记录日志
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

    // 划掉任务时保持后台播放
    /**
     * 最近任务被划掉时：收音机仍在播/暂停保留会话则继续后台运行，否则退出服务
     *
     * 不调用 super，避免 Media3 默认在非播放态直接 stopSelf；真正停止走页面/通知停止。
     *
     * @param rootIntent 根意图
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (RadioPlayback.isActive()) {
            DiagLog.i(
                TAG,
                "[服务] 任务被划掉，收音机仍在活动（${RadioController.state.value.status}），保持后台播放与通知",
            )
            return
        }
        DiagLog.i(TAG, "[服务] 任务被划掉且无收音机活动，退出服务")
        stopSelf()
    }

    // 服务销毁清理
    /**
     * 服务销毁：移除并释放 MediaSession、收敛播放器
     */
    override fun onDestroy() {
        DiagLog.i(TAG, "[服务] onDestroy")
        instance = null
        mainHandler.removeCallbacksAndMessages(null)
        val session = mediaSession
        mediaSession = null
        if (session != null) {
            runCatching { removeSession(session) }
            runCatching { session.release() }
        }
        playerWrapper = null
        RadioPlayback.onServiceDestroyed()
        super.onDestroy()
    }

    // 刷新通知内部实现
    /**
     * 同步自定义按钮布局并请求 Media3 刷新通知
     */
    private fun refreshInternal() {
        val session = mediaSession ?: return
        runCatching { session.setCustomLayout(buildCustomLayout()) }
        runCatching { onUpdateNotification(session) }
    }

    // 构造通知操作按钮
    /**
     * 构造通知栏自定义按钮（收藏/取消收藏、停止）
     *
     * @return 自定义按钮列表
     */
    private fun buildCustomLayout(): List<CommandButton> {
        val state = RadioController.state.value
        val favorite = state.selectedId.isNotEmpty() && state.selectedId in state.favorites
        val favoriteButton = CommandButton.Builder()
            .setSessionCommand(SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
            .setIconResId(if (favorite) R.drawable.ic_radio_star_fill else R.drawable.ic_radio_star)
            .setDisplayName(if (favorite) "取消收藏" else "收藏")
            .build()
        val stopButton = CommandButton.Builder()
            .setSessionCommand(SessionCommand(ACTION_STOP, Bundle.EMPTY))
            .setIconResId(R.drawable.ic_radio_stop)
            .setDisplayName("停止")
            .build()
        return listOf(favoriteButton, stopButton)
    }

    // 构造通知点击跳转
    /**
     * 构造打开收音机页的 PendingIntent
     *
     * @return PendingIntent
     */
    private fun openRadioPendingIntent(): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(this, NOTIFICATION_ID, openRadioIntent(this), flags)
    }

    /** 媒体会话回调。 */
    private val sessionCallback = object : MediaSession.Callback {

        // 接受控制器连接并声明自定义命令
        /**
         * 允许系统媒体中心/蓝牙/车机连接，并注册收藏/停止自定义命令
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
                .add(SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_STOP, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        // 处理自定义命令
        /**
         * 处理通知栏收藏/停止自定义命令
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
                ACTION_TOGGLE_FAVORITE -> {
                    val id = RadioController.state.value.selectedId
                    if (id.isNotBlank()) RadioController.toggleFav(id)
                }

                ACTION_STOP -> RadioController.stopFromService()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        // 处理系统媒体恢复
        /**
         * 系统媒体恢复时返回上次电台的媒体项（不自动播放）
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
            val item = RadioController.prepareResumption()
            val items: List<MediaItem> = if (item != null) listOf(item) else emptyList()
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(items, 0, 0L),
            )
        }

        // 连接后刷新通知
        /**
         * 控制器连接后刷新通知按钮状态
         *
         * @param session 媒体会话
         * @param controller 控制器信息
         */
        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            refreshInternal()
        }
    }
}

/**
 * 收音机 MediaSession 播放器包装。
 *
 * 将系统媒体控制（播放/暂停/停止/上一台/下一台）转成 [RadioController] 命令，
 * 让系统媒体按钮也能走收音机的暂停回直播点、切台、防抖与停止逻辑。
 *
 * @param player 原始 ExoPlayer
 */
private class RadioPlayerWrapper(
    private val target: Player,
) : ForwardingPlayer(target) {

    // 可用播放命令
    /**
     * 补充上一台/下一台/停止命令，使系统媒体中心与通知栏展示对应按钮
     *
     * @return 可用命令集
     */
    override fun getAvailableCommands(): Player.Commands {
        return super.getAvailableCommands().buildUpon()
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .add(Player.COMMAND_STOP)
            .build()
    }

    // 系统播放命令
    /**
     * 处理系统播放命令（暂停/停止态走控制器恢复逻辑）
     */
    override fun play() {
        when (RadioController.state.value.status) {
            RadioStatus.PAUSED, RadioStatus.IDLE, RadioStatus.STOPPED -> RadioController.togglePlay()
            else -> super.play()
        }
    }

    // 系统暂停命令
    /**
     * 处理系统暂停命令（播放/连接态走控制器暂停逻辑）
     */
    override fun pause() {
        val status = RadioController.state.value.status
        if (status == RadioStatus.PLAYING || status == RadioStatus.CONNECTING) {
            RadioController.togglePlay()
        } else {
            super.pause()
        }
    }

    // 系统停止命令
    /**
     * 处理系统停止命令（停止播放并撤通知）
     */
    override fun stop() {
        RadioController.stopFromService()
    }

    // 下一台命令
    /**
     * 处理系统下一台命令
     */
    override fun seekToNext() {
        RadioController.stepStation(1)
    }

    // 下一标题命令
    /**
     * 处理系统下一标题命令（映射为下一台）
     */
    override fun seekToNextMediaItem() {
        RadioController.stepStation(1)
    }

    // 上一台命令
    /**
     * 处理系统上一台命令
     */
    override fun seekToPrevious() {
        RadioController.stepStation(-1)
    }

    // 上一标题命令
    /**
     * 处理系统上一标题命令（映射为上一台）
     */
    override fun seekToPreviousMediaItem() {
        RadioController.stepStation(-1)
    }
}

/**
 * 收音机通知提供者。
 *
 * 复用 Media3 默认媒体通知（频道、操作按钮、MediaStyle），覆盖标题与正文：
 * 标题=电台名，正文=频率/地区/类别/流源 + ICY 曲名 + 睡眠定时状态。
 *
 * @param context 应用上下文
 */
class RadioNotificationProvider(
    context: Context,
) : DefaultMediaNotificationProvider(
    context,
    object : NotificationIdProvider {
        // 返回固定通知 ID
        /**
         * 返回收音机通知 ID
         *
         * @param session 媒体会话
         * @return 通知 ID
         */
        override fun getNotificationId(session: MediaSession): Int = 1001
    },
    "radio_playback",
    R.string.radio_notification_channel_name,
) {

    init {
        setSmallIcon(R.drawable.ic_radio_radio)
    }

    // 通知标题
    /**
     * 获取通知标题（电台名）
     *
     * @param metadata 媒体元数据
     * @return 标题
     */
    override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence {
        val title = radioNotificationTitle()
        return if (title.isNotBlank()) title else super.getNotificationContentTitle(metadata) ?: ""
    }

    // 通知正文
    /**
     * 获取通知正文（频率/地区/类别/流源/曲名/睡眠状态）
     *
     * @param metadata 媒体元数据
     * @return 正文
     */
    override fun getNotificationContentText(metadata: MediaMetadata): CharSequence {
        val text = radioNotificationText()
        return if (text.isNotBlank()) text else super.getNotificationContentText(metadata) ?: ""
    }
}

// 计算通知标题
/**
 * 计算通知标题文案
 *
 * @return 电台名；无电台返回空串
 */
private fun radioNotificationTitle(): String {
    val station = RadioPlayback.currentStation()
        ?: RadioCatalog.stationOrDefault(RadioController.state.value.selectedId)
    return station.name
}

// 计算通知正文
/**
 * 计算通知正文文案（频率、地区、类别、流源、曲名、睡眠定时）
 *
 * @return 通知正文
 */
private fun radioNotificationText(): String {
    val state = RadioController.state.value
    val station = RadioPlayback.currentStation()
        ?: RadioCatalog.stationOrDefault(state.selectedId)
    val badge = RadioCatalog.frequencyBadge(station, state.band)
    val freq = if (badge.unit == "频道") "频道 ${badge.value}" else "${badge.unit} ${badge.value}"
    val source = RadioCatalog.currentSource(station, state.sourceIndex)
    val parts = ArrayList<String>()
    parts.add(freq)
    if (station.region.isNotBlank()) parts.add(station.region)
    if (station.category.isNotBlank()) parts.add(station.category)
    parts.add("${source.label} ${source.format}")
    state.currentTrackTitle?.takeIf { it.isNotBlank() }?.let { parts.add("正在播放：$it") }
    if (state.sleepRemainingMs > 0L) {
        val minutes = ((state.sleepRemainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
        parts.add("睡眠定时 ${minutes} 分钟")
    }
    return parts.joinToString(" · ")
}
