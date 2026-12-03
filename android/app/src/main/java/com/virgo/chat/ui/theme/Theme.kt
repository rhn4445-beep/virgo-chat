package com.virgo.chat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// "system", "light", or "dark"
var virgoThemeMode by mutableStateOf("system")
var virgoIsLightActive by mutableStateOf(false)

val VirgoBg: Color
    get() = if (virgoIsLightActive) Color(0xFFF1F4F9) else Color(0xFF050811)

val VirgoSurface: Color
    get() = if (virgoIsLightActive) Color(0xE6FFFFFF) else Color(0xCC111829)

val VirgoSurfaceElevated: Color
    get() = if (virgoIsLightActive) Color(0xF5FFFFFF) else Color(0xD91A243B)

val VirgoGold: Color
    get() = if (virgoIsLightActive) Color(0xFFD9820A) else Color(0xFFF5C542)

val VirgoGoldDim: Color
    get() = if (virgoIsLightActive) Color(0xFFB45309) else Color(0xFFC89B2B)

val VirgoText: Color
    get() = if (virgoIsLightActive) Color(0xFF0F172A) else Color(0xFFF8FAFC)

val VirgoMuted: Color
    get() = if (virgoIsLightActive) Color(0xFF64748B) else Color(0xFF94A3B8)

val VirgoBorder: Color
    get() = if (virgoIsLightActive) Color(0x1E0F172A) else Color(0x26FFFFFF)

val VirgoGlassHighlight: Brush
    get() = if (virgoIsLightActive) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.95f), Color.Black.copy(alpha = 0.08f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f)))
    }

val VirgoSentBubble: Color
    get() = if (virgoIsLightActive) Color(0xFFD9FDD3) else Color(0xE61E2C4A)

val VirgoReceivedBubble: Color
    get() = if (virgoIsLightActive) Color(0xFFFFFFFF) else Color(0xD912192B)

val VirgoOnlineGreen = Color(0xFF22C55E)
val VirgoDangerRed = Color(0xFFEF4444)

private val VirgoDarkScheme = darkColorScheme(
    primary = Color(0xFFF5C542),
    onPrimary = Color(0xFF050811),
    secondary = Color(0xFFC89B2B),
    onSecondary = Color(0xFF050811),
    background = Color(0xFF050811),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF111829),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1A243B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0x26FFFFFF),
    error = VirgoDangerRed
)

private val VirgoLightScheme = lightColorScheme(
    primary = Color(0xFFD9820A),
    onPrimary = Color.White,
    secondary = Color(0xFFB45309),
    onSecondary = Color.White,
    background = Color(0xFFF1F4F9),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EDF5),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0x1E0F172A),
    error = VirgoDangerRed
)

@Composable
fun VirgoTheme(content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    virgoIsLightActive = when (virgoThemeMode) {
        "light" -> true
        "dark" -> false
        else -> !systemDark
    }
    MaterialTheme(
        colorScheme = if (virgoIsLightActive) VirgoLightScheme else VirgoDarkScheme,
        content = content
    )
}
