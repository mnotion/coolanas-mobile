package com.coolanas.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import android.Manifest
import android.content.pm.PackageManager

object ArgonappNotifications {
    const val TIMER_CHANNEL = "coolanas_timer_shade_v3"
    const val TIMER_NOTIFICATION_ID = 4101

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                TIMER_CHANNEL,
                "Study timer",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Study stopwatch controls and elapsed time."
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
        )
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, TimerNotificationActionReceiver::class.java).apply {
            putExtra(TimerNotificationActionReceiver.EXTRA_ACTION, action)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun timerRemoteViews(context: Context, elapsedMs: Long, subject: String, isRunning: Boolean): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_timer).apply {
            setInt(
                R.id.timer_notification_root,
                "setBackgroundResource",
                if (isRunning) R.drawable.timer_notification_background_white
                else R.drawable.timer_notification_background
            )
            val textColour = if (isRunning) 0xFF171717.toInt() else 0xFFFFFFFF.toInt()
            setTextColor(R.id.timer_notification_clock, textColour)
            setTextColor(R.id.timer_notification_dot, textColour)
            setTextColor(R.id.timer_notification_subject, textColour)
            setChronometer(
                R.id.timer_notification_clock,
                SystemClock.elapsedRealtime() - elapsedMs.coerceAtLeast(0L),
                "%s",
                isRunning
            )
            setTextViewText(
                R.id.timer_notification_subject,
                if (subject.isBlank()) "studying" else subject
            )
            setViewVisibility(R.id.timer_notification_stop, if (isRunning) android.view.View.VISIBLE else android.view.View.GONE)
            setViewVisibility(R.id.timer_notification_resume, if (isRunning) android.view.View.GONE else android.view.View.VISIBLE)
            setViewVisibility(R.id.timer_notification_reset, if (isRunning) android.view.View.GONE else android.view.View.VISIBLE)
            setOnClickPendingIntent(R.id.timer_notification_stop, actionPendingIntent(context, TimerNotificationActionReceiver.ACTION_STOP, 4102))
            setOnClickPendingIntent(R.id.timer_notification_resume, actionPendingIntent(context, TimerNotificationActionReceiver.ACTION_RESUME, 4103))
            setOnClickPendingIntent(R.id.timer_notification_reset, actionPendingIntent(context, TimerNotificationActionReceiver.ACTION_RESET, 4104))
        }
    }

    fun notificationsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun showBackgroundTimer(context: Context, elapsedMs: Long, subject: String, isRunning: Boolean) {
        createChannels(context)
        if (!notificationsAllowed(context)) return
        val openApp = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            TIMER_NOTIFICATION_ID,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val remoteViews = timerRemoteViews(context, elapsedMs, subject, isRunning)
        val notification = Notification.Builder(context, TIMER_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(if (subject.isBlank()) "Studying" else "· $subject")
            .setContentText("")
            .setCustomContentView(remoteViews)
            .setCustomBigContentView(remoteViews)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(Notification.PRIORITY_DEFAULT)
            .setContentIntent(pending)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setColor(0xFFB29D4A.toInt())
            .setColorized(true)
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(TIMER_NOTIFICATION_ID, notification)
    }

    fun clearTimer(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(TIMER_NOTIFICATION_ID)
    }
}
