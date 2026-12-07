package com.coolanas.app

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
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
    val appContext = LocalContext.current.applicationContext
    val taskSyncMutex = remember(userId) { Mutex() }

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
    var mailMenu by remember(userId) { mutableStateOf(false) }
    var mailLoading by remember(userId) { mutableStateOf(false) }
    var mailItems by remember(userId) { mutableStateOf(emptyList<CoolanasDashboardMailNotification>()) }
    var entryVisible by remember(userId) { mutableStateOf(false) }
    var taskRevision by remember(userId) { mutableIntStateOf(0) }

    val darkMode = false
    val timerRunning = timer.startedAtMs != null
    val timerPaused = !timerRunning && timer.elapsedMs > 0L
    val taskDayLocked = taskSnapshot.taskDays.firstOrNull { it.date == argonDateKey() }?.locked == true
    val focusMode = timerRunning || timerPaused
    val activeSubject = timer.runningSubject ?: selectedSubject
    val pageBackground = when {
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
    val primaryText = if (timerRunning || timerPaused) Color.White else MaterialTheme.colorScheme.onBackground
    val secondaryText = if (timerRunning || timerPaused) Color.White.copy(alpha = 0.68f) else Color(0xFF6C6C6C)

    fun updateSubjects(updated: List<StudySubject>) {
        subjects = updated
        if (selectedSubject != null && updated.none { it.name == selectedSubject }) {
            selectedSubject = null
            repository.selectSubject(userId, null)
        }
        repository.saveSubjects(userId, updated)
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
        if (!timerReady || timerBusy) return
        if (action == "start" && selectedSubject.isNullOrBlank()) {
            statusMessage = "Select a subject before starting your study session."
            return
        }
        val previous = timer
        val estimatedServerNow = System.currentTimeMillis() + clockOffsetMs
        val optimistic = when (action) {
            "start" -> previous.copy(
                startedAtMs = previous.startedAtMs ?: estimatedServerNow,
                runningSubject = selectedSubject ?: previous.runningSubject
            )
            "pause" -> previous.copy(
                elapsedMs = previous.elapsedAt(estimatedServerNow),
                startedAtMs = null,
                runningSubject = null
            )
            "reset" -> previous.copy(
                elapsedMs = 0L,
                startedAtMs = null,
                runningSubject = null
            )
            else -> previous
        }
        timer = optimistic
        updateArgonTimerNotification(appContext, optimistic, clockOffsetMs, selectedSubject)
        timerBusy = true
        statusMessage = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    repository.accountStopwatchAction(userId, action, selectedSubject)
                }
                timer = result.timer
                clockOffsetMs = result.serverClockOffsetMs
                updateArgonTimerNotification(appContext, result.timer, result.serverClockOffsetMs, selectedSubject)
                if (action == "pause" || action == "reset") {
                    withContext(Dispatchers.IO) { repository.syncPending(userId) }
                }
            } catch (error: Exception) {
                timer = previous
                updateArgonTimerNotification(appContext, previous, clockOffsetMs, selectedSubject)
                statusMessage = error.message ?: "The stopwatch could not be synchronised."
            } finally {
                timerBusy = false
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
                modifier = Modifier.align(Alignment.TopStart).padding(start = 15.dp, top = 17.dp),
                enter = fadeIn(tween(240)),
                exit = fadeOut(tween(160))
            ) {
                ArgonappWordmark(fontSize = 22.sp, color = primaryText)
            }
            AnimatedVisibility(
                visible = !focusMode,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 14.dp),
                enter = fadeIn(tween(260)) + slideInVertically(initialOffsetY = { -12 }),
                exit = fadeOut(tween(200)) + slideOutVertically(targetOffsetY = { -10 })
            ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    Surface(
                        modifier = Modifier.size(42.dp).combinedClickable(
                            onClick = {
                                mailMenu = true
                                if (mailItems.isEmpty() && !mailLoading) {
                                    mailLoading = true
                                    scope.launch {
                                        mailItems = runCatching {
                                            withContext(Dispatchers.IO) { repository.loadDashboardMail() }
                                        }.getOrDefault(emptyList())
                                        mailLoading = false
                                    }
                                }
                            }
                        ),
                        shape = CircleShape,
                        color = Color.Transparent
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("✉", fontSize = 25.sp, color = primaryText)
                            if (mailItems.any { it.readAt == null }) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp)
                                        .size(8.dp).background(Color(0xFF2684FF), CircleShape)
                                )
                            }
                        }
                    }
                    DropdownMenu(
                        expanded = mailMenu,
                        onDismissRequest = { mailMenu = false },
                        modifier = Modifier.widthIn(min = 260.dp, max = 320.dp)
                    ) {
                        Text(
                            "Mail",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        )
                        if (mailLoading) {
                            Text("Loading notifications…", modifier = Modifier.padding(16.dp), color = secondaryText)
                        } else if (mailItems.isEmpty()) {
                            Text("No new mails.", modifier = Modifier.padding(16.dp), color = secondaryText)
                        } else {
                            mailItems.take(8).forEach { notification ->
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(notification.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(notification.message, fontSize = 12.sp, color = secondaryText)
                                    if (notification.type == "bucket_invitation" &&
                                        notification.invitationStatus == "pending" &&
                                        !notification.invitationId.isNullOrBlank()
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        withContext(Dispatchers.IO) {
                                                            repository.respondToDashboardInvitation(
                                                                notification.invitationId.orEmpty(), "accept"
                                                            )
                                                            repository.loadDashboardMail()
                                                        }
                                                    }.onSuccess { refreshed -> mailItems = refreshed }
                                                }
                                            }) { Text("Accept") }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        withContext(Dispatchers.IO) {
                                                            repository.respondToDashboardInvitation(
                                                                notification.invitationId.orEmpty(), "decline"
                                                            )
                                                            repository.loadDashboardMail()
                                                        }
                                                    }.onSuccess { refreshed -> mailItems = refreshed }
                                                }
                                            }) { Text("Decline") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Box {
                    Surface(
                        modifier = Modifier.size(42.dp).combinedClickable(
                            onClick = { profileMenu = true }
                        ),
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
                        onDismissRequest = { profileMenu = false }
                    ) {
                        Text(
                            accountProfile.name,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            fontWeight = FontWeight.SemiBold
                        )
                        if (accountProfile.email.isNotBlank()) {
                            Text(
                                accountProfile.email,
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = secondaryText,
                                fontSize = 11.sp
                            )
                        }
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
            }

            AnimatedVisibility(
                visible = entryVisible,
                modifier = Modifier.align(Alignment.TopCenter).padding(
                    top = availableHeight * if (focusMode) 0.405f else 0.335f
                ),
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

                    AnimatedContent(
                        targetState = displayTime,
                        transitionSpec = {
                            (fadeIn(tween(120)) + slideInVertically(
                                animationSpec = tween(180, easing = FastOutSlowInEasing),
                                initialOffsetY = { it / 4 }
                            )) togetherWith (fadeOut(tween(90)) + slideOutVertically(
                                animationSpec = tween(160, easing = FastOutSlowInEasing),
                                targetOffsetY = { -it / 5 }
                            ))
                        },
                        label = "argon-stopwatch-digit-roll"
                    ) { time ->
                        Text(
                            text = time,
                            modifier = Modifier.combinedClickable(
                                onClick = {
                                    runStopwatchAction(if (timerRunning) "pause" else "start")
                                }
                            ),
                            color = primaryText,
                            fontSize = 54.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.SansSerif,
                            letterSpacing = 1.2.sp,
                            textAlign = TextAlign.Center,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }

                    AnimatedVisibility(
                        visible = !focusMode,
                        enter = fadeIn(tween(220)) + slideInVertically(initialOffsetY = { 10 }),
                        exit = fadeOut(tween(180)) + slideOutVertically(targetOffsetY = { -8 })
                    ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.widthIn(max = availableWidth - 24.dp).padding(horizontal = 10.dp)
                    ) {
                        items(subjects, key = { it.name }) { subject ->
                            Box {
                                val selected = activeSubject == subject.name
                                Surface(
                                    modifier = Modifier.combinedClickable(
                                        onClick = {
                                            selectedSubject = subject.name
                                            repository.selectSubject(userId, subject.name)
                                            statusMessage = null
                                        },
                                        onLongClick = { subjectMenu = subject.name }
                                    ),
                                    shape = CircleShape,
                                    color = ArgonSubjectPalette[subject.color.coerceIn(0, 6)],
                                    border = if (selected) BorderStroke(2.dp, Color(0xFF222222))
                                    else BorderStroke(1.dp, Color.Transparent)
                                ) {
                                    Text(
                                        subject.name,
                                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                                        color = Color(0xFF454545),
                                        fontSize = 14.sp,
                                        maxLines = 1
                                    )
                                }
                                DropdownMenu(
                                    expanded = subjectMenu == subject.name,
                                    onDismissRequest = { subjectMenu = null }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        onClick = {
                                            subjectDraft = subject.name
                                            editingSubject = subject.name
                                            subjectMenu = null
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Colour") },
                                        onClick = {
                                            colourMenuSubject = subject.name
                                            subjectMenu = null
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            updateSubjects(subjects.filterNot { it.name == subject.name })
                                            subjectMenu = null
                                        }
                                    )
                                }
                            }
                        }
                        item {
                            Surface(
                                modifier = Modifier.size(44.dp).combinedClickable(
                                    onClick = {
                                        if (subjectsEditable && subjects.size < 40) {
                                            subjectDraft = ""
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
                                    symbol = "▦",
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
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 34.dp, bottom = 30.dp),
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
                        Text("▦", fontSize = 29.sp, color = Color(0xFF222222))
                    }
                }
            }
        }
    }

    if (addSubjectDialog || editingSubject != null) {
        val renaming = editingSubject != null
        AlertDialog(
            onDismissRequest = {
                addSubjectDialog = false
                editingSubject = null
                subjectDraft = ""
            },
            title = { Text(if (renaming) "Rename subject" else "Add subject") },
            text = {
                OutlinedTextField(
                    value = subjectDraft,
                    onValueChange = { subjectDraft = it.take(32) },
                    singleLine = true,
                    label = { Text("Subject name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = subjectDraft.trim()
                    val oldName = editingSubject
                    if (name.isNotBlank() && !subjects.any {
                        it.name.equals(name, ignoreCase = true) && it.name != oldName
                    }) {
                        val updated = if (oldName == null) {
                            subjects + StudySubject(name, 0)
                        } else {
                            subjects.map { if (it.name == oldName) it.copy(name = name) else it }
                        }
                        if (selectedSubject == oldName) {
                            selectedSubject = name
                            repository.selectSubject(userId, name)
                        }
                        updateSubjects(updated)
                    } else if (name.isNotBlank()) {
                        statusMessage = "A subject with that name already exists."
                    }
                    addSubjectDialog = false
                    editingSubject = null
                    subjectDraft = ""
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    addSubjectDialog = false
                    editingSubject = null
                    subjectDraft = ""
                }) { Text("Cancel") }
            }
        )
    }

    val colourSubject = colourMenuSubject
    if (colourSubject != null) {
        AlertDialog(
            onDismissRequest = { colourMenuSubject = null },
            title = { Text("Choose colour") },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArgonSubjectPalette.forEachIndexed { index, colour ->
                        Surface(
                            modifier = Modifier.size(29.dp).combinedClickable(
                                onClick = {
                                    updateSubjects(subjects.map {
                                        if (it.name == colourSubject) it.copy(color = index) else it
                                    })
                                    colourMenuSubject = null
                                }
                            ),
                            shape = CircleShape,
                            color = colour,
                            border = BorderStroke(1.dp, Color(0xFFBBBBBB))
                        ) {}
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { colourMenuSubject = null }) { Text("Done") }
            }
        )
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
