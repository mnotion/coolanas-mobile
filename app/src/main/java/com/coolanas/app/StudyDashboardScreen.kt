package com.coolanas.app

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.AnimatedContent
import android.content.Context
import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.sqrt

data class CoolanasAccountProfile(
    val name: String = "Account",
    val email: String = "",
    val googleAvatarUrl: String? = null
)

private enum class DashboardPage { Timer, Analytics, Buckets, Flashcards, GlassSettings }

private fun updateStudyTimerNotification(
    context: Context,
    state: StudyTimerState,
    clockOffsetMs: Long,
    selectedSubject: String?
) {
    if (state.startedAtMs != null) {
        val elapsed = state.elapsedAt(System.currentTimeMillis() + clockOffsetMs)
        val subject = state.runningSubject ?: selectedSubject ?: "Studying"
        if (CoolanasAppRuntime.isForeground) {
            StudyTimerNotificationService.show(context, elapsed, subject)
        } else if (!StudyTimerNotificationService.isRunningForeground) {
            CoolanasNotifications.showBackgroundTimer(context, elapsed, subject)
        }
    } else {
        StudyTimerNotificationService.hide(context)
        CoolanasNotifications.clearTimer(context)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StudyDashboardScreen(
    userId: String,
    repository: StudySyncManager,
    syncVersion: Int,
    accountProfile: CoolanasAccountProfile,
    onSignOut: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val hostContext = LocalContext.current
    val appContext = hostContext.applicationContext
    val hostActivity = remember(hostContext) { hostContext.findActivity() }
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    var glassSettings by remember(userId) { mutableStateOf(CoolanasGlassSettings.load(appContext)) }
    var focusMode by remember(userId) {
        mutableStateOf(
            appContext.getSharedPreferences("coolanas_ui", Context.MODE_PRIVATE)
                .getBoolean("focus_mode_$userId", false)
        )
    }
    val timerDigitsAlpha = remember { Animatable(1f) }
    val darkMode = isSystemInDarkTheme()
    val cached = remember(userId) { repository.cachedSubjects(userId) }
    var subjects by remember(userId) {
        mutableStateOf(cached ?: StudySyncManager.defaultSubjects)
    }
    var subjectsEditable by remember(userId) { mutableStateOf(true) }
    var selectedSubject by remember(userId) {
        mutableStateOf(repository.selectedSubject(userId) ?: (cached ?: StudySyncManager.defaultSubjects).firstOrNull()?.name)
    }
    var timer by remember(userId) { mutableStateOf(repository.timerState(userId)) }
    var now by remember(userId) { mutableLongStateOf(System.currentTimeMillis()) }
    var serverClockOffsetMs by remember(userId) { mutableLongStateOf(repository.cachedServerClockOffsetMs(userId)) }
    var stopwatchReady by remember(userId) { mutableStateOf(false) }
    var stopwatchBusy by remember(userId) { mutableStateOf(false) }
    var stopwatchError by remember(userId) { mutableStateOf<String?>(null) }
    var avatar by remember(userId) { mutableStateOf<Bitmap?>(null) }
    var entryVisible by remember(userId) { mutableStateOf(false) }
    var accountMenuOpen by remember(userId) { mutableStateOf(false) }
    var subjectMenu by remember(userId) { mutableStateOf<String?>(null) }
    var colourEditingSubject by remember(userId) { mutableStateOf<String?>(null) }
    var inlineEditingSubject by remember(userId) { mutableStateOf<String?>(null) }
    var inlineSubjectDraft by remember(userId) { mutableStateOf("") }
    val inlineSubjectFocusRequester = remember { FocusRequester() }
    var activePage by remember(userId) { mutableStateOf(DashboardPage.Timer) }
    val showAnalytics = activePage == DashboardPage.Analytics
    var analyticsSnapshot by remember(userId) { mutableStateOf(StudyAnalyticsSnapshot()) }
    var analyticsLoading by remember(userId) { mutableStateOf(false) }

    val timerRunning = timer.startedAtMs != null
    val timerPaused = !timerRunning && timer.elapsedMs > 0L
    val pageBackground = when {
        focusMode -> Color.Black
        timerRunning -> Color(0xFF080808)
        timerPaused -> Color(0xFFE9D99A)
        darkMode -> Color(0xFF17191D)
        else -> Color(0xFFDEDEDE)
    }
    val animatedBackground by animateColorAsState(
        targetValue = pageBackground,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "timer-page-background"
    )
    val timerScale by animateFloatAsState(
        targetValue = if (timerRunning && !focusMode) 1.04f else 1f,
        animationSpec = tween(600, easing = FastOutSlowInEasing),
        label = "timer-focus-scale"
    )
    val cardBackground = if (darkMode && !timerRunning && !timerPaused) {
        Color(0xFF24262B)
    } else {
        Color(0xFFF7F7F7)
    }
    val mainText = if (darkMode && !timerRunning && !timerPaused) {
        Color(0xFFF4F4F4)
    } else {
        Color(0xFF171717)
    }
    val secondaryText = if (darkMode && !timerRunning && !timerPaused) {
        Color(0xFFB7BAC1)
    } else {
        Color(0xFF666666)
    }
    val activeSubjectName = timer.runningSubject ?: selectedSubject
    val activeSubjectColour = Color(
        StudySyncManager.subjectPalette[
            subjects.firstOrNull { it.name == activeSubjectName }?.color ?: 0
        ]
    )

    // Focus mode is an immersive landscape timer. The regular running timer also hides
    // Android's status and navigation bars, while the idle dashboard keeps them visible.
    SideEffect {
        hostActivity?.requestedOrientation = if (focusMode) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val window = hostActivity?.window
        val immersive = focusMode || timerRunning
        if (window != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val controller = window.insetsController
                if (immersive) {
                    controller?.systemBarsBehavior =
                        android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller?.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                } else {
                    controller?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = if (immersive) {
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                } else {
                    View.SYSTEM_UI_FLAG_VISIBLE
                }
            }
        }
    }

    BackHandler(enabled = focusMode) {
        focusMode = false
        appContext.getSharedPreferences("coolanas_ui", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("focus_mode_$userId", false)
            .apply()
    }

    DisposableEffect(hostActivity) {
        onDispose {
            hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            val window = hostActivity?.window
            if (window != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.insetsController?.show(
                        WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                    )
                } else {
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
                }
            }
        }
    }

    LaunchedEffect(inlineEditingSubject) {
        if (inlineEditingSubject != null) {
            delay(100L)
            runCatching { inlineSubjectFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(userId) {
        entryVisible = false
        delay(65L)
        entryVisible = true
        timer = repository.timerState(userId)
        subjects = repository.cachedSubjects(userId) ?: StudySyncManager.defaultSubjects
        subjectsEditable = repository.hasValidatedNetwork()
        avatar = repository.cachedProfileAvatar(userId)
        if (!repository.hasValidatedNetwork()) {
            stopwatchReady = true
            return@LaunchedEffect
        }
        try {
            val terminal = withContext(Dispatchers.IO) {
                repository.accountStopwatchAction(userId, "get")
            }
            timer = terminal.timer
            serverClockOffsetMs = terminal.serverClockOffsetMs
            updateStudyTimerNotification(appContext, terminal.timer, terminal.serverClockOffsetMs, selectedSubject)
            stopwatchReady = true
            stopwatchError = null
        } catch (error: Exception) {
            stopwatchReady = true
            stopwatchError = null
        }
        val loadedSubjects = withContext(Dispatchers.IO) { repository.loadSubjects(userId) }
        subjects = loadedSubjects.subjects
        subjectsEditable = loadedSubjects.editable
        if (selectedSubject != null && subjects.none { it.name == selectedSubject }) {
            selectedSubject = null
            repository.selectSubject(userId, null)
        }
        avatar = withContext(Dispatchers.IO) {
            repository.loadProfileAvatar(userId, accountProfile.googleAvatarUrl)
        }
        withContext(Dispatchers.IO) { repository.syncPending(userId) }
    }

    LaunchedEffect(userId, syncVersion) {
        if (syncVersion > 0 && repository.hasValidatedNetwork()) {
            if (repository.hasOfflineStopwatchChanges(userId) && timer.startedAtMs == null) {
                val synced = withContext(Dispatchers.IO) {
                    repository.reconcileOfflineStopwatch(userId)
                }
                if (synced) {
                    timer = repository.timerState(userId)
                    serverClockOffsetMs = repository.cachedServerClockOffsetMs(userId)
                }
            } else if (!repository.hasOfflineStopwatchChanges(userId)) {
                try {
                    val terminal = withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get")
                    }
                    timer = terminal.timer
                    serverClockOffsetMs = terminal.serverClockOffsetMs
                    updateStudyTimerNotification(appContext, terminal.timer, terminal.serverClockOffsetMs, selectedSubject)
                    stopwatchReady = true
                    stopwatchError = null
                } catch (_: Exception) {
                    stopwatchReady = true
                }
            }
            val loadedSubjects = withContext(Dispatchers.IO) { repository.loadSubjects(userId) }
            subjects = loadedSubjects.subjects
            subjectsEditable = true
            avatar = withContext(Dispatchers.IO) {
                repository.loadProfileAvatar(userId, accountProfile.googleAvatarUrl)
            }
            withContext(Dispatchers.IO) { repository.syncPending(userId) }
        }
    }

    LaunchedEffect(userId) {
        var wasOffline = !repository.hasValidatedNetwork()
        while (true) {
            val online = repository.hasValidatedNetwork()
            connectionOnline = online
            if (!online) {
                wasOffline = true
                reconnecting = false
                greenConnectedUntil = 0L
                subjectsEditable = false
                inlineEditingSubject = null
                colourEditingSubject = null
                subjectMenu = null
            } else if (wasOffline) {
                wasOffline = false
                subjectsEditable = true
                reconnecting = true
                val synced = withContext(Dispatchers.IO) {
                    if (repository.hasOfflineStopwatchChanges(userId) && repository.timerState(userId).startedAtMs == null) {
                        repository.reconcileOfflineStopwatch(userId)
                    } else {
                        repository.syncPending(userId)
                    }
                }
                reconnecting = false
                if (synced) greenConnectedUntil = SystemClock.elapsedRealtime() + 10_000L
                if (!repository.hasOfflineStopwatchChanges(userId)) {
                    subjectsEditable = true
                    try {
                        val terminal = withContext(Dispatchers.IO) {
                            repository.accountStopwatchAction(userId, "get")
                        }
                        timer = terminal.timer
                        serverClockOffsetMs = terminal.serverClockOffsetMs
                        stopwatchReady = true
                        stopwatchError = null
                    } catch (_: Exception) { }
                }
            }
            delay(1_000L)
        }
    }

    LaunchedEffect(greenConnectedUntil) {
        while (greenConnectedUntil > SystemClock.elapsedRealtime()) {
            greenFlashOn = !greenFlashOn
            delay(450L)
        }
        greenFlashOn = true
    }

    // Update the visible stopwatch once per second while the timer page is active.
    LaunchedEffect(userId, activePage, timer.startedAtMs) {
        now = System.currentTimeMillis()
        if (timer.startedAtMs == null || activePage != DashboardPage.Timer) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            now = System.currentTimeMillis()
        }
    }

    // Realtime refreshes the same account-owned terminal used by the website.
    // A 15-second get is retained as a recovery fallback for changes missed while offline.
    LaunchedEffect(userId) {
        val channel = SupabaseClientProvider.client.realtime.channel(
            "coolanas-account-stopwatch-$userId"
        )
        val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "coolanas_account_stopwatches"
            filter = "user_id=eq.$userId"
        }
        val observer = launch {
            changes.collect {
                if (repository.hasOfflineStopwatchChanges(userId)) return@collect
                try {
                    val latest = withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get")
                    }
                    timer = latest.timer
                    serverClockOffsetMs = latest.serverClockOffsetMs
                    updateStudyTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
                    stopwatchReady = true
                    stopwatchError = null
                } catch (error: Exception) {
                    if (repository.hasValidatedNetwork()) {
                        stopwatchError = error.message ?: "Could not refresh the shared stopwatch."
                    }
                }
            }
        }
        val subscription = launch {
            try {
                withTimeoutOrNull(8_000L) {
                    channel.subscribe(blockUntilSubscribed = false)
                }
            } catch (error: Exception) {
                if (repository.hasValidatedNetwork()) {
                    stopwatchError = error.message ?: "Live updates are unavailable; periodic refresh will continue."
                }
            }
        }
        suspend fun refreshTerminal() {
            if (!repository.hasValidatedNetwork() || repository.hasOfflineStopwatchChanges(userId)) return
            val latest = withContext(Dispatchers.IO) {
                repository.accountStopwatchAction(userId, "get")
            }
            timer = latest.timer
            serverClockOffsetMs = latest.serverClockOffsetMs
            updateStudyTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
            stopwatchReady = true
            stopwatchError = null
        }
        try {
            while (true) {
                try {
                    refreshTerminal()
                } catch (error: Exception) {
                    if (repository.hasValidatedNetwork()) {
                        stopwatchError = error.message ?: "Your account stopwatch could not refresh."
                    }
                }
                delay(15_000L)
            }
        } finally {
            subscription.cancel()
            observer.cancel()
            SupabaseClientProvider.client.realtime.removeChannel(channel)
        }
    }

    LaunchedEffect(showAnalytics, userId, syncVersion) {
        if (showAnalytics) {
            while (true) {
                analyticsLoading = analyticsSnapshot.daily.isEmpty()
                try {
                    analyticsSnapshot = withContext(Dispatchers.IO) {
                        repository.loadAnalytics(userId)
                    }
                } catch (error: Exception) {
                } finally {
                    analyticsLoading = false
                }
                delay(15_000L)
            }
        }
    }

    fun syncInBackground() {
        scope.launch {
            withContext(Dispatchers.IO) { repository.syncPending(userId) }
        }
    }

    fun runStopwatchAction(action: String) {
        if (!stopwatchReady || stopwatchBusy) return
        if (action == "start" && selectedSubject.isNullOrBlank()) {
            subjectMenu = null
            stopwatchError = "Select a subject before starting your study session."
            return
        }
        val previous = timer
        val useOffline = !repository.hasValidatedNetwork() || repository.hasOfflineStopwatchChanges(userId)
        val estimatedNow = System.currentTimeMillis() + if (useOffline) 0L else serverClockOffsetMs
        val optimistic = when (action) {
            "start" -> previous.copy(
                startedAtMs = if (previous.startedAtMs == null) estimatedNow else previous.startedAtMs,
                runningSubject = selectedSubject ?: previous.runningSubject
            )
            "pause" -> previous.copy(elapsedMs = previous.elapsedAt(estimatedNow), startedAtMs = null, runningSubject = null)
            "reset" -> previous.copy(elapsedMs = 0L, startedAtMs = null, runningSubject = null)
            else -> previous
        }
        timer = optimistic
        updateStudyTimerNotification(appContext, optimistic, if (useOffline) 0L else serverClockOffsetMs, selectedSubject)
        stopwatchBusy = true
        stopwatchError = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (useOffline) {
                        repository.offlineStopwatchAction(userId, action, selectedSubject)
                    } else {
                        repository.accountStopwatchAction(userId, action, selectedSubject)
                    }
                }
                timer = result.timer
                serverClockOffsetMs = result.serverClockOffsetMs
                stopwatchReady = true
                updateStudyTimerNotification(appContext, result.timer, result.serverClockOffsetMs, selectedSubject)
                if (useOffline && result.timer.startedAtMs == null && repository.hasValidatedNetwork()) {
                    withContext(Dispatchers.IO) { repository.reconcileOfflineStopwatch(userId) }
                } else if (!useOffline && (action == "pause" || action == "reset")) {
                    syncInBackground()
                }
            } catch (error: Exception) {
                if (!repository.hasValidatedNetwork()) {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            repository.offlineStopwatchAction(userId, action, selectedSubject)
                        }
                        timer = result.timer
                        serverClockOffsetMs = 0L
                        stopwatchReady = true
                        updateStudyTimerNotification(appContext, result.timer, 0L, selectedSubject)
                    } catch (localError: Exception) {
                        timer = previous
                        stopwatchError = localError.message ?: "Could not save the offline timer."
                    }
                } else {
                    timer = previous
                    updateStudyTimerNotification(appContext, previous, serverClockOffsetMs, selectedSubject)
                    stopwatchError = error.message ?: "Your personal stopwatch could not sync. Try again."
                }
            } finally {
                stopwatchBusy = false
            }
        }
    }

    fun saveSubjectChanges(updated: List<StudySubject>) {
        subjects = updated
        if (selectedSubject != null && updated.none { it.name == selectedSubject }) {
            selectedSubject = null
            repository.selectSubject(userId, null)
        }
        repository.saveSubjects(userId, updated)
        syncInBackground()
    }

    fun finishInlineSubjectEdit(oldName: String) {
        val newName = inlineSubjectDraft.trim().take(32)
        val duplicate = newName.isNotBlank() && subjects.any {
            it.name.equals(newName, ignoreCase = true) && it.name != oldName
        }
        if (duplicate) {
            stopwatchError = "A subject with that name already exists."
            inlineSubjectDraft = oldName
            inlineEditingSubject = null
            return
        }
        val updated = if (newName.isBlank()) {
            subjects.filterNot { it.name == oldName }
        } else {
            subjects.map { if (it.name == oldName) it.copy(name = newName) else it }
        }
        if (selectedSubject == oldName) {
            selectedSubject = newName.ifBlank { updated.firstOrNull()?.name }
            repository.selectSubject(userId, selectedSubject)
        }
        saveSubjectChanges(updated)
        inlineEditingSubject = null
    }

    DisposableEffect(focusMode, timerRunning, timerPaused, stopwatchBusy) {
        val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!focusMode || (!timerRunning && !timerPaused) ||
            sensorManager == null || accelerometer == null
        ) {
            onDispose {}
        } else {
            var lastShakeAt = 0L
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    if (event.values.size < 3 || stopwatchBusy) return
                    val x = event.values[0].toDouble()
                    val y = event.values[1].toDouble()
                    val z = event.values[2].toDouble()
                    val magnitude = sqrt(x * x + y * y + z * z).toFloat()
                    val elapsedRealtime = SystemClock.elapsedRealtime()
                    if (magnitude > 24.5f && elapsedRealtime - lastShakeAt > 1_600L) {
                        lastShakeAt = elapsedRealtime
                        runStopwatchAction("reset")
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
            onDispose { sensorManager.unregisterListener(listener) }
        }
    }

    CoolanasGlassHost(
        settings = glassSettings,
        modifier = Modifier.fillMaxSize(),
        backdropContent = {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(
                        colors = when {
                            focusMode -> listOf(Color.Black, Color.Black, Color.Black)
                            timerRunning -> listOf(Color(0xFF070A12), Color(0xFF171322), Color(0xFF0B1A20))
                            timerPaused -> listOf(animatedBackground, Color(0xFFE8EAF4), Color(0xFFEDE4F6))
                            darkMode -> listOf(Color(0xFF0C1423), Color(0xFF17243A), Color(0xFF171827))
                            else -> listOf(Color(0xFFF2F6FD), Color(0xFFE5EEF9), Color(0xFFF0EAF9))
                        }
                    )
                )
            ) {
                if (!focusMode) Canvas(Modifier.fillMaxSize()) {
                    val firstGlow = if (darkMode) Color(0xFF5977C5).copy(alpha = 0.28f) else Color(0xFF8AB9F1).copy(alpha = 0.34f)
                    val secondGlow = if (darkMode) Color(0xFF9B64C5).copy(alpha = 0.21f) else Color(0xFFB7A0E8).copy(alpha = 0.28f)
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(firstGlow, Color.Transparent),
                            center = Offset(size.width * 0.32f, size.height * 0.22f),
                            radius = max(size.width, size.height) * 0.68f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(secondGlow, Color.Transparent),
                            center = Offset(size.width * 0.74f, size.height * 0.68f),
                            radius = max(size.width, size.height) * 0.62f
                        )
                    )
                    val ambient = activeSubjectColour.copy(alpha = if (timerRunning) 0.18f else 0.13f)
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(ambient, Color.Transparent),
                            center = Offset(size.width * 0.5f, size.height * 0.72f),
                            radius = max(size.width, size.height) * 0.72f
                        )
                    )
                    if (timerRunning) {
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF9D263A).copy(alpha = 0.18f), Color.Transparent),
                                center = Offset(size.width * 0.72f, size.height * 0.30f),
                                radius = max(size.width, size.height) * 0.58f
                            )
                        )
                    }

                }
            }
        }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = activePage,
            transitionSpec = {
                (fadeIn(tween(350, easing = FastOutSlowInEasing)) +
                    slideInHorizontally(
                        animationSpec = tween(520, easing = FastOutSlowInEasing),
                        initialOffsetX = { it / 12 }
                    )) togetherWith
                    (fadeOut(tween(250, easing = FastOutSlowInEasing)) +
                        slideOutHorizontally(
                            animationSpec = tween(420, easing = FastOutSlowInEasing),
                            targetOffsetX = { -it / 16 }
                        ))
            },
            label = "coolanas-main-page-transition"
        ) { page ->
            Box(Modifier.fillMaxSize()) {
                when (page) {
                DashboardPage.Analytics -> {
                    StudyAnalyticsScreen(
                        snapshot = analyticsSnapshot,
                        subjects = subjects,
                        timer = timer,
                        serverNowMillis = now + serverClockOffsetMs,
                        activeSubject = timer.runningSubject ?: selectedSubject ?: "Unassigned",
                        loading = analyticsLoading,
                        profileAvatar = avatar,
                        onBack = { activePage = DashboardPage.Timer },
                        onProfileClick = {
                            activePage = DashboardPage.Timer
                            accountMenuOpen = true
                        }
                    )
                }
                DashboardPage.Buckets -> StudyBucketsScreen(userId = userId)
                DashboardPage.Flashcards -> StudyFlashcardsScreen()
                DashboardPage.GlassSettings -> CoolanasGlassSettingsScreen(
                    settings = glassSettings,
                    onSettingsChange = { updated ->
                        glassSettings = updated
                        updated.save(appContext)
                    },
                    onBack = { activePage = DashboardPage.Timer }
                )
                DashboardPage.Timer -> {
        AnimatedVisibility(
            visible = entryVisible && !timerRunning && !focusMode && activePage != DashboardPage.GlassSettings,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 18.dp, end = 20.dp),
            enter = fadeIn(tween(750, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.86f, animationSpec = tween(850, easing = FastOutSlowInEasing)) +
                slideInVertically(initialOffsetY = { -18 }, animationSpec = tween(850, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(320, easing = FastOutSlowInEasing)) +
                scaleOut(targetScale = 0.86f, animationSpec = tween(320, easing = FastOutSlowInEasing)) +
                slideOutVertically(targetOffsetY = { -12 }, animationSpec = tween(320, easing = FastOutSlowInEasing))
        ) {
            Surface(
                modifier = Modifier
                    .size(44.dp)
                    .shadow(5.dp, CircleShape)
                    .coolanasGlassClickable(shape = CircleShape) { accountMenuOpen = true },
                shape = CircleShape,
                color = if (darkMode) Color(0xFF303238) else Color(0xFFEEEEEE),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (darkMode) Color(0xFF555861) else Color(0xFFD5D5D5)
                )
            ) {
                if (avatar != null) {
                    androidx.compose.foundation.Image(
                        bitmap = avatar!!.asImageBitmap(),
                        contentDescription = "Account menu",
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = accountProfile.name.trim().firstOrNull()?.uppercase() ?: "?",
                            color = mainText,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = entryVisible && !showAnalytics,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(900, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.88f, animationSpec = tween(950, easing = FastOutSlowInEasing)) +
                slideInVertically(initialOffsetY = { 22 }, animationSpec = tween(950, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(320, easing = FastOutSlowInEasing))
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(if (focusMode) 0.96f else 0.9f)
                    .widthIn(max = if (focusMode) 1200.dp else if (timerRunning) 490.dp else 390.dp)
                    .graphicsLayer {
                        scaleX = timerScale
                        scaleY = timerScale
                    }
                    .animateContentSize(tween(550, easing = FastOutSlowInEasing))
                    .then(
                        if (focusMode) Modifier
                        else Modifier.coolanasLiquidGlass(
                            shape = RoundedCornerShape(22.dp),
                            opacityMultiplier = 1.20f
                        )
                    ),
                shape = if (focusMode) RoundedCornerShape(0.dp) else RoundedCornerShape(22.dp),
                color = Color.Transparent,
                border = if (focusMode) null else androidx.compose.foundation.BorderStroke(
                    0.8.dp,
                    Color.White.copy(alpha = if (darkMode) 0.14f else 0.30f)
                ),
                tonalElevation = 0.dp
            ) {
                Box(
                    modifier = Modifier.padding(
                        horizontal = if (focusMode) 0.dp else if (timerRunning) 20.dp else 14.dp,
                        vertical = if (focusMode) 0.dp else if (timerRunning) 18.dp else 13.dp
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .height(if (focusMode) 190.dp else if (timerRunning) 54.dp else 46.dp)
                            .graphicsLayer { alpha = timerDigitsAlpha.value }
                            .clickable(enabled = stopwatchReady && !stopwatchBusy) {
                                scope.launch {
                                    timerDigitsAlpha.snapTo(0.34f)
                                    timerDigitsAlpha.animateTo(
                                        1f,
                                        animationSpec = tween(
                                            640,
                                            easing = CubicBezierEasing(0.16f, 1f, 0.30f, 1f)
                                        )
                                    )
                                }
                                runStopwatchAction(if (timerRunning) "pause" else "start")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedTimerDigits(
                            value = formatStudyTime(timer.elapsedAt(now + serverClockOffsetMs)),
                            fontSize = if (focusMode) {
                                (screenWidthDp * 0.155f).coerceIn(62f, 132f).sp
                            } else if (timerRunning) 27.sp else 34.sp,
                            color = when {
                                focusMode && timerPaused -> Color(0xFFE6BD36)
                                focusMode || timerRunning -> Color.White
                                darkMode && !timerRunning && !timerPaused -> Color(0xFFF6F6F7)
                                else -> Color(0xFF171717)
                            },
                            letterSpacing = if (focusMode) (-2.6).sp else (-1.8).sp
                        )
                    }
                    if (!focusMode) Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (timerRunning) 54.dp else 46.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TimerControlButton(
                            contentDescription = "Reset timer",
                            size = if (timerRunning) 42.dp else 38.dp,
                            enabled = stopwatchReady && !stopwatchBusy,
                            background = Color.White,
                            foreground = Color(0xFF555555),
                            onClick = {
                                accountMenuOpen = false
                                subjectMenu = null
                                runStopwatchAction("reset")
                            },
                            icon = TimerControlIcon.Reset
                        )
                        TimerControlButton(
                            contentDescription = if (timerRunning) "Pause timer" else "Start timer",
                            size = if (timerRunning) 54.dp else 46.dp,
                            background = if (timerPaused) Color(0xFFD6B84E) else Color(0xFF171717),
                            foreground = if (timerPaused) Color(0xFF17140A) else Color.White,
                            onClick = {
                                scope.launch {
                                    timerDigitsAlpha.snapTo(0.34f)
                                    timerDigitsAlpha.animateTo(
                                        1f,
                                        animationSpec = tween(
                                            640,
                                            easing = CubicBezierEasing(0.16f, 1f, 0.30f, 1f)
                                        )
                                    )
                                }
                                runStopwatchAction(if (timerRunning) "pause" else "start")
                            },
                            icon = if (timerRunning) TimerControlIcon.Pause else TimerControlIcon.Play,
                            enabled = stopwatchReady && !stopwatchBusy &&
                                (timerRunning || !selectedSubject.isNullOrBlank())
                        )
                    }
                }
            }
        }

        if (!stopwatchError.isNullOrBlank()) {
            Text(
                text = stopwatchError.orEmpty(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 22.dp, vertical = 18.dp),
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }

        val shownSubject = activeSubjectName
        AnimatedVisibility(
            visible = entryVisible && !focusMode && !shownSubject.isNullOrBlank() && (timerRunning || timerPaused),
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = if (timerPaused) 73.dp else 72.dp),
            enter = fadeIn(tween(500, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.9f, animationSpec = tween(500, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(300, easing = FastOutSlowInEasing)) +
                scaleOut(targetScale = 0.9f, animationSpec = tween(300, easing = FastOutSlowInEasing))
        ) {
            val colourIndex = subjects.firstOrNull { it.name == shownSubject }?.color ?: 0
            Surface(
                shape = CircleShape,
                color = Color(StudySyncManager.subjectPalette[colourIndex]),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD8D8D8))
            ) {
                Text(
                    text = shownSubject.orEmpty(),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = Color(0xFF555555),
                    fontSize = 12.sp
                )
            }
        }

        AnimatedVisibility(
            visible = entryVisible && !timerRunning && !focusMode,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = if (timerPaused) 160.dp else 68.dp),
            enter = fadeIn(tween(650, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.88f, animationSpec = tween(700, easing = FastOutSlowInEasing)) +
                slideInVertically(initialOffsetY = { 16 }, animationSpec = tween(700, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(320, easing = FastOutSlowInEasing)) +
                scaleOut(targetScale = 0.88f, animationSpec = tween(320, easing = FastOutSlowInEasing)) +
                slideOutVertically(targetOffsetY = { 12 }, animationSpec = tween(320, easing = FastOutSlowInEasing))
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(subjects, key = { it.name }) { subject ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val chosen = selectedSubject == subject.name
                        Surface(
                            modifier = Modifier
                                .coolanasLiquidGlass(shape = CircleShape, opacityMultiplier = 0.92f)
                                .clip(CircleShape)
                                .alpha(if (connectionOnline) 1f else 0.35f)
                                .combinedClickable(
                                    interactionSource = remember(subject.name) {
                                        androidx.compose.foundation.interaction.MutableInteractionSource()
                                    },
                                    indication = null,
                                    enabled = connectionOnline,
                                    onClick = {
                                        inlineEditingSubject?.let { finishInlineSubjectEdit(it) }
                                        selectedSubject = subject.name
                                        repository.selectSubject(userId, subject.name)
                                        colourEditingSubject = null
                                    },
                                    onDoubleClick = {
                                        colourEditingSubject = null
                                        inlineEditingSubject = subject.name
                                        inlineSubjectDraft = subject.name
                                    },
                                    onLongClick = {
                                        colourEditingSubject =
                                            if (colourEditingSubject == subject.name) null else subject.name
                                    }
                                ),
                            shape = CircleShape,
                            color = (if (chosen || !darkMode) {
                                Color(StudySyncManager.subjectPalette[subject.color])
                            } else {
                                Color(0xFF303238)
                            }).copy(alpha = if (chosen) 0.42f else 0.26f),
                            border = androidx.compose.foundation.BorderStroke(
                                if (chosen) 2.dp else 1.dp,
                                if (chosen) Color(0xFF333333) else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            if (inlineEditingSubject == subject.name) {
                                BasicTextField(
                                    value = inlineSubjectDraft,
                                    onValueChange = { inlineSubjectDraft = it.take(32) },
                                    modifier = Modifier
                                        .focusRequester(inlineSubjectFocusRequester)
                                        .widthIn(min = 34.dp, max = 124.dp)
                                        .padding(horizontal = 11.dp, vertical = 7.dp),
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = if (chosen) Color(0xFF24212A) else Color(0xFFF2F2F4),
                                        fontSize = 12.sp
                                    ),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = { finishInlineSubjectEdit(subject.name) }
                                    )
                                )
                            } else {
                                Text(
                                    text = subject.name,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                    color = if (chosen) Color(0xFF444444) else Color(0xFFEAEAEA),
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = colourEditingSubject == subject.name,
                            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(180)),
                            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.92f, animationSpec = tween(140))
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .coolanasLiquidGlass(shape = RoundedCornerShape(18.dp), opacityMultiplier = 0.96f)
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StudySyncManager.subjectPalette.forEachIndexed { index, paletteColour ->
                                    Surface(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .coolanasGlassClickable(shape = CircleShape, enabled = connectionOnline, tint = Color(paletteColour)) {
                                                val updated = subjects.map {
                                                    if (it.name == subject.name) it.copy(color = index) else it
                                                }
                                                saveSubjectChanges(updated)
                                                colourEditingSubject = null
                                            },
                                        shape = CircleShape,
                                        color = Color(paletteColour),
                                        border = androidx.compose.foundation.BorderStroke(
                                            if (subject.color == index) 2.dp else 1.dp,
                                            if (subject.color == index) Color(0xFF333333) else Color(0xFFBBBBBB)
                                        )
                                    ) {}
                                }
                                Text(
                                    "×",
                                    modifier = Modifier.coolanasGlassClickable(shape = CircleShape, enabled = connectionOnline) {
                                        saveSubjectChanges(subjects.filterNot { it.name == subject.name })
                                        colourEditingSubject = null
                                    }.padding(horizontal = 5.dp),
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
                item {
                    Surface(
                        modifier = Modifier
                            .size(30.dp)
                            .alpha(if (connectionOnline) 1f else 0.35f)
                            .coolanasGlassClickable(shape = CircleShape, enabled = connectionOnline, tint = Color(0xFF303238)) {
                                if (subjects.size < 40) {
                                    val base = "New subject"
                                    var candidate = base
                                    var suffix = 2
                                    while (subjects.any { it.name.equals(candidate, ignoreCase = true) }) {
                                        candidate = "$base $suffix"
                                        suffix++
                                    }
                                    val updated = subjects + StudySubject(candidate, 0)
                                    selectedSubject = candidate
                                    repository.selectSubject(userId, candidate)
                                    saveSubjectChanges(updated)
                                    inlineSubjectDraft = candidate
                                    inlineEditingSubject = candidate
                                }
                            },
                        shape = CircleShape,
                        color = Color.Transparent,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            Color(0xFF62656D)
                        )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("+", fontSize = 19.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
                }
            }
        }
                }
            }

        val connectionDotColor = when {
            !connectionOnline -> Color(0xFFE53935)
            reconnecting -> Color(0xFFFFC107)
            greenConnectedUntil > SystemClock.elapsedRealtime() -> if (greenFlashOn) Color(0xFF20C45A) else Color.White
            else -> Color.Transparent
        }
        if (connectionDotColor != Color.Transparent) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 20.dp, top = 20.dp)
                    .size(7.dp)
                    .background(connectionDotColor, CircleShape)
            )
        }

        if (accountMenuOpen) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = { accountMenuOpen = false }
                        )
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 82.dp, end = 18.dp)
                        .width(270.dp)
                        .coolanasLiquidGlass(shape = RoundedCornerShape(22.dp), opacityMultiplier = 1f)
                        .clip(RoundedCornerShape(22.dp))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        ),
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Transparent,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.24f)
                    ),
                    tonalElevation = 0.dp,
                    shadowElevation = 7.dp
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            accountProfile.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Focus mode",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Landscape, black screen and shake to reset",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 10.sp
                                )
                            }
                            Switch(
                                checked = focusMode,
                                onCheckedChange = { enabled ->
                                    focusMode = enabled
                                    appContext.getSharedPreferences("coolanas_ui", Context.MODE_PRIVATE)
                                        .edit()
                                        .putBoolean("focus_mode_$userId", enabled)
                                        .apply()
                                    if (enabled) accountMenuOpen = false
                                }
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    accountMenuOpen = false
                                    activePage = DashboardPage.Guide
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Guide", color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().height(1.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        ) {}
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    accountMenuOpen = false
                                    activePage = DashboardPage.GlassSettings
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("◇", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
                            Column {
                                Text("Liquid Glass settings", color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Refraction, blur and motion", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                            }
                        }
                        Text(
                            "Sign out",
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (connectionOnline) 1f else 0.35f)
                                .clip(CircleShape)
                                .clickable(enabled = connectionOnline) {
                                    accountMenuOpen = false
                                    onSignOut()
                                }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = activePage != DashboardPage.GlassSettings &&
                !timerRunning && !focusMode,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
            enter = fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(520, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(260, easing = FastOutSlowInEasing)) +
                slideOutVertically(targetOffsetY = { it / 3 }, animationSpec = tween(260, easing = FastOutSlowInEasing))
        ) {
            CoolanasBottomNavigation(
                activePage = activePage,
                onSelect = { page ->
                    activePage = page
                    accountMenuOpen = false
                    subjectMenu = null
                    inlineEditingSubject?.let { finishInlineSubjectEdit(it) }
                }
            )
        }
        }
    }
}

@Composable
private fun OfflineStatusGuideScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            "Guide",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 25.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            "The small dot at the top-left shows your connection.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp
        )
        Text("Red", color = Color(0xFFE53935), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "You are offline. You can still use the timer. Your study time is saved on your phone with the date and time. Subjects and sign out are unavailable.",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp
        )
        Text("Yellow", color = Color(0xFFFFB300), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Your internet is back. The app is reconnecting and sending your saved study time.",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp
        )
        Text("Green", color = Color(0xFF20A85A), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "The app is connected again. The green dot flashes for 10 seconds, then disappears.",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp
        )
        Text(
            "No dot means the app is connected and working normally. Saved offline time is added to your web analytics after the connection returns.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp
        )
        Text(
            "Back",
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onBack)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            color = MaterialTheme.colorScheme.primary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun AnimatedTimerDigits(
    value: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    color: Color,
    letterSpacing: androidx.compose.ui.unit.TextUnit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        value.forEachIndexed { index, digit ->
            AnimatedContent(
                targetState = digit,
                transitionSpec = {
                    (
                        slideInVertically(
                            animationSpec = tween(
                                260,
                                easing = CubicBezierEasing(0.16f, 1f, 0.30f, 1f)
                            ),
                            initialOffsetY = { height -> height }
                        ) + fadeIn(tween(210))
                    ) togetherWith (
                        slideOutVertically(
                            animationSpec = tween(
                                220,
                                easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
                            ),
                            targetOffsetY = { height -> -height }
                        ) + fadeOut(tween(180))
                    )
                },
                label = "stopwatch-digit-$index"
            ) { shownDigit ->
                Text(
                    text = shownDigit.toString(),
                    fontSize = fontSize,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = letterSpacing,
                    color = color,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

private enum class TimerControlIcon { Reset, Play, Pause }

@Composable
private fun TimerControlButton(
    contentDescription: String,
    size: Dp,
    background: Color,
    foreground: Color,
    icon: TimerControlIcon,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(size)
            .coolanasGlassClickable(shape = CircleShape, enabled = enabled, tint = background.copy(alpha = if (enabled) 0.80f else 0.25f), onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        shape = CircleShape,
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(
            0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.52f)
        )
    ) {
        Canvas(Modifier.padding(if (icon == TimerControlIcon.Play) 14.dp else 12.dp)) {
            val canvasSize = this.size
            when (icon) {
                TimerControlIcon.Reset -> drawResetIcon(foreground)
                TimerControlIcon.Play -> {
                    val path = Path().apply {
                        moveTo(canvasSize.width * 0.22f, canvasSize.height * 0.08f)
                        lineTo(canvasSize.width * 0.88f, canvasSize.height * 0.5f)
                        lineTo(canvasSize.width * 0.22f, canvasSize.height * 0.92f)
                        close()
                    }
                    drawPath(path, foreground)
                }
                TimerControlIcon.Pause -> {
                    drawRoundRect(
                        foreground,
                        topLeft = Offset(canvasSize.width * 0.16f, canvasSize.height * 0.08f),
                        size = androidx.compose.ui.geometry.Size(canvasSize.width * 0.24f, canvasSize.height * 0.84f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
                    )
                    drawRoundRect(
                        foreground,
                        topLeft = Offset(canvasSize.width * 0.60f, canvasSize.height * 0.08f),
                        size = androidx.compose.ui.geometry.Size(canvasSize.width * 0.24f, canvasSize.height * 0.84f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawResetIcon(colour: Color) {
    val strokeWidth = size.minDimension * 0.105f
    drawArc(
        color = colour,
        startAngle = -48f,
        sweepAngle = 302f,
        useCenter = false,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        topLeft = Offset(size.width * 0.12f, size.height * 0.12f),
        size = androidx.compose.ui.geometry.Size(size.width * 0.76f, size.height * 0.76f)
    )
    val arrow = Path().apply {
        moveTo(size.width * 0.57f, size.height * 0.04f)
        lineTo(size.width * 0.96f, size.height * 0.07f)
        lineTo(size.width * 0.77f, size.height * 0.37f)
        close()
    }
    drawPath(arrow, colour)
}

@Composable
private fun CoolanasBottomNavigation(
    activePage: DashboardPage,
    onSelect: (DashboardPage) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple(DashboardPage.Timer, "Timer", "◷"),
        Triple(DashboardPage.Analytics, "Analytics", "▥"),
        Triple(DashboardPage.Buckets, "Buckets", "▤"),
        Triple(DashboardPage.Flashcards, "Flashcards", "▣")
    )
    Surface(
        modifier = modifier
            .fillMaxWidth(0.88f)
            .widthIn(max = 380.dp)
            .height(60.dp)
            .clip(RoundedCornerShape(30.dp))
            .coolanasLiquidGlass(shape = RoundedCornerShape(30.dp), opacityMultiplier = 0.88f),
        shape = RoundedCornerShape(30.dp),
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(
            0.7.dp, Color.White.copy(alpha = 0.16f)
        ),
        tonalElevation = 0.dp,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (page, label, symbol) ->
                val selected = activePage == page
                val iconTint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(25.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            else Color.Transparent
                        )
                        .clickable { onSelect(page) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(symbol, color = iconTint, fontSize = 18.sp)
                    Text(
                        label,
                        color = iconTint,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

private fun formatStudyTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}
