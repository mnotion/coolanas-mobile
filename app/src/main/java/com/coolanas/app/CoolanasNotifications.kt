package com.coolanas.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager

object ArgonappNotifications {
    const val TIMER_CHANNEL = "coolanas_timer"
    const val TIMER_NOTIFICATION_ID = 4101

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                TIMER_CHANNEL,
                "Study timer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows the elapsed time while your Argonapp stopwatch is running."
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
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
        val notification = Notification.Builder(context, TIMER_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle("Argonapp · Study timer")
            .setContentText(if (subject.isBlank()) "Studying" else "Studying · $subject")
            .setWhen(System.currentTimeMillis() - elapsedMs.coerceAtLeast(0L))
            .setUsesChronometer(true)
            .setShowWhen(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .setCategory("stopwatch")
            .setColor(0xFF9B82C7.toInt())
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(TIMER_NOTIFICATION_ID, notification)
    }

    fun clearTimer(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(TIMER_NOTIFICATION_ID)
    }
}
