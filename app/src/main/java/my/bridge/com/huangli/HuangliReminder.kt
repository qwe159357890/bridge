package my.bridge.com.huangli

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
import androidx.core.content.ContextCompat

/** 黄历安排提醒广播接收器：到点弹本地通知。 */
class HuangliReminderReceiver : BroadcastReceiver() {

    /** 接收闹钟广播并发送通知。 */
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE)?.ifBlank { "黄历安排提醒" } ?: "黄历安排提醒"
        val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
        val notifyId = intent.getIntExtra(EXTRA_NOTIFY_ID, 4100)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = CHANNEL_ID
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "黄历安排提醒",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "黄历中保存的安排事项提醒"
            }
            nm.createNotificationChannel(channel)
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val contentIntent = PendingIntent.getActivity(
            context,
            notifyId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { nm.notify(notifyId, notification) }
    }

    companion object {
        const val CHANNEL_ID = "huangli_reminders"
        const val EXTRA_TITLE = "huangli_title"
        const val EXTRA_BODY = "huangli_body"
        const val EXTRA_NOTIFY_ID = "huangli_notify_id"
    }
}

/** 黄历安排提醒调度器（AlarmManager 单次提醒）。 */
object HuangliReminderScheduler {

    /** 是否已获得通知权限（Android 13+ 需运行时授权）。 */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 设置单次提醒（到点由 [HuangliReminderReceiver] 发通知）。 */
    fun schedule(context: Context, notifyId: Int, atMillis: Long, title: String, body: String) {
        if (atMillis <= System.currentTimeMillis()) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = buildPendingIntent(context, notifyId, title, body)
        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            }
        }.onFailure {
            runCatching { alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending) }
        }
    }

    /** 取消提醒。 */
    fun cancel(context: Context, notifyId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = buildPendingIntent(context, notifyId, "", "")
        runCatching { alarmManager.cancel(pending) }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancel(notifyId) }
    }

    /** 构建广播 PendingIntent。 */
    private fun buildPendingIntent(context: Context, notifyId: Int, title: String, body: String): PendingIntent {
        val intent = Intent(context, HuangliReminderReceiver::class.java).apply {
            putExtra(HuangliReminderReceiver.EXTRA_TITLE, title)
            putExtra(HuangliReminderReceiver.EXTRA_BODY, body)
            putExtra(HuangliReminderReceiver.EXTRA_NOTIFY_ID, notifyId)
        }
        return PendingIntent.getBroadcast(
            context,
            notifyId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
