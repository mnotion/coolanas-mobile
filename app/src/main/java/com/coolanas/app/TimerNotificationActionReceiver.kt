package com.coolanas.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class TimerNotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ACTION = "timer_notification_action"
        const val ACTION_STOP = "stop"
        const val ACTION_RESUME = "resume"
        const val ACTION_RESET = "reset"
        private const val WORK_PREFIX = "argon-timer-action-"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val requested = intent?.getStringExtra(EXTRA_ACTION) ?: return
        val action = when (requested) {
            ACTION_STOP -> "pause"
            ACTION_RESUME -> "start"
            ACTION_RESET -> "reset"
            else -> return
        }
        val appContext = context.applicationContext
        val userId = appContext.getSharedPreferences(
            "argonapp_timer_runtime",
            Context.MODE_PRIVATE
        ).getString("active_user_id", null) ?: return

        val repository = StudySyncManager(appContext)
        // Only local cache and notification work happens in the receiver.
        // Authentication, RPCs and network sync are always delegated to WorkManager.
        val version = runCatching {
            repository.applyLocalNotificationTimerAction(userId, action)
        }.getOrElse { return }

        if (action == "reset") {
            StudyTimerNotificationService.hide(appContext)
            ArgonappNotifications.clearTimer(appContext)
        } else {
            val timer = repository.timerState(userId)
            val subject = timer.runningSubject ?: timer.selectedSubject ?: "Studying"
            val elapsed = timer.elapsedAt(
                System.currentTimeMillis() + repository.cachedServerClockOffsetMs(userId)
            )
            ArgonappNotifications.showBackgroundTimer(
                appContext,
                elapsed,
                subject,
                isRunning = timer.startedAtMs != null
            )
        }

        val request = OneTimeWorkRequestBuilder<TimerNotificationActionWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                Data.Builder()
                    .putString(TimerNotificationActionWorker.KEY_USER_ID, userId)
                    .putString(TimerNotificationActionWorker.KEY_ACTION, action)
                    .putInt(TimerNotificationActionWorker.KEY_VERSION, version)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            WORK_PREFIX + userId,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }
}
