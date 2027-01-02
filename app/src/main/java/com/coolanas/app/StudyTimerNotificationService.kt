package com.coolanas.app

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder

class StudyTimerNotificationService : Service() {
    private var networkCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            if (!hasValidatedNetwork()) markRunningTimerOffline()
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            ) {
                activeUserId()?.let { StudySyncWorker.enqueue(applicationContext, it) }
            }
        }
    }

    companion object {
        @Volatile
        var isRunningForeground: Boolean = false
            private set

        private const val ACTION_START = "com.coolanas.app.action.START_TIMER_NOTIFICATION"
        private const val EXTRA_ELAPSED_MS = "elapsed_ms"
        private const val EXTRA_SUBJECT = "subject"
        private const val EXTRA_IS_RUNNING = "is_running"

        fun show(context: Context, elapsedMs: Long, subject: String, isRunning: Boolean = true) {
            if (!ArgonappNotifications.notificationsAllowed(context)) return
            val intent = Intent(context, StudyTimerNotificationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ELAPSED_MS, elapsedMs.coerceAtLeast(0L))
                putExtra(EXTRA_SUBJECT, subject)
                putExtra(EXTRA_IS_RUNNING, isRunning)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun hide(context: Context) {
            isRunningForeground = false
            context.stopService(Intent(context, StudyTimerNotificationService::class.java))
        }
    }

    override fun onCreate() {
        super.onCreate()
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        runCatching {
            connectivity.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }
        if (!hasValidatedNetwork()) markRunningTimerOffline()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ArgonappNotifications.createChannels(this)
        if (intent?.action != ACTION_START || !ArgonappNotifications.notificationsAllowed(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isRunningForeground = false
            stopSelf()
            return START_NOT_STICKY
        }

        val elapsed = intent.getLongExtra(EXTRA_ELAPSED_MS, 0L).coerceAtLeast(0L)
        val subject = intent.getStringExtra(EXTRA_SUBJECT).orEmpty()
        val isRunning = intent.getBooleanExtra(EXTRA_IS_RUNNING, true)
        startForeground(
            ArgonappNotifications.TIMER_NOTIFICATION_ID,
            buildTimerNotification(elapsed, subject, isRunning)
        )
        isRunningForeground = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunningForeground = false
        if (networkCallbackRegistered) {
            val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        super.onDestroy()
    }

    private fun activeUserId(): String? =
        getSharedPreferences("argonapp_timer_runtime", MODE_PRIVATE)
            .getString("active_user_id", null)

    private fun hasValidatedNetwork(): Boolean {
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(active) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun markRunningTimerOffline() {
        activeUserId()?.let { userId ->
            runCatching { StudySyncManager(applicationContext).markCurrentSessionOffline(userId) }
        }
    }

    private fun buildTimerNotification(elapsedMs: Long, subject: String, isRunning: Boolean): Notification {
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            ArgonappNotifications.TIMER_NOTIFICATION_ID,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return ArgonappNotifications.buildTimerNotification(
            this, elapsedMs, subject, isRunning, pending
        )
    }
}
