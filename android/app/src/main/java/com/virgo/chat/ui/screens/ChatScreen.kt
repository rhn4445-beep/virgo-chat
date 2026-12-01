package com.virgo.chat.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
                    Column {
                        Text(
                            text = contact?.displayName?.ifBlank { peerId } ?: peerId,
                            color = VirgoText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (contact?.isOnline == true) "online" else "offline",
                            color = if (contact?.isOnline == true) VirgoOnlineGreen else VirgoMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = VirgoSurface, tonalElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { filePicker.launch("*/*") }) {
                        Icon(Icons.Default.AttachFile, contentDescription = "Attach", tint = VirgoGold)
                    }
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("Message...") },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = {
                            val txt = inputText.trim()
                            if (txt.isNotBlank()) {
                                inputText = ""
                                onSendText(txt)
                            }
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(VirgoGold)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = VirgoBg)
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
                            .clip(RoundedCornerShape(50))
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
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(msg.timestamp))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isSent) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isSent) VirgoSentBubble else VirgoReceivedBubble,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isSent) 16.dp else 4.dp,
                bottomEnd = if (isSent) 4.dp else 16.dp
            ),
            modifier = Modifier.widthIn(max = 290.dp)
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
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(VirgoBg.copy(alpha = 0.7f))
                            ) {
                                Icon(Icons.Default.Download, contentDescription = "Save", tint = VirgoGold, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    "file", "video", "audio" -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(VirgoSurfaceElevated)
                                .clickable(onClick = onDownloadClick)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = VirgoGold)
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
                                Text("Tap to save", color = VirgoMuted, fontSize = 11.sp)
                            }
                            Icon(Icons.Default.Download, contentDescription = "Save", tint = VirgoGold)
                        }
                    }
                    else -> {
                        Text(text = msg.content, color = VirgoText, fontSize = 15.sp)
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
