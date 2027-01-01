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
    const val TIMER_CHANNEL = "coolanas_timer_priority_v2"
    const val TIMER_NOTIFICATION_ID = 4101

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                TIMER_CHANNEL,
                "Study timer",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Live study stopwatch with elapsed time and subject."
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
                enableLights(true)
                lightColor = 0xFFB29D4A.toInt()
            }
        )
    }

    fun timerRemoteViews(context: Context, elapsedMs: Long, subject: String): RemoteViews {
        return RemoteViews(context.packageName, R.layout.notification_timer).apply {
            setChronometer(
                R.id.timer_notification_clock,
                SystemClock.elapsedRealtime() - elapsedMs.coerceAtLeast(0L),
                "%s",
                true
            )
            setTextViewText(
                R.id.timer_notification_subject,
                if (subject.isBlank()) "studying" else subject
            )
        }
    }

    fun notificationsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun showBackgroundTimer(context: Context, elapsedMs: Long, subject: String) {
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
        val remoteViews = timerRemoteViews(context, elapsedMs, subject)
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
            .setPriority(Notification.PRIORITY_MAX)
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
