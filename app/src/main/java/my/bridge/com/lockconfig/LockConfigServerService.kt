package my.bridge.com.lockconfig

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

import my.bridge.com.MainActivity
import my.bridge.com.R
import my.bridge.com.core.common.DiagLog

/**
 * 配置从服务器前台服务——持有当前激活方案的 [LockConfigServer] 实例（单端口单实例）。
 *
 * 生命周期对齐 SSH 服务（崩溃台账 $5 逐条落实）：
 * - onCreate 立刻挂前台；onStartCommand 每次拉起都幂等补挂；
 * - startForeground try/catch + 失败 stopSelf 防崩；
 * - 返回 START_STICKY：进程被杀系统重建且用户意愿为开（serverEnabled）时自动重启本地服务；
 * - 切换方案走 ACTION_SWITCH：不结束服务与通知，内部关闭旧方案 ServerSocket 后按新方案重新绑定，
 *   并更新通知标题（门锁/三轮车配置从服务器运行中）。
 * - 通知栏提供「停止」按钮；用户离开页面不强制停服（板子可能随时上电拉取配置）。
 */
class LockConfigServerService : Service() {

    companion object {
        const val ACTION_START = "my.bridge.com.lockconfig.START"
        const val ACTION_STOP = "my.bridge.com.lockconfig.STOP"
        const val ACTION_SWITCH = "my.bridge.com.lockconfig.SWITCH"

        /**
         * 独立通知 ID（v0.10.003 修正与极控服务 2104 冲突）：保活 2001、中继 2002、媒体采集 2101、
         * VNT 2102、SSH 2103、极控靠近 2104、蓝牙钥匙广播 2105 → 配置从服务器 2106。
         */
        const val NOTIFICATION_ID = 2106
        const val CHANNEL_ID = "lockConfigServerChannel"

        private const val TAG = "LockCfg"

        @Volatile
        private var instance: LockConfigServerService? = null

        // 服务进程内是否在干活（含启动中）——供 Controller.stop/restart 收口判定
        fun isActive(): Boolean = instance?.let { it.serverRunning || it.starting } == true

        // 枚举本机非回环 IPv4 地址（无线/热点接口优先展示，跳过蜂窝与虚拟网卡）
        fun localIpList(): List<String> {
            val out = mutableListOf<String>()
            try {
                val nis = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
                while (nis.hasMoreElements()) {
                    val ni = nis.nextElement()
                    if (!ni.isUp || ni.isLoopback) continue
                    val name = ni.name ?: continue
                    if (name.startsWith("rmnet") || name.startsWith("ccmni") ||
                        name.startsWith("pdp") || name.startsWith("tun") ||
                        name.startsWith("vnt") || name.startsWith("dummy")
                    ) {
                        continue
                    }
                    val addrs = ni.inetAddresses ?: continue
                    while (addrs.hasMoreElements()) {
                        val addr: InetAddress = addrs.nextElement()
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val ip = addr.hostAddress ?: continue
                            out.add("$name $ip")
                        }
                    }
                }
            } catch (e: Exception) {
                DiagLog.e(TAG, "枚举本机 IP 失败", e)
            }
            return out.distinct()
        }
    }

    private val lock = Any()

    /** 本地 HTTP 服务实例（启动成功后由 [lock] 保护赋值，停止时取走置空）。 */
    private var server: LockConfigServer? = null

    @Volatile
    private var serverRunning = false

    /** STARTING 中间态：runServer 尚未完成绑定。 */
    @Volatile
    private var starting = false

    /** 代次：停止/切换时自增，让「正在启动中的 runServer」发现被取代后自行回滚。 */
    @Volatile
    private var generation = 0L

    private var wakeLock: PowerManager.WakeLock? = null

    /** 通知操作互斥锁：保证「刷新通知」与「移除通知」不会交错导致停止后通知又被贴回。 */
    private val notifLock = Any()

    /** 是否允许继续向通知栏写通知（移除后置 false，刷新通知前必须检查）。 */
    @Volatile
    private var notificationAllowed = false

    // 服务创建：登记实例并建通知渠道（前台通知统一在 onStartCommand 按动作挂起，停止动作不会闪现通知）
    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannel()
    }

    // 每次拉起按动作处理：停止动作直接收尾并移除通知；其余动作先挂前台再启动/切换或按意愿自愈
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        // 停止动作：不补挂前台通知，直接关闭服务并移除通知（修复停止后通知残留）
        if (action == ACTION_STOP) {
            shutdown()
            return Service.START_NOT_STICKY
        }
        // START_STICKY 重建且用户意愿为关：不挂通知，直接收尾
        if (intent == null && !LockConfigStore.serverEnabled(this)) {
            DiagLog.i(TAG, "系统重建服务且意愿为关，直接收尾")
            shutdown()
            return Service.START_NOT_STICKY
        }
        val profile = LockConfigStore.activeProfile(this)
        promoteForeground(
            profile.notificationTitle,
            "端口 ${LockConfigSchema.LOCAL_SERVER_PORT} · 等待${profile.boardLabel}拉取配置",
        )
        when (action) {
            ACTION_START -> startServer()
            ACTION_SWITCH -> {
                if (LockConfigStore.serverEnabled(this)) switchServer() else shutdown()
            }
            else -> {
                // START_STICKY 重建（intent == null）或无 action 拉起
                if (LockConfigStore.serverEnabled(this)) {
                    DiagLog.i(TAG, "系统重建服务且意愿为开，自动重启配置从服务器")
                    startServer()
                } else {
                    DiagLog.i(TAG, "无 action 且意愿为关，直接收尾")
                    shutdown()
                }
            }
        }
        return Service.START_STICKY
    }

    // 非绑定服务
    override fun onBind(intent: Intent?): IBinder? = null

    // 挂前台（失败记录日志并 stopSelf 防崩，崩溃台账 $5；与移除通知互斥，避免交错）
    private fun promoteForeground(title: String, text: String) {
        try {
            synchronized(notifLock) {
                startForeground(NOTIFICATION_ID, buildNotification(title, text))
                notificationAllowed = true
            }
        } catch (e: Exception) {
            DiagLog.e(TAG, "startForeground(specialUse) 失败，stopSelf 防崩", e)
            removeForegroundNotification()
            stopSelf()
        }
    }

    // 彻底移除前台通知（退出前台态 + 主动 cancel + 延迟兜底再 cancel，避免停止后通知栏残留）
    private fun removeForegroundNotification() {
        synchronized(notifLock) {
            notificationAllowed = false
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                .onFailure { DiagLog.w(TAG, "stopForeground 取消失败：${it.message}") }
            runCatching { getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
                .onFailure { DiagLog.w(TAG, "取消前台通知失败：${it.message}") }
            runCatching { NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) }
                .onFailure { DiagLog.w(TAG, "NotificationManagerCompat 取消失败：${it.message}") }
        }
        // 延迟兜底再取消一次：防止停止瞬间仍在途的 notify 把通知重新贴回，或系统/ROM 延迟响应
        val app = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID) }
        }, 400L)
    }

    // 构造前台通知（标题按方案显示，点击回 MainActivity，附带「停止」按钮）
    private fun buildNotification(title: String, text: String): android.app.Notification {
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pendingOpen = PendingIntent.getActivity(
            this, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pendingStop = PendingIntent.getService(
            this, 1,
            Intent(this, LockConfigServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "停止", pendingStop)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    // 更新通知标题与文案（仅在允许状态下写入；优先用 startForeground 更新，保持通知归属前台服务）
    private fun refreshNotification(title: String, text: String) {
        synchronized(notifLock) {
            if (!notificationAllowed) {
                DiagLog.i(TAG, "服务已停止/正在停止，跳过刷新通知")
                return
            }
            runCatching {
                startForeground(NOTIFICATION_ID, buildNotification(title, text))
            }.onFailure { e ->
                DiagLog.w(TAG, "startForeground 更新通知失败，退回 notify：${e.message}")
                runCatching {
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, buildNotification(title, text))
                }
            }
        }
    }

    // 创建通知渠道（重要性低，避免打扰）
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "配置从服务器", NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "保持本地设备配置从服务器在后台运行，供门锁板/三轮车板拉取配置" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    // 启动本地 HTTP 服务（守卫重复启动，实际绑定在后台线程执行）
    private fun startServer() {
        if (serverRunning || starting) {
            DiagLog.i(TAG, "已在运行/启动中，跳过重复 START")
            return
        }
        starting = true
        val gen = ++generation
        Thread({ runServer(gen) }, "lock-config-server").apply {
            isDaemon = false
            start()
        }
    }

    // 切换方案：关闭旧方案监听套接字后按最新激活方案重新启动（服务与通知不中断）
    private fun switchServer() {
        DiagLog.i(TAG, "配置方案切换，重启本地从服务器")
        ++generation
        starting = false
        val old = synchronized(lock) {
            val x = server
            server = null
            x
        }
        serverRunning = false
        runCatching { old?.stop() }
        startServer()
    }

    // 后台线程绑定端口并启动 HTTP 服务，成功/失败回调 Controller 与通知
    private fun runServer(gen: Long) {
        val port = LockConfigSchema.LOCAL_SERVER_PORT
        val profile = LockConfigStore.activeProfile(this)
        try {
            LockConfigServerController.onStarting(port, profile)

            val srv = LockConfigServer(this, profile)
            srv.start()

            synchronized(lock) {
                if (gen != generation) {
                    runCatching { srv.stop() }
                    return
                }
                server = srv
            }
            serverRunning = true
            starting = false

            acquireWakeLock()
            val addrs = localIpList()
            LockConfigServerController.onStarted(port, addrs, profile)
            val addrText = if (addrs.isEmpty()) "未发现无线/热点地址" else addrs.joinToString("、")
            // 启动过程中若已被停止/切换取代，不再刷新通知（避免通知被重新拉起）
            if (gen != generation || !serverRunning) return
            refreshNotification(profile.notificationTitle, "端口 $port · $addrText")
            DiagLog.i(
                TAG,
                "[${profile.displayName}] 本地服务器已启动：0.0.0.0:$port，本机地址=$addrText，/health=${profile.serviceName}",
            )
        } catch (e: Throwable) {
            starting = false
            DiagLog.e(TAG, "${profile.displayName}从服务器启动失败", e)
            LockConfigServerController.onError("启动失败：${e.message}（端口 $port 可能被占用）")
            releaseWakeLock()
            removeForegroundNotification()
            stopSelf()
        }
    }

    // 停止服务：关闭监听套接字、释放唤醒锁、归位状态并结束服务
    private fun shutdown() {
        DiagLog.i(TAG, "收到停止指令")
        ++generation
        starting = false
        val s = synchronized(lock) {
            val x = server
            server = null
            x
        }
        serverRunning = false
        LockConfigServerController.onStopping()
        // 先摘除前台通知再做其它收尾，避免停止过程中通知栏残留
        removeForegroundNotification()
        runCatching { s?.stop() }
        releaseWakeLock()
        LockConfigServerController.onStopped()
        stopSelf()
    }

    // 获取 partial WakeLock（灭屏后保持服务响应板子拉取请求；已持有时不重复申请）
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bridge:lockconfig").apply {
                setReferenceCounted(false)
                acquire()
            }
            DiagLog.i(TAG, "已持有 partial WakeLock（灭屏保本地服务响应）")
        } catch (e: Exception) {
            DiagLog.e(TAG, "WakeLock 获取失败（继续运行，不做硬依赖）", e)
        }
    }

    // 释放 WakeLock
    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    // 服务销毁：释放唤醒锁与本地服务，移除通知并清理实例引用
    override fun onDestroy() {
        releaseWakeLock()
        val s = synchronized(lock) {
            val x = server
            server = null
            x
        }
        runCatching { s?.stop() }
        serverRunning = false
        starting = false
        removeForegroundNotification()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
