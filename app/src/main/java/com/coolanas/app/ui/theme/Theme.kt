package com.coolanas.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun CoolanasTheme(
    darkMode: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val light = lightColorScheme(
        primary = Color(0xFF286FCA),
        onPrimary = Color.White,
        background = Color(0xFFEAF0F9),
        onBackground = Color(0xFF152033),
        surface = Color(0xFFF7FAFE),
        onSurface = Color(0xFF17243A),
        surfaceVariant = Color(0xFFE3EBF7),
        onSurfaceVariant = Color(0xFF64738A),
        outline = Color(0xFFCAD6E7)
    )
    val dark = darkColorScheme(
        primary = Color(0xFF9CC5FF),
        onPrimary = Color(0xFF091426),
        background = Color(0xFF101725),
        onBackground = Color(0xFFF1F5FC),
        surface = Color(0xFF1B273A),
        onSurface = Color(0xFFF1F5FC),
        surfaceVariant = Color(0xFF29374D),
        onSurfaceVariant = Color(0xFFB4C2D8),
        outline = Color(0xFF465873)
    )
    MaterialTheme(
        colorScheme = if (darkMode) dark else light,
        content = content,
    )
}
