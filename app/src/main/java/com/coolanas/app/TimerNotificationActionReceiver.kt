package com.coolanas.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class TimerNotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ACTION = "timer_notification_action"
        const val ACTION_STOP = "stop"
        const val ACTION_RESUME = "resume"
        const val ACTION_RESET = "reset"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val requested = intent?.getStringExtra(EXTRA_ACTION) ?: return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val status = withTimeoutOrNull(15_000L) {
                    SupabaseClientProvider.client.auth.sessionStatus.first {
                        it !is SessionStatus.Initializing
                    }
                } ?: return@launch
                val authenticated = status as? SessionStatus.Authenticated ?: return@launch
                val userId = authenticated.session.user?.id ?: return@launch
                val repository = StudySyncManager(appContext)
                val action = when (requested) {
                    ACTION_STOP -> "pause"
                    ACTION_RESUME -> "start"
                    ACTION_RESET -> "reset"
                    else -> return@launch
                }
                val result = repository.accountStopwatchAction(userId, action)
                runCatching { repository.syncPending(userId) }
                val timer = result.timer
                if (timer.startedAtMs != null) {
                    val subject = timer.runningSubject ?: timer.selectedSubject ?: "Studying"
                    StudyTimerNotificationService.show(
                        appContext, timer.elapsedAt(result.serverNowMs), subject, isRunning = true
                    )
                } else if (requested != ACTION_RESET && timer.elapsedMs > 0L) {
                    val subject = timer.selectedSubject ?: "Studying"
                    StudyTimerNotificationService.show(
                        appContext, timer.elapsedMs, subject, isRunning = false
                    )
                } else {
                    StudyTimerNotificationService.hide(appContext)
                    ArgonappNotifications.clearTimer(appContext)
                }
            } catch (_: Exception) {
                // Preserve the current notification if the account action cannot sync.
            } finally {
                pendingResult.finish()
            }
        }
    }
}
