package my.bridge.com.bus

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import timber.log.Timber

import my.bridge.com.MainActivity

/**
 * 实时公交通知与定时提醒：通知渠道、常驻追踪通知、到站提醒通知、AlarmManager 定时提醒。
 */
object BusReminder {

    const val ACTION_TIMED_REMINDER = "my.bridge.com.bus.ACTION_TIMED_REMINDER"
    const val ACTION_STOP_TRACKING = "my.bridge.com.bus.ACTION_STOP_TRACKING"
    const val EXTRA_OPEN_BUS = "open_bus"

    private const val CHANNEL_TRACKING = "bus_tracking_channel"
    private const val CHANNEL_ARRIVAL = "bus_arrival_channel"
    private const val NOTIFY_ID_TRACKING = 39201
    private const val NOTIFY_ID_ARRIVAL = 39202
    private const val REQ_STOP_TRACKING = 3921
    private const val REQ_TIMED_REMINDER = 3923

    // 创建通知渠道
    /**
     * 创建实时公交追踪/到站提醒通知渠道（幂等）
     *
     * @param context 应用上下文
     */
    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val tracking = NotificationChannel(
            CHANNEL_TRACKING,
            "实时公交追踪",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "追踪公交线路时的常驻状态通知" }
        val arrival = NotificationChannel(
            CHANNEL_ARRIVAL,
            "公交到站提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = "公交即将到站或定时提醒" }
        nm.createNotificationChannel(tracking)
        nm.createNotificationChannel(arrival)
    }

    // 检查通知权限
    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // 构造打开公交页的 PendingIntent
    private fun openBusIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_OPEN_BUS, true)
        }
        return PendingIntent.getActivity(
            context,
            3920,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // 构造停止追踪的广播 PendingIntent
    private fun stopTrackingIntent(context: Context): PendingIntent {
        val intent = Intent(context, BusReminderReceiver::class.java).setAction(ACTION_STOP_TRACKING)
        return PendingIntent.getBroadcast(
            context,
            REQ_STOP_TRACKING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // 展示/更新常驻追踪通知
    /**
     * 展示或更新常驻追踪通知
     *
     * @param context 应用上下文
     * @param session 当前追踪会话
     */
    fun showTrackingNotification(context: Context, session: BusTrackingSession) {
        if (!canNotify(context)) return
        ensureChannels(context)
        val status = session.lastStatusText.ifBlank { "正在获取实时到站…" }
        val directionText = if (session.targetStopName.isNotBlank()) {
            "往 ${session.targetStopName}"
        } else if (session.endStop.isNotBlank()) {
            "往 ${session.endStop}"
        } else {
            ""
        }
        val title = "实时公交 · ${session.lineName} $directionText".trim()
        val notification = NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(title)
            .setContentText(status)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$status"))
            .setContentIntent(openBusIntent(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "结束追踪", stopTrackingIntent(context))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFY_ID_TRACKING, notification)
        }.onFailure { Timber.w("[实时公交] 更新常驻通知失败：${it.message}") }
    }

    // 取消常驻追踪通知
    /**
     * 取消常驻追踪通知
     *
     * @param context 应用上下文
     */
    fun cancelTrackingNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFY_ID_TRACKING)
        }
    }

    // 展示到站/定时提醒通知
    /**
     * 展示公交到站提醒通知（独立高优先级渠道）
     *
     * @param context 应用上下文
     * @param session 追踪会话
     * @param detail 提醒详情文案
     */
    fun showArrivalNotification(context: Context, session: BusTrackingSession, detail: String) {
        if (!canNotify(context)) return
        ensureChannels(context)
        val title = "公交到站提醒 · ${session.lineName}"
        val text = "${session.targetStopName.ifBlank { "目标站" }}：$detail"
        val notification = NotificationCompat.Builder(context, CHANNEL_ARRIVAL)
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$text"))
            .setContentIntent(openBusIntent(context))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFY_ID_ARRIVAL, notification)
        }.onFailure { Timber.w("[实时公交] 发送到站提醒失败：${it.message}") }
    }

    // 安排定时提醒
    /**
     * 安排定时提醒（AlarmManager 单次精确闹钟；到点自动开始追踪并通知）
     *
     * @param context 应用上下文
     * @param triggerAtMillis 触发时间戳（毫秒）
     * @param session 到点要开始的追踪会话
     */
    fun scheduleTimedReminder(context: Context, triggerAtMillis: Long, session: BusTrackingSession) {
        BusPrefs.saveTimedReminderSession(context, session, triggerAtMillis)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BusReminderReceiver::class.java).setAction(ACTION_TIMED_REMINDER)
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_TIMED_REMINDER,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            Timber.i("[实时公交] 已安排定时提醒：${session.lineName} @ $triggerAtMillis")
        } catch (e: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            Timber.w("[实时公交] 精确闹钟权限不足，已降级为普通定时：${e.message}")
        }
        runCatching {
            val notify = NotificationCompat.Builder(context, CHANNEL_TRACKING)
                .setSmallIcon(context.applicationInfo.icon)
                .setContentTitle("已设置公交定时提醒")
                .setContentText("${session.lineName} · ${session.targetStopName}")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            if (canNotify(context)) {
                ensureChannels(context)
                NotificationManagerCompat.from(context).notify(39203, notify)
            }
        }
    }

    // 取消定时提醒
    /**
     * 取消已安排的定时提醒
     *
     * @param context 应用上下文
     */
    fun cancelTimedReminder(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BusReminderReceiver::class.java).setAction(ACTION_TIMED_REMINDER)
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_TIMED_REMINDER,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        am.cancel(pi)
        BusPrefs.saveTimedReminderSession(context, null, 0L)
        Timber.i("[实时公交] 已取消定时提醒")
    }
}

/**
 * 实时公交提醒广播接收器：处理定时提醒到点与通知内「结束追踪」操作。
 */
class BusReminderReceiver : BroadcastReceiver() {

    // 接收广播并处理对应动作
    /**
     * 处理定时提醒广播（自动开始追踪）与结束追踪广播
     *
     * @param context 应用上下文
     * @param intent 广播 Intent
     */
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext
        when (action) {
            BusReminder.ACTION_TIMED_REMINDER -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        BusRepository.init(app)
                        val session = BusPrefs.loadTimedReminderSession(app)
                        if (session != null) {
                            BusPrefs.saveTimedReminderSession(app, null, 0L)
                            BusRepository.startTracking(app, session.copy(active = true))
                            BusReminder.showArrivalNotification(
                                app,
                                session,
                                "定时提醒已到点，已自动开始追踪",
                            )
                        }
                    } catch (e: Exception) {
                        Timber.w("[实时公交] 处理定时提醒失败：${e.message}")
                    } finally {
                        pending.finish()
                    }
                }
            }
            BusReminder.ACTION_STOP_TRACKING -> {
                BusRepository.init(app)
                BusRepository.stopTracking(app)
            }
        }
    }
}
