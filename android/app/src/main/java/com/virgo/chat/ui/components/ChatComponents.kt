package com.virgo.chat.ui.components

import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.roundToInt

fun isSameDay(ts1: Long, ts2: Long): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = ts1 }
    val c2 = Calendar.getInstance().apply { timeInMillis = ts2 }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

fun formatDateDivider(ts: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = ts }
    val today = Calendar.getInstance()
    if (cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    ) return "Today"
    today.add(Calendar.DAY_OF_YEAR, -1)
    if (cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    ) return "Yesterday"
    return SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(ts))
}

@Composable
fun ContextMenuActionRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
    }
}

fun shareCurrentLocation(context: Context, onSendLocation: (Double, Double) -> Unit) {
    runCatching {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        @Suppress("MissingPermission")
        val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        if (loc != null) {
            onSendLocation(loc.latitude, loc.longitude)
        } else {
            Toast.makeText(context, "Could not get GPS fix yet â€” open Maps once and retry", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun TypingIndicatorBubble() {
    val transition = rememberInfiniteTransition(label = "typingDots")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = VirgoReceivedBubble,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp),
            modifier = Modifier
                .border(0.8.dp, VirgoBorder, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(3) { index ->
                    val offsetY by transition.animateFloat(
                        initialValue = 0f,
                        targetValue = -5f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 420, delayMillis = index * 140),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "dot_$index"
                    )
                    Box(
                        modifier = Modifier
                            .offset(y = offsetY.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(VirgoGold.copy(alpha = 0.85f))
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    msg: MessageEntity,
    peerTitle: String = "",
    mySenderId: String = "",
    isHighlighted: Boolean = false,
    isGroupStart: Boolean = true,
    isGroupEnd: Boolean = true,
    onReplyQuoteClick: () -> Unit = {},
    onImageClick: () -> Unit,
    onVideoClick: () -> Unit = {},
    onViewOnceClick: (String) -> Unit,
    onVotePoll: (String) -> Unit,
    onDownloadClick: () -> Unit,
    onSwipeReply: () -> Unit,
    onSwipeInfo: () -> Unit,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val isSent = msg.direction == "sent"
    val timeStr = remember(msg.timestamp) {
        val safeTs = if (msg.timestamp <= 0L) System.currentTimeMillis() else msg.timestamp
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(safeTs))
    }

    var isPlaying by remember { mutableStateOf(false) }
    var audioSpeed by remember { mutableFloatStateOf(1f) }
    var audioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thresholdPx = with(density) { 60.dp.toPx() }
    val maxDragPx = with(density) { 88.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var triggeredHaptic by remember { mutableStateOf(false) }

    DisposableEffect(msg.id) {
        onDispose { runCatching { audioPlayer?.release() } }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        if (offsetX.value != 0f) {
            val isReplySide = offsetX.value > 0f
            Box(
                modifier = Modifier
                    .align(if (isReplySide) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 12.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(VirgoGold.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isReplySide) Icons.AutoMirrored.Filled.Reply else Icons.Default.Info,
                    contentDescription = if (isReplySide) "Reply" else "Message Info",
                    tint = VirgoGold,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .fillMaxWidth()
                .pointerInput(msg.id, msg.isDeleted) {
                    if (msg.isDeleted) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { triggeredHaptic = false },
                        onDragEnd = {
                            val current = offsetX.value
                            if (current >= thresholdPx) {
                                onSwipeReply()
                            } else if (current <= -thresholdPx) {
                                onSwipeInfo()
                            }
                            scope.launch {
                                offsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 450f))
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                offsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 450f))
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val next = (offsetX.value + dragAmount).coerceIn(-maxDragPx, maxDragPx)
                            if (!triggeredHaptic && abs(next) >= thresholdPx) {
                                triggeredHaptic = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            scope.launch { offsetX.snapTo(next) }
                        }
                    )
                },
            horizontalArrangement = if (isSent) Arrangement.End else Arrangement.Start
        ) {
            Column(horizontalAlignment = if (isSent) Alignment.End else Alignment.Start) {
            val bubbleShape = RoundedCornerShape(
                topStart = if (!isSent && !isGroupStart) 8.dp else 18.dp,
                topEnd = if (isSent && !isGroupStart) 8.dp else 18.dp,
                bottomStart = if (!isSent && isGroupEnd) 4.dp else if (!isSent) 8.dp else 18.dp,
                bottomEnd = if (isSent && isGroupEnd) 4.dp else if (isSent) 8.dp else 18.dp
            )
            Surface(
                color = if (isSent) VirgoSentBubble else VirgoReceivedBubble,
                shape = bubbleShape,
                modifier = Modifier
                    .widthIn(max = 295.dp)
                    .border(
                        width = if (isHighlighted) 2.dp else 0.8.dp,
                        color = if (isHighlighted) VirgoGoldDim else if (isSent) VirgoGold.copy(alpha = 0.22f) else VirgoBorder,
                        shape = bubbleShape
                    )
                    .combinedClickable(onClick = {}, onLongClick = onLongPress)
            ) {
            Column(modifier = Modifier.padding(10.dp)) {
                if (msg.replyToText.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(VirgoBg.copy(alpha = 0.5f))
                            .clickable(onClick = onReplyQuoteClick)
                            .padding(8.dp)
                    ) {
                        val replyAuthorName = when {
                            msg.replyToSender.isBlank() -> "Reply"
                            msg.replyToSender == msg.chatWith -> peerTitle.ifBlank { msg.replyToSender }
                            mySenderId.isNotBlank() && msg.replyToSender == mySenderId -> "You"
                            else -> msg.replyToSender
                        }
                        Text(replyAuthorName, color = VirgoGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(msg.replyToText, color = VirgoMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }

                when (msg.mediaType) {
                    "image" -> {
                        Box {
                            AsyncImage(
                                model = msg.content,
                                contentDescription = "Photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 140.dp, max = 260.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = onImageClick)
                            )
                            IconButton(
                                onClick = onDownloadClick,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(VirgoBg.copy(alpha = 0.75f))
                            ) {
                                Icon(Icons.Default.Download, contentDescription = "Save", tint = VirgoGold, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    "poll" -> {
                        val pollJson = remember(msg.content) { runCatching { JSONObject(msg.content) }.getOrNull() }
                        val question = pollJson?.optString("question", "Poll") ?: "Poll"
                        val opts = pollJson?.optJSONArray("options")
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("📊 $question", color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            if (opts != null) {
                                for (i in 0 until opts.length()) {
                                    val opt = opts.optJSONObject(i) ?: continue
                                    val optId = opt.optString("id", "opt-$i")
                                    val optText = opt.optString("text", "")
                                    val count = opt.optJSONArray("votes")?.length() ?: 0
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(VirgoSurfaceElevated)
                                            .clickable { onVotePoll(optId) }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(optText, color = VirgoText, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                                        Text("$count", color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                    "location" -> {
                        val locJson = remember(msg.content) { runCatching { JSONObject(msg.content) }.getOrNull() }
                        val lat = locJson?.optDouble("lat", 0.0) ?: 0.0
                        val lng = locJson?.optDouble("lng", 0.0) ?: 0.0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(VirgoSurfaceElevated)
                                .clickable {
                                    val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(Virgo+Location)")
                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Shared Location", color = VirgoText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("Tap to open in Maps", color = VirgoMuted, fontSize = 11.5.sp)
                            }
                        }
                    }
                    "view_once" -> {
                        val voJson = remember(msg.content) { runCatching { JSONObject(msg.content) }.getOrNull() }
                        val opened = voJson?.optBoolean("opened", false) ?: true
                        val url = voJson?.optString("url", "") ?: ""
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(VirgoSurfaceElevated)
                                .clickable(enabled = !opened && url.isNotBlank()) { onViewOnceClick(url) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Visibility, contentDescription = null, tint = if (opened) VirgoMuted else VirgoGold)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (opened) "① Opened" else "① View Once Photo (Tap)",
                                color = if (opened) VirgoMuted else VirgoGold,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                        }
                    }
                    "audio" -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(VirgoSurfaceElevated)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    if (!isPlaying) {
                                        runCatching {
                                            val mp = MediaPlayer().apply {
                                                setDataSource(msg.content)
                                                setOnPreparedListener {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                                        runCatching { it.playbackParams = it.playbackParams.setSpeed(audioSpeed) }
                                                    }
                                                    it.start()
                                                    isPlaying = true
                                                }
                                                setOnCompletionListener { isPlaying = false; it.release(); audioPlayer = null }
                                                prepareAsync()
                                            }
                                            audioPlayer = mp
                                        }.onFailure {
                                            Toast.makeText(context, "Cannot play audio", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        runCatching { audioPlayer?.stop(); audioPlayer?.release() }
                                        audioPlayer = null
                                        isPlaying = false
                                    }
                                },
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(VirgoGold)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play",
                                    tint = VirgoBg
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val waveHeights = remember { listOf(6, 12, 9, 16, 11, 18, 8, 14, 17, 10, 15, 7, 13, 9) }
                                val waveAnim = if (isPlaying) {
                                    rememberInfiniteTransition(label = "voiceWave").animateFloat(
                                        initialValue = 0.55f,
                                        targetValue = 1.15f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(360),
                                            repeatMode = RepeatMode.Reverse
                                        ),
                                        label = "waveScale"
                                    ).value
                                } else 1f
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.height(20.dp)
                                ) {
                                    waveHeights.forEachIndexed { idx, baseH ->
                                        val h = if (isPlaying && idx % 2 == 0) (baseH * waveAnim).coerceIn(5f, 19f)
                                        else if (isPlaying) (baseH * (1.7f - waveAnim)).coerceIn(5f, 19f)
                                        else baseH.toFloat()
                                        Box(
                                            modifier = Modifier
                                                .width(2.5.dp)
                                                .height(h.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(if (isPlaying) VirgoGold else VirgoMuted.copy(alpha = 0.65f))
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(if (isPlaying) "Playing voice note..." else "Voice Note", color = VirgoMuted, fontSize = 11.sp)
                            }
                            Surface(
                                color = VirgoGold.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        audioSpeed = when (audioSpeed) {
                                            1f -> 1.5f
                                            1.5f -> 2f
                                            else -> 1f
                                        }
                                        if (isPlaying && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            runCatching {
                                                audioPlayer?.let { it.playbackParams = it.playbackParams.setSpeed(audioSpeed) }
                                            }
                                        }
                                    }
                            ) {
                                Text(
                                    text = if (audioSpeed == 1.5f) "1.5x" else "${audioSpeed.toInt()}x",
                                    color = VirgoGold,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    "video" -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(VirgoSurfaceElevated)
                                .clickable(onClick = onVideoClick)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.size(40.dp).clip(CircleShape).background(VirgoGold),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Play Video", tint = VirgoBg)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = msg.fileName ?: "Video",
                                    color = VirgoText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text("Tap to play in app", color = VirgoMuted, fontSize = 11.sp)
                            }
                            IconButton(onClick = onDownloadClick) {
                                Icon(Icons.Default.Download, contentDescription = "Save", tint = VirgoGold)
                            }
                        }
                    }
                    "file" -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(VirgoSurfaceElevated)
                                .clickable(onClick = onDownloadClick)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = VirgoGold)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = msg.fileName ?: "Attachment",
                                    color = VirgoText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text("Tap to save to device", color = VirgoMuted, fontSize = 11.sp)
                            }
                            Icon(Icons.Default.Download, contentDescription = "Save", tint = VirgoGold)
                        }
                    }
                    else -> {
                        Text(
                            text = if (msg.isDeleted) AnnotatedString(msg.content) else formatWhatsAppText(msg.content),
                            color = if (msg.isDeleted) VirgoMuted else VirgoText,
                            fontSize = 15.sp,
                            lineHeight = 20.sp
                        )
                        val firstUrl = remember(msg.content, msg.isDeleted) {
                            if (msg.isDeleted) null
                            else Regex("https?://[^\\s]+").find(msg.content)?.value
                        }
                        if (firstUrl != null) {
                            val host = remember(firstUrl) {
                                runCatching { Uri.parse(firstUrl).host ?: firstUrl }.getOrDefault(firstUrl)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VirgoSurfaceElevated)
                                    .clickable {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(firstUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(host, color = VirgoGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Tap to open link", color = VirgoMuted, fontSize = 10.5.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    if (msg.isStarred) {
                        Text(text = "★ ", color = VirgoGold, fontSize = 10.sp)
                    }
                    if (msg.isEdited && !msg.isDeleted) {
                        Text(text = "edited • ", color = VirgoMuted, fontSize = 10.sp)
                    }
                    Text(text = timeStr, color = VirgoMuted, fontSize = 10.sp)
                    if (isSent) {
                        Spacer(Modifier.width(4.dp))
                        val (tick, tint) = when (msg.status) {
                            "read" -> "✓✓" to VirgoReadBlue
                            "delivered" -> "✓✓" to VirgoMuted
                            "pending" -> "⏱" to VirgoMuted
                            else -> "✓" to VirgoMuted
                        }
                        Text(text = tick, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
            if (msg.reactions.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .offset(y = (-6).dp)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    msg.reactions.split(",").filter { it.isNotBlank() }.forEach { emoji ->
                        Surface(
                            color = VirgoSurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.border(0.8.dp, VirgoGlassHighlight, RoundedCornerShape(12.dp))
                        ) {
                            Text(
                                text = emoji,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            }
    }
    }
}

@Composable
fun AttachGridItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    bgColor: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(64.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(text = label, color = VirgoText, fontSize = 12.sp, maxLines = 1)
    }
}

fun formatWhatsAppText(raw: String): AnnotatedString {
    val pattern = Regex("(\\*[^*\\n]+\\*|_[^_\\n]+_|~[^~\\n]+~|`[^`\\n]+`)")
    return buildAnnotatedString {
        var last = 0
        for (match in pattern.findAll(raw)) {
            if (match.range.first > last) {
                append(raw.substring(last, match.range.first))
            }
            val token = match.value
            val inner = token.substring(1, token.length - 1)
            val style = when (token.first()) {
                '*' -> SpanStyle(fontWeight = FontWeight.Bold)
                '_' -> SpanStyle(fontStyle = FontStyle.Italic)
                '~' -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                '`' -> SpanStyle(fontFamily = FontFamily.Monospace)
                else -> SpanStyle()
            }
            pushStyle(style)
            append(inner)
            pop()
            last = match.range.last + 1
        }
        if (last < raw.length) {
            append(raw.substring(last))
        }
    }
}
