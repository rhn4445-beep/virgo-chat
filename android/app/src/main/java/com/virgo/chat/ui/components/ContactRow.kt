package com.virgo.chat.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactRow(
    contact: ContactEntity,
    displayLabel: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSwipePin: () -> Unit,
    onSwipeDelete: () -> Unit
) {
    val label = displayLabel.ifBlank { contact.userId }
    val initial = label.firstOrNull()?.uppercaseChar()?.toString() ?: "V"
    val timeStr = remember(contact.lastMessageTime) {
        if (contact.lastMessageTime <= 0L) ""
        else SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(contact.lastMessageTime))
    }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thresholdPx = with(density) { 72.dp.toPx() }
    val maxDragPx = with(density) { 108.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var triggeredHaptic by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        if (offsetX.value != 0f) {
            val isPinSide = offsetX.value > 0f
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (isPinSide) VirgoGold.copy(alpha = 0.16f) else VirgoDangerRed.copy(alpha = 0.16f))
                    .padding(horizontal = 20.dp),
                contentAlignment = if (isPinSide) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isPinSide) Icons.Default.PushPin else Icons.Default.Delete,
                        contentDescription = null,
                        tint = if (isPinSide) VirgoGold else VirgoDangerRed
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isPinSide) (if (contact.isPinned) "Unpin" else "Pin") else "Delete",
                        color = if (isPinSide) VirgoGold else VirgoDangerRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }

        Surface(
            color = VirgoSurface,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .border(
                    width = 1.dp,
                    brush = if (contact.unreadCount > 0) Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim)) else VirgoGlassHighlight,
                    shape = RoundedCornerShape(20.dp)
                )
                .clip(RoundedCornerShape(20.dp))
                .pointerInput(contact.userId) {
                    detectHorizontalDragGestures(
                        onDragStart = { triggeredHaptic = false },
                        onDragEnd = {
                            val current = offsetX.value
                            if (current >= thresholdPx) {
                                onSwipePin()
                            } else if (current <= -thresholdPx) {
                                onSwipeDelete()
                            }
                            scope.launch {
                                offsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 420f))
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                offsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 420f))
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
                }
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val cachedAv = VirgoApiClient.profileCache[contact.userId]?.avatarUrl.orEmpty()
                LaunchedEffect(contact.userId) {
                    VirgoApiClient.ensureProfileCached(contact.userId)
                }
                Box(contentAlignment = Alignment.BottomEnd) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(VirgoSurfaceElevated, VirgoBg)))
                            .border(1.5.dp, Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim)), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (cachedAv.isNotBlank()) {
                            AsyncImage(
                                model = cachedAv,
                                contentDescription = label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape)
                            )
                        } else {
                            Text(
                                text = initial,
                                color = VirgoGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        }
                    }
                    if (contact.isOnline) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(VirgoBg)
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(VirgoOnlineGreen)
                        )
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = (if (contact.isPinned) "📌 " else "") + (if (contact.isLocked) "🔒 " else "") + (if (contact.isBlocked) "🚫 " else "") + label,
                            color = VirgoText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (timeStr.isNotBlank()) {
                            Text(
                                text = timeStr,
                                color = if (contact.unreadCount > 0) VirgoGold else VirgoMuted,
                                fontSize = 11.5.sp,
                                fontWeight = if (contact.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val hasDraft = contact.draftText.isNotBlank() && !contact.isLocked
                        Text(
                            text = when {
                                contact.isLocked -> "Locked chat"
                                hasDraft -> "Draft: ${contact.draftText}"
                                else -> contact.lastMessage.ifBlank { "Tap to start chatting" }
                            },
                            color = if (hasDraft) VirgoGold else VirgoMuted,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (contact.unreadCount > 0) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                                    .clip(CircleShape)
                                    .background(VirgoGold)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = contact.unreadCount.toString(),
                                    color = VirgoBg,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
