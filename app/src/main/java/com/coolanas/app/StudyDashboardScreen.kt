package com.coolanas.app

import android.graphics.Bitmap
import io.github.jan.supabase.realtime.decodeRecord
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.awaitCancellation
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

data class CoolanasAccountProfile(
    val name: String = "Account",
    val email: String = "",
    val googleAvatarUrl: String? = null
)

@Serializable
private data class CoolanasNotificationDmRow(
    val id: String,
    @SerialName("sender_id") val senderId: String,
    val ciphertext: JsonObject
)

@Serializable
private data class CoolanasNotificationFriend(
    @SerialName("friend_id") val friendId: String,
    val username: String
)

private enum class DashboardPage { Timer, Analytics, Messages, Guilds, GlassSettings }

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
    notificationNavigationTrigger: Int,
    onSignOut: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    var glassSettings by remember(userId) { mutableStateOf(CoolanasGlassSettings.load(appContext)) }
    val darkMode = isSystemInDarkTheme()
    val cached = remember(userId) { repository.cachedSubjects(userId) }
    var subjects by remember(userId) {
        mutableStateOf(cached ?: StudySyncManager.defaultSubjects)
    }
    var subjectsEditable by remember(userId) { mutableStateOf(true) }
    var selectedSubject by remember(userId) {
        mutableStateOf(repository.selectedSubject(userId))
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
    var inlineEditingSubject by remember(userId) { mutableStateOf<String?>(null) }
    var inlineSubjectDraft by remember(userId) { mutableStateOf("") }
    val inlineSubjectFocusRequester = remember { FocusRequester() }
    var activePage by remember(userId) { mutableStateOf(DashboardPage.Timer) }
    var hasJoinedGuild by remember(userId) { mutableStateOf(false) }
    val showAnalytics = activePage == DashboardPage.Analytics
    val showMessages = activePage == DashboardPage.Messages
    var analyticsSnapshot by remember(userId) { mutableStateOf(StudyAnalyticsSnapshot()) }
    var analyticsLoading by remember(userId) { mutableStateOf(false) }

    val timerRunning = timer.startedAtMs != null
    val timerPaused = !timerRunning && timer.elapsedMs > 0L
    val pageBackground = when {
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
        targetValue = if (timerRunning) 1.04f else 1f,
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

    LaunchedEffect(inlineEditingSubject) {
        if (inlineEditingSubject != null) {
            delay(100L)
            runCatching { inlineSubjectFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(userId) {
        hasJoinedGuild = withContext(Dispatchers.IO) {
            runCatching {
                SupabaseClientProvider.client.postgrest
                    .rpc("coolanas_guild_get_or_create")
                    .decodeAs<GuildData?>() != null
            }.getOrDefault(false)
        }
    }

    LaunchedEffect(userId) {
        entryVisible = false
        delay(65L)
        entryVisible = true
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
            stopwatchError = error.message ?: "Your account stopwatch could not be loaded."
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
        if (syncVersion > 0) {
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
                stopwatchError = error.message ?: "Your account stopwatch could not refresh."
            }
            val loadedSubjects = withContext(Dispatchers.IO) { repository.loadSubjects(userId) }
            subjects = loadedSubjects.subjects
            subjectsEditable = loadedSubjects.editable
            avatar = withContext(Dispatchers.IO) {
                repository.loadProfileAvatar(userId, accountProfile.googleAvatarUrl)
            }
            withContext(Dispatchers.IO) { repository.syncPending(userId) }
        }
    }

    // Update the visible stopwatch once per second, only on pages that display it.
    // The previous 250 ms ticker recomposed the entire dashboard four times per second,
    // including Guilds and Messages where most of those updates were invisible.
    LaunchedEffect(userId, activePage, timer.startedAtMs) {
        now = System.currentTimeMillis()
        if (timer.startedAtMs == null ||
            (activePage != DashboardPage.Timer && activePage != DashboardPage.Guilds)
        ) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            now = System.currentTimeMillis()
        }
    }

    // Realtime refreshes the same account-owned terminal used by the website and Guild.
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
                    stopwatchError = error.message ?: "Could not refresh the shared stopwatch."
                }
            }
        }
        val subscription = launch {
            try {
                withTimeoutOrNull(8_000L) {
                    channel.subscribe(blockUntilSubscribed = false)
                }
            } catch (error: Exception) {
                stopwatchError = error.message ?: "Live updates are unavailable; periodic refresh will continue."
            }
        }
        suspend fun refreshTerminal() {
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
                    stopwatchError = error.message ?: "Your account stopwatch could not refresh."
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

    LaunchedEffect(notificationNavigationTrigger) {
        if (notificationNavigationTrigger > 0) activePage = DashboardPage.Messages
    }

    LaunchedEffect(userId) {
        val knownNames = mutableMapOf<String, String>()
        val channel = SupabaseClientProvider.client.realtime.channel("coolanas-mobile-message-notifications-$userId")
        val incoming = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
            table = "coolanas_dm_messages"
        }
        val observer = launch {
            incoming.collect { action ->
                val row = runCatching { action.decodeRecord<CoolanasNotificationDmRow>() }.getOrNull()
                    ?: return@collect
                if (row.senderId == userId || CoolanasAppRuntime.isForeground) return@collect
                if (!CoolanasNotifications.notificationsAllowed(appContext)) return@collect
                val body = if (row.ciphertext["v"]?.jsonPrimitive?.contentOrNull == "0") {
                    row.ciphertext["plaintext"]?.jsonPrimitive?.contentOrNull.orEmpty()
                } else {
                    "You received a message."
                }
                val sender = knownNames[row.senderId] ?: try {
                    val friends = withContext(Dispatchers.IO) {
                        SupabaseClientProvider.client.postgrest.rpc("coolanas_friend_list")
                            .decodeList<CoolanasNotificationFriend>()
                    }
                    friends.associate { it.friendId to it.username }.also { knownNames.putAll(it) }[row.senderId]
                } catch (_: Exception) {
                    null
                }
                CoolanasNotifications.notifyMessage(
                    appContext,
                    sender ?: "New Coolanas message",
                    body,
                    row.senderId
                )
            }
        }
        try {
            channel.subscribe(blockUntilSubscribed = false)
            awaitCancellation()
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            // Realtime reconnects automatically; the inbox itself keeps a refresh path.
        } finally {
            observer.cancel()
            SupabaseClientProvider.client.realtime.removeChannel(channel)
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
        val estimatedServerNow = System.currentTimeMillis() + serverClockOffsetMs
        val optimistic = when (action) {
            "start" -> previous.copy(
                startedAtMs = if (previous.startedAtMs == null) estimatedServerNow else previous.startedAtMs,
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
        updateStudyTimerNotification(appContext, optimistic, serverClockOffsetMs, selectedSubject)
        stopwatchBusy = true
        stopwatchError = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    repository.accountStopwatchAction(
                        userId = userId,
                        action = action,
                        subjectForStart = selectedSubject
                    )
                }
                timer = result.timer
                serverClockOffsetMs = result.serverClockOffsetMs
                updateStudyTimerNotification(appContext, result.timer, result.serverClockOffsetMs, selectedSubject)
                if (action == "pause" || action == "reset") syncInBackground()
            } catch (error: Exception) {
                timer = previous
                updateStudyTimerNotification(appContext, previous, serverClockOffsetMs, selectedSubject)
                stopwatchError = error.message ?: "Your personal stopwatch could not sync. Try again."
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

    val glowTransition = rememberInfiniteTransition(label = "timer-glow")
    val greenDrift by glowTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(15_000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "green-drift"
    )
    val redPulse by glowTransition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(8_000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "red-pulse"
    )

    CoolanasGlassHost(
        settings = glassSettings,
        modifier = Modifier.fillMaxSize(),
        backdropContent = {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(
                        colors = when {
                            timerRunning -> listOf(Color(0xFF070A12), Color(0xFF171322), Color(0xFF0B1A20))
                            timerPaused -> listOf(animatedBackground, Color(0xFFE8EAF4), Color(0xFFEDE4F6))
                            darkMode -> listOf(Color(0xFF0C1423), Color(0xFF17243A), Color(0xFF171827))
                            else -> listOf(Color(0xFFF2F6FD), Color(0xFFE5EEF9), Color(0xFFF0EAF9))
                        }
                    )
                )
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val firstGlow = if (darkMode) Color(0xFF5977C5).copy(alpha = 0.28f) else Color(0xFF8AB9F1).copy(alpha = 0.34f)
                    val secondGlow = if (darkMode) Color(0xFF9B64C5).copy(alpha = 0.21f) else Color(0xFFB7A0E8).copy(alpha = 0.28f)
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(firstGlow, Color.Transparent),
                            center = Offset(size.width * (0.18f + greenDrift * 0.36f), size.height * 0.22f),
                            radius = max(size.width, size.height) * 0.68f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(secondGlow, Color.Transparent),
                            center = Offset(size.width * (0.86f - greenDrift * 0.24f), size.height * 0.68f),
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
                                colors = listOf(Color(0xFF9D263A).copy(alpha = redPulse * 0.24f), Color.Transparent),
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
                DashboardPage.Messages -> StudyMessagingScreen(userId = userId)
                DashboardPage.Guilds -> StudyGuildsScreen(
                    userId = userId,
                    timer = timer,
                    serverNowMillis = now + serverClockOffsetMs,
                    networkRevision = syncVersion,
                    onToggleTimer = { runStopwatchAction(if (timer.startedAtMs != null) "pause" else "start") },
                    onResetTimer = { runStopwatchAction("reset") },
                    onOpenTimer = { activePage = DashboardPage.Timer },
                    onStartTimerInGuild = {
                        if (timer.startedAtMs == null) {
                            if (selectedSubject.isNullOrBlank()) {
                                activePage = DashboardPage.Timer
                                runStopwatchAction("start")
                            } else {
                                runStopwatchAction("start")
                                activePage = DashboardPage.Guilds
                            }
                        } else {
                            activePage = DashboardPage.Guilds
                        }
                    },
                    onGuildMembershipChanged = { hasJoinedGuild = it }
                )
                DashboardPage.GlassSettings -> CoolanasGlassSettingsScreen(
                    settings = glassSettings,
                    onSettingsChange = { updated ->
                        glassSettings = updated
                        updated.save(appContext)
                    },
                    onBack = { activePage = DashboardPage.Timer }
                )
                DashboardPage.Timer -> {
        if (timerRunning || !selectedSubject.isNullOrBlank()) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = max(size.width, size.height) * 0.9f
                if (timerRunning) {
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF8F1424).copy(alpha = redPulse * 0.48f),
                                Color(0xFF5C0812).copy(alpha = redPulse * 0.23f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.48f),
                            radius = radius
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF239451).copy(alpha = 0.35f),
                                Color(0xFF12693A).copy(alpha = 0.17f),
                                Color.Transparent
                            ),
                            center = Offset(
                                size.width * (0.24f + greenDrift * 0.52f),
                                size.height * (0.34f + (1f - greenDrift) * 0.34f)
                            ),
                            radius = radius * 0.76f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF26965A).copy(alpha = 0.2f),
                                Color.Transparent
                            ),
                            center = Offset(
                                size.width * (0.78f - greenDrift * 0.3f),
                                size.height * (0.72f - greenDrift * 0.24f)
                            ),
                            radius = radius * 0.58f
                        )
                    )
                }
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            activeSubjectColour.copy(alpha = if (timerRunning) 0.26f else 0.22f),
                            activeSubjectColour.copy(alpha = 0.09f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.78f),
                        radius = radius * 0.58f
                    )
                )
            }
        }

        AnimatedVisibility(
            visible = entryVisible && !timerRunning && activePage != DashboardPage.GlassSettings,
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
            Box {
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
                DropdownMenu(
                    expanded = accountMenuOpen,
                    onDismissRequest = { accountMenuOpen = false },
                    modifier = Modifier.coolanasLiquidGlass(shape = RoundedCornerShape(18.dp), opacityMultiplier = 1.10f)
                ) {
                    Column(
                        modifier = Modifier.width(254.dp).padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            accountProfile.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        if (accountProfile.email.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                accountProfile.email,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth().height(1.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        ) {}
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .coolanasGlassClickable(shape = RoundedCornerShape(12.dp), opacityMultiplier = 1.12f) {
                                    accountMenuOpen = false
                                    activePage = DashboardPage.GlassSettings
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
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
                            modifier = Modifier.fillMaxWidth().coolanasGlassClickable(shape = CircleShape) {
                                accountMenuOpen = false
                                onSignOut()
                            }.padding(horizontal = 10.dp, vertical = 10.dp),
                            color = MaterialTheme.colorScheme.error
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
                    .fillMaxWidth(0.9f)
                    .widthIn(max = if (timerRunning) 490.dp else 390.dp)
                    .graphicsLayer {
                        scaleX = timerScale
                        scaleY = timerScale
                    }
                    .animateContentSize(tween(550, easing = FastOutSlowInEasing))
                    .coolanasLiquidGlass(shape = RoundedCornerShape(22.dp), opacityMultiplier = 1.20f),
                shape = RoundedCornerShape(22.dp),
                color = Color.Transparent,
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = if (darkMode) 0.20f else 0.56f)),
                tonalElevation = 0.dp
            ) {
                Box(
                    modifier = Modifier.padding(
                        horizontal = if (timerRunning) 20.dp else 14.dp,
                        vertical = if (timerRunning) 18.dp else 13.dp
                    )
                ) {
                    Text(
                        text = formatStudyTime(timer.elapsedAt(now + serverClockOffsetMs)),
                        modifier = Modifier.align(Alignment.Center),
                        fontSize = if (timerRunning) 27.sp else 34.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-1.8).sp,
                        color = if (darkMode && !timerRunning && !timerPaused) Color(0xFFF6F6F7) else Color(0xFF171717),
                        textAlign = TextAlign.Center
                    )
                    Row(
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
                                if (!timerRunning && hasJoinedGuild && !selectedSubject.isNullOrBlank()) {
                                    runStopwatchAction("start")
                                    activePage = DashboardPage.Guilds
                                } else {
                                    runStopwatchAction(if (timerRunning) "pause" else "start")
                                }
                            },
                            icon = if (timerRunning) TimerControlIcon.Pause else TimerControlIcon.Play,
                            enabled = stopwatchReady && !stopwatchBusy && subjectsEditable &&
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
            visible = entryVisible && !shownSubject.isNullOrBlank() && (timerRunning || timerPaused),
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
            visible = entryVisible && !timerRunning,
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
                    Box {
                        val chosen = selectedSubject == subject.name
                        var lastSubjectTapAt by remember(subject.name) { mutableLongStateOf(0L) }
                        Surface(
                            modifier = Modifier.coolanasGlassClickable(shape = CircleShape) {
                                val tappedAt = android.os.SystemClock.elapsedRealtime()
                                if (lastSubjectTapAt > 0L && tappedAt - lastSubjectTapAt <= 350L) {
                                    subjectMenu = subject.name
                                    lastSubjectTapAt = 0L
                                } else {
                                    lastSubjectTapAt = tappedAt
                                    inlineEditingSubject?.let { finishInlineSubjectEdit(it) }
                                    selectedSubject = subject.name
                                    repository.selectSubject(userId, subject.name)
                                }
                            },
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
                        DropdownMenu(
                            expanded = subjectMenu == subject.name,
                            onDismissRequest = { subjectMenu = null }
                        ) {
                            Text(
                                "Rename",
                                modifier = Modifier.fillMaxWidth().coolanasGlassClickable(shape = RoundedCornerShape(10.dp)) {
                                    subjectMenu = null
                                    inlineEditingSubject = subject.name
                                    inlineSubjectDraft = subject.name
                                }.padding(horizontal = 14.dp, vertical = 11.dp),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "Colour",
                                modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StudySyncManager.subjectPalette.forEachIndexed { index, paletteColour ->
                                    Surface(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .coolanasGlassClickable(shape = CircleShape, tint = Color(paletteColour)) {
                                                val updated = subjects.map {
                                                    if (it.name == subject.name) it.copy(color = index) else it
                                                }
                                                saveSubjectChanges(updated)
                                                subjectMenu = null
                                            },
                                        shape = CircleShape,
                                        color = Color.Transparent,
                                        border = androidx.compose.foundation.BorderStroke(
                                            if (subject.color == index) 2.dp else 1.dp,
                                            if (subject.color == index) Color(0xFF333333) else Color(0xFFBBBBBB)
                                        )
                                    ) {}
                                }
                            }
                            Text(
                                "Delete",
                                modifier = Modifier.fillMaxWidth().coolanasGlassClickable(shape = RoundedCornerShape(10.dp)) {
                                    saveSubjectChanges(subjects.filterNot { it.name == subject.name })
                                    subjectMenu = null
                                }.padding(horizontal = 14.dp, vertical = 11.dp),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                item {
                    Surface(
                        modifier = Modifier
                            .size(30.dp)
                            .coolanasGlassClickable(shape = CircleShape, tint = Color(0xFF303238)) {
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

        val guildKeyboardVisible = activePage == DashboardPage.Guilds &&
            WindowInsets.ime.getBottom(LocalDensity.current) > 0

        if (activePage == DashboardPage.Guilds && !guildKeyboardVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(112.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFF080808).copy(alpha = 0.10f),
                                Color(0xFF080808).copy(alpha = 0.24f),
                                Color(0xFF080808).copy(alpha = 0.42f)
                            )
                        )
                    )
            )
        }

        AnimatedVisibility(
            visible = activePage != DashboardPage.GlassSettings && !(activePage == DashboardPage.Timer && timerRunning) && !guildKeyboardVisible,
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
            1.dp,
            if (icon == TimerControlIcon.Play || icon == TimerControlIcon.Pause) background else Color(0xFFDADADA)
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
    Surface(
        modifier = modifier
            .fillMaxWidth(0.88f)
            .widthIn(max = 380.dp)
            .height(if (activePage == DashboardPage.Guilds) 68.dp else 62.dp)
            .coolanasLiquidGlass(shape = RoundedCornerShape(32.dp), opacityMultiplier = 1.22f),
        shape = RoundedCornerShape(32.dp),
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            Color.White.copy(alpha = if (activePage == DashboardPage.Timer) 0.24f else 0.48f)
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(DashboardPage.Timer, "Timer", "◷"),
                Triple(DashboardPage.Analytics, "Analytics", "▥"),
                Triple(DashboardPage.Messages, "Messages", "✉"),
                Triple(DashboardPage.Guilds, "Guilds", "♧")
            ).forEach { (page, label, symbol) ->
                val selected = activePage == page
                val selectionColour by animateColorAsState(
                    targetValue = if (selected) { if (activePage != DashboardPage.Timer) Color(0xFFDCE9FF) else Color(0xFF514568) } else Color.Transparent,
                    animationSpec = tween(480, easing = FastOutSlowInEasing),
                    label = "navigation-selection-$label"
                )
                val selectionScale by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.965f,
                    animationSpec = tween(480, easing = FastOutSlowInEasing),
                    label = "navigation-scale-$label"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = selectionScale
                            scaleY = selectionScale
                        }
                        .background(selectionColour.copy(alpha = if (selected) 0.16f else 0f), RoundedCornerShape(25.dp))
                        .coolanasGlassClickable(
                            shape = RoundedCornerShape(25.dp),
                            opacityMultiplier = if (selected) 1.22f else 0.42f,
                            onClick = { onSelect(page) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val iconTint = if (activePage != DashboardPage.Timer) {
                        if (selected) Color(0xFF246CCB) else Color(0xFF7B879B)
                    } else if (selected) Color(0xFFF0E8FF) else Color(0xFFB8BBC4)
                    when (page) {
                        DashboardPage.Messages -> MessagingNavigationGlyph(iconTint)
                        DashboardPage.Guilds -> GuildNavigationGlyph(iconTint)
                        else -> Text(symbol, color = iconTint, fontSize = 17.sp)
                    }
                    Text(
                        label,
                        color = iconTint,
                        fontSize = if (activePage == DashboardPage.Guilds) 11.sp else 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}


@Composable
private fun GuildNavigationGlyph(tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(tint, radius = size.width * 0.13f, center = Offset(size.width * 0.50f, size.height * 0.25f), style = stroke)
        drawCircle(tint, radius = size.width * 0.105f, center = Offset(size.width * 0.20f, size.height * 0.38f), style = stroke)
        drawCircle(tint, radius = size.width * 0.105f, center = Offset(size.width * 0.80f, size.height * 0.38f), style = stroke)
        drawArc(
            color = tint, startAngle = 200f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(size.width * 0.25f, size.height * 0.35f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.50f, size.height * 0.52f),
            style = stroke
        )
        drawArc(
            color = tint, startAngle = 200f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(size.width * 0.01f, size.height * 0.49f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.36f, size.height * 0.39f),
            style = stroke
        )
        drawArc(
            color = tint, startAngle = 200f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(size.width * 0.63f, size.height * 0.49f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.36f, size.height * 0.39f),
            style = stroke
        )
    }
}

@Composable
private fun MessagingNavigationGlyph(tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.08f, size.height * 0.10f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.70f, size.height * 0.58f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
            style = stroke
        )
        val firstTail = Path().apply {
            moveTo(size.width * 0.24f, size.height * 0.68f)
            lineTo(size.width * 0.18f, size.height * 0.86f)
            lineTo(size.width * 0.43f, size.height * 0.68f)
        }
        drawPath(firstTail, tint, style = stroke)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.34f, size.height * 0.34f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.58f, size.height * 0.50f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
            style = stroke
        )
        val secondTail = Path().apply {
            moveTo(size.width * 0.70f, size.height * 0.83f)
            lineTo(size.width * 0.78f, size.height * 0.96f)
            lineTo(size.width * 0.83f, size.height * 0.83f)
        }
        drawPath(secondTail, tint, style = stroke)
    }
}

private fun formatStudyTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}
