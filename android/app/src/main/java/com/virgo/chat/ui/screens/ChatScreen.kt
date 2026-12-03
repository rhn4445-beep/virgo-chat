package com.virgo.chat.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.automirrored.filled.Forward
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
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.ui.theme.*
import com.virgo.chat.util.NativeFileHelper
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    peerId: String,
    contact: ContactEntity?,
    resolvedPeerName: String = "",
    allContacts: List<ContactEntity>,
    messages: List<MessageEntity>,
    isPeerTyping: Boolean,
    onBack: () -> Unit,
    onTyping: () -> Unit,
    onSendText: (String, MessageEntity?) -> Unit,
    onSendMediaUri: (Uri) -> Unit,
    onSendViewOnceUri: (Uri) -> Unit,
    onSendVoiceFile: (File) -> Unit,
    onSendSticker: (String) -> Unit,
    onSendPoll: (String, List<String>) -> Unit,
    onVotePoll: (String, String) -> Unit,
    onSendLocation: (Double, Double) -> Unit,
    onOpenViewOnce: (String) -> Unit,
    onSendReaction: (String, String) -> Unit,
    onToggleStar: (MessageEntity) -> Unit,
    onForwardMessage: (MessageEntity, String) -> Unit,
    onEditMessage: (String, String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onSetDisappearMs: (Long) -> Unit,
    onStartCall: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }
    var lightboxUrl by remember { mutableStateOf<String?>(null) }
    var lightboxName by remember { mutableStateOf("photo.jpg") }
    var lightboxCanSave by remember { mutableStateOf(true) }
    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var editTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var forwardTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var actionTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var showStickers by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showPollDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recFile by remember { mutableStateOf<File?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendMediaUri(uri)
    }
    val viewOncePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendViewOnceUri(uri)
    }
    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(context, "Microphone permission required", Toast.LENGTH_SHORT).show()
    }
    val locPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            shareCurrentLocation(context, onSendLocation)
        } else {
            Toast.makeText(context, "Location permission required", Toast.LENGTH_SHORT).show()
        }
    }

    val stickerNames = remember {
        runCatching { context.assets.list("stickers")?.toList().orEmpty() }.getOrDefault(emptyList())
    }

    val visibleMessages = remember(messages, searchQuery, searchActive) {
        if (!searchActive || searchQuery.isBlank()) messages
        else messages.filter { it.content.contains(searchQuery, ignoreCase = true) }
    }

    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty() && !searchActive) {
            listState.animateScrollToItem(visibleMessages.size - 1)
        }
    }

    DisposableEffect(Unit) {
        onDispose { runCatching { recorder?.release() } }
    }

    val peerTitle = resolvedPeerName.ifBlank { contact?.displayName?.ifBlank { peerId } ?: peerId }
    val peerInitial = peerTitle.firstOrNull()?.uppercaseChar()?.toString() ?: "V"

    Scaffold(
        containerColor = VirgoBg,
        topBar = {
            Column {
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
                                    text = when {
                                        isPeerTyping -> "typing..."
                                        contact?.isOnline == true -> "online"
                                        else -> "offline"
                                    },
                                    color = if (isPeerTyping || contact?.isOnline == true) VirgoOnlineGreen else VirgoMuted,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { searchActive = !searchActive; if (!searchActive) searchQuery = "" }) {
                            Icon(Icons.Default.Search, contentDescription = "Search", tint = VirgoText)
                        }
                        IconButton(onClick = { onStartCall("audio") }) {
                            Icon(Icons.Default.Call, contentDescription = "Audio Call", tint = VirgoGold)
                        }
                        IconButton(onClick = { onStartCall("video") }) {
                            Icon(Icons.Default.Videocam, contentDescription = "Video Call", tint = VirgoGold)
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = VirgoText)
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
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
                                            showMoreMenu = false
                                            onSetDisappearMs(ms)
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
                if (searchActive) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search in chat...", color = VirgoMuted, fontSize = 13.sp) },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = VirgoSurfaceElevated,
                            unfocusedContainerColor = VirgoSurfaceElevated,
                            focusedIndicatorColor = VirgoGold,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = VirgoText,
                            unfocusedTextColor = VirgoText
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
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
                    Box {
                        IconButton(
                            onClick = { showAttachMenu = true },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(VirgoSurfaceElevated)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Attach", tint = VirgoGold)
                        }
                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false },
                            containerColor = VirgoSurface
                        ) {
                            DropdownMenuItem(
                                text = { Text("Photo / Video / File", color = VirgoText) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null, tint = VirgoGold) },
                                onClick = { showAttachMenu = false; filePicker.launch("*/*") }
                            )
                            DropdownMenuItem(
                                text = { Text("View Once Photo", color = VirgoText) },
                                leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, tint = VirgoGold) },
                                onClick = { showAttachMenu = false; viewOncePicker.launch("image/*") }
                            )
                            DropdownMenuItem(
                                text = { Text("Create Poll", color = VirgoText) },
                                leadingIcon = { Icon(Icons.Default.Poll, contentDescription = null, tint = VirgoGold) },
                                onClick = { showAttachMenu = false; showPollDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Share Location", color = VirgoText) },
                                leadingIcon = { Icon(Icons.Default.LocationOn, contentDescription = null, tint = VirgoGold) },
                                onClick = {
                                    showAttachMenu = false
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                                        shareCurrentLocation(context, onSendLocation)
                                    } else {
                                        locPermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                                    }
                                }
                            )
                        }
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
                        onValueChange = {
                            inputText = it
                            if (it.isNotEmpty()) onTyping()
                        },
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
            items(visibleMessages, key = { it.id }) { msg ->
                MessageBubble(
                    msg = msg,
                    onImageClick = {
                        lightboxUrl = msg.content
                        lightboxName = msg.fileName ?: "photo_${msg.id}.jpg"
                        lightboxCanSave = true
                    },
                    onViewOnceClick = { url ->
                        lightboxUrl = url
                        lightboxName = "view_once.jpg"
                        lightboxCanSave = false
                        onOpenViewOnce(msg.id)
                    },
                    onVotePoll = { optId -> onVotePoll(msg.id, optId) },
                    onDownloadClick = {
                        scope.launch {
                            NativeFileHelper.downloadAndSaveToDevice(
                                context = context,
                                fileUrl = msg.content,
                                fileName = msg.fileName ?: "virgo_file"
                            )
                        }
                    },
                    onSwipeReply = { if (!msg.isDeleted) replyTarget = msg },
                    onSwipeForward = { if (!msg.isDeleted) forwardTarget = msg },
                    onLongPress = { actionTarget = msg }
                )
            }
        }
    }

    if (showPollDialog) {
        var q by remember { mutableStateOf("") }
        var opt1 by remember { mutableStateOf("") }
        var opt2 by remember { mutableStateOf("") }
        var opt3 by remember { mutableStateOf("") }
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showPollDialog = false },
            title = { Text("📊 Create Poll", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("Question") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = opt1, onValueChange = { opt1 = it }, label = { Text("Option 1") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = opt2, onValueChange = { opt2 = it }, label = { Text("Option 2") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = opt3, onValueChange = { opt3 = it }, label = { Text("Option 3 (Optional)") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    onClick = {
                        val opts = listOf(opt1.trim(), opt2.trim(), opt3.trim()).filter { it.isNotBlank() }
                        if (q.isNotBlank() && opts.size >= 2) {
                            showPollDialog = false
                            onSendPoll(q.trim(), opts)
                        }
                    }
                ) { Text("Post Poll", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showPollDialog = false }) { Text("Cancel", color = VirgoMuted) } }
        )
    }

    val act = actionTarget
    if (act != null) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { actionTarget = null },
            title = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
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
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            replyTarget = act
                            actionTarget = null
                        }.padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, tint = VirgoGold)
                        Spacer(Modifier.width(10.dp))
                        Text("Reply to message", color = VirgoText, fontSize = 15.sp)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            onToggleStar(act)
                            actionTarget = null
                        }.padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Star, contentDescription = null, tint = VirgoGold)
                        Spacer(Modifier.width(10.dp))
                        Text(if (act.isStarred) "Unstar message" else "Star message", color = VirgoText, fontSize = 15.sp)
                    }
                    if (!act.isDeleted && (act.mediaType == null || act.mediaType == "image" || act.mediaType == "file" || act.mediaType == "audio")) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                forwardTarget = act
                                actionTarget = null
                            }.padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null, tint = VirgoGold)
                            Spacer(Modifier.width(10.dp))
                            Text("Forward message", color = VirgoText, fontSize = 15.sp)
                        }
                    }
                    if (act.direction == "sent" && !act.isDeleted) {
                        if (act.mediaType == null) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                    editTarget = act
                                    inputText = act.content
                                    actionTarget = null
                                }.padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, tint = VirgoGold)
                                Spacer(Modifier.width(10.dp))
                                Text("Edit message", color = VirgoText, fontSize = 15.sp)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                onDeleteMessage(act.id)
                                actionTarget = null
                            }.padding(vertical = 10.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = VirgoDangerRed)
                            Spacer(Modifier.width(10.dp))
                            Text("Delete for everyone", color = VirgoDangerRed, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { actionTarget = null }) { Text("Close", color = VirgoMuted) } }
        )
    }

    val fwd = forwardTarget
    if (fwd != null) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { forwardTarget = null },
            title = { Text("Forward to...", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                if (allContacts.isEmpty()) {
                    Text("No contacts available", color = VirgoMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(allContacts, key = { it.userId }) { c ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onForwardMessage(fwd, c.userId)
                                        forwardTarget = null
                                        Toast.makeText(context, "Forwarded to ${c.userId}", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp)
                            ) {
                                Text(c.displayName.ifBlank { c.userId }, color = VirgoText, fontSize = 15.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forwardTarget = null }) { Text("Cancel", color = VirgoMuted) } }
        )
    }

    val openUrl = lightboxUrl
    if (openUrl != null) {
        Dialog(
            onDismissRequest = { lightboxUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(modifier = Modifier.fillMaxSize().background(VirgoBg).systemBarsPadding()) {
                AsyncImage(
                    model = openUrl,
                    contentDescription = "Photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                Row(
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (lightboxCanSave) {
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                            shape = RoundedCornerShape(20.dp),
                            onClick = {
                                scope.launch {
                                    NativeFileHelper.downloadAndSaveToDevice(
                                        context = context,
                                        fileUrl = openUrl,
                                        fileName = lightboxName,
                                        mimeType = "image/jpeg"
                                    )
                                }
                            }
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save", fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(
                        onClick = { lightboxUrl = null },
                        modifier = Modifier.clip(CircleShape).background(VirgoSurfaceElevated)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = VirgoText)
                    }
                }
            }
        }
    }
}

private fun shareCurrentLocation(context: Context, onSendLocation: (Double, Double) -> Unit) {
    runCatching {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        @Suppress("MissingPermission")
        val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        if (loc != null) {
            onSendLocation(loc.latitude, loc.longitude)
        } else {
            Toast.makeText(context, "Could not get GPS fix yet — open Maps once and retry", Toast.LENGTH_SHORT).show()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    msg: MessageEntity,
    onImageClick: () -> Unit,
    onViewOnceClick: (String) -> Unit,
    onVotePoll: (String) -> Unit,
    onDownloadClick: () -> Unit,
    onSwipeReply: () -> Unit,
    onSwipeForward: () -> Unit,
    onLongPress: () -> Unit
) {
    val context = LocalContext.current
    val isSent = msg.direction == "sent"
    val timeStr = remember(msg.timestamp) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(msg.timestamp))
    }

    var isPlaying by remember { mutableStateOf(false) }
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
                    imageVector = if (isReplySide) Icons.AutoMirrored.Filled.Reply else Icons.AutoMirrored.Filled.Forward,
                    contentDescription = if (isReplySide) "Reply" else "Forward",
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
                                onSwipeForward()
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
            Surface(
                color = if (isSent) VirgoSentBubble else VirgoReceivedBubble,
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
                        Text(
                            text = msg.content,
                            color = if (msg.isDeleted) VirgoMuted else VirgoText,
                            fontSize = 15.sp,
                            lineHeight = 20.sp
                        )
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
}
