package com.coolanas.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TimerNotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ACTION = "timer_notification_action"
        const val ACTION_STOP = "stop"
        const val ACTION_RESUME = "resume"
        const val ACTION_RESET = "reset"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val requested = intent?.getStringExtra(EXTRA_ACTION) ?: return
        // Stop and Resume are both the exact same toggle as tapping the clock digits.
        val dashboardAction = when (requested) {
            ACTION_STOP, ACTION_RESUME -> "toggle"
            ACTION_RESET -> "reset"
            else -> return
        }
        val appContext = context.applicationContext
        val userId = appContext.getSharedPreferences(
            "argonapp_timer_runtime",
            Context.MODE_PRIVATE
        ).getString("active_user_id", null) ?: return
        val repository = StudySyncManager(appContext)
        val prepared = runCatching {
            repository.prepareStopwatchAction(
                userId = userId,
                requestedAction = dashboardAction,
                selectedSubjectOverride = repository.selectedSubject(userId)
            )
        }.getOrNull() ?: return

        // Use the same notification renderer and elapsed-time state as the in-app timer.
        updateArgonTimerNotification(
            appContext,
            prepared.timer,
            repository.cachedServerClockOffsetMs(userId),
            prepared.subject
        )
        TimerNotificationActionWorker.enqueue(appContext, userId, prepared)
        TimerNotificationActionWorker.broadcastStateChanged(
            appContext,
            userId,
            prepared.version
        )
    }
}
