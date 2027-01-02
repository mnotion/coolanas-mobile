package com.coolanas.app

import androidx.activity.compose.BackHandler

import android.app.Activity
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.sqrt

private enum class ArgonConnectionDot { RED, YELLOW, GREEN, WHITE, NONE }

private val ArgonSubjectPalette = listOf(
    Color(0xFFE7E7E7),
    Color(0xFFF6CACA),
    Color(0xFFF6DFAA),
    Color(0xFFD9EDBD),
    Color(0xFFC9E7EF),
    Color(0xFFD7D0F2),
    Color(0xFFF0CCE8)
)

internal fun argonOptimisticTimerState(
    current: StudyTimerState,
    action: String,
    actionTimeMs: Long,
    subject: String?
): StudyTimerState = when (action) {
    "start" -> current.copy(startedAtMs = actionTimeMs, runningSubject = subject)
    "pause" -> current.copy(
        elapsedMs = current.elapsedAt(actionTimeMs),
        startedAtMs = null,
        runningSubject = null
    )
    "reset" -> current.copy(elapsedMs = 0L, startedAtMs = null, runningSubject = null)
    else -> throw IllegalArgumentException("Unsupported optimistic stopwatch action.")
}

private fun argonFormatTime(milliseconds: Long): String {
    val total = (milliseconds.coerceAtLeast(0L) / 1000L)
    val hours = total / 3600L
    val minutes = (total % 3600L) / 60L
    val seconds = total % 60L
    return listOf(hours, minutes, seconds).joinToString(":") { value ->
        value.toString().padStart(2, '0')
    }
}

private val ArgonExponentialEaseOut = Easing { fraction ->
    (1.0 - 2.0.pow(-10.0 * fraction.toDouble())).toFloat()
}

private fun setArgonWindowMode(activity: Activity, immersive: Boolean, landscape: Boolean) {
    activity.requestedOrientation = if (landscape) {
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    val window = activity.window
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    if (immersive) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
        WindowCompat.setDecorFitsSystemWindows(window, true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.argonPressClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    pressedScale: Float = 0.95f
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = tween(if (pressed) 75 else 145),
        label = "argon-button-press"
    )
    val scaled = this.graphicsLayer { scaleX = scale; scaleY = scale }
    return if (onLongClick == null) {
        scaled.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    } else {
        scaled.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick
        )
    }
}

@Composable
private fun ArgonProfileMenuAction(
    label: String,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        modifier = if (enabled) {
            Modifier.fillMaxWidth().argonPressClickable(onClick, pressedScale = 0.985f)
        } else {
            Modifier.fillMaxWidth()
        },
        shape = RoundedCornerShape(15.dp),
        color = Color.Transparent
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            color = when {
                !enabled -> Color(0xFFB8B8B8)
                destructive -> Color(0xFFB23A3A)
                else -> Color(0xFF242126)
            },
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ArgonSubjectMenuAction(
    label: String,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        modifier = if (enabled) {
            Modifier.width(88.dp).argonPressClickable(onClick, pressedScale = 0.96f)
        } else {
            Modifier.width(88.dp)
        },
        shape = RoundedCornerShape(14.dp),
        color = Color.Transparent
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 12.dp),
            color = when {
                !enabled -> Color(0xFFB8B8B8)
                destructive -> Color(0xFFB23A3A)
                else -> Color(0xFF242126)
            },
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

private fun argonDateKey(): String = LocalDate.now().toString()

internal fun updateArgonTimerNotification(
    context: Context,
    timer: StudyTimerState,
    clockOffsetMs: Long,
    selectedSubject: String?
) {
    val elapsed = timer.elapsedAt(System.currentTimeMillis() + clockOffsetMs)
    if (timer.startedAtMs != null || elapsed > 0L) {
        val subject = timer.runningSubject ?: selectedSubject ?: "Studying"
        if (CoolanasAppRuntime.isForeground || StudyTimerNotificationService.isRunningForeground) {
            StudyTimerNotificationService.show(
                context, elapsed, subject, isRunning = timer.startedAtMs != null
            )
        } else {
            ArgonappNotifications.showBackgroundTimer(
                context, elapsed, subject, isRunning = timer.startedAtMs != null
            )
        }
    } else {
        StudyTimerNotificationService.hide(context)
        ArgonappNotifications.clearTimer(context)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StudyDashboardScreen(
    userId: String,
    repository: StudySyncManager,
    syncVersion: Int,
    accountProfile: ArgonappAccountProfile,
    onSignOut: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val localContext = LocalContext.current
    val appContext = localContext.applicationContext
    val hostActivity = localContext as? Activity
    val sensorManager = remember(localContext) {
        localContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }
    val timerStartAlpha = remember { Animatable(1f) }
    val focusPreferences = remember(userId) {
        appContext.getSharedPreferences("argon_dashboard_preferences", Context.MODE_PRIVATE)
    }

    var subjects by remember(userId) {
        mutableStateOf(repository.cachedSubjects(userId) ?: StudySyncManager.defaultSubjects)
    }
    var selectedSubject by remember(userId) {
        mutableStateOf(repository.selectedSubject(userId) ?: (repository.cachedSubjects(userId) ?: StudySyncManager.defaultSubjects).firstOrNull()?.name)
    }
    var subjectsEditable by remember(userId) { mutableStateOf(true) }
    var validatedNetwork by remember(userId) { mutableStateOf(repository.hasValidatedNetwork()) }
    var reconnecting by remember(userId) { mutableStateOf(false) }
    var reconnectGreenUntilMs by remember(userId) { mutableLongStateOf(0L) }
    var reconnectGreenOn by remember(userId) { mutableStateOf(true) }
    var reconnectSyncSucceeded by remember(userId) { mutableStateOf(false) }
    var reconnectRetryAtMs by remember(userId) { mutableLongStateOf(0L) }
    var previousOfflineRecordingDotVisible by remember(userId) {
        mutableStateOf(repository.shouldShowOfflineRecordingDot(userId))
    }
    var timer by remember(userId) { mutableStateOf(repository.timerState(userId)) }
    var clockOffsetMs by remember(userId) {
        mutableLongStateOf(repository.cachedServerClockOffsetMs(userId))
    }
    var now by remember(userId) { mutableLongStateOf(System.currentTimeMillis()) }
    var timerReady by remember(userId) { mutableStateOf(false) }
    var timerActionVersion by remember(userId) {
        mutableIntStateOf(repository.stopwatchActionVersion(userId))
    }
    var timerActionsPending by remember(userId) {
        mutableIntStateOf(if (repository.hasPendingStopwatchAction(userId)) 1 else 0)
    }
    var offlineRecordingDotVisible by remember(userId) {
        mutableStateOf(repository.shouldShowOfflineRecordingDot(userId))
    }
    var connectionDot by remember(userId) {
        mutableStateOf(
            if (!repository.hasValidatedNetwork() && repository.shouldShowOfflineRecordingDot(userId)) {
                ArgonConnectionDot.RED
            } else {
                ArgonConnectionDot.NONE
            }
        )
    }
    var resetFeedback by remember(userId) { mutableStateOf(false) }
    var statusMessage by remember(userId) { mutableStateOf<String?>(null) }
    var avatar by remember(userId) { mutableStateOf(repository.cachedProfileAvatar(userId)) }
    var addSubjectDialog by remember(userId) { mutableStateOf(false) }
    var subjectDraft by remember(userId) { mutableStateOf("") }
    var editingSubject by remember(userId) { mutableStateOf<String?>(null) }
    var subjectMenu by remember(userId) { mutableStateOf<String?>(null) }
    var colourMenuSubject by remember(userId) { mutableStateOf<String?>(null) }
    var profileMenu by remember(userId) { mutableStateOf(false) }
    var focusModeEnabled by remember(userId) {
        mutableStateOf(focusPreferences.getBoolean("focus_mode_enabled_$userId", false))
    }
    var focusModeActive by remember(userId) { mutableStateOf(false) }
    var guideVisible by remember(userId) { mutableStateOf(false) }
    var entryVisible by remember(userId) { mutableStateOf(false) }

    val darkMode = false
    val canEditSubjects = validatedNetwork && subjectsEditable
    val timerRunning = timer.startedAtMs != null
    val timerPaused = !timerRunning && timer.elapsedMs > 0L
    val focusMode = focusModeActive
    val activeSubject = timer.runningSubject ?: selectedSubject
    val selectedSubjectRingColor by animateColorAsState(
        targetValue = if (timerRunning || timerPaused) Color.White else Color(0xFF222222),
        animationSpec = tween(340, easing = FastOutSlowInEasing),
        label = "argon-subject-selection-ring"
    )
    val pageBackground = when {
        focusMode -> Color.Black
        timerRunning -> Color(0xFF201D22)
        timerPaused -> Color(0xFFB29D4A)
        darkMode -> Color(0xFF17191D)
        else -> Color(0xFFDEDEDE)
    }
    val animatedBackground by animateColorAsState(
        targetValue = pageBackground,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "argon-dashboard-background"
    )
    val primaryText = when {
        focusMode && timerPaused -> Color(0xFFFFD54A)
        timerRunning || timerPaused || focusMode -> Color.White
        else -> MaterialTheme.colorScheme.onBackground
    }
    val secondaryText = if (timerRunning || timerPaused) Color.White.copy(alpha = 0.68f) else Color(0xFF6C6C6C)

    LaunchedEffect(userId, focusModeEnabled) {
        focusPreferences.edit()
            .putBoolean("focus_mode_enabled_$userId", focusModeEnabled)
            .apply()
    }
    LaunchedEffect(hostActivity, focusModeActive) {
        hostActivity?.let { setArgonWindowMode(it, immersive = true, landscape = focusModeActive) }
    }
    DisposableEffect(hostActivity) {
        onDispose { hostActivity?.let { setArgonWindowMode(it, immersive = false, landscape = false) } }
    }
    BackHandler(enabled = profileMenu) { profileMenu = false }
    BackHandler(enabled = guideVisible) { guideVisible = false }
    BackHandler(enabled = focusModeActive && !guideVisible) { focusModeActive = false }

    fun updateSubjects(updated: List<StudySubject>) {
        if (!canEditSubjects) return
        subjects = updated
        if (selectedSubject != null && updated.none { it.name == selectedSubject }) {
            selectedSubject = null
            repository.selectSubject(userId, null)
        }
        repository.saveSubjects(userId, updated)
    }

    fun saveSubjectDraft(oldName: String?) {
        if (!canEditSubjects) return
        val name = subjectDraft.trim()
        if (name.isBlank()) {
            statusMessage = "Enter a subject name."
            return
        }
        if (subjects.any { it.name.equals(name, ignoreCase = true) && it.name != oldName }) {
            statusMessage = "A subject with that name already exists."
            return
        }
        val updated = if (oldName == null) {
            subjects + StudySubject(name, 0)
        } else {
            subjects.map { if (it.name == oldName) it.copy(name = name) else it }
        }
        if (oldName == null || selectedSubject == oldName) {
            selectedSubject = name
            repository.selectSubject(userId, name)
        }
        updateSubjects(updated)
        subjectDraft = ""
        editingSubject = null
        addSubjectDialog = false
        subjectMenu = null
        statusMessage = null
    }

    fun runStopwatchAction(action: String) {
        if (action !in setOf("toggle", "start", "pause", "reset")) return

        // The dashboard and notification use this same persisted action preparation
        // and enqueue the same ordered worker for the same account RPC.
        val prepared = repository.prepareStopwatchAction(
            userId = userId,
            requestedAction = action,
            selectedSubjectOverride = selectedSubject
        )
        if (prepared == null) {
            statusMessage = if (selectedSubject.isNullOrBlank()) {
                "Select a subject before starting your study session."
            } else {
                "Could not save the timer locally. Try again."
            }
            return
        }

        timer = prepared.timer
        timerReady = true
        offlineRecordingDotVisible = repository.shouldShowOfflineRecordingDot(userId)
        statusMessage = null
        timerActionVersion = prepared.version
        timerActionsPending = 1
        updateArgonTimerNotification(
            appContext,
            prepared.timer,
            repository.cachedServerClockOffsetMs(userId),
            prepared.subject
        )

        if (prepared.action == "start") {
            focusModeActive = focusModeEnabled
            scope.launch {
                timerStartAlpha.snapTo(0f)
                timerStartAlpha.animateTo(
                    1f,
                    animationSpec = tween(720, easing = ArgonExponentialEaseOut)
                )
            }
        }

        TimerNotificationActionWorker.enqueue(appContext, userId, prepared)
    }

    DisposableEffect(userId) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent?) {
                if (intent?.getStringExtra(TimerNotificationActionWorker.KEY_USER_ID) != userId) return
                val nextVersion = intent.getIntExtra(
                    TimerNotificationActionWorker.KEY_VERSION,
                    repository.stopwatchActionVersion(userId)
                )
                if (nextVersion < timerActionVersion) return

                timerActionVersion = nextVersion
                timer = repository.timerState(userId)
                clockOffsetMs = repository.cachedServerClockOffsetMs(userId)
                timerReady = true
                timerActionsPending = if (repository.hasPendingStopwatchAction(userId)) 1 else 0
                offlineRecordingDotVisible = repository.shouldShowOfflineRecordingDot(userId)
                updateArgonTimerNotification(
                    appContext,
                    timer,
                    clockOffsetMs,
                    timer.runningSubject ?: timer.selectedSubject ?: selectedSubject
                )
                if (timer.startedAtMs != null && focusModeEnabled) {
                    focusModeActive = true
                }
            }
        }
        val filter = IntentFilter(TimerNotificationActionWorker.ACTION_TIMER_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            localContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            localContext.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching { localContext.unregisterReceiver(receiver) }
        }
    }

    DisposableEffect(focusModeActive, timerRunning, timerPaused) {
        if (!focusMode) {
            onDispose { }
        } else {
            val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accelerometer == null) {
                onDispose { }
            } else {
                var lastShakeAt = 0L
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        val values = event?.values ?: return
                        val magnitude = sqrt((values[0] * values[0] + values[1] * values[1] + values[2] * values[2]).toDouble()).toFloat()
                        val nowMs = System.currentTimeMillis()
                        if (focusModeActive && magnitude > 17f && nowMs - lastShakeAt > 1_200L) {
                            lastShakeAt = nowMs
                            focusModeActive = false
                        }
                    }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
                onDispose { sensorManager.unregisterListener(listener) }
            }
        }
    }

    LaunchedEffect(userId) {
        entryVisible = false
        delay(70L)
        entryVisible = true
        if (!repository.hasValidatedNetwork()) {
            timer = repository.timerState(userId)
            clockOffsetMs = repository.cachedServerClockOffsetMs(userId)
            timerReady = true
            statusMessage = null
            updateArgonTimerNotification(appContext, timer, clockOffsetMs, selectedSubject)
        } else {
            try {
                val requestVersion = timerActionVersion
                val result = withContext(Dispatchers.IO) {
                    repository.accountStopwatchAction(userId, "get")
                }
                clockOffsetMs = result.serverClockOffsetMs
                if (requestVersion == timerActionVersion && timerActionsPending == 0) {
                    timer = result.timer
                    timerReady = true
                    statusMessage = null
                    updateArgonTimerNotification(appContext, result.timer, result.serverClockOffsetMs, selectedSubject)
                }
            } catch (_: Exception) {
                // The local stopwatch cache keeps the timer usable if the server cannot be reached.
                timer = repository.timerState(userId)
                clockOffsetMs = repository.cachedServerClockOffsetMs(userId)
                timerReady = true
                statusMessage = null
                updateArgonTimerNotification(appContext, timer, clockOffsetMs, selectedSubject)
            }
        }
        val loadedSubjects = withContext(Dispatchers.IO) { repository.loadSubjects(userId) }
        subjects = loadedSubjects.subjects
        subjectsEditable = loadedSubjects.editable && repository.hasValidatedNetwork()
        validatedNetwork = repository.hasValidatedNetwork()
        if (selectedSubject != null && subjects.none { it.name == selectedSubject }) {
            selectedSubject = null
            repository.selectSubject(userId, null)
        }
        avatar = withContext(Dispatchers.IO) {
            repository.loadProfileAvatar(userId, accountProfile.googleAvatarUrl)
        }
        withContext(Dispatchers.IO) { repository.syncPending(userId) }
        offlineRecordingDotVisible = repository.shouldShowOfflineRecordingDot(userId)
        validatedNetwork = repository.hasValidatedNetwork()
    }

    LaunchedEffect(userId, syncVersion) {
        if (syncVersion > 0) {
            reconnecting = true
            reconnectSyncSucceeded = false
            reconnectRetryAtMs = 0L
            reconnectGreenUntilMs = 0L
            runCatching {
                val requestVersion = timerActionVersion
                val latest = withContext(Dispatchers.IO) {
                    repository.accountStopwatchAction(userId, "get")
                }
                clockOffsetMs = latest.serverClockOffsetMs
                if (requestVersion == timerActionVersion && timerActionsPending == 0) {
                    timer = latest.timer
                    timerReady = true
                    updateArgonTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
                }
            }
            runCatching {
                val loaded = withContext(Dispatchers.IO) { repository.loadSubjects(userId) }
                subjects = loaded.subjects
                subjectsEditable = loaded.editable && repository.hasValidatedNetwork()
            }
            val synced = withContext(Dispatchers.IO) { repository.syncPending(userId) }
            offlineRecordingDotVisible = repository.shouldShowOfflineRecordingDot(userId)
            validatedNetwork = repository.hasValidatedNetwork()
            reconnectSyncSucceeded = synced && validatedNetwork && !offlineRecordingDotVisible
            if (!reconnectSyncSucceeded) reconnecting = true
        }
    }

    LaunchedEffect(userId, activeSubject) {
        while (true) {
            val pollNow = System.currentTimeMillis()
            now = pollNow
            validatedNetwork = repository.hasValidatedNetwork()
            val connecting = repository.isConnectionReconnecting()
            offlineRecordingDotVisible = repository.shouldShowOfflineRecordingDot(userId)
            if (validatedNetwork && previousOfflineRecordingDotVisible && !offlineRecordingDotVisible) {
                reconnectSyncSucceeded = true
            }
            previousOfflineRecordingDotVisible = offlineRecordingDotVisible

            if (
                validatedNetwork &&
                reconnecting &&
                !offlineRecordingDotVisible &&
                !reconnectSyncSucceeded &&
                pollNow >= reconnectRetryAtMs
            ) {
                reconnectRetryAtMs = pollNow + 5_000L
                reconnectSyncSucceeded = withContext(Dispatchers.IO) {
                    repository.syncPending(userId)
                }
            }

            if (connecting || (validatedNetwork && offlineRecordingDotVisible)) {
                reconnecting = true
            } else if (!validatedNetwork) {
                reconnecting = false
                reconnectGreenUntilMs = 0L
            } else if (reconnecting && !offlineRecordingDotVisible && reconnectSyncSucceeded) {
                reconnecting = false
                reconnectSyncSucceeded = false
                reconnectGreenUntilMs = pollNow + 10_000L
            }

            connectionDot = when {
                connecting || (validatedNetwork && reconnecting) -> ArgonConnectionDot.YELLOW
                !validatedNetwork && offlineRecordingDotVisible -> ArgonConnectionDot.RED
                reconnectGreenUntilMs > pollNow -> {
                    reconnectGreenOn = ((pollNow / 450L) % 2L) == 0L
                    if (reconnectGreenOn) ArgonConnectionDot.GREEN else ArgonConnectionDot.WHITE
                }
                else -> ArgonConnectionDot.NONE
            }
            if (reconnectGreenUntilMs in 1L..pollNow) reconnectGreenUntilMs = 0L

            if (!validatedNetwork) {
                addSubjectDialog = false
                editingSubject = null
                // Keep the subject action menu visible; its edit actions are disabled and greyed out offline.
                colourMenuSubject = null
            }
            delay(250L)
        }
    }

    LaunchedEffect(userId) {
        val channel = SupabaseClientProvider.client.realtime.channel("coolanas-account-stopwatch-$userId")
        val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "coolanas_account_stopwatches"
            filter = "user_id=eq.$userId"
        }
        val observer = launch {
            changes.collect {
                runCatching {
                    val requestVersion = timerActionVersion
                    val latest = withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get")
                    }
                    clockOffsetMs = latest.serverClockOffsetMs
                    if (requestVersion == timerActionVersion && timerActionsPending == 0) {
                        timer = latest.timer
                        timerReady = true
                        updateArgonTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
                    }
                }
            }
        }
        val subscription = launch {
            runCatching {
                withTimeoutOrNull(8_000L) { channel.subscribe(blockUntilSubscribed = false) }
            }
        }
        try {
            while (true) {
                delay(15_000L)
                runCatching {
                    val requestVersion = timerActionVersion
                    val latest = withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get")
                    }
                    clockOffsetMs = latest.serverClockOffsetMs
                    if (requestVersion == timerActionVersion && timerActionsPending == 0) {
                        timer = latest.timer
                        timerReady = true
                        updateArgonTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
                    }
                }
            }
        } finally {
            subscription.cancel()
            observer.cancel()
            SupabaseClientProvider.client.realtime.removeChannel(channel)
        }
    }

    val elapsed = timer.elapsedAt(now + clockOffsetMs)
    val displayTime = argonFormatTime(elapsed)
    val activeSubjectColour = ArgonSubjectPalette[
        subjects.firstOrNull { it.name == activeSubject }?.color?.coerceIn(0, 6) ?: 0
    ]

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(animatedBackground)
    ) {
        val availableHeight = maxHeight
        val availableWidth = maxWidth
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().blur(if (profileMenu) 10.dp else 0.dp)) {
            AnimatedVisibility(
                visible = !focusMode,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 14.dp),
                enter = fadeIn(tween(260)) + slideInVertically(initialOffsetY = { -12 }),
                exit = fadeOut(tween(200)) + slideOutVertically(targetOffsetY = { -10 })
            ) {
                Box {
                    Surface(
                        modifier = Modifier.size(44.dp).argonPressClickable(onClick = { profileMenu = true }, pressedScale = 0.93f),
                        shape = CircleShape,
                        color = Color(0xFFEEEEEE),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f))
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
                                    accountProfile.name.trim().firstOrNull()?.uppercase() ?: "?",
                                    color = Color(0xFF444444),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                }
            }

            AnimatedVisibility(
                visible = entryVisible,
                modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(tween(550, easing = FastOutSlowInEasing)) +
                    slideInVertically(initialOffsetY = { 16 }, animationSpec = tween(650, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(180))
            ) {
                Column(
                    modifier = Modifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AnimatedVisibility(
                        visible = timerPaused || resetFeedback,
                        enter = fadeIn(tween(220)) + slideInVertically(initialOffsetY = { 10 }),
                        exit = fadeOut(tween(160)) + slideOutVertically(targetOffsetY = { -8 })
                    ) {
                        Surface(
                            modifier = Modifier.argonPressClickable(
                                onClick = {
                                    resetFeedback = true
                                    runStopwatchAction("reset")
                                    scope.launch {
                                        delay(170L)
                                        resetFeedback = false
                                    }
                                },
                                pressedScale = 0.91f
                            ),
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.92f))
                        ) {
                            Text(
                                "Reset",
                                modifier = Modifier.padding(horizontal = 27.dp, vertical = 10.dp),
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    val timerFontSize = if (focusMode) {
                        (availableWidth.value / 5.4f).coerceIn(60f, 148f).sp
                    } else {
                        54.sp
                    }
                    val timerInteractionSource = remember { MutableInteractionSource() }
                    val timerIsPressed by timerInteractionSource.collectIsPressedAsState()
                    val timerTapColor by animateColorAsState(
                        targetValue = if (timerIsPressed && !focusMode) Color.White else primaryText,
                        animationSpec = tween(100),
                        label = "argon-timer-tap-highlight"
                    )
                    Box(
                        modifier = Modifier.combinedClickable(
                            interactionSource = timerInteractionSource,
                            indication = null,
                            onClick = { runStopwatchAction("toggle") },
                            onLongClick = {
                                if (timerPaused) runStopwatchAction("reset")
                            }
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            displayTime.forEachIndexed { index, character ->
                                key(index) {
                                    AnimatedContent(
                                        targetState = character,
                                        transitionSpec = {
                                            (fadeIn(tween(420, easing = ArgonExponentialEaseOut)) +
                                                slideInVertically(
                                                    animationSpec = tween(420, easing = ArgonExponentialEaseOut),
                                                    initialOffsetY = { it / 2 }
                                                )) togetherWith (fadeOut(
                                                    tween(360, easing = ArgonExponentialEaseOut)
                                                ) + slideOutVertically(
                                                    animationSpec = tween(360, easing = ArgonExponentialEaseOut),
                                                    targetOffsetY = { -it }
                                                ))
                                        },
                                        label = "argon-stopwatch-digit-$index"
                                    ) { digit ->
                                        Text(
                                            modifier = Modifier.graphicsLayer { alpha = timerStartAlpha.value },
                                            text = digit.toString(),
                                            color = timerTapColor,
                                            fontSize = timerFontSize,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = FontFamily.SansSerif,
                                            letterSpacing = 0.2.sp,
                                            textAlign = TextAlign.Center,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = !focusMode,
                        enter = fadeIn(tween(220)) + slideInVertically(initialOffsetY = { 10 }),
                        exit = fadeOut(tween(180))
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.widthIn(max = availableWidth - 24.dp).padding(horizontal = 10.dp)
                            ) {
                                items(subjects, key = { it.name }) { subject ->
                                    val selected = activeSubject == subject.name
                                    if (editingSubject == subject.name) {
                                        Surface(
                                            shape = CircleShape,
                                            color = ArgonSubjectPalette[subject.color.coerceIn(0, 6)],
                                            border = BorderStroke(1.5.dp, Color(0xFF222222))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                                            ) {
                                                BasicTextField(
                                                    value = subjectDraft,
                                                    onValueChange = { subjectDraft = it.take(32) },
                                                    modifier = Modifier.width(100.dp),
                                                    singleLine = true,
                                                    textStyle = TextStyle(color = Color(0xFF333333), fontSize = 14.sp),
                                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                                    keyboardActions = KeyboardActions(onDone = { saveSubjectDraft(subject.name) })
                                                )
                                                Surface(
                                modifier = Modifier.clip(CircleShape).argonPressClickable(onClick = { saveSubjectDraft(subject.name) }),
                                shape = CircleShape,
                                color = Color(0xFF222222)
                            ) {
                                Text(
                                    "Save",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                                                Text("×", modifier = Modifier.argonPressClickable(onClick = { editingSubject = null; subjectDraft = "" }), color = Color(0xFF555555), fontSize = 18.sp)
                                            }
                                        }
                                    } else {
                                        Surface(
                                            modifier = Modifier.argonPressClickable(
                                                onClick = {
                                                    selectedSubject = subject.name
                                                    repository.selectSubject(userId, subject.name)
                                                    statusMessage = null
                                                    subjectMenu = null
                                                    colourMenuSubject = null
                                                },
                                                onLongClick = {
                                                    subjectMenu = if (subjectMenu == subject.name) null else subject.name
                                                    colourMenuSubject = null
                                                }
                                            ),
                                            shape = CircleShape,
                                            color = ArgonSubjectPalette[subject.color.coerceIn(0, 6)],
                                            border = if (selected) BorderStroke(2.dp, selectedSubjectRingColor) else BorderStroke(1.dp, Color.Transparent)
                                        ) {
                                            Text(subject.name, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = Color(0xFF454545), fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                                item {
                                    if (addSubjectDialog) {
                                        Surface(shape = CircleShape, color = Color.White, border = BorderStroke(1.5.dp, Color(0xFF222222))) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                                            ) {
                                                BasicTextField(
                                                    value = subjectDraft,
                                                    onValueChange = { subjectDraft = it.take(32) },
                                                    modifier = Modifier.width(100.dp),
                                                    singleLine = true,
                                                    textStyle = TextStyle(color = Color(0xFF333333), fontSize = 14.sp),
                                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                                    keyboardActions = KeyboardActions(onDone = { saveSubjectDraft(null) })
                                                )
                                                Surface(
                                                    modifier = Modifier.clip(CircleShape).argonPressClickable(onClick = { saveSubjectDraft(null) }),
                                                    shape = CircleShape,
                                                    color = Color(0xFF222222)
                                                ) {
                                                    Text(
                                                        "Save",
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                        color = Color.White,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                Text("×", modifier = Modifier.argonPressClickable(onClick = { addSubjectDialog = false; subjectDraft = "" }), color = Color(0xFF555555), fontSize = 18.sp)
                                            }
                                        }
                                    } else {
                                        Surface(
                                            modifier = Modifier.size(36.dp).then(
                                                if (canEditSubjects && subjects.size < 40) {
                                                    Modifier.argonPressClickable(
                                                        onClick = {
                                                            subjectDraft = ""
                                                            editingSubject = null
                                                            subjectMenu = null
                                                            addSubjectDialog = true
                                                        },
                                                        pressedScale = 0.91f
                                                    )
                                                } else Modifier
                                            ),
                                            shape = CircleShape,
                                            color = if (canEditSubjects && subjects.size < 40) Color.White else Color(0xFFD6D6D6),
                                            border = BorderStroke(1.dp, Color(0xFFBBBBBB))
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text("+", fontSize = 22.sp, color = if (canEditSubjects && subjects.size < 40) Color(0xFF555555) else Color(0xFF999999))
                                            }
                                        }
                                    }
                                }
                            }
                            val menuSubject = subjects.firstOrNull { it.name == subjectMenu }
                            if (menuSubject != null) {
                                Surface(
                                    shape = RoundedCornerShape(25.dp),
                                    color = Color.White.copy(alpha = 0.97f),
                                    border = BorderStroke(1.dp, Color(0xFFE1DEE3)),
                                    shadowElevation = 5.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        ArgonSubjectMenuAction("Rename", enabled = canEditSubjects) {
                                            subjectDraft = menuSubject.name
                                            editingSubject = menuSubject.name
                                            subjectMenu = null
                                        }
                                        ArgonSubjectMenuAction("Colour", enabled = canEditSubjects) {
                                            colourMenuSubject = menuSubject.name
                                            subjectMenu = null
                                        }
                                        ArgonSubjectMenuAction("Delete", destructive = true, enabled = canEditSubjects) {
                                            updateSubjects(subjects.filterNot { it.name == menuSubject.name })
                                            subjectMenu = null
                                        }
                                    }
                                }
                            }
                            val colourSubject = subjects.firstOrNull { it.name == colourMenuSubject }
                            if (canEditSubjects && colourSubject != null) {
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = Color.White.copy(alpha = 0.96f),
                                    border = BorderStroke(1.dp, Color(0xFFD5D5D5))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Colour", color = Color(0xFF555555), fontSize = 12.sp)
                                        ArgonSubjectPalette.forEachIndexed { index, colour ->
                                            Surface(
                                                modifier = Modifier.size(24.dp).argonPressClickable(onClick = {
                                                    updateSubjects(subjects.map { if (it.name == colourSubject.name) it.copy(color = index) else it })
                                                    colourMenuSubject = null
                                                }, pressedScale = 0.88f),
                                                shape = CircleShape,
                                                color = colour,
                                                border = BorderStroke(
                                                    if (colourSubject.color == index) 2.dp else 1.dp,
                                                    if (colourSubject.color == index) Color(0xFF222222) else Color(0xFFBBBBBB)
                                                )
                                            ) {}
                                        }
                                        Text(
                                            "Done",
                                            modifier = Modifier.argonPressClickable(onClick = { colourMenuSubject = null }).padding(horizontal = 5.dp, vertical = 6.dp),
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = focusMode && !activeSubject.isNullOrBlank(),
                        enter = fadeIn(tween(220)),
                        exit = fadeOut(tween(160))
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
                        ) {
                            Text(
                                activeSubject.orEmpty(),
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                color = Color.White.copy(alpha = 0.86f),
                                fontSize = 13.sp
                            )
                        }
                    }
                    if (statusMessage != null && !focusMode) {
                        Text(
                            statusMessage.orEmpty(),
                            color = primaryText.copy(alpha = 0.88f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = availableWidth - 36.dp).padding(horizontal = 18.dp)
                        )
                    }
                }
            }

            }
            if (profileMenu) {
                Box(
                    modifier = Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.46f))
                        .clickable(interactionSource = null, indication = null) { profileMenu = false }
                        .zIndex(6f)
                )
                AnimatedVisibility(
                    visible = profileMenu,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 56.dp, end = 18.dp).zIndex(7f),
                    enter = fadeIn(tween(170)) + slideInVertically(initialOffsetY = { -12 }, animationSpec = tween(200)),
                    exit = fadeOut(tween(120)) + slideOutVertically(targetOffsetY = { -8 }, animationSpec = tween(120))
                ) {
                    Surface(
                        modifier = Modifier.width(260.dp).shadow(20.dp, RoundedCornerShape(27.dp)),
                        shape = RoundedCornerShape(27.dp),
                        color = Color(0xFFF7F3FA),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.9f))
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                                    .clickable(interactionSource = null, indication = null) {
                                        val enabled = !focusModeEnabled
                                        focusModeEnabled = enabled
                                        if (!enabled) focusModeActive = false
                                        else if (timerRunning) focusModeActive = true
                                    }
                                    .padding(horizontal = 13.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Focus", color = Color(0xFF242126), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                                Switch(
                                    checked = focusModeEnabled,
                                    onCheckedChange = { enabled ->
                                        focusModeEnabled = enabled
                                        if (!enabled) focusModeActive = false
                                        else if (timerRunning) focusModeActive = true
                                    }
                                )
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                color = Color(0xFFE4DFE8),
                                shape = RoundedCornerShape(1.dp)
                            ) { Box(Modifier.fillMaxWidth().height(1.dp)) }
                            ArgonProfileMenuAction("Guide") {
                                profileMenu = false
                                guideVisible = true
                            }
                            ArgonProfileMenuAction(
                                "Sign out",
                                destructive = true,
                                enabled = validatedNetwork
                            ) {
                                profileMenu = false
                                onSignOut()
                            }
                        }
                    }
                }
            }
            if (connectionDot != ArgonConnectionDot.NONE) {
                val dotColor = when (connectionDot) {
                    ArgonConnectionDot.RED -> Color(0xFFE53935)
                    ArgonConnectionDot.YELLOW -> Color(0xFFFFC107)
                    ArgonConnectionDot.GREEN -> Color(0xFF31C45B)
                    ArgonConnectionDot.WHITE -> Color.White
                    ArgonConnectionDot.NONE -> Color.Transparent
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 14.dp, top = 14.dp)
                        .size(6.dp)
                        .background(dotColor, CircleShape)
                        .zIndex(10f)
                )
            }
        }
    }

    if (guideVisible) {
        val uriHandler = LocalUriHandler.current
        Box(
            modifier = Modifier.fillMaxSize()
                .background(Color(0xFFDEDEDE))
                .zIndex(10f)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    Text(
                        "‹ Back",
                        modifier = Modifier.clip(CircleShape).argonPressClickable(onClick = { guideVisible = false })
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        color = Color(0xFF222222),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 14.dp, bottom = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "go to argonplat.com",
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .argonPressClickable(onClick = { uriHandler.openUri("https://argonplat.com") }, pressedScale = 0.98f)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        color = Color(0xFF171717),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = TextDecoration.Underline,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "log in using this account to view analytics and study time",
                        modifier = Modifier.padding(start = 12.dp, top = 13.dp, end = 12.dp),
                        color = Color(0xFF454545),
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(28.dp))
                    Text(
                        "Connection lights",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF222222),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Red: You are offline. Your study time is being saved on this phone. You can keep using the timer.",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF454545),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Yellow: The app is trying to connect to the internet or send your saved time. Please wait for it to finish.",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF454545),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Green: You are connected again. Your saved time has been sent to your account. The green light flashes for 10 seconds.",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF454545),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(22.dp))
                    Text(
                        "Your study time",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF222222),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Time recorded while offline is saved on this phone with its date and time. When the internet comes back, the app sends it to your account. It will then appear in your analytics on argonplat.com.",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF454545),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Keep the app installed until your saved time has synced. Do not clear its app data before the sync is complete.",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF454545),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

