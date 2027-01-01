package com.coolanas.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class TimerNotificationActionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_USER_ID = "userId"
        const val KEY_ACTION = "action"
        const val KEY_VERSION = "version"
    }

    override suspend fun doWork(): Result {
        val userId = inputData.getString(KEY_USER_ID) ?: return Result.failure()
        val action = inputData.getString(KEY_ACTION) ?: return Result.failure()
        val version = inputData.getInt(KEY_VERSION, -1)
        if (version < 0 || action !in setOf("start", "pause", "reset")) return Result.failure()

        return try {
            val status = withTimeoutOrNull(60_000L) {
                SupabaseClientProvider.client.auth.sessionStatus.first {
                    it !is SessionStatus.Initializing
                }
            } ?: return Result.retry()
            val authenticated = status as? SessionStatus.Authenticated ?: return Result.failure()
            if (authenticated.session.user?.id != userId) return Result.failure()

            val repository = StudySyncManager(applicationContext)
            repository.accountStopwatchAction(userId, action)
            val newerLocalAction = repository.reconcileLocalNotificationTimerAction(userId, version)
            runCatching { repository.syncPending(userId, scheduleRetry = false) }

            val latestAction = if (newerLocalAction) {
                repository.pendingLocalNotificationTimerAction(userId) ?: action
            } else action

            if (latestAction == "reset") {
                StudyTimerNotificationService.hide(applicationContext)
                ArgonappNotifications.clearTimer(applicationContext)
            } else {
                val timer = repository.timerState(userId)
                val subject = timer.runningSubject ?: timer.selectedSubject ?: "Studying"
                val elapsed = timer.elapsedAt(
                    System.currentTimeMillis() + repository.cachedServerClockOffsetMs(userId)
                )
                ArgonappNotifications.showBackgroundTimer(
                    applicationContext,
                    elapsed,
                    subject,
                    isRunning = timer.startedAtMs != null
                )
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
