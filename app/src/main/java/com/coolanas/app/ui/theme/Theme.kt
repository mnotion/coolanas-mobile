package com.coolanas.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun ArgonappTheme(content: @Composable () -> Unit) {
    val colours = lightColorScheme(
        primary = Color(0xFF111111),
        onPrimary = Color.White,
        background = Color.White,
        onBackground = Color(0xFF111111),
        surface = Color.White,
        onSurface = Color(0xFF111111),
        surfaceVariant = Color(0xFFF1F1F1),
        onSurfaceVariant = Color(0xFF555555),
        outline = Color(0xFF111111),
        error = Color(0xFF9A2222)
    )
    MaterialTheme(colorScheme = colours, content = content)
}
