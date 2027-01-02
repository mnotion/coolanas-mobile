package com.coolanas.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
private data class ArgonappProfileUsernameRow(
    @SerialName("username") val username: String? = null
)

suspend fun loadArgonappProfileUsername(userId: String): String? =
    withContext(Dispatchers.IO) {
        SupabaseClientProvider.client.postgrest.from("profiles").select {
            filter { eq("id", userId) }
        }.decodeList<ArgonappProfileUsernameRow>().firstOrNull()?.username
    }

private suspend fun saveArgonappProfileUsername(userId: String, username: String) =
    withContext(Dispatchers.IO) {
        SupabaseClientProvider.client.postgrest.from("profiles").update({
            set("username", username)
        }) {
            filter { eq("id", userId) }
        }
        val persisted = SupabaseClientProvider.client.postgrest.from("profiles").select {
            filter { eq("id", userId) }
        }.decodeList<ArgonappProfileUsernameRow>().firstOrNull()?.username
        if (persisted != username) {
            throw IllegalStateException("Your username could not be saved. Please try again.")
        }
    }

private fun isArgonplatUsernameValid(value: String): Boolean {
    val clean = value.trim()
    val length = clean.codePointCount(0, clean.length)
    if (length !in 4..100 || clean.any { it.isWhitespace() }) return false
    return !Regex("[\\p{So}\\p{Sk}\\u20E3]").containsMatchIn(clean)
}

@Composable
fun ArgonappUsernameSetupScreen(
    userId: String,
    onSaved: (String) -> Unit,
    onSignOut: () -> Unit,
    signOutEnabled: Boolean
) {
    val scope = rememberCoroutineScope()
    var username by remember(userId) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val clean = username.trim()
        if (!isArgonplatUsernameValid(clean)) {
            message = "Use 4–100 characters, with no spaces or emojis."
            return
        }
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                saveArgonappProfileUsername(userId, clean)
                onSaved(clean)
            } catch (error: Exception) {
                val raw = error.message.orEmpty()
                message = if (raw.contains("duplicate", true) || raw.contains("unique", true)) {
                    "That username is already taken."
                } else raw.ifBlank { "Could not save your username. Try again." }
            } finally {
                busy = false
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(Color.White)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 10.dp, top = 6.dp)
                .size(48.dp)
                .alpha(if (signOutEnabled) 1f else 0.35f)
                .clickable(enabled = !busy && signOutEnabled, onClick = onSignOut),
            contentAlignment = Alignment.Center
        ) {
            Text("‹", color = Color.Black, fontSize = 42.sp, fontWeight = FontWeight.Normal)
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            Text("Choose your username", color = Color.Black, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                "This is your Argonplat identity. You must choose one before using the app.",
                color = Color(0xFF666666), fontSize = 14.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(54.dp)
                    .background(Color.White, RoundedCornerShape(8.dp))
                    .border(1.5.dp, Color.Black, RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (username.isEmpty()) Text("Username", color = Color(0xFF888888), fontSize = 16.sp)
                BasicTextField(
                    value = username,
                    onValueChange = { username = it.take(100); message = null },
                    enabled = !busy,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier.widthIn(min = 150.dp).height(48.dp)
                    .background(Color.White, RoundedCornerShape(7.dp))
                    .border(1.5.dp, Color.Black, RoundedCornerShape(7.dp))
                    .clickable(enabled = !busy, onClick = { submit() })
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (busy) CircularProgressIndicator(Modifier.height(22.dp), color = Color.Black, strokeWidth = 2.dp)
                else Text("Continue", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(message.orEmpty(), color = Color(0xFF9A2222), fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            }
        }
    }
}

@Composable
fun ArgonappProfileLoadingScreen(message: String? = null, onRetry: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (message.isNullOrBlank()) {
            CircularProgressIndicator(color = Color.Black)
            Spacer(Modifier.height(14.dp))
            Text("Loading account…", color = Color(0xFF555555), fontSize = 14.sp)
        } else {
            Text(message, color = Color(0xFF8A2222), fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier.background(Color.White, RoundedCornerShape(7.dp))
                    .border(1.5.dp, Color.Black, RoundedCornerShape(7.dp))
                    .clickable(enabled = onRetry != null) { onRetry?.invoke() }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Retry", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}
