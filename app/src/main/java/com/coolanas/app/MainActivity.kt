package com.coolanas.app

import android.content.Intent
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coolanas.app.ui.theme.CoolanasTheme
import io.github.jan.supabase.annotations.SupabaseExperimental
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.launch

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
            if (validated) signalNetworkSync()
        }
    }

    @OptIn(SupabaseExperimental::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        studySyncManager = StudySyncManager(applicationContext)
        CoolanasNotifications.createChannels(applicationContext)
        handleAuthDeeplink(intent)
        setContent {
            val cachedAccountPrefs = remember {
                getSharedPreferences(CACHED_ACCOUNT_PREFS, MODE_PRIVATE)
            }
            var accountProfile by remember {
                mutableStateOf(
                    CoolanasAccountProfile(
                        name = cachedAccountPrefs.getString(CACHED_NAME, "Account") ?: "Account",
                        email = cachedAccountPrefs.getString(CACHED_EMAIL, "").orEmpty(),
                        googleAvatarUrl = cachedAccountPrefs.getString(CACHED_AVATAR_URL, null)
                    )
                )
            }
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
                onResult = { }
            )
            LaunchedEffect(Unit) {
                val prefs = getSharedPreferences("coolanas_notification_permission", MODE_PRIVATE)
                val asked = prefs.getBoolean("asked_once", false)
                if (Build.VERSION.SDK_INT >= 33 && !asked && !CoolanasNotifications.notificationsAllowed(this@MainActivity)) {
                    prefs.edit().putBoolean("asked_once", true).apply()
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            CoolanasTheme() {
                var authenticatedUserId by remember {
                    mutableStateOf(cachedAccountPrefs.getString(CACHED_USER_ID, null))
                }
                var isStartingLogin by remember { mutableStateOf(false) }
                var errorLog by remember { mutableStateOf<String?>(null) }
                var syncTrigger by remember { mutableIntStateOf(0) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(Unit) {
                    errorReporter = { message -> errorLog = message }
                    networkSyncSignal = { syncTrigger++ }
                    pendingAuthError?.let {
                        errorLog = it
                        pendingAuthError = null
                    }
                    try {
                        SupabaseClientProvider.client.auth.sessionStatus.collect { status ->
                            when (status) {
                                is SessionStatus.Authenticated -> {
                                    val user = status.session.user
                                    val userId = user?.id
                                    val metadata = user?.userMetadata
                                    fun metadataValue(vararg keys: String): String? =
                                        keys.firstNotNullOfOrNull { key ->
                                            try { metadata?.get(key)?.jsonPrimitive?.contentOrNull }
                                            catch (_: Exception) { null }
                                        }
                                    accountProfile = CoolanasAccountProfile(
                                        name = metadataValue("full_name", "name", "user_name")
                                            ?: "Account",
                                        email = user?.email.orEmpty(),
                                        googleAvatarUrl = metadataValue("avatar_url", "picture")
                                    )
                                    authenticatedUserId = userId
                                    activeUserId = userId
                                    if (userId != null) {
                                        cachedAccountPrefs.edit()
                                            .putString(CACHED_USER_ID, userId)
                                            .putString(CACHED_NAME, accountProfile.name)
                                            .putString(CACHED_EMAIL, accountProfile.email)
                                            .putString(CACHED_AVATAR_URL, accountProfile.googleAvatarUrl)
                                            .apply()
                                        StudySyncWorker.enqueue(applicationContext, userId)
                                    }
                                }
                                is SessionStatus.NotAuthenticated -> {
                                    // Keep the locally cached account if token refresh cannot run offline.
                                    if (studySyncManager.hasValidatedNetwork()) {
                                        authenticatedUserId = null
                                        activeUserId = null
                                        cachedAccountPrefs.edit().clear().apply()
                                        StudyTimerNotificationService.hide(applicationContext)
                                        accountProfile = CoolanasAccountProfile()
                                    }
                                }
                                else -> Unit
                            }
                        }
                    } catch (error: Exception) {
                        reportAuthError(
                            "Could not read login state: ${error.message ?: error::class.java.simpleName}",
                            error
                        )
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize().testTag("app-root"),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    val userId = authenticatedUserId
                    SideEffect {
                        // The dashboard controls immersive mode only while timing or in Focus mode.
                        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                    }
                    if (userId != null) {
                        StudyDashboardScreen(
                            userId = userId,
                            repository = studySyncManager,
                            syncVersion = syncTrigger,
                            accountProfile = accountProfile,
                            onSignOut = {
                                scope.launch {
                                    try {
                                        SupabaseClientProvider.client.auth.signOut()
                                        cachedAccountPrefs.edit().clear().apply()
                                        authenticatedUserId = null
                                        activeUserId = null
                                    } catch (error: Exception) {
                                        reportAuthError(
                                            "Could not sign out: ${error.message ?: error::class.java.simpleName}",
                                            error
                                        )
                                    }
                                }
                            }
                        )
                    } else {
                        val loginGlassSettings = remember {
                            CoolanasGlassSettings.load(applicationContext)
                        }
                        CoolanasGlassHost(
                            settings = loginGlassSettings,
                            modifier = Modifier.fillMaxSize(),
                            backdropContent = {
                                val dark = isSystemInDarkTheme()
                                Box(
                                    Modifier.fillMaxSize().background(
                                        Brush.linearGradient(
                                            if (dark) listOf(
                                                Color(0xFF08111F),
                                                Color(0xFF182B48),
                                                Color(0xFF241B35)
                                            ) else listOf(
                                                Color(0xFFF4F8FF),
                                                Color(0xFFDCEBFC),
                                                Color(0xFFEDE4FA)
                                            )
                                        )
                                    )
                                )
                            },
                            content = {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                            Text(
                                text = "Coolanas",
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(36.dp))
                            Surface(
                                modifier = Modifier
                                    .coolanasGlassClickable(shape = RoundedCornerShape(12.dp)) {
                                        if (!isStartingLogin) {
                                            isStartingLogin = true
                                            errorLog = null
                                            scope.launch {
                                                try {
                                                    SupabaseClientProvider.client.auth.signInWith(Google)
                                                } catch (error: Exception) {
                                                    reportAuthError(
                                                        "Could not start Google sign-in: ${error.message ?: error::class.java.simpleName}",
                                                        error,
                                                    )
                                                } finally {
                                                    isStartingLogin = false
                                                }
                                            }
                                        }
                                    },
                                color = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    if (isStartingLogin) "Opening Google…" else "Continue with Google",
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }

                            if (errorLog != null) {
                                Spacer(Modifier.height(24.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Column(Modifier.padding(14.dp)) {
                                        Text("Error log", fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(6.dp))
                                        Text(errorLog ?: "")
                                    }
                                }
                            }
                                }
                            }
                        )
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
            if (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                signalNetworkSync()
            }
        } catch (error: SecurityException) {
            Log.w(LOG_TAG, "Network state is unavailable; WorkManager will retry queued sync.", error)
        }
    }

    override fun onStop() {
        CoolanasAppRuntime.isForeground = false
        // The account-owned Supabase terminal keeps running independently of the app process.
        // WorkManager only flushes completed analytics events already queued locally.
        activeUserId?.let { userId ->
            StudySyncWorker.enqueue(applicationContext, userId)
        }
        if (networkCallbackRegistered) {
            val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            try {
                connectivity.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
                // The callback may already have been removed by the system.
            }
            networkCallbackRegistered = false
        }
        super.onStop()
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

    private fun handleAuthDeeplink(callbackIntent: Intent) {
        try {
            SupabaseClientProvider.client.handleDeeplinks(
                callbackIntent,
                onError = { error ->
                    reportAuthError(
                        "Authentication callback failed: ${error.message ?: error::class.java.simpleName}",
                        error
                    )
                },
            )
        } catch (error: Exception) {
            reportAuthError(
                "Authentication callback failed: ${error.message ?: error::class.java.simpleName}",
                error
            )
        }
    }

    private fun reportAuthError(message: String, error: Throwable? = null) {
        if (error != null) {
            Log.e(LOG_TAG, message, error)
        } else {
            Log.e(LOG_TAG, message)
        }
        runOnUiThread {
            val reporter = errorReporter
            if (reporter != null) reporter(message) else pendingAuthError = message
        }
    }

    companion object {
        private const val LOG_TAG = "CoolanasAuth"
        private const val CACHED_ACCOUNT_PREFS = "coolanas_cached_account"
        private const val CACHED_USER_ID = "user_id"
        private const val CACHED_NAME = "name"
        private const val CACHED_EMAIL = "email"
        private const val CACHED_AVATAR_URL = "avatar_url"
    }
}
