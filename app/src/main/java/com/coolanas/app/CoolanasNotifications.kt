package com.coolanas.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews

object ArgonappNotifications {
    const val TIMER_CHANNEL = "coolanas_timer_shade_v4"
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
            this.action = "com.coolanas.app.notification.$action"
            putExtra(TimerNotificationActionReceiver.EXTRA_ACTION, action)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun timerRemoteViews(
        context: Context,
        layoutId: Int,
        elapsedMs: Long,
        subject: String,
        isRunning: Boolean
    ): RemoteViews {
        val textColour = if (isRunning) 0xFF171717.toInt() else 0xFFFFFFFF.toInt()
        return RemoteViews(context.packageName, layoutId).apply {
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
        }
    }

    fun buildTimerNotification(
        context: Context,
        elapsedMs: Long,
        subject: String,
        isRunning: Boolean,
        contentIntent: PendingIntent
    ): Notification {
        val backgroundColour = if (isRunning) 0xFFFFFFFF.toInt() else 0xFFB29D4A.toInt()
        val builder = Notification.Builder(context, TIMER_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(if (subject.isBlank()) "Studying" else "· $subject")
            .setContentText("")
            .setCustomContentView(
                timerRemoteViews(context, R.layout.notification_timer, elapsedMs, subject, isRunning)
            )
            .setCustomBigContentView(
                timerRemoteViews(context, R.layout.notification_timer_expanded, elapsedMs, subject, isRunning)
            )
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(Notification.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setColor(backgroundColour)
            .setColorized(true)

        if (isRunning) {
            builder.addAction(
                Notification.Action.Builder(
                    0,
                    "Stop",
                    actionPendingIntent(context, TimerNotificationActionReceiver.ACTION_STOP, 4102)
                ).build()
            )
        } else {
            builder.addAction(
                Notification.Action.Builder(
                    0,
                    "Resume",
                    actionPendingIntent(context, TimerNotificationActionReceiver.ACTION_RESUME, 4103)
                ).build()
            )
            builder.addAction(
                Notification.Action.Builder(
                    0,
                    "Reset",
                    actionPendingIntent(context, TimerNotificationActionReceiver.ACTION_RESET, 4104)
                ).build()
            )
        }
        return builder.build()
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
        val notification = buildTimerNotification(context, elapsedMs, subject, isRunning, pending)
        context.getSystemService(NotificationManager::class.java)
            .notify(TIMER_NOTIFICATION_ID, notification)
    }

    fun clearTimer(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(TIMER_NOTIFICATION_ID)
    }
}
