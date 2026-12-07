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

val virgoChatWallpapers = androidx.compose.runtime.mutableStateMapOf<String, Pair<String, String>>()

fun loadChatWallpaper(context: android.content.Context, peerId: String): Pair<String, String> {
    virgoChatWallpapers[peerId]?.let { return it }
    val prefs = context.getSharedPreferences("virgo_chat_wallpapers", android.content.Context.MODE_PRIVATE)
    val mode = prefs.getString("wp_mode_$peerId", "default") ?: "default"
    val uri = prefs.getString("wp_uri_$peerId", "") ?: ""
    val pair = mode to uri
    virgoChatWallpapers[peerId] = pair
    return pair
}

fun saveChatWallpaper(context: android.content.Context, peerId: String, mode: String, customUri: String = "") {
    virgoChatWallpapers[peerId] = mode to customUri
    context.getSharedPreferences("virgo_chat_wallpapers", android.content.Context.MODE_PRIVATE)
        .edit()
        .putString("wp_mode_$peerId", mode)
        .putString("wp_uri_$peerId", customUri)
        .apply()
}

val VirgoBg: Color
    get() = if (virgoIsLightActive) Color(0xFFE7EEF8) else Color(0xFF060914)

val VirgoChatWallpaperBg: Color
    get() = if (virgoIsLightActive) Color(0xFFE7EEF8) else Color(0xFF060914)

val VirgoSurface: Color
    get() = if (virgoIsLightActive) Color(0x94FFFFFF) else Color(0x78162038)

val VirgoSurfaceElevated: Color
    get() = if (virgoIsLightActive) Color(0xB8FFFFFF) else Color(0x991D2A48)

val VirgoGold: Color
    get() = if (virgoIsLightActive) Color(0xFFD97706) else Color(0xFFF5C542)

val VirgoGoldDim: Color
    get() = if (virgoIsLightActive) Color(0xFFB45309) else Color(0xFFC89B2B)

val VirgoText: Color
    get() = if (virgoIsLightActive) Color(0xFF0F172A) else Color(0xFFF8FAFC)

val VirgoMuted: Color
    get() = if (virgoIsLightActive) Color(0xFF475569) else Color(0xFF94A3B8)

val VirgoBorder: Color
    get() = if (virgoIsLightActive) Color(0x66FFFFFF) else Color(0x2EFFFFFF)

val VirgoGlassHighlight: Brush
    get() = if (virgoIsLightActive) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.95f),
                Color.White.copy(alpha = 0.35f),
                Color(0xFF93C5FD).copy(alpha = 0.25f)
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.38f),
                Color.White.copy(alpha = 0.08f),
                Color(0xFFF5C542).copy(alpha = 0.16f)
            )
        )
    }

val VirgoSentBubble: Color
    get() = if (virgoIsLightActive) Color(0xBFCCF5C4) else Color(0xA6233863)

val VirgoReceivedBubble: Color
    get() = if (virgoIsLightActive) Color(0xB3FFFFFF) else Color(0x8C151F36)

val VirgoOnlineGreen = Color(0xFF22C55E)
val VirgoReadBlue = Color(0xFF53BDEB)
val VirgoDangerRed = Color(0xFFEF4444)

private val VirgoDarkScheme = darkColorScheme(
    primary = Color(0xFFF5C542),
    onPrimary = Color(0xFF050811),
    secondary = Color(0xFFC89B2B),
    onSecondary = Color(0xFF050811),
    background = Color(0xFF060914),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF162038),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1D2A48),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0x2EFFFFFF),
    error = VirgoDangerRed
)

private val VirgoLightScheme = lightColorScheme(
    primary = Color(0xFFD97706),
    onPrimary = Color.White,
    secondary = Color(0xFFB45309),
    onSecondary = Color.White,
    background = Color(0xFFE7EEF8),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFDCE6F5),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0x66FFFFFF),
    error = VirgoDangerRed
)

@Composable
fun VirgoGlassBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val light = virgoIsLightActive
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (light) {
                        listOf(Color(0xFFDCE8FA), Color(0xFFECE9F8), Color(0xFFF7EFE2))
                    } else {
                        listOf(Color(0xFF070B18), Color(0xFF0B1124), Color(0xFF090D18))
                    }
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (light) {
                        listOf(Color(0xFF60A5FA).copy(alpha = 0.38f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF3B82F6).copy(alpha = 0.28f), Color.Transparent)
                    },
                    center = Offset(w * 0.15f, h * 0.18f),
                    radius = w * 0.75f
                ),
                radius = w * 0.75f,
                center = Offset(w * 0.15f, h * 0.18f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (light) {
                        listOf(Color(0xFFFBBF24).copy(alpha = 0.30f), Color.Transparent)
                    } else {
                        listOf(Color(0xFFF5C542).copy(alpha = 0.20f), Color.Transparent)
                    },
                    center = Offset(w * 0.88f, h * 0.45f),
                    radius = w * 0.7f
                ),
                radius = w * 0.7f,
                center = Offset(w * 0.88f, h * 0.45f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (light) {
                        listOf(Color(0xFFA78BFA).copy(alpha = 0.28f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF6366F1).copy(alpha = 0.24f), Color.Transparent)
                    },
                    center = Offset(w * 0.25f, h * 0.85f),
                    radius = w * 0.75f
                ),
                radius = w * 0.75f,
                center = Offset(w * 0.25f, h * 0.85f)
            )
        }
        content()
    }
}

@Composable
fun VirgoWhatsAppWallpaper(
    modifier: Modifier = Modifier,
    peerId: String = "",
    content: @Composable BoxScope.() -> Unit
) {
    val light = virgoIsLightActive
    val override = if (peerId.isNotBlank()) virgoChatWallpapers[peerId] else null
    val wpMode = if (override != null && override.first != "default") override.first else virgoWallpaperMode
    val customUri = if (override != null && override.first == "custom") override.second else virgoWallpaperCustomUri
    if (wpMode == "doodle") {
        VirgoGlassBackdrop(modifier = modifier, content = content)
        return
    }
    val bgColor = when (wpMode) {
        "ocean" -> if (light) Color(0xFFD6E6F2) else Color(0xFF0A1929)
        "emerald" -> if (light) Color(0xFFD5F0E3) else Color(0xFF071D18)
        "sand" -> if (light) Color(0xFFF3E5D0) else Color(0xFF1E1915)
        else -> VirgoChatWallpaperBg
    }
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
