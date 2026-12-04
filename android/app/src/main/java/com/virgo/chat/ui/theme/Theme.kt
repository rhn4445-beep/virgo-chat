package com.virgo.chat.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// "system", "light", or "dark"
var virgoThemeMode by mutableStateOf("system")
var virgoIsLightActive by mutableStateOf(false)
// "doodle", "ocean", "emerald", "sand", or "custom"
var virgoWallpaperMode by mutableStateOf("doodle")
var virgoWallpaperCustomUri by mutableStateOf("")

val VirgoBg: Color
    get() = if (virgoIsLightActive) Color(0xFFFFFFFF) else Color(0xFF0B141A)

val VirgoChatWallpaperBg: Color
    get() = if (virgoIsLightActive) Color(0xFFEFEAE2) else Color(0xFF0B141A)

val VirgoSurface: Color
    get() = if (virgoIsLightActive) Color(0xFFFFFFFF) else Color(0xFF1F2C34)

val VirgoSurfaceElevated: Color
    get() = if (virgoIsLightActive) Color(0xFFF0F2F5) else Color(0xFF233138)

val VirgoGold: Color
    get() = if (virgoIsLightActive) Color(0xFF008069) else Color(0xFF00A884)

val VirgoGoldDim: Color
    get() = if (virgoIsLightActive) Color(0xFF25D366) else Color(0xFF25D366)

val VirgoText: Color
    get() = if (virgoIsLightActive) Color(0xFF111B21) else Color(0xFFE9EDEF)

val VirgoMuted: Color
    get() = if (virgoIsLightActive) Color(0xFF667781) else Color(0xFF8696A0)

val VirgoBorder: Color
    get() = if (virgoIsLightActive) Color(0xFFE9EDEF) else Color(0xFF222E35)

val VirgoGlassHighlight: Brush
    get() = if (virgoIsLightActive) {
        Brush.linearGradient(
            listOf(
                Color(0xFFD1D7DB).copy(alpha = 0.7f),
                Color(0xFFE9EDEF).copy(alpha = 0.7f)
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.14f),
                Color.White.copy(alpha = 0.05f)
            )
        )
    }

val VirgoSentBubble: Color
    get() = if (virgoIsLightActive) Color(0xFFE7FFDB) else Color(0xFF005C4B)

val VirgoReceivedBubble: Color
    get() = if (virgoIsLightActive) Color(0xFFFFFFFF) else Color(0xFF202C33)

val VirgoOnlineGreen = Color(0xFF25D366)
val VirgoReadBlue = Color(0xFF53BDEB)
val VirgoDangerRed = Color(0xFFEF4444)

private val VirgoDarkScheme = darkColorScheme(
    primary = Color(0xFF00A884),
    onPrimary = Color(0xFF0B141A),
    secondary = Color(0xFF25D366),
    onSecondary = Color(0xFF0B141A),
    background = Color(0xFF0B141A),
    onBackground = Color(0xFFE9EDEF),
    surface = Color(0xFF1F2C34),
    onSurface = Color(0xFFE9EDEF),
    surfaceVariant = Color(0xFF233138),
    onSurfaceVariant = Color(0xFF8696A0),
    outline = Color(0xFF222E35),
    error = VirgoDangerRed
)

private val VirgoLightScheme = lightColorScheme(
    primary = Color(0xFF008069),
    onPrimary = Color.White,
    secondary = Color(0xFF25D366),
    onSecondary = Color.White,
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF111B21),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111B21),
    surfaceVariant = Color(0xFFF0F2F5),
    onSurfaceVariant = Color(0xFF667781),
    outline = Color(0xFFE9EDEF),
    error = VirgoDangerRed
)

@Composable
fun VirgoGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(VirgoBg)
    ) {
        content()
    }
}

@Composable
fun VirgoWhatsAppWallpaper(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val light = virgoIsLightActive
    val wpMode = virgoWallpaperMode
    val customUri = virgoWallpaperCustomUri
    val bgColor = when (wpMode) {
        "ocean" -> if (light) Color(0xFFD6E6F2) else Color(0xFF0A1929)
        "emerald" -> if (light) Color(0xFFD5F0E3) else Color(0xFF071D18)
        "sand" -> if (light) Color(0xFFF3E5D0) else Color(0xFF1E1915)
        else -> VirgoChatWallpaperBg
    }
    val patternColor = if (light) Color(0xFF8C7E6A).copy(alpha = 0.08f) else Color.White.copy(alpha = 0.04f)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        if (wpMode == "custom" && customUri.isNotBlank()) {
            coil.compose.AsyncImage(
                model = customUri,
                contentDescription = "Chat Wallpaper",
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (light) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.35f))
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 110f
                val cols = (size.width / step).toInt() + 2
                val rows = (size.height / step).toInt() + 2
                for (r in 0..rows) {
                    for (c in 0..cols) {
                        val cx = c * step + if (r % 2 == 0) 0f else step * 0.5f
                        val cy = r * step
                        when ((r * 3 + c) % 4) {
                            0 -> drawCircle(
                                color = patternColor,
                                radius = 12f,
                                center = Offset(cx, cy),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f)
                            )
                            1 -> drawRect(
                                color = patternColor,
                                topLeft = Offset(cx - 10f, cy - 8f),
                                size = androidx.compose.ui.geometry.Size(20f, 16f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f)
                            )
                            2 -> {
                                drawLine(patternColor, Offset(cx - 9f, cy), Offset(cx + 9f, cy), strokeWidth = 2.2f)
                                drawLine(patternColor, Offset(cx, cy - 9f), Offset(cx, cy + 9f), strokeWidth = 2.2f)
                            }
                            else -> drawCircle(
                                color = patternColor,
                                radius = 5f,
                                center = Offset(cx, cy)
                            )
                        }
                    }
                }
            }
        }
        content()
    }
}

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
