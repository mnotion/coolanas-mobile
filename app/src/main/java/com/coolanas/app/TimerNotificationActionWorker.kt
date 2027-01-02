package com.coolanas.app

import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

class TimerNotificationActionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_USER_ID = "userId"
        const val KEY_ACTION = "action"
        const val KEY_SUBJECT = "subject"
        const val KEY_VERSION = "version"
        const val KEY_ACTION_AT_MS = "actionAtMs"
        const val KEY_ANALYTICS_ALREADY_QUEUED = "analyticsAlreadyQueued"
        const val KEY_RECORD_AS_OFFLINE = "recordAsOffline"
        const val ACTION_TIMER_STATE_CHANGED = "com.coolanas.app.TIMER_STATE_CHANGED"
        private const val ACTION_WORK_PREFIX = "argon-account-stopwatch-action-"

        /**
         * One ordered queue for every timer entry point (dashboard digits and notification actions).
         * Only the local state transition is performed at tap time; the same worker/RPC persists it.
         */
        fun enqueue(context: Context, userId: String, prepared: PreparedStopwatchAction) {
            val request = OneTimeWorkRequestBuilder<TimerNotificationActionWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInputData(
                    Data.Builder()
                        .putString(KEY_USER_ID, userId)
                        .putString(KEY_ACTION, prepared.action)
                        .putString(KEY_SUBJECT, prepared.subject)
                        .putInt(KEY_VERSION, prepared.version)
                        .putLong(KEY_ACTION_AT_MS, prepared.actionAtMs)
                        .putBoolean(KEY_ANALYTICS_ALREADY_QUEUED, prepared.analyticsAlreadyQueued)
                        .putBoolean(KEY_RECORD_AS_OFFLINE, prepared.recordAsOffline)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ACTION_WORK_PREFIX + userId,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        fun broadcastStateChanged(context: Context, userId: String, version: Int) {
            context.sendBroadcast(
                Intent(ACTION_TIMER_STATE_CHANGED)
                    .setPackage(context.packageName)
                    .putExtra(KEY_USER_ID, userId)
                    .putExtra(KEY_VERSION, version)
            )
        }
    }

    override suspend fun doWork(): Result {
        val userId = inputData.getString(KEY_USER_ID) ?: return Result.failure()
        val action = inputData.getString(KEY_ACTION) ?: return Result.failure()
        val subject = inputData.getString(KEY_SUBJECT)
        val version = inputData.getInt(KEY_VERSION, -1)
        val actionAtMs = inputData.getLong(KEY_ACTION_AT_MS, 0L).takeIf { it > 0L }
        val analyticsAlreadyQueued = inputData.getBoolean(KEY_ANALYTICS_ALREADY_QUEUED, false)
        val recordAsOffline = inputData.getBoolean(KEY_RECORD_AS_OFFLINE, false)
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

            // Both the dashboard and notification invoke this exact account stopwatch RPC.
            repository.accountStopwatchAction(
                userId = userId,
                action = action,
                subjectForStart = subject,
                actionAtMs = actionAtMs,
                analyticsAlreadyQueued = analyticsAlreadyQueued,
                recordAsOffline = recordAsOffline,
                expectedActionVersion = version
            )
            repository.reconcileLocalNotificationTimerAction(userId, version)

            val latest = repository.timerState(userId)
            updateArgonTimerNotification(
                applicationContext,
                latest,
                repository.cachedServerClockOffsetMs(userId),
                latest.runningSubject ?: latest.selectedSubject
            )
            broadcastStateChanged(
                applicationContext,
                userId,
                repository.stopwatchActionVersion(userId)
            )

            // Analytics are synced separately; never hold up the user's timer action for them.
            StudySyncWorker.enqueue(applicationContext, userId)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
