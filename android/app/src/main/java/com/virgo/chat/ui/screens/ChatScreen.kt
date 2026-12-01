package com.virgo.chat.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.ui.theme.*
import com.virgo.chat.util.NativeFileHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    peerId: String,
    contact: ContactEntity?,
    messages: List<MessageEntity>,
    onBack: () -> Unit,
    onSendText: (String) -> Unit,
    onSendMediaUri: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }
    var lightboxMsg by remember { mutableStateOf<MessageEntity?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendMediaUri(uri)
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val peerTitle = contact?.displayName?.ifBlank { peerId } ?: peerId
    val peerInitial = peerTitle.firstOrNull()?.uppercaseChar()?.toString() ?: "V"

    Scaffold(
        containerColor = VirgoBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = VirgoSurface),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = VirgoText)
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(VirgoSurfaceElevated)
                                .border(1.dp, VirgoGold.copy(alpha = 0.4f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(peerInitial, color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = peerTitle,
                                color = VirgoText,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (contact?.isOnline == true) "online" else "offline",
                                color = if (contact?.isOnline == true) VirgoOnlineGreen else VirgoMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = VirgoSurface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { filePicker.launch("*/*") },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(VirgoSurfaceElevated)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Attach", tint = VirgoGold)
                    }
                    Spacer(Modifier.width(8.dp))
                    TextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("Message...", color = VirgoMuted, fontSize = 14.sp) },
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = VirgoSurfaceElevated,
                            unfocusedContainerColor = VirgoSurfaceElevated,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = VirgoText,
                            unfocusedTextColor = VirgoText
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            val txt = inputText.trim()
                            if (txt.isNotBlank()) {
                                inputText = ""
                                onSendText(txt)
                            }
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(VirgoGold)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = VirgoBg, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(
                    msg = msg,
                    onImageClick = { lightboxMsg = msg },
                    onDownloadClick = {
                        scope.launch {
                            NativeFileHelper.downloadAndSaveToDevice(
                                context = context,
                                fileUrl = msg.content,
                                fileName = msg.fileName ?: "virgo_file"
                            )
                        }
                    }
                )
            }
        }
    }

    val openImg = lightboxMsg
    if (openImg != null) {
        Dialog(
            onDismissRequest = { lightboxMsg = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(VirgoBg)
                    .systemBarsPadding()
            ) {
                AsyncImage(
                    model = openImg.content,
                    contentDescription = "Photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                        shape = RoundedCornerShape(20.dp),
                        onClick = {
                            scope.launch {
                                NativeFileHelper.downloadAndSaveToDevice(
                                    context = context,
                                    fileUrl = openImg.content,
                                    fileName = openImg.fileName ?: "photo_${openImg.id}.jpg",
                                    mimeType = "image/jpeg"
                                )
                            }
                        }
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                    IconButton(
                        onClick = { lightboxMsg = null },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(VirgoSurfaceElevated)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = VirgoText)
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    msg: MessageEntity,
    onImageClick: () -> Unit,
    onDownloadClick: () -> Unit
) {
    val isSent = msg.direction == "sent"
    val timeStr = remember(msg.timestamp) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(msg.timestamp))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isSent) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isSent) Color(0xFF1A2438) else VirgoReceivedBubble,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isSent) 18.dp else 4.dp,
                bottomEnd = if (isSent) 4.dp else 18.dp
            ),
            modifier = Modifier
                .widthIn(max = 295.dp)
                .border(
                    width = 0.8.dp,
                    color = if (isSent) VirgoGold.copy(alpha = 0.22f) else VirgoBorder,
                    shape = RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (isSent) 18.dp else 4.dp,
                        bottomEnd = if (isSent) 4.dp else 18.dp
                    )
                )
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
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
                    "file", "video", "audio" -> {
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
                        Text(text = msg.content, color = VirgoText, fontSize = 15.sp, lineHeight = 20.sp)
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = timeStr, color = VirgoMuted, fontSize = 10.sp)
                    if (isSent) {
                        Spacer(Modifier.width(4.dp))
                        val (tick, tint) = when (msg.status) {
                            "read" -> "✓✓" to VirgoGold
                            "delivered" -> "✓✓" to VirgoMuted
                            "pending" -> "⏱" to VirgoMuted
                            else -> "✓" to VirgoMuted
                        }
                        Text(text = tick, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
