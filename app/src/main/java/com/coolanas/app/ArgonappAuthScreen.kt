package com.coolanas.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Discord
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.functions.functions
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest

@Composable
fun ArgonappAuthScreen(
    externalError: String? = null,
    onDismissExternalError: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var signUpMode by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(true) }

    val visibleStatus = externalError ?: statusMessage

    fun showError(message: String) {
        statusMessage = message
        statusIsError = true
    }

    fun runAuth(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        statusMessage = null
        scope.launch {
            try {
                block()
            } catch (error: Exception) {
                showError(authErrorMessage(error))
            } finally {
                busy = false
            }
        }
    }

    fun submitCredentials() {
        val cleanUsername = username.trim()
        if (!isArgonappUsernameValid(cleanUsername)) {
            showError("Enter a valid username (4–100 characters, no spaces or emojis).")
            return
        }
        if (password.isBlank()) {
            showError("Enter your password.")
            return
        }
        if (signUpMode && password.length < 6) {
            showError("Passwords must be at least 6 characters.")
            return
        }

        runAuth {
            val email = usernameEmail(cleanUsername)
            if (signUpMode) {
                createUsernameAccount(cleanUsername, password)
            }
            withContext(kotlinx.coroutines.Dispatchers.IO) {
                SupabaseClientProvider.client.auth.signInWith(Email) {
                    this.email = email
                    this.password = password
                }
            }
        }
    }

    fun startSocial(provider: String) {
        runAuth {
            when (provider) {
                "google" -> SupabaseClientProvider.client.auth.signInWith(
                    Google,
                    redirectUrl = SupabaseClientProvider.AUTH_REDIRECT_URL
                )
                "discord" -> SupabaseClientProvider.client.auth.signInWith(
                    Discord,
                    redirectUrl = SupabaseClientProvider.AUTH_REDIRECT_URL
                ) {
                    // Keep Discord identities distinct from accounts that happen to
                    // share a verified email address, matching the web sign-in flow.
                    scopes.add("identify")
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.White)) {
        val viewportHeight = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = 20.dp, vertical = 20.dp)
                    .offset(y = (-22).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                ArgonappWordmark(fontSize = 44.sp)
                Spacer(Modifier.height(24.dp))

        AuthModeSwitch(
            signUpMode = signUpMode,
            enabled = !busy,
            onToggle = {
                signUpMode = it
                statusMessage = null
                onDismissExternalError()
            }
        )

        Spacer(Modifier.height(15.dp))

        val cardRotation by animateFloatAsState(
            targetValue = if (signUpMode) 180f else 0f,
            animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
            label = "argonapp-auth-card-flip"
        )
        val showingSignUpFace = cardRotation > 90f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 340.dp)
                .height(225.dp)
                .graphicsLayer {
                    rotationY = cardRotation + if (showingSignUpFace) 180f else 0f
                    cameraDistance = 1000f * density
                }
        ) {
            AuthCard(
                signUpMode = showingSignUpFace,
                username = username,
                password = password,
                busy = busy,
                modifier = Modifier.fillMaxSize(),
                onUsernameChange = {
                    username = it.take(100)
                    statusMessage = null
                },
                onPasswordChange = {
                    password = it.take(256)
                    statusMessage = null
                },
                onSubmit = { submitCredentials() }
            )
        }

        Spacer(Modifier.height(19.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SocialAuthButton(
                label = "Google",
                enabled = !busy,
                onClick = { startSocial("google") }
            ) {
                Image(
                    painter = painterResource(R.drawable.google_g_logo),
                    contentDescription = "Google",
                    modifier = Modifier.size(24.dp)
                )
            }
            SocialAuthButton(
                label = "Discord",
                enabled = !busy,
                onClick = { startSocial("discord") }
            ) {
                DiscordMark()
            }
        }

        if (busy) {
            Spacer(Modifier.height(13.dp))
            Text(
                text = "Please wait…",
                fontSize = 12.sp,
                color = Color(0xFF666666)
            )
        }

        if (!visibleStatus.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = visibleStatus,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 5.dp),
                color = if (statusIsError || externalError != null) Color(0xFF9A2222) else Color(0xFF277345),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }

                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
internal fun ArgonappWordmark(
    fontSize: TextUnit = 28.sp,
    color: Color = Color.Black
) {
    Row(
        modifier = Modifier.offset(y = (-2).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = "arg",
            color = color,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.SansSerif,
            letterSpacing = (-1.8).sp
        )
        ArgonappCounterReel(fontSize = fontSize, color = color)
        Text(
            text = "nplat",
            color = color,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.SansSerif,
            letterSpacing = (-1.8).sp
        )
    }
}

@Composable
private fun ArgonappCounterReel(fontSize: TextUnit, color: Color) {
    val reelPosition = remember { Animatable(0f) }
    val lineHeightDp = fontSize.value.dp
    LaunchedEffect(Unit) {
        while (true) {
            delay(420L)
            val nextPosition = reelPosition.value + 1f
            reelPosition.animateTo(
                targetValue = nextPosition,
                animationSpec = tween(durationMillis = 580, easing = FastOutSlowInEasing)
            )
            if (nextPosition >= 10f) reelPosition.snapTo(0f)
        }
    }
    Box(
        modifier = Modifier
            .offset(y = (-2).dp)
            .width((fontSize.value * 0.59f).dp)
            .height(lineHeightDp)
            .clipToBounds(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier.offset(y = (-reelPosition.value * lineHeightDp.value).dp)
        ) {
            repeat(11) { index ->
                Text(
                    text = (index % 10).toString(),
                    modifier = Modifier.fillMaxWidth().height(lineHeightDp),
                    color = color,
                    fontSize = fontSize,
                    lineHeight = fontSize,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.SansSerif,
                    letterSpacing = (-1.8).sp,
                    textAlign = TextAlign.Center,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

@Composable
private fun AuthModeSwitch(
    signUpMode: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (signUpMode) 28.dp else 0.dp,
        animationSpec = tween(300, easing = FastOutSlowInEasing),
        label = "auth-toggle-thumb"
    )
    val trackColor by animateColorAsState(
        targetValue = if (signUpMode) Color(0xFF111111) else Color.White,
        animationSpec = tween(300),
        label = "auth-toggle-track"
    )
    val loginAlpha by animateFloatAsState(
        targetValue = if (signUpMode) 0.55f else 1f,
        animationSpec = tween(250),
        label = "auth-login-label"
    )
    val signupAlpha by animateFloatAsState(
        targetValue = if (signUpMode) 1f else 0.55f,
        animationSpec = tween(250),
        label = "auth-signup-label"
    )

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Text(
            "Log in",
            color = Color.Black.copy(alpha = loginAlpha),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            textDecoration = if (!signUpMode) TextDecoration.Underline else TextDecoration.None,
            modifier = Modifier.testTag("argonapp-login-toggle")
                .clickable(enabled = enabled) { onToggle(false) }
        )
        Spacer(Modifier.width(15.dp))
        Box(
            modifier = Modifier.width(50.dp).height(23.dp)
                .clickable(enabled = enabled) { onToggle(!signUpMode) },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier.offset(x = 4.dp, y = 4.dp)
                    .width(50.dp).height(17.dp)
                    .background(Color(0xFF111111), RoundedCornerShape(5.dp))
            )
            Box(
                modifier = Modifier.width(50.dp).height(20.dp)
                    .background(trackColor, RoundedCornerShape(5.dp))
                    .border(1.5.dp, Color.Black, RoundedCornerShape(5.dp))
            )
            Box(
                modifier = Modifier.offset(x = thumbOffset, y = (-2).dp)
                    .size(width = 22.dp, height = 22.dp)
                    .background(Color.White, RoundedCornerShape(5.dp))
                    .border(1.5.dp, Color.Black, RoundedCornerShape(5.dp))
            )
        }
        Spacer(Modifier.width(15.dp))
        Text(
            "Sign up",
            color = Color.Black.copy(alpha = signupAlpha),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            textDecoration = if (signUpMode) TextDecoration.Underline else TextDecoration.None,
            modifier = Modifier.testTag("argonapp-signup-toggle")
                .clickable(enabled = enabled) { onToggle(true) }
        )
    }
}

@Composable
private fun AuthCard(
    signUpMode: Boolean,
    username: String,
    password: String,
    busy: Boolean,
    modifier: Modifier = Modifier,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    val cardShape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 340.dp)
            .heightIn(min = 225.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 4.dp, top = 4.dp)
                .background(Color(0xFF111111), cardShape)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 225.dp)
                .background(Color(0xFFF1F1F1), cardShape)
                .border(1.5.dp, Color(0xFF111111), cardShape)
                .padding(horizontal = 15.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (signUpMode) "Sign up" else "Log in",
                color = Color(0xFF111111),
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AuthTextField(
                    value = username,
                    placeholder = "Username",
                    enabled = !busy,
                    password = false,
                    imeAction = ImeAction.Next,
                    onValueChange = onUsernameChange
                )
                AuthTextField(
                    value = password,
                    placeholder = if (signUpMode) "Password (6+ characters)" else "Password",
                    enabled = !busy,
                    password = true,
                    imeAction = ImeAction.Done,
                    onValueChange = onPasswordChange,
                    onDone = onSubmit
                )
            }

            ShadowButton(
                text = when {
                    busy && signUpMode -> "Creating…"
                    busy -> "Logging in…"
                    signUpMode -> "Confirm!"
                    else -> "Let's go!"
                },
                enabled = !busy,
                onClick = onSubmit
            )
        }
    }
}

@Composable
private fun AuthTextField(
    value: String,
    placeholder: String,
    enabled: Boolean,
    password: Boolean,
    imeAction: ImeAction,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }
    val edgeColor = if (focused) Color(0xFF666666) else Color(0xFF111111)
    val shape = RoundedCornerShape(6.dp)
    Box(modifier = Modifier.fillMaxWidth().height(43.dp)) {
        Box(
            modifier = Modifier.fillMaxSize().padding(start = 4.dp, top = 4.dp)
                .background(edgeColor, shape)
        )
        Box(
            modifier = Modifier.fillMaxSize().background(Color.White, shape)
                .border(1.5.dp, edgeColor, shape).padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = Color(0xFF888888),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(
                    color = Color(0xFF111111),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
                    imeAction = imeAction
                ),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            )
        }
    }
}

@Composable
private fun ShadowButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(5.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shadowInset by animateDpAsState(
        targetValue = if (pressed) 0.dp else 4.dp,
        animationSpec = tween(110),
        label = "auth-button-shadow"
    )
    val pressOffset by animateDpAsState(
        targetValue = if (pressed) 3.dp else 0.dp,
        animationSpec = tween(110),
        label = "auth-button-press"
    )
    Box(modifier = Modifier.width(132.dp).height(42.dp)) {
        Box(
            modifier = Modifier.fillMaxSize().padding(start = shadowInset, top = shadowInset)
                .background(Color(0xFF111111), shape)
        )
        Box(
            modifier = Modifier.fillMaxSize().offset(x = pressOffset, y = pressOffset)
                .background(Color.White, shape)
                .border(1.5.dp, Color(0xFF111111), shape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(text = text, color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SocialAuthButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .testTag("argonapp-" + label.lowercase())
            .clip(CircleShape)
            .background(Color.White)
            .border(1.dp, Color(0xFFD9D9D9), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun DiscordMark() {
    Canvas(Modifier.size(24.dp)) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        val path = Path().apply {
            moveTo(19.9f * sx, 5.2f * sy)
            cubicTo(18.4f * sx, 4.1f * sy, 16.7f * sx, 3.6f * sy, 15.2f * sx, 3.3f * sy)
            lineTo(14.3f * sx, 5.0f * sy)
            cubicTo(12.8f * sx, 4.7f * sy, 11.2f * sx, 4.7f * sy, 9.7f * sx, 5.0f * sy)
            lineTo(8.8f * sx, 3.3f * sy)
            cubicTo(7.3f * sx, 3.6f * sy, 5.6f * sx, 4.1f * sy, 4.1f * sx, 5.2f * sy)
            cubicTo(1.8f * sx, 8.5f * sy, 0.9f * sx, 12.1f * sy, 1.3f * sx, 16.2f * sy)
            cubicTo(3.2f * sx, 17.7f * sy, 5.0f * sx, 18.4f * sy, 6.8f * sx, 18.8f * sy)
            lineTo(8.1f * sx, 16.7f * sy)
            cubicTo(7.3f * sx, 16.4f * sy, 6.7f * sx, 16.0f * sy, 6.0f * sx, 15.5f * sy)
            lineTo(6.5f * sx, 15.1f * sy)
            cubicTo(10.1f * sx, 16.8f * sy, 14.0f * sx, 16.8f * sy, 17.5f * sx, 15.1f * sy)
            lineTo(18.1f * sx, 15.5f * sy)
            cubicTo(17.4f * sx, 16.0f * sy, 16.7f * sx, 16.4f * sy, 15.9f * sx, 16.7f * sy)
            lineTo(17.2f * sx, 18.8f * sy)
            cubicTo(19.0f * sx, 18.4f * sy, 20.8f * sx, 17.7f * sy, 22.7f * sx, 16.2f * sy)
            cubicTo(23.1f * sx, 12.1f * sy, 22.2f * sx, 8.5f * sy, 19.9f * sx, 5.2f * sy)
            close()
        }
        drawPath(path, Color(0xFF5865F2))
        drawCircle(Color.White, 1.45f * sx, androidx.compose.ui.geometry.Offset(8.7f * sx, 11.7f * sy))
        drawCircle(Color.White, 1.45f * sx, androidx.compose.ui.geometry.Offset(15.3f * sx, 11.7f * sy))
    }
}

private fun isArgonappUsernameValid(username: String): Boolean {
    val length = username.codePointCount(0, username.length)
    if (length !in 4..100 || username.any { it.isWhitespace() }) return false
    return !Regex("[\\p{So}\\p{Sk}\\u20E3]").containsMatchIn(username)
}

private fun usernameEmail(username: String): String {
    val bytes = MessageDigest.getInstance("SHA-256")
        .digest(username.lowercase().toByteArray(Charsets.UTF_8))
    val hex = bytes.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    return "u-$hex@auth.coolanas.com"
}

private suspend fun createUsernameAccount(username: String, password: String) {
    val response = SupabaseClientProvider.client.functions.invoke(
        function = "coolanas-auth",
        body = buildJsonObject {
            put("action", JsonPrimitive("signup"))
            put("username", JsonPrimitive(username))
            put("password", JsonPrimitive(password))
        }
    )
    val responseText = response.bodyAsText()
    val error = runCatching {
        Json.parseToJsonElement(responseText).jsonObject["error"]
            ?.jsonPrimitive?.contentOrNull
    }.getOrNull()
    if (!error.isNullOrBlank()) throw IllegalStateException(error)
}

private fun authErrorMessage(error: Throwable): String {
    val message = error.message.orEmpty()
    return when {
        message.contains("invalid login credentials", ignoreCase = true) ->
            "Incorrect username or password."
        message.contains("already taken", ignoreCase = true) ->
            "That username is already taken."
        message.contains("too many", ignoreCase = true) ->
            "Too many signup attempts. Try again later."
        message.isNotBlank() -> message
        else -> "Authentication could not be completed. Try again."
    }
}
