package com.coolanas.app

import android.Manifest
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.coolanas.app.ui.theme.ArgonappTheme
import io.github.jan.supabase.annotations.SupabaseExperimental
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

class MainActivity : ComponentActivity() {
    private var errorReporter: ((String) -> Unit)? = null
    private var pendingAuthError: String? = null
    private lateinit var studySyncManager: StudySyncManager
    private var activeUserId: String? = null
    private var networkSyncSignal: (() -> Unit)? = null
    private var networkCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            observeConnectivity(validated)
        }

        override fun onLost(network: Network) {
            if (!studySyncManager.hasValidatedNetwork()) {
                activeUserId?.let { userId ->
                    runCatching { studySyncManager.markCurrentSessionOffline(userId) }
                }
                observeConnectivity(false)
            }
        }
    }

    @OptIn(SupabaseExperimental::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        studySyncManager = StudySyncManager(applicationContext)
        activeUserId = getSharedPreferences("argonapp_timer_runtime", MODE_PRIVATE).getString("active_user_id", null)
        ArgonappNotifications.createChannels(applicationContext)
        handleAuthDeeplink(intent)

        setContent {
            var networkAvailable by remember { mutableStateOf(studySyncManager.hasValidatedNetwork()) }
            LaunchedEffect(Unit) {
                while (true) {
                    networkAvailable = studySyncManager.hasValidatedNetwork()
                    delay(500L)
                }
            }
            val runtimePreferences = remember {
                getSharedPreferences("argonapp_timer_runtime", MODE_PRIVATE)
            }
            val profileCache = remember {
                getSharedPreferences("argonapp_profile_cache", MODE_PRIVATE)
            }
            val cachedUserId = remember { runtimePreferences.getString("active_user_id", null) }
            var accountProfile by remember {
                mutableStateOf(
                    ArgonappAccountProfile(
                        name = cachedUserId?.let { profileCache.getString("name:$it", null) } ?: "Account",
                        email = cachedUserId?.let { profileCache.getString("email:$it", null) }.orEmpty(),
                        googleAvatarUrl = cachedUserId?.let { profileCache.getString("avatar_url:$it", null) }
                    )
                )
            }
            var authenticatedUserId by remember { mutableStateOf(cachedUserId) }
            var authSessionAuthenticated by remember { mutableStateOf(false) }
            var profileUsername by remember {
                mutableStateOf(cachedUserId?.let { profileCache.getString("username:$it", null) })
            }
            var profileLoading by remember { mutableStateOf(false) }
            var profileLoadError by remember { mutableStateOf<String?>(null) }
            var usernameRefresh by remember { mutableIntStateOf(0) }
            var authError by remember { mutableStateOf<String?>(null) }
            // Never treat the cached account ID as proof of an active Supabase session.
            // Wait for Auth to restore the persisted session before making account requests.
            var authSessionReady by remember { mutableStateOf(false) }
            var launchOverlayVisible by remember { mutableStateOf(true) }
            var syncTrigger by remember { mutableIntStateOf(0) }
            val scope = rememberCoroutineScope()
            SideEffect {
                val systemBarColor = if (launchOverlayVisible) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                window.statusBarColor = systemBarColor
                window.navigationBarColor = systemBarColor
                window.decorView.systemUiVisibility = if (!launchOverlayVisible) {
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                } else {
                    0
                }
            }
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
                onResult = { }
            )

            LaunchedEffect(Unit) {
                val prefs = getSharedPreferences("argonapp_notification_permission", MODE_PRIVATE)
                val asked = prefs.getBoolean("asked_once", false)
                if (
                    Build.VERSION.SDK_INT >= 33 &&
                    !asked &&
                    !ArgonappNotifications.notificationsAllowed(this@MainActivity)
                ) {
                    prefs.edit().putBoolean("asked_once", true).apply()
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            ArgonappTheme {
                LaunchedEffect(Unit) {
                    errorReporter = { message -> authError = message }
                    networkSyncSignal = { syncTrigger++ }
                    pendingAuthError?.let {
                        authError = it
                        pendingAuthError = null
                    }

                    try {
                        SupabaseClientProvider.client.auth.sessionStatus.collect { status ->
                            when (status) {
                                is SessionStatus.Authenticated -> {
                                    authSessionAuthenticated = true
                                    authSessionReady = true
                                    val user = status.session.user
                                    val userId = user?.id
                                    val metadata = user?.userMetadata
                                    fun metadataValue(vararg keys: String): String? =
                                        keys.firstNotNullOfOrNull { key ->
                                            try {
                                                metadata?.get(key)?.jsonPrimitive?.contentOrNull
                                            } catch (_: Exception) {
                                                null
                                            }
                                        }

                                    val cachedUsername = userId?.let {
                                        getSharedPreferences("argonapp_profile_cache", MODE_PRIVATE)
                                            .getString("username:$it", null)
                                    }
                                    val accountName = metadataValue("full_name", "name", "user_name", "username")
                                        ?: user?.email?.substringBefore("@")
                                        ?: "Account"
                                    val profile = ArgonappAccountProfile(
                                        name = accountName,
                                        email = user?.email.orEmpty(),
                                        googleAvatarUrl = metadataValue("avatar_url", "picture")
                                    )
                                    accountProfile = profile
                                    val identityChanged = authenticatedUserId != userId
                                    authenticatedUserId = userId
                                    if (identityChanged || profileUsername.isNullOrBlank()) {
                                        // Rehydrate the username even when this is the same account
                                        // cached before process death. The remote profile lookup below
                                        // runs only after Auth has restored this session.
                                        profileUsername = cachedUsername?.takeIf { it.isNotBlank() }
                                            ?: metadataValue("username")
                                            ?: accountName
                                    }
                                    profileLoading = false
                                    profileLoadError = null
                                    activeUserId = userId
                                    if (userId != null) {
                                        runtimePreferences.edit().putString("active_user_id", userId).apply()
                                        profileCache.edit()
                                            .putString("name:$userId", profile.name)
                                            .putString("email:$userId", profile.email)
                                            .putString("avatar_url:$userId", profile.googleAvatarUrl)
                                            .apply()
                                    }
                                    authError = null
                                    if (userId != null) {
                                        StudySyncWorker.enqueue(applicationContext, userId)
                                    }
                                }

                                is SessionStatus.NotAuthenticated -> {
                                    authSessionAuthenticated = false
                                    authSessionReady = true
                                    // A failed token refresh while offline must not throw away the
                                    // locally cached account. Clear it only after a real connection.
                                    if (studySyncManager.hasValidatedNetwork()) {
                                        authenticatedUserId = null
                                        profileUsername = null
                                        profileLoading = false
                                        profileLoadError = null
                                        activeUserId = null
                                        runtimePreferences.edit().remove("active_user_id").apply()
                                        StudyTimerNotificationService.hide(applicationContext)
                                        accountProfile = ArgonappAccountProfile()
                                    }
                                }

                                else -> Unit
                            }
                        }
                    } catch (error: Exception) {
                        authSessionReady = true
                        reportAuthError(
                            "Could not read login state: ${error.message ?: error::class.java.simpleName}",
                            error
                        )
                    }
                }

                LaunchedEffect(authSessionReady) {
                    if (!authSessionReady) {
                        delay(2_500L)
                        authSessionReady = true
                    }
                }

                LaunchedEffect(authSessionReady) {
                    if (authSessionReady) {
                        delay(720L)
                        launchOverlayVisible = false
                    }
                }

                LaunchedEffect(authenticatedUserId, authSessionAuthenticated, usernameRefresh, syncTrigger) {
                    val userId = authenticatedUserId
                    if (userId != null) {
                        val cache = getSharedPreferences("argonapp_profile_cache", MODE_PRIVATE)
                        val cached = cache.getString("username:$userId", null)
                        if (!shouldLoadArgonappProfile(userId, authSessionAuthenticated)) {
                            // The ID cache lets the timer open offline, but it is not an auth token.
                            // Do not query RLS-protected profile data until Supabase restores the session.
                            if (profileUsername.isNullOrBlank() && !cached.isNullOrBlank()) {
                                profileUsername = cached
                            }
                            profileLoading = false
                            profileLoadError = null
                            return@LaunchedEffect
                        }
                        if (!studySyncManager.hasValidatedNetwork()) {
                            if (!cached.isNullOrBlank()) profileUsername = cached
                            profileLoading = false
                            profileLoadError = null
                            return@LaunchedEffect
                        }

                        profileLoading = profileUsername.isNullOrBlank()
                        profileLoadError = null
                        try {
                            val loadedUsername = loadArgonappProfileUsername(userId)
                            profileUsername = loadedUsername
                            if (!loadedUsername.isNullOrBlank()) {
                                cache.edit().putString("username:$userId", loadedUsername).apply()
                            } else {
                                cache.edit().remove("username:$userId").apply()
                            }
                        } catch (_: Exception) {
                            // A cached/fallback identity is enough to open the dashboard.
                            // Only block on this screen when no identity is available yet.
                            if (profileUsername.isNullOrBlank()) {
                                profileLoadError = "Could not load your account profile. Check your connection and retry."
                            }
                        } finally {
                            profileLoading = false
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize().testTag("app-root"),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val userId = authenticatedUserId
                        when {
                            !authSessionReady -> Box(
                                modifier = Modifier.fillMaxSize().background(Color.White)
                            )
                            userId != null -> when {
                                profileLoading -> ArgonappProfileLoadingScreen()
                                profileLoadError != null && profileUsername.isNullOrBlank() -> ArgonappProfileLoadingScreen(
                                    message = profileLoadError,
                                    onRetry = { usernameRefresh++ }
                                )
                                profileUsername.isNullOrBlank() -> ArgonappUsernameSetupScreen(
                                    userId = userId,
                                    signOutEnabled = networkAvailable,
                                    onSaved = { username ->
                                        profileUsername = username
                                        getSharedPreferences("argonapp_profile_cache", MODE_PRIVATE)
                                            .edit().putString("username:$userId", username).apply()
                                        accountProfile = accountProfile.copy(name = username)
                                    },
                                    onSignOut = {
                                        scope.launch {
                                            try {
                                                SupabaseClientProvider.client.auth.signOut()
                                                authError = null
                                            } catch (_: Exception) {
                                                reportAuthError("Could not sign out.")
                                            }
                                        }
                                    }
                                )
                                else -> StudyDashboardScreen(
                                    userId = userId,
                                    repository = studySyncManager,
                                    syncVersion = syncTrigger,
                                    accountProfile = accountProfile,
                                    onSignOut = {
                                        scope.launch {
                                            try {
                                                SupabaseClientProvider.client.auth.signOut()
                                                authError = null
                                            } catch (_: Exception) {
                                                reportAuthError("Could not sign out.")
                                            }
                                        }
                                    }
                                )
                            }
                            else -> ArgonappAuthScreen(
                                externalError = authError,
                                onDismissExternalError = { authError = null }
                            )
                        }

                        if (launchOverlayVisible) {
                            ArgonappLaunchScreen(visible = !authSessionReady)
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        CoolanasAppRuntime.isForeground = true
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        try {
            if (!networkCallbackRegistered) {
                connectivity.registerDefaultNetworkCallback(networkCallback)
                networkCallbackRegistered = true
            }
            val active = connectivity.activeNetwork
            val capabilities = active?.let(connectivity::getNetworkCapabilities)
            val validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            observeConnectivity(validated)
            if (!validated) {
                activeUserId?.let { userId ->
                    runCatching { studySyncManager.markCurrentSessionOffline(userId) }
                }
            }
        } catch (error: SecurityException) {
            Log.w(LOG_TAG, "Network state is unavailable; WorkManager will retry queued sync.", error)
        }
    }

    override fun onStop() {
        CoolanasAppRuntime.isForeground = false
        activeUserId?.let { userId ->
            StudySyncWorker.enqueue(applicationContext, userId)
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (networkCallbackRegistered) {
            val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        super.onDestroy()
    }

    private fun observeConnectivity(validated: Boolean) {
        val preferences = getSharedPreferences("argonapp_connection_state", MODE_PRIVATE)
        if (!preferences.getBoolean("initialized", false)) {
            preferences.edit()
                .putBoolean("initialized", true)
                .putBoolean("validated", validated)
                .apply()
            return
        }
        val wasValidated = preferences.getBoolean("validated", false)
        preferences.edit().putBoolean("validated", validated).apply()
        if (validated && !wasValidated) signalNetworkSync()
    }

    private fun signalNetworkSync() {
        val userId = activeUserId ?: return
        StudySyncWorker.enqueue(applicationContext, userId)
        runOnUiThread { networkSyncSignal?.invoke() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthDeeplink(intent)
    }

    @OptIn(SupabaseExperimental::class)
    private fun handleAuthDeeplink(callbackIntent: Intent) {
        val callbackUri = callbackIntent.data ?: return
        if (
            callbackIntent.action != Intent.ACTION_VIEW ||
            callbackUri.scheme != SupabaseClientProvider.AUTH_REDIRECT_SCHEME ||
            callbackUri.host != SupabaseClientProvider.AUTH_REDIRECT_HOST
        ) return

        Log.d(LOG_TAG, "Received Supabase OAuth deep link for ${callbackUri.scheme}://${callbackUri.host}.")
        try {
            SupabaseClientProvider.client.handleDeeplinks(
                callbackIntent,
                onError = { error ->
                    reportAuthError(
                        "Authentication callback failed: ${error.message ?: error::class.java.simpleName}",
                        error
                    )
                }
            )
        } catch (error: Exception) {
            reportAuthError(
                "Authentication callback failed: ${error.message ?: error::class.java.simpleName}",
                error
            )
        }
    }

    private fun reportAuthError(message: String, error: Throwable? = null) {
        if (error != null) Log.e(LOG_TAG, message, error) else Log.e(LOG_TAG, message)
        runOnUiThread {
            val reporter = errorReporter
            if (reporter != null) reporter(message) else pendingAuthError = message
        }
    }

    companion object {
        private const val LOG_TAG = "ArgonappAuth"
    }
}
