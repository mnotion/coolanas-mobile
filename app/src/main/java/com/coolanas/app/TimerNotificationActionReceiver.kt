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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class TimerNotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ACTION = "timer_notification_action"
        const val ACTION_STOP = "stop"
        const val ACTION_RESUME = "resume"
        const val ACTION_RESET = "reset"
        private val actionMutex = Mutex()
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
        val runtimePrefs = appContext.getSharedPreferences("argonapp_timer_runtime", Context.MODE_PRIVATE)
        val userId = runtimePrefs.getString("active_user_id", null) ?: return
        val repository = StudySyncManager(appContext)

        // Update local state and notification synchronously before the first backend call.
        val version = runCatching {
            repository.applyLocalNotificationTimerAction(userId, action)
        }.getOrElse { return }
        publishLocalState(appContext, repository, userId, action)

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                actionMutex.withLock {
                    val status = withTimeoutOrNull(15_000L) {
                        SupabaseClientProvider.client.auth.sessionStatus.first {
                            it !is SessionStatus.Initializing
                        }
                    } ?: return@withLock
                    val authenticated = status as? SessionStatus.Authenticated ?: return@withLock
                    if (authenticated.session.user?.id != userId) return@withLock

                    repository.accountStopwatchAction(userId, action)
                    val newerLocalAction = repository.reconcileLocalNotificationTimerAction(userId, version)
                    runCatching { repository.syncPending(userId) }

                    val latestAction = if (newerLocalAction) {
                        repository.pendingLocalNotificationTimerAction(userId) ?: action
                    } else action
                    if (latestAction == "reset") {
                        StudyTimerNotificationService.hide(appContext)
                        ArgonappNotifications.clearTimer(appContext)
                    } else {
                        publishLocalState(appContext, repository, userId, latestAction)
                    }
                }
            } catch (_: Exception) {
                // The locally updated timer remains responsive if the backend is slow or unavailable.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun publishLocalState(
        context: Context,
        repository: StudySyncManager,
        userId: String,
        action: String
    ) {
        if (action == "reset") {
            StudyTimerNotificationService.hide(context)
            ArgonappNotifications.clearTimer(context)
            return
        }
        val timer = repository.timerState(userId)
        val subject = timer.runningSubject ?: timer.selectedSubject ?: "Studying"
        val elapsed = timer.elapsedAt(
            System.currentTimeMillis() + repository.cachedServerClockOffsetMs(userId)
        )
        ArgonappNotifications.showBackgroundTimer(
            context,
            elapsed,
            subject,
            isRunning = timer.startedAtMs != null
        )
    }
}
