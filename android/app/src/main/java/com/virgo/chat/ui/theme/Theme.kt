package com.virgo.chat.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val VirgoBg = Color(0xFF070A12)
val VirgoSurface = Color(0xFF0F1624)
val VirgoSurfaceElevated = Color(0xFF172033)
val VirgoGold = Color(0xFFF5C542)
val VirgoGoldDim = Color(0xFFC89B2B)
val VirgoText = Color(0xFFF1F5F9)
val VirgoMuted = Color(0xFF94A3B8)
val VirgoBorder = Color(0xFF1E293B)
val VirgoSentBubble = Color(0xFF1E293B)
val VirgoReceivedBubble = Color(0xFF111827)
val VirgoOnlineGreen = Color(0xFF22C55E)
val VirgoDangerRed = Color(0xFFEF4444)

private val VirgoDarkScheme = darkColorScheme(
    primary = VirgoGold,
    onPrimary = Color(0xFF070A12),
    secondary = VirgoGoldDim,
    onSecondary = Color(0xFF070A12),
    background = VirgoBg,
    onBackground = VirgoText,
    surface = VirgoSurface,
    onSurface = VirgoText,
    surfaceVariant = VirgoSurfaceElevated,
    onSurfaceVariant = VirgoMuted,
    outline = VirgoBorder,
    error = VirgoDangerRed
)

@Composable
fun VirgoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VirgoDarkScheme,
        content = content
    )
}
