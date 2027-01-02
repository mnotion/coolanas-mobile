package com.coolanas.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.WorkManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max
import kotlin.math.min

data class StudySubject(val name: String, val color: Int)

data class StudyTimerState(
    val elapsedMs: Long,
    val startedAtMs: Long?,
    val selectedSubject: String?,
    val runningSubject: String?
) {
    fun elapsedAt(now: Long = System.currentTimeMillis()): Long =
        elapsedMs + (startedAtMs?.let { max(0L, now - it) } ?: 0L)
}

data class StudySubjectsLoad(val subjects: List<StudySubject>, val editable: Boolean)

data class StudyAnalyticsRecord(
    val date: String,
    val durationMs: Long,
    val hourlyMs: Map<Int, Long>,
    val subject: String,
    val eventId: String,
    val minuteMs: Map<Int, Long> = emptyMap(),
    val timeZone: String? = null,
    val startedAtMs: Long? = null,
    val endedAtMs: Long? = null,
    val offlineRecorded: Boolean = false
)

// Split a real interval on local calendar-day boundaries, preserving exact timestamps
// as well as hour/minute buckets for the Argonplat analytics charts.
internal fun splitStudyTimerInterval(
    startAtMs: Long,
    endAtMs: Long,
    subject: String,
    offlineRecorded: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault()
): List<StudyAnalyticsRecord> {
    if (endAtMs <= startAtMs) return emptyList()
    val records = mutableListOf<StudyAnalyticsRecord>()
    var cursor = startAtMs
    while (cursor < endAtMs) {
        val firstLocal = Instant.ofEpochMilli(cursor).atZone(zone)
        val nextDay = firstLocal.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = min(endAtMs, nextDay)
        val hourly = linkedMapOf<Int, Long>()
        val minute = linkedMapOf<Int, Long>()
        var minuteCursor = cursor
        while (minuteCursor < dayEnd) {
            val local = Instant.ofEpochMilli(minuteCursor).atZone(zone)
            val nextMinute = local.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1).toInstant().toEpochMilli()
            val segmentEnd = min(dayEnd, max(minuteCursor + 1L, nextMinute))
            val duration = segmentEnd - minuteCursor
            hourly[local.hour] = (hourly[local.hour] ?: 0L) + duration
            val minuteOfDay = local.hour * 60 + local.minute
            minute[minuteOfDay] = (minute[minuteOfDay] ?: 0L) + duration
            minuteCursor = segmentEnd
        }
        val duration = dayEnd - cursor
        if (duration > 0L) {
            records += StudyAnalyticsRecord(
                date = firstLocal.toLocalDate().toString(),
                durationMs = duration,
                hourlyMs = hourly,
                subject = subject,
                eventId = "mobile_" + UUID.randomUUID().toString().replace("-", ""),
                minuteMs = minute,
                timeZone = zone.id,
                startedAtMs = cursor,
                endedAtMs = dayEnd,
                offlineRecorded = offlineRecorded
            )
        }
        cursor = dayEnd
    }
    return records
}

@Serializable
data class StudyAnalyticsTask(
    val id: String,
    val text: String,
    val completed: Boolean,
    val completedAt: String? = null
)

@Serializable
data class StudyAnalyticsTaskDay(
    val date: String,
    val locked: Boolean,
    val updatedAt: String?,
    val tasks: List<StudyAnalyticsTask>
)

@Serializable
data class CoolanasDashboardTask(
    val id: String,
    val text: String,
    val completed: Boolean = false,
    val completedAt: String? = null,
    val dueDate: String? = null
)

@Serializable
data class CoolanasDashboardTaskDay(
    val date: String,
    val locked: Boolean,
    val updatedAt: String? = null,
    val tasks: List<StudyAnalyticsTask> = emptyList()
)

@Serializable
data class CoolanasDashboardTasksSnapshot(
    val tasks: List<CoolanasDashboardTask> = emptyList(),
    val taskDays: List<CoolanasDashboardTaskDay> = emptyList(),
    val fromCache: Boolean = false
)

data class CoolanasDashboardMailNotification(
    val id: String,
    val title: String,
    val message: String,
    val readAt: String? = null,
    val type: String? = null,
    val invitationId: String? = null,
    val invitationStatus: String? = null
)

@Serializable
data class StudyAnalyticsSnapshot(
    val daily: Map<String, Long> = emptyMap(),
    val dailySubjects: Map<String, Map<String, Long>> = emptyMap(),
    val dailyHours: Map<String, Map<Int, Long>> = emptyMap(),
    val taskDays: Map<String, StudyAnalyticsTaskDay> = emptyMap(),
    val tasks: List<StudyAnalyticsTask> = emptyList(),
    val updatedAt: String? = null,
    val fromCache: Boolean = false,
    val legacyImportPending: Boolean = false,
    val mirrorPending: Boolean = false
)

data class AccountStopwatchActionResult(
    val timer: StudyTimerState,
    val serverNowMs: Long,
    val serverClockOffsetMs: Long,
    val actionChanged: Boolean,
    val previousStartedAtMs: Long?
)

data class PreparedStopwatchAction(
    val action: String,
    val subject: String?,
    val timer: StudyTimerState,
    val version: Int,
    val actionAtMs: Long,
    val analyticsAlreadyQueued: Boolean,
    val recordAsOffline: Boolean
)


@Serializable
private data class AccountStopwatchTerminalRow(
    @SerialName("elapsed_ms") val elapsedMs: Long,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("started_by") val startedBy: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("updated_by") val updatedBy: String? = null,
    val version: Long,
    @SerialName("server_now") val serverNow: String,
    @SerialName("previous_started_at") val previousStartedAt: String? = null,
    @SerialName("action_changed") val actionChanged: Boolean
)

class StudySyncManager(context: Context) {
    private val appContext = context.applicationContext
    private val preferences: SharedPreferences =
        appContext.getSharedPreferences("coolanas_study_local_v1", Context.MODE_PRIVATE)
    private val syncMutex = globalSyncMutex

    companion object {
        private val globalSyncMutex = Mutex()
        private val accountStateLock = Any()
        const val WORK_NAME_PREFIX = "coolanas-study-sync-"
        // The Argonplat dashboard starts with no subjects; the user adds their own.
        val defaultSubjects = emptyList<StudySubject>()
        val subjectPalette = listOf(
            0xFFE7E7E7.toInt(), 0xFFF6CACA.toInt(), 0xFFF6DFAA.toInt(), 0xFFD9EDBD.toInt(),
            0xFFC9E7EF.toInt(), 0xFFD7D0F2.toInt(), 0xFFF0CCE8.toInt()
        )
    }

    private fun key(userId: String, suffix: String) = "$userId:$suffix"
    private fun subjectsKey(userId: String) = key(userId, "subjects")
    private fun initializedKey(userId: String) = key(userId, "subjects_initialized")
    private fun subjectsDirtyKey(userId: String) = key(userId, "subjects_dirty")
    private fun queueKey(userId: String) = key(userId, "analytics_queue")
    private fun offlineSessionKey(userId: String) = key(userId, "offline_timer_session")
    private fun offlineStartedAtKey(userId: String) = key(userId, "offline_started_at_ms")
    private fun analyticsCheckpointKey(userId: String) = key(userId, "analytics_checkpoint_ms")
    private fun terminalElapsedKey(userId: String) = key(userId, "account_stopwatch_elapsed_ms")
    private fun terminalStartedKey(userId: String) = key(userId, "account_stopwatch_started_at_ms")
    private fun terminalClockOffsetKey(userId: String) = key(userId, "account_stopwatch_clock_offset_ms")
    private fun runningSubjectKey(userId: String) = key(userId, "account_stopwatch_running_subject")
    private fun selectedSubjectKey(userId: String) = key(userId, "selected_subject")
    private fun profileAvatarCacheKey(userId: String) = key(userId, "profile_avatar_png_b64")

    fun cachedSubjects(userId: String): List<StudySubject>? {
        if (!preferences.getBoolean(initializedKey(userId), false)) return null
        return readSubjects(userId)
    }

    fun selectedSubject(userId: String): String? =
        preferences.getString(selectedSubjectKey(userId), null)

    fun cachedServerClockOffsetMs(userId: String): Long =
        preferences.getLong(terminalClockOffsetKey(userId), 0L)

    private fun notificationActionVersionKey(userId: String) = key(userId, "notification_action_version")
    private fun notificationPendingElapsedKey(userId: String) = key(userId, "notification_pending_elapsed")
    private fun notificationPendingStartedKey(userId: String) = key(userId, "notification_pending_started")
    private fun notificationPendingSubjectKey(userId: String) = key(userId, "notification_pending_subject")
    private fun notificationPendingActionKey(userId: String) = key(userId, "notification_pending_action")

    fun pendingLocalNotificationTimerAction(userId: String): String? =
        preferences.getString(notificationPendingActionKey(userId), null)

    fun stopwatchActionVersion(userId: String): Int =
        preferences.getInt(notificationActionVersionKey(userId), 0)

    fun hasPendingStopwatchAction(userId: String): Boolean =
        preferences.contains(notificationPendingActionKey(userId))

    fun markCurrentSessionOffline(userId: String) = synchronized(accountStateLock) {
        val startedAt = timerState(userId).startedAtMs ?: return@synchronized
        val checkpoint = preferences.getLong(analyticsCheckpointKey(userId), 0L)
            .takeIf { it >= startedAt } ?: startedAt
        val offlineStartedAt = preferences.getLong(offlineStartedAtKey(userId), 0L)
            .takeIf { it > 0L } ?: (System.currentTimeMillis() + cachedServerClockOffsetMs(userId))
        val saved = preferences.edit()
            .putBoolean(offlineSessionKey(userId), true)
            .putLong(offlineStartedAtKey(userId), offlineStartedAt)
            .putLong(analyticsCheckpointKey(userId), checkpoint)
            .commit()
        if (!saved) throw IllegalStateException("Could not persist the offline timer checkpoint.")
    }

    fun shouldShowOfflineRecordingDot(userId: String): Boolean {
        val current = timerState(userId)
        if (
            current.startedAtMs != null &&
            !hasValidatedNetwork() &&
            !preferences.getBoolean(offlineSessionKey(userId), false)
        ) {
            markCurrentSessionOffline(userId)
        }
        val offlineStartedAt = preferences.getLong(offlineStartedAtKey(userId), 0L)
        val activeOfflineSeconds = current.startedAtMs != null &&
            preferences.getBoolean(offlineSessionKey(userId), false) &&
            offlineStartedAt > 0L &&
            (System.currentTimeMillis() + cachedServerClockOffsetMs(userId) - offlineStartedAt) >= 1_000L
        return activeOfflineSeconds || readAnalyticsQueue(userId).any { it.offlineRecorded }
    }

    /**
     * The single optimistic state transition used by both the dashboard and notification actions.
     * "toggle" is resolved against the same cached timer state in either entry point.
     */
    fun prepareStopwatchAction(
        userId: String,
        requestedAction: String,
        selectedSubjectOverride: String? = null
    ): PreparedStopwatchAction? = synchronized(accountStateLock) {
        require(requestedAction in setOf("toggle", "start", "pause", "reset")) {
            "Unsupported stopwatch action."
        }
        val current = timerState(userId)
        val offlineAtTap = !hasValidatedNetwork()
        val effectiveAction = when (requestedAction) {
            "toggle" -> if (current.startedAtMs != null) "pause" else "start"
            else -> requestedAction
        }
        val subject = if (effectiveAction == "start") {
            selectedSubjectOverride?.takeIf { it.isNotBlank() }
                ?: current.selectedSubject
                ?: if (offlineAtTap) "Unassigned" else null
        } else {
            current.runningSubject
                ?: selectedSubjectOverride?.takeIf { it.isNotBlank() }
                ?: current.selectedSubject
        }
        if (effectiveAction == "start" && subject.isNullOrBlank()) return@synchronized null

        val actionTimeMs = System.currentTimeMillis() + cachedServerClockOffsetMs(userId)
        val offlineSession = preferences.getBoolean(offlineSessionKey(userId), false)
        val recordAsOffline = offlineAtTap || offlineSession
        val checkpoint = preferences.getLong(analyticsCheckpointKey(userId), 0L).takeIf { it > 0L }
        val sessionStartedAtMs = current.startedAtMs
        val intervalStart = sessionStartedAtMs?.let { started ->
            max(started, min(checkpoint ?: started, actionTimeMs))
        }
        val locallyQueuedRecords = if (
            effectiveAction in setOf("pause", "reset") &&
            recordAsOffline &&
            intervalStart != null &&
            actionTimeMs > intervalStart
        ) {
            splitStudyTimerInterval(
                intervalStart,
                actionTimeMs,
                subject ?: "Unassigned",
                offlineRecorded = true
            )
        } else {
            emptyList()
        }
        val next = argonOptimisticTimerState(
            current = current,
            action = effectiveAction,
            actionTimeMs = actionTimeMs,
            subject = subject
        )
        val version = preferences.getInt(notificationActionVersionKey(userId), 0) + 1
        val editor = preferences.edit()
            .putLong(terminalElapsedKey(userId), next.elapsedMs.coerceAtLeast(0L))
            .putInt(notificationActionVersionKey(userId), version)
            .putString(notificationPendingActionKey(userId), effectiveAction)
            .putLong(notificationPendingElapsedKey(userId), next.elapsedMs.coerceAtLeast(0L))
        if (next.startedAtMs != null) {
            editor.putLong(terminalStartedKey(userId), next.startedAtMs)
                .putLong(notificationPendingStartedKey(userId), next.startedAtMs)
        } else {
            editor.remove(terminalStartedKey(userId))
                .remove(notificationPendingStartedKey(userId))
        }
        if (next.runningSubject != null) {
            editor.putString(runningSubjectKey(userId), next.runningSubject)
                .putString(notificationPendingSubjectKey(userId), next.runningSubject)
        } else {
            editor.remove(runningSubjectKey(userId))
                .remove(notificationPendingSubjectKey(userId))
        }
        if (effectiveAction == "start" && next.startedAtMs != null) {
            editor.putLong(analyticsCheckpointKey(userId), next.startedAtMs)
            if (offlineAtTap) {
                editor.putBoolean(offlineSessionKey(userId), true)
                    .putLong(offlineStartedAtKey(userId), actionTimeMs)
            } else {
                editor.remove(offlineSessionKey(userId))
                    .remove(offlineStartedAtKey(userId))
            }
        } else if (effectiveAction in setOf("pause", "reset")) {
            editor.remove(offlineSessionKey(userId))
                .remove(offlineStartedAtKey(userId))
        }
        if (locallyQueuedRecords.isNotEmpty()) {
            val queue = readAnalyticsQueue(userId).toMutableList()
            queue.addAll(locallyQueuedRecords)
            editor.putString(queueKey(userId), encodeAnalyticsQueue(queue))
        }
        if (!editor.commit()) return@synchronized null
        PreparedStopwatchAction(
            action = effectiveAction,
            subject = subject,
            timer = next,
            version = version,
            actionAtMs = actionTimeMs,
            analyticsAlreadyQueued = locallyQueuedRecords.isNotEmpty(),
            recordAsOffline = recordAsOffline
        )
    }

    fun reconcileLocalNotificationTimerAction(userId: String, completedVersion: Int): Boolean =
        synchronized(accountStateLock) {
            val currentVersion = preferences.getInt(notificationActionVersionKey(userId), 0)
            val editor = preferences.edit()
            if (currentVersion == completedVersion) {
                editor.remove(notificationPendingElapsedKey(userId))
                    .remove(notificationPendingStartedKey(userId))
                    .remove(notificationPendingSubjectKey(userId))
                    .remove(notificationPendingActionKey(userId))
                editor.apply()
                false
            } else {
                val elapsed = preferences.getLong(notificationPendingElapsedKey(userId), 0L)
                val started = preferences.getLong(notificationPendingStartedKey(userId), 0L).takeIf { it > 0L }
                val runningSubject = preferences.getString(notificationPendingSubjectKey(userId), null)
                editor.putLong(terminalElapsedKey(userId), elapsed)
                if (started != null) editor.putLong(terminalStartedKey(userId), started)
                else editor.remove(terminalStartedKey(userId))
                if (runningSubject != null) editor.putString(runningSubjectKey(userId), runningSubject)
                else editor.remove(runningSubjectKey(userId))
                editor.apply()
                true
            }
        }

    fun timerState(userId: String): StudyTimerState = StudyTimerState(
        elapsedMs = preferences.getLong(terminalElapsedKey(userId), 0L).coerceAtLeast(0L),
        startedAtMs = preferences.getLong(terminalStartedKey(userId), 0L).takeIf { it > 0L },
        selectedSubject = selectedSubject(userId),
        runningSubject = preferences.getString(runningSubjectKey(userId), null)
    )

    fun selectSubject(userId: String, subject: String?) {
        preferences.edit().putString(selectedSubjectKey(userId), subject).apply()
    }

    fun saveSubjects(userId: String, subjects: List<StudySubject>) {
        val clean = normaliseSubjects(subjects)
        writeSubjects(userId, clean, initialized = true, dirty = true)
        StudySyncWorker.enqueue(appContext, userId)
    }

    suspend fun loadSubjects(userId: String): StudySubjectsLoad {
        val cached = cachedSubjects(userId)
        if (!hasValidatedNetwork()) {
            return StudySubjectsLoad(cached ?: defaultSubjects, editable = false)
        }
        return try {
            if (preferences.getBoolean(subjectsDirtyKey(userId), false)) {
                syncSubjects(userId)
                StudySubjectsLoad(cachedSubjects(userId) ?: defaultSubjects, true)
            } else {
                val response = invokeFunction(buildJsonObject { put("action", JsonPrimitive("subjects_get")) })
                val rawSubjects = response["subjects"]
                val subjects = if (rawSubjects == null || rawSubjects == JsonNull) {
                    defaultSubjects
                } else {
                    parseSubjects(rawSubjects)
                }
                if (rawSubjects == null || rawSubjects == JsonNull) {
                    writeSubjects(userId, subjects, initialized = true, dirty = true)
                    saveSubjectsToCloud(subjects)
                    preferences.edit().putBoolean(subjectsDirtyKey(userId), false).apply()
                } else {
                    writeSubjects(userId, subjects, initialized = true, dirty = false)
                }
                StudySubjectsLoad(subjects, true)
            }
        } catch (_: Exception) {
            val latestCache = cachedSubjects(userId)
            StudySubjectsLoad(latestCache ?: defaultSubjects, true)
        }
    }

    fun cachedProfileAvatar(userId: String): Bitmap? {
        val encoded = preferences.getString(profileAvatarCacheKey(userId), null) ?: return null
        return try {
            if (encoded.length > 3 * 1024 * 1024) return null
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun cacheProfileAvatar(userId: String, bitmap: Bitmap) {
        runCatching {
            val output = java.io.ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                val encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                preferences.edit().putString(profileAvatarCacheKey(userId), encoded).apply()
            }
        }
    }

    suspend fun loadProfileAvatar(userId: String, googleAvatarUrl: String?): Bitmap? =
        withContext(Dispatchers.IO) {
            val cached = cachedProfileAvatar(userId)
            if (!hasValidatedNetwork()) return@withContext cached
            val customUrl = try {
                val result = invokeFunction(buildJsonObject {
                    put("action", JsonPrimitive("profile_picture_get"))
                })
                val exists = result["exists"]?.jsonPrimitive?.booleanOrNull == true
                result["url"]?.jsonPrimitive?.contentOrNull?.takeIf { exists }
            } catch (_: Exception) {
                null
            }
            for (candidate in listOfNotNull(customUrl, googleAvatarUrl).distinct()) {
                val bitmap = downloadAvatar(candidate)
                if (bitmap != null) {
                    cacheProfileAvatar(userId, bitmap)
                    return@withContext bitmap
                }
            }
            cached
        }

    /**
     * Reads or mutates the single account-owned stopwatch in Supabase.
     * The database RPC is the source of truth; local preferences are only a display cache.
     */
    suspend fun accountStopwatchAction(
        userId: String,
        action: String,
        subjectForStart: String? = null,
        actionAtMs: Long? = null,
        analyticsAlreadyQueued: Boolean = false,
        recordAsOffline: Boolean = false,
        expectedActionVersion: Int? = null
    ): AccountStopwatchActionResult = withContext(Dispatchers.IO) {
        require(action in setOf("get", "start", "pause", "reset")) {
            "Unsupported stopwatch action."
        }
        val actionVersionAtRequest = expectedActionVersion ?: stopwatchActionVersion(userId)
        val requestedActionAtMs = actionAtMs
            ?: (System.currentTimeMillis() + cachedServerClockOffsetMs(userId))
        val response = if (action == "get") {
            SupabaseClientProvider.client.postgrest.rpc(
                function = "coolanas_account_stopwatch_action",
                parameters = buildJsonObject { put("p_action", JsonPrimitive(action)) }
            )
        } else {
            SupabaseClientProvider.client.postgrest.rpc(
                function = "coolanas_account_stopwatch_action_at",
                parameters = buildJsonObject {
                    put("p_action", JsonPrimitive(action))
                    put("p_action_at", JsonPrimitive(Instant.ofEpochMilli(requestedActionAtMs).toString()))
                }
            )
        }
        val row = response.decodeList<AccountStopwatchTerminalRow>().firstOrNull()
            ?: throw IllegalStateException("The account stopwatch terminal returned no state.")
        val serverNowMs = Instant.parse(row.serverNow).toEpochMilli()
        val startedAtMs = row.startedAt?.let { Instant.parse(it).toEpochMilli() }
        val previousStartedAtMs = row.previousStartedAt?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
        }
        val serverClockOffsetMs = serverNowMs - System.currentTimeMillis()
        val effectiveActionAtMs = min(requestedActionAtMs, serverNowMs)

        synchronized(accountStateLock) {
            val hasQueuedLocalAction = preferences.contains(notificationPendingActionKey(userId))
            val localActionChangedDuringGet =
                preferences.getInt(notificationActionVersionKey(userId), 0) != actionVersionAtRequest
            if (action == "get" && (hasQueuedLocalAction || localActionChangedDuringGet)) {
                preferences.edit()
                    .putLong(terminalClockOffsetKey(userId), serverClockOffsetMs)
                    .commit()
            } else {
                val storedRunningSubject = preferences.getString(runningSubjectKey(userId), null)
                val selected = preferences.getString(selectedSubjectKey(userId), null)
                val previousCachedStart = preferences.getLong(terminalStartedKey(userId), 0L).takeIf { it > 0L }
                val isNewRunningSession = startedAtMs != null && previousCachedStart != startedAtMs
                val subjectToRecord = subjectForStart ?: storedRunningSubject ?: selected ?: "Unassigned"
                val checkpoint = preferences.getLong(analyticsCheckpointKey(userId), 0L).takeIf { it > 0L }
                val recordStart = previousStartedAtMs?.let { previousStart ->
                    checkpoint?.takeIf { it >= previousStart && it <= effectiveActionAtMs } ?: previousStart
                }
                val recordEnd = recordStart?.let { max(it, effectiveActionAtMs) }
                val completedRecords = if (
                    action in setOf("pause", "reset") &&
                    row.actionChanged &&
                    !analyticsAlreadyQueued &&
                    recordStart != null &&
                    recordEnd != null &&
                    recordEnd > recordStart
                ) {
                    splitStudyTimerInterval(
                        recordStart,
                        recordEnd,
                        subjectToRecord,
                        offlineRecorded = recordAsOffline ||
                            preferences.getBoolean(offlineSessionKey(userId), false)
                    )
                } else {
                    emptyList()
                }
                val queue = readAnalyticsQueue(userId).toMutableList()
                queue.addAll(completedRecords)

                val editor = preferences.edit()
                    .putLong(terminalElapsedKey(userId), row.elapsedMs.coerceAtLeast(0L))
                    .putLong(terminalClockOffsetKey(userId), serverClockOffsetMs)
                if (startedAtMs != null) {
                    editor.putLong(terminalStartedKey(userId), startedAtMs)
                } else {
                    editor.remove(terminalStartedKey(userId))
                }
                if (action == "start" && startedAtMs != null) {
                    val chosen = subjectForStart?.takeIf { it.isNotBlank() } ?: selected
                    if (chosen != null) editor.putString(runningSubjectKey(userId), chosen)
                    else editor.remove(runningSubjectKey(userId))
                    if (!localActionChangedDuringGet) {
                        val storedCheckpoint = preferences.getLong(analyticsCheckpointKey(userId), 0L)
                        if (storedCheckpoint <= startedAtMs) {
                            editor.putLong(analyticsCheckpointKey(userId), startedAtMs)
                        }
                    }
                } else if (startedAtMs == null) {
                    editor.remove(runningSubjectKey(userId))
                } else if (startedAtMs != null && (storedRunningSubject == null || isNewRunningSession)) {
                    editor.putString(runningSubjectKey(userId), selected ?: "Unassigned")
                }
                if (completedRecords.isNotEmpty()) {
                    editor.putString(queueKey(userId), encodeAnalyticsQueue(queue))
                }
                if (
                    action in setOf("pause", "reset") &&
                    !localActionChangedDuringGet
                ) {
                    val storedCheckpoint = preferences.getLong(analyticsCheckpointKey(userId), 0L)
                    if (storedCheckpoint <= effectiveActionAtMs) {
                        editor.remove(analyticsCheckpointKey(userId))
                            .remove(offlineSessionKey(userId))
                            .remove(offlineStartedAtKey(userId))
                    }
                }
                if (!editor.commit()) {
                    throw IllegalStateException("Could not persist the stopwatch cache and completed analytics.")
                }
            }
        }

        AccountStopwatchActionResult(
            timer = timerState(userId),
            serverNowMs = serverNowMs,
            serverClockOffsetMs = serverClockOffsetMs,
            actionChanged = row.actionChanged,
            previousStartedAtMs = previousStartedAtMs
        )
    }


    private fun dashboardTasksCacheKey(userId: String) = key(userId, "dashboard_tasks_snapshot_v1")
    private fun dashboardTasksPendingKey(userId: String) = key(userId, "dashboard_tasks_pending_v1")

    private fun dashboardTodayKey(): String = LocalDate.now(ZoneId.systemDefault()).toString()

    private fun parseDashboardTask(element: JsonElement): CoolanasDashboardTask? {
        val obj = element as? JsonObject ?: return null
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (text.isBlank()) return null
        return CoolanasDashboardTask(
            id = id,
            text = text.take(180),
            completed = obj["completed"]?.jsonPrimitive?.booleanOrNull == true,
            completedAt = obj["completedAt"]?.jsonPrimitive?.contentOrNull,
            dueDate = obj["dueDate"]?.jsonPrimitive?.contentOrNull
        )
    }

    private fun parseDashboardTaskDay(element: JsonElement): CoolanasDashboardTaskDay? {
        val obj = element as? JsonObject ?: return null
        val date = obj["date"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) } ?: return null
        val tasks = (obj["tasks"] as? JsonArray)?.mapNotNull { item ->
            val task = item as? JsonObject ?: return@mapNotNull null
            val id = task["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val text = task["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isBlank()) return@mapNotNull null
            StudyAnalyticsTask(
                id = id,
                text = text.take(180),
                completed = task["completed"]?.jsonPrimitive?.booleanOrNull == true
            )
        }.orEmpty()
        return CoolanasDashboardTaskDay(
            date = date,
            locked = obj["locked"]?.jsonPrimitive?.booleanOrNull == true,
            updatedAt = obj["updatedAt"]?.jsonPrimitive?.contentOrNull,
            tasks = tasks
        )
    }

    private fun withTodayTaskState(snapshot: CoolanasDashboardTasksSnapshot): CoolanasDashboardTasksSnapshot {
        val today = dashboardTodayKey()
        val todaySnapshot = snapshot.taskDays.firstOrNull { it.date == today }
        val lockedStatuses = todaySnapshot?.tasks?.associate { it.id to it.completed }.orEmpty()
        val tasks = snapshot.tasks.map { task ->
            val completed = if (todaySnapshot?.locked == true) {
                lockedStatuses[task.id] == true
            } else {
                task.completedAt == today || (task.completedAt == null && task.completed)
            }
            task.copy(completed = completed, completedAt = if (completed) today else task.completedAt)
        }
        return snapshot.copy(tasks = tasks)
    }

    private fun cacheDashboardTasks(userId: String, snapshot: CoolanasDashboardTasksSnapshot) {
        preferences.edit()
            .putString(dashboardTasksCacheKey(userId), Json.encodeToString(snapshot))
            .apply()
    }

    private suspend fun persistDashboardTasksToCloud(
        snapshot: CoolanasDashboardTasksSnapshot,
        locked: Boolean
    ) {
        val today = dashboardTodayKey()
        invokeFunction(buildJsonObject {
            put("action", JsonPrimitive("tasks_save"))
            put("tasks", buildJsonArray {
                snapshot.tasks.forEach { task ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(task.id))
                        put("text", JsonPrimitive(task.text.trim().take(180)))
                        put("completed", JsonPrimitive(task.completed))
                        task.dueDate?.let { put("dueDate", JsonPrimitive(it)) }
                        task.completedAt?.let { put("completedAt", JsonPrimitive(it)) }
                    })
                }
            })
        })
        val dayTasks = snapshot.tasks.filter { it.dueDate.isNullOrBlank() || it.dueDate <= today }
        invokeFunction(buildJsonObject {
            put("action", JsonPrimitive("tasks_day_save"))
            put("date", JsonPrimitive(today))
            put("locked", JsonPrimitive(locked))
            put("tasks", buildJsonArray {
                dayTasks.forEach { task ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(task.id))
                        put("text", JsonPrimitive(task.text.trim().take(180)))
                        put("completed", JsonPrimitive(task.completed && task.completedAt == today))
                    })
                }
            })
        })
    }

    /**
     * Loads the same dashboard task document used by Argonplat's web dashboard.
     * A user-scoped SharedPreferences cache keeps the list usable offline.
     */
    suspend fun loadDashboardTasks(userId: String): CoolanasDashboardTasksSnapshot =
        withContext(Dispatchers.IO) {
            require(userId.isNotBlank())
            val cached = preferences.getString(dashboardTasksCacheKey(userId), null)?.let {
                runCatching { Json.decodeFromString<CoolanasDashboardTasksSnapshot>(it) }.getOrNull()
            }
            try {
                if (preferences.getBoolean(dashboardTasksPendingKey(userId), false) && cached != null) {
                    persistDashboardTasksToCloud(cached, cached.taskDays.firstOrNull {
                        it.date == dashboardTodayKey()
                    }?.locked == true)
                    preferences.edit().remove(dashboardTasksPendingKey(userId)).apply()
                }
                val result = invokeFunction(buildJsonObject {
                    put("action", JsonPrimitive("tasks_get"))
                })
                val tasks = (result["tasks"] as? JsonArray)?.mapNotNull(::parseDashboardTask).orEmpty()
                val taskDays = (result["taskDays"] as? JsonArray)?.mapNotNull(::parseDashboardTaskDay).orEmpty()
                val snapshot = withTodayTaskState(
                    CoolanasDashboardTasksSnapshot(tasks = tasks, taskDays = taskDays)
                )
                cacheDashboardTasks(userId, snapshot)
                snapshot
            } catch (error: Exception) {
                cached?.let { withTodayTaskState(it).copy(fromCache = true) } ?: throw error
            }
        }

    /**
     * Saves the shared task list and today's completion snapshot using the same
     * two edge-function actions as the web dashboard. Local state is retained
     * and marked pending if either request fails.
     */
    suspend fun saveDashboardTasks(
        userId: String,
        tasks: List<CoolanasDashboardTask>,
        previous: CoolanasDashboardTasksSnapshot
    ): CoolanasDashboardTasksSnapshot = withContext(Dispatchers.IO) {
        val clean = tasks.asSequence()
            .filter { it.text.isNotBlank() }
            .map { it.copy(text = it.text.trim().take(180)) }
            .distinctBy { it.id }
            .take(100)
            .toList()
        val today = dashboardTodayKey()
        val currentDay = CoolanasDashboardTaskDay(
            date = today,
            locked = false,
            updatedAt = Instant.now().toString(),
            tasks = clean.filter { it.dueDate.isNullOrBlank() || it.dueDate <= today }.map { task ->
                StudyAnalyticsTask(
                    id = task.id,
                    text = task.text,
                    completed = task.completed && task.completedAt == today
                )
            }
        )
        val taskDays = (previous.taskDays.filterNot { it.date == today } + currentDay)
            .sortedBy { it.date }
        val updated = CoolanasDashboardTasksSnapshot(tasks = clean, taskDays = taskDays)
        cacheDashboardTasks(userId, updated)
        preferences.edit().putBoolean(dashboardTasksPendingKey(userId), true).apply()
        try {
            persistDashboardTasksToCloud(updated, locked = false)
            preferences.edit().remove(dashboardTasksPendingKey(userId)).apply()
            updated
        } catch (_: Exception) {
            updated.copy(fromCache = true)
        }
    }

    /** Saves the daily lock without changing the account's task definitions. */
    suspend fun saveDashboardTaskDayLock(
        userId: String,
        tasks: List<CoolanasDashboardTask>,
        previous: CoolanasDashboardTasksSnapshot,
        locked: Boolean
    ): CoolanasDashboardTasksSnapshot = withContext(Dispatchers.IO) {
        val today = dashboardTodayKey()
        val dayTasks = tasks.filter { it.dueDate.isNullOrBlank() || it.dueDate <= today }.map { task ->
            StudyAnalyticsTask(
                id = task.id,
                text = task.text,
                completed = task.completed && task.completedAt == today
            )
        }
        val day = CoolanasDashboardTaskDay(
            date = today,
            locked = locked,
            updatedAt = Instant.now().toString(),
            tasks = dayTasks
        )
        val updated = previous.copy(
            tasks = tasks,
            taskDays = (previous.taskDays.filterNot { it.date == today } + day).sortedBy { it.date }
        )
        cacheDashboardTasks(userId, updated)
        preferences.edit().putBoolean(dashboardTasksPendingKey(userId), true).apply()
        try {
            persistDashboardTasksToCloud(updated, locked)
            preferences.edit().remove(dashboardTasksPendingKey(userId)).apply()
            updated
        } catch (_: Exception) {
            updated.copy(fromCache = true)
        }
    }

    suspend fun loadDashboardMail(): List<CoolanasDashboardMailNotification> =
        withContext(Dispatchers.IO) {
            val result = invokeFunction(buildJsonObject {
                put("action", JsonPrimitive("mail_list"))
            })
            (result["notifications"] as? JsonArray)?.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val payload = obj["payload"] as? JsonObject
                CoolanasDashboardMailNotification(
                    id = id,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Coolanas notification",
                    message = obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    readAt = obj["read_at"]?.jsonPrimitive?.contentOrNull,
                    type = obj["type"]?.jsonPrimitive?.contentOrNull,
                    invitationId = obj["invitation_id"]?.jsonPrimitive?.contentOrNull,
                    invitationStatus = payload?.get("invitation_status")?.jsonPrimitive?.contentOrNull
                )
            }.orEmpty()
        }

    suspend fun respondToDashboardInvitation(invitationId: String, response: String) {
        require(response == "accept" || response == "decline")
        invokeFunction(buildJsonObject {
            put("action", JsonPrimitive("bucket_invitation_respond"))
            put("invitationId", JsonPrimitive(invitationId))
            put("response", JsonPrimitive(response))
        })
    }

    /** Reads the account analytics document from the same endpoint used by the website. */
    suspend fun loadAnalytics(userId: String): StudyAnalyticsSnapshot = withContext(Dispatchers.IO) {
        require(userId.isNotBlank())
        val cacheKey = key(userId, "analytics_snapshot")
        val cachedSnapshot = preferences.getString(cacheKey, null)?.let { cached ->
            runCatching { Json.decodeFromString<StudyAnalyticsSnapshot>(cached) }.getOrNull()
        }
        try {
            val result = invokeFunction(buildJsonObject {
            put("action", JsonPrimitive("analytics_get"))
        })

        fun longMap(element: JsonElement?): Map<String, Long> {
            val obj = element as? JsonObject ?: return emptyMap()
            return obj.mapNotNull { (key, value) ->
                val amount = value.jsonPrimitive.longOrNull
                if (amount != null && amount >= 0L) key to amount else null
            }.toMap()
        }
        fun nestedLongMap(element: JsonElement?): Map<String, Map<String, Long>> {
            val obj = element as? JsonObject ?: return emptyMap()
            return obj.mapNotNull { (date, value) ->
                val values = longMap(value)
                if (values.isNotEmpty()) date to values else null
            }.toMap()
        }
        val hourly = nestedLongMap(result["dailyHours"]).mapValues { (_, values) ->
            values.mapNotNull { (hour, duration) ->
                hour.toIntOrNull()?.takeIf { it in 0..23 }?.let { it to duration }
            }.toMap()
        }
            val taskData = runCatching {
                invokeFunction(buildJsonObject {
                    put("action", JsonPrimitive("tasks_get"))
                })
            }.getOrNull()
        fun parseTask(element: JsonElement): StudyAnalyticsTask? {
            val obj = element as? JsonObject ?: return null
            val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isBlank()) return null
            return StudyAnalyticsTask(
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                text = text.take(180),
                completed = obj["completed"]?.jsonPrimitive?.booleanOrNull == true,
                completedAt = obj["completedAt"]?.jsonPrimitive?.contentOrNull
            )
        }
            val tasks = if (taskData != null) {
                (taskData["tasks"] as? JsonArray)?.mapNotNull(::parseTask).orEmpty()
            } else {
                cachedSnapshot?.tasks.orEmpty()
            }
            val taskDays = if (taskData != null) {
                (taskData["taskDays"] as? JsonArray)
                    ?.mapNotNull { element ->
                        val obj = element as? JsonObject ?: return@mapNotNull null
                        val date = obj["date"]?.jsonPrimitive?.contentOrNull
                            ?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) }
                            ?: return@mapNotNull null
                        val dayTasks = (obj["tasks"] as? JsonArray)?.mapNotNull(::parseTask).orEmpty()
                        date to StudyAnalyticsTaskDay(
                            date = date,
                            locked = obj["locked"]?.jsonPrimitive?.booleanOrNull == true,
                            updatedAt = obj["updatedAt"]?.jsonPrimitive?.contentOrNull,
                            tasks = dayTasks
                        )
                    }?.toMap().orEmpty()
            } else {
                cachedSnapshot?.taskDays.orEmpty()
            }

            val snapshot = StudyAnalyticsSnapshot(
                daily = longMap(result["daily"]),
                dailySubjects = nestedLongMap(result["dailySubjects"]),
                dailyHours = hourly,
                taskDays = taskDays,
                tasks = tasks,
                updatedAt = result["updatedAt"]?.jsonPrimitive?.contentOrNull,
                legacyImportPending = result["legacyImportPending"]?.jsonPrimitive?.booleanOrNull == true,
                mirrorPending = result["mirrorPending"]?.jsonPrimitive?.booleanOrNull == true
            )
            preferences.edit().putString(cacheKey, Json.encodeToString(snapshot)).apply()
            snapshot
        } catch (error: Exception) {
            cachedSnapshot?.copy(fromCache = true) ?: throw error
        }
    }

    private fun downloadAvatar(imageUrl: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            val parsed = URL(imageUrl)
            if (parsed.protocol != "https") return null
            connection = parsed.openConnection() as? HttpURLConnection ?: return null
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.instanceFollowRedirects = true
            connection.connect()
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 8 * 1024 * 1024) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = (max(bounds.outWidth, bounds.outHeight) / 512).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun syncPending(userId: String, scheduleRetry: Boolean = true): Boolean =
        syncMutex.withLock {
            if (!hasValidatedNetwork()) {
                if (scheduleRetry) StudySyncWorker.enqueue(appContext, userId)
                return@withLock false
            }
            try {
                if (preferences.getBoolean(offlineSessionKey(userId), false)) {
                    // Refresh the cached server clock but leave a locally queued action intact.
                    runCatching { accountStopwatchAction(userId, "get") }
                    checkpointRunningOfflineSession(userId)
                }
                if (preferences.getBoolean(subjectsDirtyKey(userId), false)) {
                    syncSubjects(userId)
                }
                flushAnalytics(userId)
                true
            } catch (_: Exception) {
                if (scheduleRetry) StudySyncWorker.enqueue(appContext, userId)
                false
            }
        }

    private fun checkpointRunningOfflineSession(userId: String) = synchronized(accountStateLock) {
        if (!preferences.getBoolean(offlineSessionKey(userId), false)) return@synchronized
        val current = timerState(userId)
        val startedAt = current.startedAtMs
        if (startedAt == null) {
            preferences.edit()
                .remove(offlineSessionKey(userId))
                .remove(offlineStartedAtKey(userId))
                .commit()
            return@synchronized
        }
        val storedCheckpoint = preferences.getLong(analyticsCheckpointKey(userId), 0L)
        val checkpoint = max(startedAt, storedCheckpoint.takeIf { it > 0L } ?: startedAt)
        val endAt = max(checkpoint, System.currentTimeMillis() + cachedServerClockOffsetMs(userId))
        val subject = current.runningSubject ?: current.selectedSubject ?: "Unassigned"
        val records = splitStudyTimerInterval(checkpoint, endAt, subject, offlineRecorded = true)
        val queue = readAnalyticsQueue(userId).toMutableList()
        queue.addAll(records)
        val editor = preferences.edit()
            .putLong(analyticsCheckpointKey(userId), endAt)
            .remove(offlineSessionKey(userId))
            .remove(offlineStartedAtKey(userId))
        if (records.isNotEmpty()) editor.putString(queueKey(userId), encodeAnalyticsQueue(queue))
        if (!editor.commit()) {
            throw IllegalStateException("Could not persist the offline study-time checkpoint.")
        }
    }

    private suspend fun syncSubjects(userId: String) {
        val snapshot = cachedSubjects(userId) ?: defaultSubjects
        saveSubjectsToCloud(snapshot)
        if (cachedSubjects(userId) == snapshot) {
            preferences.edit().putBoolean(subjectsDirtyKey(userId), false).apply()
        }
    }

    private suspend fun saveSubjectsToCloud(subjects: List<StudySubject>) {
        invokeFunction(buildJsonObject {
            put("action", JsonPrimitive("subjects_save"))
            put("subjects", buildJsonArray {
                subjects.forEach { subject ->
                    add(buildJsonObject {
                        put("name", JsonPrimitive(subject.name))
                        put("color", JsonPrimitive(subject.color))
                    })
                }
            })
        })
    }

    private suspend fun flushAnalytics(userId: String) {
        while (true) {
            val pending = readAnalyticsQueue(userId)
            if (pending.isEmpty()) return
            val batch = pending.take(100)
            invokeFunction(buildJsonObject {
                put("action", JsonPrimitive("analytics_sync"))
                put("records", buildJsonArray {
                    batch.forEach { record ->
                        add(buildJsonObject {
                            put("date", JsonPrimitive(record.date))
                            put("durationMs", JsonPrimitive(record.durationMs))
                            put("subject", JsonPrimitive(record.subject))
                            put("eventId", JsonPrimitive(record.eventId))
                            put("hourlyMs", buildJsonObject {
                                record.hourlyMs.forEach { (hour, duration) ->
                                    put(hour.toString(), JsonPrimitive(duration))
                                }
                            })
                            put("minuteMs", buildJsonObject {
                                record.minuteMs.forEach { (minute, duration) ->
                                    put(minute.toString(), JsonPrimitive(duration))
                                }
                            })
                            record.timeZone?.let { put("timeZone", JsonPrimitive(it)) }
                            record.startedAtMs?.let { put("startedAt", JsonPrimitive(Instant.ofEpochMilli(it).toString())) }
                            record.endedAtMs?.let { put("endedAt", JsonPrimitive(Instant.ofEpochMilli(it).toString())) }
                            put("offlineRecorded", JsonPrimitive(record.offlineRecorded))
                        })
                    }
                })
            })
            val sentIds = batch.mapTo(mutableSetOf()) { it.eventId }
            val saved = synchronized(accountStateLock) {
                val latest = readAnalyticsQueue(userId).filterNot { it.eventId in sentIds }
                preferences.edit().putString(queueKey(userId), encodeAnalyticsQueue(latest)).commit()
            }
            if (!saved) throw IllegalStateException("Could not persist the remaining offline analytics queue.")
        }
    }

    fun isConnectionReconnecting(): Boolean {
        val connectivity = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun hasValidatedNetwork(): Boolean {
        val connectivity = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private suspend fun invokeFunction(body: JsonObject): JsonObject {
        val response = SupabaseClientProvider.client.functions.invoke(
            function = "coolanas-files-b2",
            body = body,
            headers = Headers.build {
                append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            }
        )
        val parsed = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        val error = parsed["error"]?.jsonPrimitive?.contentOrNull
        if (!error.isNullOrBlank()) throw IllegalStateException(error)
        return parsed
    }

    private fun writeSubjects(
        userId: String,
        subjects: List<StudySubject>,
        initialized: Boolean,
        dirty: Boolean
    ) {
        val clean = normaliseSubjects(subjects)
        val json = buildJsonArray {
            clean.forEach { subject ->
                add(buildJsonObject {
                    put("name", JsonPrimitive(subject.name))
                    put("color", JsonPrimitive(subject.color))
                })
            }
        }
        preferences.edit()
            .putString(subjectsKey(userId), json.toString())
            .putBoolean(initializedKey(userId), initialized)
            .putBoolean(subjectsDirtyKey(userId), dirty)
            .apply()
    }

    private fun readSubjects(userId: String): List<StudySubject> {
        return try {
            parseSubjects(Json.parseToJsonElement(preferences.getString(subjectsKey(userId), "[]") ?: "[]"))
        } catch (_: Exception) {
            defaultSubjects
        }
    }

    private fun parseSubjects(element: JsonElement): List<StudySubject> =
        normaliseSubjects(element.jsonArray.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val color = obj["color"]?.jsonPrimitive?.intOrNull ?: 0
            StudySubject(name, color)
        })

    private fun normaliseSubjects(subjects: List<StudySubject>): List<StudySubject> =
        subjects.asSequence()
            .filter { it.name.isNotBlank() }
            .map { StudySubject(it.name.trim().take(32), it.color.coerceIn(0, 6)) }
            .distinctBy { it.name.lowercase() }
            .take(40)
            .toList()

    private fun readAnalyticsQueue(userId: String): List<StudyAnalyticsRecord> {
        return try {
            val raw = preferences.getString(queueKey(userId), "[]") ?: "[]"
            Json.parseToJsonElement(raw).jsonArray.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val date = obj["date"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val duration = obj["durationMs"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val subject = obj["subject"]?.jsonPrimitive?.contentOrNull ?: "Unassigned"
                val eventId = obj["eventId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val hourly = (obj["hourlyMs"] as? JsonObject)?.mapNotNull { (hour, value) ->
                    val hourNumber = hour.toIntOrNull()?.takeIf { it in 0..23 } ?: return@mapNotNull null
                    val milliseconds = value.jsonPrimitive.longOrNull?.takeIf { it >= 0L } ?: return@mapNotNull null
                    hourNumber to milliseconds
                }?.toMap() ?: emptyMap()
                val minutes = (obj["minuteMs"] as? JsonObject)?.mapNotNull { (minute, value) ->
                    val minuteNumber = minute.toIntOrNull()?.takeIf { it in 0..1439 } ?: return@mapNotNull null
                    val milliseconds = value.jsonPrimitive.longOrNull?.takeIf { it >= 0L } ?: return@mapNotNull null
                    minuteNumber to milliseconds
                }?.toMap() ?: emptyMap()
                val zone = obj["timeZone"]?.jsonPrimitive?.contentOrNull?.takeIf {
                    runCatching { ZoneId.of(it) }.isSuccess
                }
                val startedAt = obj["startedAtMs"]?.jsonPrimitive?.longOrNull
                val endedAt = obj["endedAtMs"]?.jsonPrimitive?.longOrNull
                val validBounds = startedAt != null && endedAt != null && endedAt > startedAt
                if (duration <= 0L || eventId.isBlank()) null
                else StudyAnalyticsRecord(
                    date = date,
                    durationMs = duration,
                    hourlyMs = hourly,
                    subject = subject,
                    eventId = eventId,
                    minuteMs = minutes,
                    timeZone = zone,
                    startedAtMs = if (validBounds) startedAt else null,
                    endedAtMs = if (validBounds) endedAt else null,
                    offlineRecorded = obj["offlineRecorded"]?.jsonPrimitive?.booleanOrNull == true
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeAnalyticsQueue(records: List<StudyAnalyticsRecord>): String =
        JsonArray(records.map { record ->
            buildJsonObject {
                put("date", JsonPrimitive(record.date))
                put("durationMs", JsonPrimitive(record.durationMs))
                put("subject", JsonPrimitive(record.subject))
                put("eventId", JsonPrimitive(record.eventId))
                put("hourlyMs", buildJsonObject {
                    record.hourlyMs.forEach { (hour, duration) ->
                        put(hour.toString(), JsonPrimitive(duration))
                    }
                })
                put("minuteMs", buildJsonObject {
                    record.minuteMs.forEach { (minute, duration) ->
                        put(minute.toString(), JsonPrimitive(duration))
                    }
                })
                record.timeZone?.let { put("timeZone", JsonPrimitive(it)) }
                record.startedAtMs?.let { put("startedAtMs", JsonPrimitive(it)) }
                record.endedAtMs?.let { put("endedAtMs", JsonPrimitive(it)) }
                put("offlineRecorded", JsonPrimitive(record.offlineRecorded))
            }
        }).toString()
}

class StudySyncWorker(
    appContext: Context,
    params: androidx.work.WorkerParameters
) : androidx.work.CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val expectedUserId = inputData.getString("userId") ?: return Result.failure()
        return try {
            val status = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                SupabaseClientProvider.client.auth.sessionStatus.first {
                    it !is io.github.jan.supabase.auth.status.SessionStatus.Initializing
                }
            } ?: return Result.retry()
            val authenticated = status as? io.github.jan.supabase.auth.status.SessionStatus.Authenticated
                ?: return Result.failure()
            val currentUserId = authenticated.session.user?.id ?: return Result.failure()
            if (currentUserId != expectedUserId) return Result.failure()
            val repository = StudySyncManager(applicationContext)
            val synced = repository.syncPending(currentUserId, scheduleRetry = false)
            if (synced) Result.success() else Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun enqueue(context: Context, userId: String) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<StudySyncWorker>()
                .setConstraints(constraints)
                .setInputData(Data.Builder().putString("userId", userId).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                StudySyncManager.WORK_NAME_PREFIX + userId,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
