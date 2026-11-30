package com.eatranslate.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0F172A),
    background = Color(0xFF16181D),
    onBackground = Color(0xFFF1F3F8),
    surface = Color(0xFF1E2128),
    onSurface = Color(0xFFF1F3F8),
    surfaceVariant = Color(0xFF262A34),
    onSurfaceVariant = Color(0xFF9AA3B5),
    outline = Color(0xFF313644),
    error = Color(0xFFEF4444),
    onError = Color.White,
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF1D4ED8),
    onSecondary = Color.White,
    background = Color(0xFFF5F7FA),
    onBackground = Color(0xFF151922),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF151922),
    surfaceVariant = Color(0xFFEEF1F6),
    onSurfaceVariant = Color(0xFF5A6475),
    outline = Color(0xFFD5DCE6),
    error = Color(0xFFDC2626),
    onError = Color.White,
)

@Composable
fun EaTranslateTheme(
    themeMode: String = "System",
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        "Dark" -> true
        "Light" -> false
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content,
    )
}
