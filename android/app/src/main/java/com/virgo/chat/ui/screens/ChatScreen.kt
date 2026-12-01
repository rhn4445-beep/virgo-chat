package com.virgo.chat.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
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
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.ui.theme.*
import com.virgo.chat.util.NativeFileHelper
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    peerId: String,
    contact: ContactEntity?,
    messages: List<MessageEntity>,
    onBack: () -> Unit,
    onSendText: (String, MessageEntity?) -> Unit,
    onSendMediaUri: (Uri) -> Unit,
    onSendVoiceFile: (File) -> Unit,
    onSendSticker: (String) -> Unit,
    onSendReaction: (String, String) -> Unit,
    onEditMessage: (String, String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onSetDisappearMs: (Long) -> Unit,
    onStartCall: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }
    var lightboxMsg by remember { mutableStateOf<MessageEntity?>(null) }
    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var editTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var actionTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var showStickers by remember { mutableStateOf(false) }
    var showDisappearMenu by remember { mutableStateOf(false) }

    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recFile by remember { mutableStateOf<File?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendMediaUri(uri)
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(context, "Microphone permission required for voice notes", Toast.LENGTH_SHORT).show()
    }

    val stickerNames = remember {
        runCatching { context.assets.list("stickers")?.toList().orEmpty() }.getOrDefault(emptyList())
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.release() }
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
                },
                actions = {
                    IconButton(onClick = { onStartCall("audio") }) {
                        Icon(Icons.Default.Call, contentDescription = "Audio Call", tint = VirgoGold)
                    }
                    IconButton(onClick = { onStartCall("video") }) {
                        Icon(Icons.Default.Videocam, contentDescription = "Video Call", tint = VirgoGold)
                    }
                    Box {
                        IconButton(onClick = { showDisappearMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = VirgoText)
                        }
                        DropdownMenu(
                            expanded = showDisappearMenu,
                            onDismissRequest = { showDisappearMenu = false },
                            containerColor = VirgoSurface
                        ) {
                            listOf(
                                0L to "Disappearing: Off",
                                86_400_000L to "Disappearing: 24 Hours",
                                604_800_000L to "Disappearing: 7 Days",
                                7_776_000_000L to "Disappearing: 90 Days"
                            ).forEach { (ms, label) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label + if ((contact?.disappearMs ?: 0L) == ms) " ✓" else "",
                                            color = if ((contact?.disappearMs ?: 0L) == ms) VirgoGold else VirgoText
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, tint = VirgoGold) },
                                    onClick = {
                                        showDisappearMenu = false
                                        onSetDisappearMs(ms)
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .background(VirgoSurface)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                val rep = replyTarget
                if (rep != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(VirgoSurfaceElevated)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Replying to ${rep.senderId}", color = VirgoGold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Text(rep.content.take(70), color = VirgoMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { replyTarget = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel Reply", tint = VirgoMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (showStickers && stickerNames.isNotEmpty()) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .background(VirgoBg)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(stickerNames) { fname ->
                            AsyncImage(
                                model = "file:///android_asset/stickers/$fname",
                                contentDescription = fname,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        showStickers = false
                                        onSendSticker(fname)
                                    }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { filePicker.launch("*/*") },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(VirgoSurfaceElevated)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Attach", tint = VirgoGold)
                    }
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = { showStickers = !showStickers },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (showStickers) VirgoGold else VirgoSurfaceElevated)
                    ) {
                        Icon(
                            Icons.Default.EmojiEmotions,
                            contentDescription = "Stickers",
                            tint = if (showStickers) VirgoBg else VirgoGold
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    TextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                if (isRecording) "Recording voice note..." else "Message...",
                                color = if (isRecording) VirgoDangerRed else VirgoMuted,
                                fontSize = 14.sp
                            )
                        },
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
                    Spacer(Modifier.width(6.dp))
                    if (inputText.isNotBlank()) {
                        IconButton(
                            onClick = {
                                val txt = inputText.trim()
                                if (txt.isNotBlank()) {
                                    val editing = editTarget
                                    val repMsg = replyTarget
                                    inputText = ""
                                    editTarget = null
                                    replyTarget = null
                                    if (editing != null) {
                                        onEditMessage(editing.id, txt)
                                    } else {
                                        onSendText(txt, repMsg)
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(VirgoGold)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = VirgoBg, modifier = Modifier.size(20.dp))
                        }
                    } else {
                        IconButton(
                            onClick = {
                                if (!isRecording) {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        return@IconButton
                                    }
                                    runCatching {
                                        val outFile = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
                                        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
                                        mr.setAudioSource(MediaRecorder.AudioSource.MIC)
                                        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                                        mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                                        mr.setOutputFile(outFile.absolutePath)
                                        mr.prepare()
                                        mr.start()
                                        recorder = mr
                                        recFile = outFile
                                        isRecording = true
                                    }.onFailure {
                                        Toast.makeText(context, "Mic error: ${it.message}", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    runCatching {
                                        recorder?.stop()
                                        recorder?.release()
                                    }
                                    recorder = null
                                    isRecording = false
                                    val f = recFile
                                    recFile = null
                                    if (f != null && f.exists() && f.length() > 500) {
                                        onSendVoiceFile(f)
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (isRecording) VirgoDangerRed else VirgoGold)
                        ) {
                            Icon(
                                imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = "Voice Note",
                                tint = if (isRecording) Color.White else VirgoBg
                            )
                        }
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
                    },
                    onLongPress = { actionTarget = msg }
                )
            }
        }
    }

    val act = actionTarget
    if (act != null) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { actionTarget = null },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    listOf("❤️", "👍", "😂", "😮", "🔥").forEach { emoji ->
                        Text(
                            text = emoji,
                            fontSize = 26.sp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    actionTarget = null
                                    onSendReaction(act.id, emoji)
                                }
                                .padding(6.dp)
                        )
                    }
                }
            },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                replyTarget = act
                                actionTarget = null
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, tint = VirgoGold)
                        Spacer(Modifier.width(10.dp))
                        Text("Reply to message", color = VirgoText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                    if (act.direction == "sent" && !act.isDeleted) {
                        if (act.mediaType == null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        editTarget = act
                                        inputText = act.content
                                        actionTarget = null
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, tint = VirgoGold)
                                Spacer(Modifier.width(10.dp))
                                Text("Edit message", color = VirgoText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onDeleteMessage(act.id)
                                    actionTarget = null
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = VirgoDangerRed)
                            Spacer(Modifier.width(10.dp))
                            Text("Delete for everyone", color = VirgoDangerRed, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionTarget = null }) { Text("Close", color = VirgoMuted) }
            }
        )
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    msg: MessageEntity,
    onImageClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val isSent = msg.direction == "sent"
    val timeStr = remember(msg.timestamp) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(msg.timestamp))
    }

    var isPlaying by remember { mutableStateOf(false) }
    var audioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(msg.id) {
        onDispose {
            runCatching { audioPlayer?.release() }
        }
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
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress
                )
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                if (msg.replyToText.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(VirgoBg.copy(alpha = 0.5f))
                            .padding(8.dp)
                    ) {
                        Text(msg.replyToSender.ifBlank { "Reply" }, color = VirgoGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                                                setOnPreparedListener { it.start(); isPlaying = true }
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
                                Text("Voice Note", color = VirgoText, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                                Text(if (isPlaying) "Playing..." else "Tap to play", color = VirgoMuted, fontSize = 11.sp)
                            }
                        }
                    }
                    "file", "video" -> {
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

                if (msg.reactions.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        msg.reactions.split(",").filter { it.isNotBlank() }.forEach { emoji ->
                            Text(
                                text = emoji,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VirgoSurfaceElevated)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (msg.isEdited && !msg.isDeleted) {
                        Text(text = "edited • ", color = VirgoMuted, fontSize = 10.sp)
                    }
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
