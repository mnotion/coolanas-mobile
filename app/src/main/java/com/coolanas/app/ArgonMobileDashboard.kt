package com.coolanas.app

import androidx.activity.compose.BackHandler

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

private val ArgonSubjectPalette = listOf(
    Color(0xFFE7E7E7),
    Color(0xFFF6CACA),
    Color(0xFFF6DFAA),
    Color(0xFFD9EDBD),
    Color(0xFFC9E7EF),
    Color(0xFFD7D0F2),
    Color(0xFFF0CCE8)
)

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

@Suppress("DEPRECATION")
private fun setArgonWindowMode(activity: Activity, immersive: Boolean, landscape: Boolean) {
    activity.requestedOrientation = if (landscape) {
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    activity.window.decorView.systemUiVisibility = if (immersive) {
        View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    } else {
        View.SYSTEM_UI_FLAG_VISIBLE
    }
}

private fun argonDateKey(): String = LocalDate.now().toString()

private fun updateArgonTimerNotification(
    context: Context,
    timer: StudyTimerState,
    clockOffsetMs: Long,
    selectedSubject: String?
) {
    if (timer.startedAtMs != null) {
        val elapsed = timer.elapsedAt(System.currentTimeMillis() + clockOffsetMs)
        val subject = timer.runningSubject ?: selectedSubject ?: "Studying"
        if (CoolanasAppRuntime.isForeground) {
            StudyTimerNotificationService.show(context, elapsed, subject)
        } else if (!StudyTimerNotificationService.isRunningForeground) {
            ArgonappNotifications.showBackgroundTimer(context, elapsed, subject)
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
    val taskSyncMutex = remember(userId) { Mutex() }
    val timerStartAlpha = remember { Animatable(1f) }

    var subjects by remember(userId) {
        mutableStateOf(repository.cachedSubjects(userId) ?: StudySyncManager.defaultSubjects)
    }
    var selectedSubject by remember(userId) { mutableStateOf(repository.selectedSubject(userId)) }
    var subjectsEditable by remember(userId) { mutableStateOf(true) }
    var timer by remember(userId) { mutableStateOf(repository.timerState(userId)) }
    var clockOffsetMs by remember(userId) {
        mutableLongStateOf(repository.cachedServerClockOffsetMs(userId))
    }
    var now by remember(userId) { mutableLongStateOf(System.currentTimeMillis()) }
    var timerReady by remember(userId) { mutableStateOf(false) }
    var timerBusy by remember(userId) { mutableStateOf(false) }
    var statusMessage by remember(userId) { mutableStateOf<String?>(null) }
    var avatar by remember(userId) { mutableStateOf<Bitmap?>(null) }
    var tasks by remember(userId) { mutableStateOf(emptyList<CoolanasDashboardTask>()) }
    var taskSnapshot by remember(userId) { mutableStateOf(CoolanasDashboardTasksSnapshot()) }
    var taskReady by remember(userId) { mutableStateOf(false) }
    var taskMessage by remember(userId) { mutableStateOf<String?>(null) }
    var taskDraft by remember(userId) { mutableStateOf("") }
    var taskPanelExpanded by remember(userId) { mutableStateOf(true) }
    var addSubjectDialog by remember(userId) { mutableStateOf(false) }
    var subjectDraft by remember(userId) { mutableStateOf("") }
    var editingSubject by remember(userId) { mutableStateOf<String?>(null) }
    var subjectMenu by remember(userId) { mutableStateOf<String?>(null) }
    var colourMenuSubject by remember(userId) { mutableStateOf<String?>(null) }
    var editTask by remember(userId) { mutableStateOf<CoolanasDashboardTask?>(null) }
    var editTaskDraft by remember(userId) { mutableStateOf("") }
    var taskMenu by remember(userId) { mutableStateOf<String?>(null) }
    var profileMenu by remember(userId) { mutableStateOf(false) }
    var focusModeEnabled by remember(userId) { mutableStateOf(false) }
    var entryVisible by remember(userId) { mutableStateOf(false) }
    var taskRevision by remember(userId) { mutableIntStateOf(0) }

    val darkMode = false
    val timerRunning = timer.startedAtMs != null
    val timerPaused = !timerRunning && timer.elapsedMs > 0L
    val taskDayLocked = taskSnapshot.taskDays.firstOrNull { it.date == argonDateKey() }?.locked == true
    val focusMode = focusModeEnabled
    val activeSubject = timer.runningSubject ?: selectedSubject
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

    val immersiveUi = timerRunning || focusMode
    LaunchedEffect(hostActivity, immersiveUi, focusMode) {
        hostActivity?.let { setArgonWindowMode(it, immersiveUi, focusMode) }
    }
    DisposableEffect(hostActivity) {
        onDispose { hostActivity?.let { setArgonWindowMode(it, immersive = false, landscape = false) } }
    }
    BackHandler(enabled = focusMode) { focusModeEnabled = false }

    fun updateSubjects(updated: List<StudySubject>) {
        subjects = updated
        if (selectedSubject != null && updated.none { it.name == selectedSubject }) {
            selectedSubject = null
            repository.selectSubject(userId, null)
        }
        repository.saveSubjects(userId, updated)
    }

    fun saveSubjectDraft(oldName: String?) {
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

    fun persistTaskChanges(updated: List<CoolanasDashboardTask>) {
        tasks = updated
        taskMessage = null
        taskRevision += 1
        val revision = taskRevision
        scope.launch {
            taskSyncMutex.withLock {
                val saved = withContext(Dispatchers.IO) {
                    repository.saveDashboardTasks(userId, updated, taskSnapshot)
                }
                if (revision == taskRevision) {
                    taskSnapshot = saved
                    taskMessage = if (saved.fromCache) {
                        "Saved on this device. Cloud sync will retry when connected."
                    } else null
                }
            }
        }
    }

    fun toggleTaskCompletion(task: CoolanasDashboardTask) {
        if (taskDayLocked || !taskReady) return
        val today = argonDateKey()
        val completing = !task.completed
        persistTaskChanges(tasks.map { current ->
            if (current.id == task.id) {
                current.copy(
                    completed = completing,
                    completedAt = if (completing) today else null
                )
            } else current
        })
    }

    fun moveTask(taskId: String, direction: Int) {
        if (taskDayLocked || direction == 0) return
        val from = tasks.indexOfFirst { it.id == taskId }
        val to = (from + direction).coerceIn(0, tasks.lastIndex)
        if (from < 0 || from == to) return
        val updated = tasks.toMutableList()
        val moved = updated.removeAt(from)
        updated.add(to, moved)
        persistTaskChanges(updated)
    }

    fun runStopwatchAction(action: String) {
        if (timerBusy || action !in setOf("toggle", "start", "pause", "reset")) return
        val previous = timer
        val requestedToggleAction = if (previous.startedAtMs != null) "pause" else "start"
        timerBusy = true
        statusMessage = null
        scope.launch {
            try {
                if (action == "toggle") {
                    val latest = withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get", selectedSubject)
                    }
                    timer = latest.timer
                    clockOffsetMs = latest.serverClockOffsetMs
                    updateArgonTimerNotification(
                        appContext, latest.timer,
                        latest.serverClockOffsetMs, selectedSubject
                    )
                }

                // Keep the user's intended action based on the state they tapped;
                // the server response below then reconciles any stale local state.
                val effectiveAction = if (action == "toggle") requestedToggleAction else action

                if (effectiveAction == "start" && selectedSubject.isNullOrBlank()) {
                    statusMessage = "Select a subject before starting your study session."
                    return@launch
                }

                if (effectiveAction == "start") {
                    scope.launch {
                        timerStartAlpha.snapTo(0f)
                        timerStartAlpha.animateTo(
                            1f,
                            animationSpec = tween(720, easing = ArgonExponentialEaseOut)
                        )
                    }
                }

                val result = withContext(Dispatchers.IO) {
                    repository.accountStopwatchAction(userId, effectiveAction, selectedSubject)
                }
                timer = result.timer
                clockOffsetMs = result.serverClockOffsetMs
                timerReady = true
                updateArgonTimerNotification(
                    appContext, result.timer, result.serverClockOffsetMs, selectedSubject
                )
                if (effectiveAction == "pause" || effectiveAction == "reset") {
                    withContext(Dispatchers.IO) { repository.syncPending(userId) }
                }
            } catch (error: Exception) {
                val refreshed = runCatching {
                    withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get", selectedSubject)
                    }
                }.getOrNull()
                if (refreshed != null) {
                    timer = refreshed.timer
                    clockOffsetMs = refreshed.serverClockOffsetMs
                    timerReady = true
                    updateArgonTimerNotification(
                        appContext, refreshed.timer, refreshed.serverClockOffsetMs, selectedSubject
                    )
                } else {
                    timer = previous
                    updateArgonTimerNotification(appContext, previous, clockOffsetMs, selectedSubject)
                }
                statusMessage = error.message ?: "The stopwatch could not be synchronised."
            } finally {
                timerBusy = false
            }
        }
    }

    DisposableEffect(focusMode, timerRunning, timerPaused) {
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
                        if ((timerRunning || timerPaused) && magnitude > 17f && nowMs - lastShakeAt > 1_200L) {
                            lastShakeAt = nowMs
                            runStopwatchAction("reset")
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
        try {
            val result = withContext(Dispatchers.IO) {
                repository.accountStopwatchAction(userId, "get")
            }
            timer = result.timer
            clockOffsetMs = result.serverClockOffsetMs
            timerReady = true
            statusMessage = null
            updateArgonTimerNotification(appContext, result.timer, result.serverClockOffsetMs, selectedSubject)
        } catch (error: Exception) {
            timerReady = false
            statusMessage = error.message ?: "The stopwatch could not be loaded."
        }
        val loadedSubjects = withContext(Dispatchers.IO) { repository.loadSubjects(userId) }
        subjects = loadedSubjects.subjects
        subjectsEditable = loadedSubjects.editable
        if (selectedSubject != null && subjects.none { it.name == selectedSubject }) {
            selectedSubject = null
            repository.selectSubject(userId, null)
        }
        val taskData = runCatching {
            withContext(Dispatchers.IO) { repository.loadDashboardTasks(userId) }
        }.getOrNull()
        if (taskData != null) {
            taskSnapshot = taskData
            tasks = taskData.tasks
        }
        taskReady = true
        avatar = withContext(Dispatchers.IO) {
            repository.loadProfileAvatar(userId, accountProfile.googleAvatarUrl)
        }
        withContext(Dispatchers.IO) { repository.syncPending(userId) }
    }

    LaunchedEffect(userId, syncVersion) {
        if (syncVersion > 0) {
            runCatching {
                val latest = withContext(Dispatchers.IO) {
                    repository.accountStopwatchAction(userId, "get")
                }
                timer = latest.timer
                clockOffsetMs = latest.serverClockOffsetMs
                timerReady = true
                updateArgonTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
            }
            runCatching {
                val loaded = withContext(Dispatchers.IO) { repository.loadSubjects(userId) }
                subjects = loaded.subjects
                subjectsEditable = loaded.editable
            }
            runCatching {
                val loaded = withContext(Dispatchers.IO) { repository.loadDashboardTasks(userId) }
                taskSnapshot = loaded
                tasks = loaded.tasks
                taskReady = true
            }
            withContext(Dispatchers.IO) { repository.syncPending(userId) }
        }
    }

    LaunchedEffect(userId, activeSubject) {
        while (true) {
            now = System.currentTimeMillis()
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
                    val latest = withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get")
                    }
                    timer = latest.timer
                    clockOffsetMs = latest.serverClockOffsetMs
                    timerReady = true
                    updateArgonTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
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
                    val latest = withContext(Dispatchers.IO) {
                        repository.accountStopwatchAction(userId, "get")
                    }
                    timer = latest.timer
                    clockOffsetMs = latest.serverClockOffsetMs
                    timerReady = true
                    updateArgonTimerNotification(appContext, latest.timer, latest.serverClockOffsetMs, selectedSubject)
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
    val todayTasks = tasks.filter { it.dueDate.isNullOrBlank() || it.dueDate <= argonDateKey() }
    val activeSubjectColour = ArgonSubjectPalette[
        subjects.firstOrNull { it.name == activeSubject }?.color?.coerceIn(0, 6) ?: 0
    ]

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(animatedBackground)
    ) {
        val availableHeight = maxHeight
        val availableWidth = maxWidth
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = !focusMode,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 60.dp, end = 14.dp),
                enter = fadeIn(tween(260)) + slideInVertically(initialOffsetY = { -12 }),
                exit = fadeOut(tween(200)) + slideOutVertically(targetOffsetY = { -10 })
            ) {
                Box {
                    Surface(
                        modifier = Modifier.size(44.dp).combinedClickable(onClick = { profileMenu = true }),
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
                    DropdownMenu(
                        expanded = profileMenu,
                        onDismissRequest = { profileMenu = false },
                        offset = DpOffset(0.dp, 18.dp)
                    ) {
                        Text(
                            "Account",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            fontWeight = FontWeight.SemiBold
                        )
                        DropdownMenuItem(
                            text = { Text("Focus") },
                            onClick = {
                                focusModeEnabled = !focusModeEnabled
                                profileMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Sign out") },
                            onClick = {
                                profileMenu = false
                                onSignOut()
                            }
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = entryVisible,
                modifier = if (focusMode) Modifier.align(Alignment.Center)
                else Modifier.align(Alignment.TopCenter).padding(top = availableHeight * 0.335f),
                enter = fadeIn(tween(550, easing = FastOutSlowInEasing)) +
                    slideInVertically(initialOffsetY = { 16 }, animationSpec = tween(650, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(180))
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AnimatedVisibility(
                        visible = timerPaused,
                        enter = fadeIn(tween(220)) + slideInVertically(initialOffsetY = { 10 }),
                        exit = fadeOut(tween(160)) + slideOutVertically(targetOffsetY = { -8 })
                    ) {
                        Surface(
                            modifier = Modifier.combinedClickable(
                                onClick = { runStopwatchAction("reset") }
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
                    Box(
                        modifier = Modifier
                            .combinedClickable(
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
                                            color = primaryText,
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
                                horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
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
                                                Text("✓", modifier = Modifier.combinedClickable(onClick = { saveSubjectDraft(subject.name) }), color = Color(0xFF222222), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                                Text("×", modifier = Modifier.combinedClickable(onClick = { editingSubject = null; subjectDraft = "" }), color = Color(0xFF555555), fontSize = 18.sp)
                                            }
                                        }
                                    } else {
                                        Surface(
                                            modifier = Modifier.combinedClickable(
                                                onClick = {
                                                    selectedSubject = subject.name
                                                    repository.selectSubject(userId, subject.name)
                                                    statusMessage = null
                                                    subjectMenu = null
                                                },
                                                onLongClick = {
                                                    subjectMenu = if (subjectMenu == subject.name) null else subject.name
                                                    colourMenuSubject = null
                                                }
                                            ),
                                            shape = CircleShape,
                                            color = ArgonSubjectPalette[subject.color.coerceIn(0, 6)],
                                            border = if (selected) BorderStroke(2.dp, Color(0xFF222222)) else BorderStroke(1.dp, Color.Transparent)
                                        ) {
                                            Text(subject.name, modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp), color = Color(0xFF454545), fontSize = 14.sp, maxLines = 1)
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
                                                Text("✓", modifier = Modifier.combinedClickable(onClick = { saveSubjectDraft(null) }), color = Color(0xFF222222), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                                Text("×", modifier = Modifier.combinedClickable(onClick = { addSubjectDialog = false; subjectDraft = "" }), color = Color(0xFF555555), fontSize = 18.sp)
                                            }
                                        }
                                    } else {
                                        Surface(
                                            modifier = Modifier.size(44.dp).combinedClickable(
                                                onClick = {
                                                    if (subjectsEditable && subjects.size < 40) {
                                                        subjectDraft = ""
                                                        editingSubject = null
                                                        subjectMenu = null
                                                        addSubjectDialog = true
                                                    }
                                                }
                                            ),
                                            shape = CircleShape,
                                            color = Color.White,
                                            border = BorderStroke(1.dp, Color(0xFFBBBBBB))
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text("+", fontSize = 27.sp, color = Color(0xFF555555))
                                            }
                                        }
                                    }
                                }
                            }
                            val menuSubject = subjects.firstOrNull { it.name == subjectMenu }
                            if (menuSubject != null) {
                                Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.92f), border = BorderStroke(1.dp, Color(0xFFD5D5D5))) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        TextButton(onClick = { subjectDraft = menuSubject.name; editingSubject = menuSubject.name; subjectMenu = null }) { Text("Rename") }
                                        TextButton(onClick = { colourMenuSubject = menuSubject.name; subjectMenu = null }) { Text("Colour") }
                                        TextButton(onClick = { updateSubjects(subjects.filterNot { it.name == menuSubject.name }); subjectMenu = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                            val colourSubject = subjects.firstOrNull { it.name == colourMenuSubject }
                            if (colourSubject != null) {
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
                                                modifier = Modifier.size(24.dp).combinedClickable(onClick = {
                                                    updateSubjects(subjects.map { if (it.name == colourSubject.name) it.copy(color = index) else it })
                                                    colourMenuSubject = null
                                                }),
                                                shape = CircleShape,
                                                color = colour,
                                                border = BorderStroke(
                                                    if (colourSubject.color == index) 2.dp else 1.dp,
                                                    if (colourSubject.color == index) Color(0xFF222222) else Color(0xFFBBBBBB)
                                                )
                                            ) {}
                                        }
                                        TextButton(
                                            onClick = { colourMenuSubject = null },
                                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                        ) { Text("Done", fontSize = 12.sp) }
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

            AnimatedVisibility(
                visible = taskPanelExpanded && !focusMode,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                enter = fadeIn(tween(320)) + slideInVertically(
                    animationSpec = tween(340, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 3 }
                ),
                exit = fadeOut(tween(320)) + slideOutVertically(
                    animationSpec = tween(320, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 3 }
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = availableHeight * 0.45f)
                        .animateContentSize(tween(240, easing = FastOutSlowInEasing)),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF1F1F1),
                    border = BorderStroke(1.5.dp, Color(0xFF111111))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Task list",
                                color = Color(0xFF171717),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DashboardSquareButton(
                                    label = "Collapse task list",
                                    symbol = "≡",
                                    onClick = { taskPanelExpanded = false }
                                )
                                DashboardSquareButton(
                                    label = if (taskDayLocked) "Unlock today's tasks" else "Lock today's tasks",
                                    symbol = if (taskDayLocked) "🔒" else "⌑",
                                    onClick = {
                                        if (taskReady) {
                                            val next = !taskDayLocked
                                            scope.launch {
                                                val saved = withContext(Dispatchers.IO) {
                                                    repository.saveDashboardTaskDayLock(
                                                        userId, tasks, taskSnapshot, next
                                                    )
                                                }
                                                taskSnapshot = saved
                                                taskMessage = if (saved.fromCache) {
                                                    "Saved on this device. Cloud sync will retry when connected."
                                                } else null
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier.weight(1f).height(54.dp),
                                shape = RoundedCornerShape(13.dp),
                                color = Color.White,
                                border = BorderStroke(1.dp, Color(0xFFD7D7D7))
                            ) {
                                Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                                    if (taskDraft.isBlank()) {
                                        Text("Add a task…", color = Color(0xFF888888), fontSize = 17.sp)
                                    }
                                    BasicTextField(
                                        value = taskDraft,
                                        onValueChange = { taskDraft = it.take(180) },
                                        enabled = !taskDayLocked && taskReady,
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color(0xFF222222), fontSize = 17.sp),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            val value = taskDraft.trim()
                                            if (value.isNotBlank() && tasks.size < 100 && !taskDayLocked) {
                                                val next = tasks + CoolanasDashboardTask(
                                                    id = UUID.randomUUID().toString(),
                                                    text = value
                                                )
                                                taskDraft = ""
                                                persistTaskChanges(next)
                                            }
                                        })
                                    )
                                }
                            }
                            Surface(
                                modifier = Modifier.size(54.dp).combinedClickable(
                                    onClick = {
                                        val value = taskDraft.trim()
                                        if (value.isNotBlank() && tasks.size < 100 && !taskDayLocked) {
                                            val next = tasks + CoolanasDashboardTask(
                                                id = UUID.randomUUID().toString(),
                                                text = value
                                            )
                                            taskDraft = ""
                                            persistTaskChanges(next)
                                        } else if (tasks.size >= 100) {
                                            taskMessage = "You can have up to 100 tasks."
                                        }
                                    }
                                ),
                                shape = RoundedCornerShape(13.dp),
                                color = Color(0xFF202020)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("+", fontSize = 29.sp, color = Color.White)
                                }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = availableHeight * 0.24f),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            if (!taskReady) {
                                item { TaskEmptyState("Loading tasks…") }
                            } else if (todayTasks.isEmpty()) {
                                item { TaskEmptyState("No tasks yet. Add one above.") }
                            } else {
                                items(todayTasks, key = { it.id }) { task ->
                                    DashboardTaskRow(
                                        task = task,
                                        locked = taskDayLocked,
                                        menuOpen = taskMenu == task.id,
                                        onMenuOpen = { taskMenu = task.id },
                                        onMenuClose = { taskMenu = null },
                                        onComplete = { toggleTaskCompletion(task) },
                                        onEdit = {
                                            editTaskDraft = task.text
                                            editTask = task
                                            taskMenu = null
                                        },
                                        onDelete = {
                                            persistTaskChanges(tasks.filterNot { it.id == task.id })
                                            taskMenu = null
                                        },
                                        onMove = { direction -> moveTask(task.id, direction) }
                                    )
                                }
                            }
                        }
                        if (taskMessage != null) {
                            Text(
                                taskMessage.orEmpty(),
                                color = Color(0xFF8A5B20),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !taskPanelExpanded && !focusMode,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 92.dp),
                enter = fadeIn(tween(260)) + slideInVertically(initialOffsetY = { 12 }),
                exit = fadeOut(tween(220)) + slideOutVertically(targetOffsetY = { 12 })
            ) {
                Surface(
                    modifier = Modifier.size(60.dp).combinedClickable(
                        onClick = { taskPanelExpanded = true }
                    ),
                    shape = RoundedCornerShape(19.dp),
                    color = Color(0xFFF8F8F8),
                    border = BorderStroke(1.dp, Color.White),
                    shadowElevation = 5.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        TaskListMenuGlyph()
                    }
                }
            }
        }
    }

    val taskBeingEdited = editTask
    if (taskBeingEdited != null) {
        AlertDialog(
            onDismissRequest = { editTask = null },
            title = { Text("Edit task") },
            text = {
                OutlinedTextField(
                    value = editTaskDraft,
                    onValueChange = { editTaskDraft = it.take(180) },
                    singleLine = true,
                    label = { Text("Task") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val text = editTaskDraft.trim()
                    if (text.isNotBlank() && !taskDayLocked) {
                        persistTaskChanges(tasks.map {
                            if (it.id == taskBeingEdited.id) it.copy(text = text) else it
                        })
                    }
                    editTask = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editTask = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DashboardSquareButton(
    label: String,
    symbol: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.size(48.dp).combinedClickable(onClick = onClick),
        shape = RoundedCornerShape(13.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFE1E1E1)),
        shadowElevation = 2.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(symbol, fontSize = 22.sp, color = Color(0xFF505050))
        }
    }
}

@Composable
private fun TaskListMenuGlyph() {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(3) {
                    Box(
                        Modifier.size(5.dp).clip(RoundedCornerShape(1.dp))
                            .background(Color(0xFF252525))
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskEmptyState(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        shape = RoundedCornerShape(14.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, Color(0xFFD7D7D7))
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
            Text(text, color = Color(0xFF808080), fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardTaskRow(
    task: CoolanasDashboardTask,
    locked: Boolean,
    menuOpen: Boolean,
    onMenuOpen: () -> Unit,
    onMenuClose: () -> Unit,
    onComplete: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .border(1.dp, if (task.completed) Color(0xFF7DB78A) else Color(0xFFE1E1E1), RoundedCornerShape(10.dp))
            .combinedClickable(onClick = {}, onLongClick = { if (!locked) onMenuOpen() })
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(34.dp).pointerInput(task.id, locked) {
                if (!locked) {
                    var accumulated = 0f
                    detectDragGesturesAfterLongPress(
                        onDragStart = { accumulated = 0f },
                        onDragEnd = { accumulated = 0f },
                        onDragCancel = { accumulated = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            accumulated += amount.y
                            if (accumulated > 38f) {
                                onMove(1)
                                accumulated = 0f
                            } else if (accumulated < -38f) {
                                onMove(-1)
                                accumulated = 0f
                            }
                        }
                    )
                }
            },
            contentAlignment = Alignment.Center
        ) {
            Text("⠿", color = Color(0xFF999999), fontSize = 20.sp)
        }
        Checkbox(
            checked = task.completed,
            onCheckedChange = { onComplete() },
            enabled = !locked,
            colors = CheckboxDefaults.colors(
                checkedColor = Color(0xFF329B52),
                uncheckedColor = Color(0xFF9B9B9B),
                checkmarkColor = Color.White
            )
        )
        Text(
            text = task.text,
            modifier = Modifier.weight(1f).padding(start = 5.dp),
            color = if (task.completed) Color(0xFF678A70) else Color(0xFF242424),
            textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
            fontSize = 14.sp
        )
        Box {
            Text(
                "⋯",
                modifier = Modifier.size(30.dp).combinedClickable(onClick = onMenuOpen),
                color = Color(0xFF777777),
                fontSize = 22.sp,
                textAlign = TextAlign.Center
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuClose) {
                DropdownMenuItem(text = { Text("Edit") }, onClick = onEdit, enabled = !locked)
                DropdownMenuItem(
                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                    onClick = onDelete,
                    enabled = !locked
                )
                DropdownMenuItem(text = { Text("Move up") }, onClick = { onMove(-1) }, enabled = !locked)
                DropdownMenuItem(text = { Text("Move down") }, onClick = { onMove(1) }, enabled = !locked)
            }
        }
    }
}
