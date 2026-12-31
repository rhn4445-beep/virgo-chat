package com.virgo.chat.ui.screens

import com.virgo.chat.VirgoCallActivity
import com.virgo.chat.WatchTogetherStage
import com.virgo.chat.data.network.VirgoWebSocketManager
import com.virgo.chat.ui.components.*
import com.virgo.chat.util.MediaCacheHelper

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.blur
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ContentCopy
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.emoji2.emojipicker.EmojiPickerView
import com.virgo.chat.data.network.VirgoApiClient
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
import androidx.compose.material.icons.filled.GifBox
import com.virgo.chat.ui.components.GifPickerSheet
import com.virgo.chat.ui.components.PhotoEditorDialog
import com.virgo.chat.ui.theme.*
import com.virgo.chat.util.EmojiPack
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
    onToggleBlock: (Boolean) -> Unit = {},
    onSaveDraft: (String) -> Unit = {},
    onPinMessage: (String, String) -> Unit = { _, _ -> },
    onStartCall: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var inputText by remember(peerId) { mutableStateOf(contact?.draftText.orEmpty()) }
    LaunchedEffect(peerId, inputText) {
        kotlinx.coroutines.delay(250L)
        onSaveDraft(inputText)
    }
    var lightboxUrl by remember { mutableStateOf<String?>(null) }
    var lightboxName by remember { mutableStateOf("photo.jpg") }
    var lightboxCanSave by remember { mutableStateOf(true) }
    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var editTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var forwardTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var showContactShareDialog by remember { mutableStateOf(false) }
    var infoTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var actionTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var showAttachMenu by remember { mutableStateOf(false) }
    var showPollDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showContactInfo by remember { mutableStateOf(false) }
    var peerAbout by remember { mutableStateOf("Hey there! I am using Virgo ✦") }
    var liveOnline by remember(peerId) { mutableStateOf(contact?.isOnline == true) }
    var liveLastSeen by remember(peerId) { mutableLongStateOf(contact?.lastSeen ?: 0L) }
    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var highlightedMsgId by remember { mutableStateOf<String?>(null) }
    var videoPlaybackUrl by remember { mutableStateOf<String?>(null) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    val initialUnreadCount = remember(peerId) { contact?.unreadCount ?: 0 }
    val haptic = LocalHapticFeedback.current

    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recFile by remember { mutableStateOf<File?>(null) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingEditPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var showGifPicker by remember { mutableStateOf(false) }
    var libraLoading by remember { mutableStateOf(false) }
    var libraResultText by remember { mutableStateOf<String?>(null) }
    var libraAskTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var libraPinPrompt by remember { mutableStateOf(false) }
    val libraPrefs = remember { context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE) }
    val libraMyUid = remember { libraPrefs.getString("userId", "").orEmpty() }
    val db = remember(context) { com.virgo.chat.data.local.VirgoDatabase.getInstance(context) }
    val wallpaperPrefs = remember { context.getSharedPreferences("virgo_wallpapers", Context.MODE_PRIVATE) }
    var wallpaperPath by remember(peerId) {
        mutableStateOf(wallpaperPrefs.getString("wp_$peerId", null) ?: wallpaperPrefs.getString("wp_global", null))
    }
    var showWallpaperDialog by remember { mutableStateOf(false) }
    var showStarredInChat by remember { mutableStateOf(false) }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val dest = File(context.filesDir, "wp_${peerId.replace(Regex("[^A-Za-z0-9_-]"), "_")}.jpg")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                    }
                    wallpaperPrefs.edit().putString("wp_$peerId", dest.absolutePath).apply()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        wallpaperPath = dest.absolutePath
                        Toast.makeText(context, "Chat wallpaper updated", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    val scheduledForChat by db.scheduledMessageDao().observeForChat(peerId).collectAsState(initial = emptyList())
    var showScheduleDialog by remember { mutableStateOf(false) }
    var scheduleCustomMinutes by remember { mutableStateOf("10") }
    var pendingChatWatchInviteUrl by remember { mutableStateOf<String?>(null) }
    var chatWatchUrl by remember { mutableStateOf<String?>(null) }
    var chatWatchPlaying by remember { mutableStateOf(false) }
    var chatWatchSeekMs by remember { mutableStateOf<Long?>(null) }
    var chatWatchSeekVer by remember { mutableIntStateOf(0) }
    var chatWatchExpanded by remember { mutableStateOf(false) }
    val chatUrlRegex = remember { Regex("""https?://\S+""") }

    LaunchedEffect(peerId) {
        VirgoWebSocketManager.chatWatchEvents.collect { ev ->
            if (ev.from.equals(peerId, ignoreCase = true)) {
                when (ev.action) {
                    "invite" -> pendingChatWatchInviteUrl = ev.url
                    "accept" -> {
                        chatWatchUrl = ev.url.ifBlank { chatWatchUrl }
                        chatWatchPlaying = true
                        chatWatchSeekMs = 0L
                        chatWatchSeekVer++
                        val peerLabel = contact?.displayName?.ifBlank { peerId } ?: peerId
                        Toast.makeText(context, "$peerLabel accepted Watch Together!", Toast.LENGTH_SHORT).show()
                    }
                    "decline" -> {
                        val peerLabel = contact?.displayName?.ifBlank { peerId } ?: peerId
                        Toast.makeText(context, "$peerLabel declined Watch Together", Toast.LENGTH_SHORT).show()
                    }
                    "play" -> {
                        chatWatchPlaying = true
                        chatWatchSeekMs = ev.positionMs
                        chatWatchSeekVer++
                    }
                    "pause" -> {
                        chatWatchPlaying = false
                        chatWatchSeekMs = ev.positionMs
                        chatWatchSeekVer++
                    }
                    "seek" -> {
                        chatWatchSeekMs = ev.positionMs
                        chatWatchSeekVer++
                    }
                    "stop" -> {
                        chatWatchUrl = null
                        chatWatchPlaying = false
                    }
                }
            }
        }
    }
    LaunchedEffect(scheduledForChat) {
        while (scheduledForChat.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val due = scheduledForChat.filter { it.sendAt <= now }
            for (item in due) {
                onSendText(item.content, null)
                db.scheduledMessageDao().deleteById(item.id)
            }
            kotlinx.coroutines.delay(5000L)
        }
    }

    fun recentChatContext(limit: Int = 10): String {
        return messages.takeLast(limit).filter { !it.isDeleted && it.mediaType == null }.joinToString("\n") { m ->
            val who = if (m.direction == "sent") "Me" else (contact?.displayName?.ifBlank { peerId } ?: peerId)
            "$who: ${m.content}"
        }
    }

    fun runLibraInChat(prompt: String, ctxText: String, action: String) {
        libraLoading = true
        libraResultText = null
        scope.launch {
            val pin = libraPrefs.getString("libra_pin", "").orEmpty()
            val res = VirgoApiClient.askLibra(libraMyUid, prompt, ctxText, action, pin)
            libraLoading = false
            if (res.ok) {
                libraResultText = res.reply
            } else if (res.pinRequired) {
                libraPinPrompt = true
            } else {
                Toast.makeText(context, res.error.ifBlank { "Libra AI unavailable" }, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingSeconds = 0
            while (isRecording) {
                kotlinx.coroutines.delay(1000L)
                recordingSeconds += 1
            }
        } else {
            recordingSeconds = 0
        }
    }

    LaunchedEffect(peerId) {
        val prof = VirgoApiClient.getProfile(peerId)
        val ab = prof?.optString("about", "").orEmpty()
        if (ab.isNotBlank()) peerAbout = ab
        while (true) {
            val (onl, ls) = VirgoApiClient.getPresence(peerId)
            liveOnline = onl
            if (ls > 0L) liveLastSeen = ls
            kotlinx.coroutines.delay(10_000L)
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri -> onSendMediaUri(uri) }
    }
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.size == 1) {
            val uri = uris[0]
            val mime = context.contentResolver.getType(uri) ?: ""
            if (mime.startsWith("image/") && !mime.contains("gif")) {
                pendingEditPhotoUri = uri
            } else {
                onSendMediaUri(uri)
            }
        } else {
            uris.forEach { uri -> onSendMediaUri(uri) }
        }
    }
    val chatWpPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            saveChatWallpaper(context, peerId, "custom", uri.toString())
            Toast.makeText(context, "Chat wallpaper updated", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(peerId) {
        loadChatWallpaper(context, peerId)
    }
    val viewOncePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendViewOnceUri(uri)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        if (ok && u != null) pendingEditPhotoUri = u
    }
    fun launchCameraCapture() {
        runCatching {
            val f = File(context.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            cameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(context, "Camera unavailable", Toast.LENGTH_SHORT).show()
        }
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCameraCapture()
        else Toast.makeText(context, "Camera permission required", Toast.LENGTH_SHORT).show()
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
    val mySenderId = remember(messages) { messages.firstOrNull { it.direction == "sent" }?.senderId.orEmpty() }
    val peerInitial = peerTitle.firstOrNull()?.uppercaseChar()?.toString() ?: "V"

    VirgoWhatsAppWallpaper(peerId = peerId) {
    Scaffold(
        modifier = if (actionTarget != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(18.dp) else Modifier,
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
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
                        val peerProfile = VirgoApiClient.profileCache[peerId]
                        val peerAvatarUrl = peerProfile?.avatarUrl.orEmpty()
                        val effectiveOnline = liveOnline
                        val effectiveLastSeen = maxOf(liveLastSeen, contact?.lastSeen ?: 0L)
                        val lastSeenText = remember(effectiveLastSeen) {
                            if (effectiveLastSeen <= 0L) "offline"
                            else {
                                val cal = Calendar.getInstance().apply { timeInMillis = effectiveLastSeen }
                                val today = Calendar.getInstance()
                                val sameDay = cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                                    cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
                                if (sameDay) {
                                    "last seen today at " + SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(effectiveLastSeen))
                                } else {
                                    "last seen " + SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(effectiveLastSeen))
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showContactInfo = true }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(VirgoSurfaceElevated)
                                    .border(1.dp, VirgoGold.copy(alpha = 0.4f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (peerAvatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = peerAvatarUrl,
                                        contentDescription = peerTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                                    )
                                } else {
                                    Text(peerInitial, color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                }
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
                                        effectiveOnline -> "online"
                                        else -> lastSeenText
                                    },
                                    color = if (isPeerTyping || effectiveOnline) VirgoOnlineGreen else VirgoMuted,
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
                            Icon(Icons.Default.Call, contentDescription = "Audio Call", tint = VirgoText)
                        }
                        IconButton(onClick = { onStartCall("video") }) {
                            Icon(Icons.Default.Videocam, contentDescription = "Video Call", tint = VirgoText)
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
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                DropdownMenuItem(
                                    text = { Text("Starred Messages", color = VirgoText) },
                                    leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, tint = VirgoGold) },
                                    onClick = {
                                        showMoreMenu = false
                                        showStarredInChat = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Chat Theme & Wallpaper", color = VirgoText) },
                                    leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = VirgoGold) },
                                    onClick = {
                                        showMoreMenu = false
                                        showWallpaperDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Schedule Message", color = VirgoText) },
                                    leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, tint = VirgoGold) },
                                    onClick = {
                                        showMoreMenu = false
                                        if (inputText.isBlank()) {
                                            Toast.makeText(context, "Type a message first, then schedule it", Toast.LENGTH_SHORT).show()
                                        } else {
                                            showScheduleDialog = true
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (contact?.isBlocked == true) "Unblock Contact" else "Block Contact",
                                            color = if (contact?.isBlocked == true) VirgoGold else VirgoDangerRed
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Block,
                                            contentDescription = null,
                                            tint = if (contact?.isBlocked == true) VirgoGold else VirgoDangerRed
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onToggleBlock(!(contact?.isBlocked == true))
                                    }
                                )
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
                val pinnedId = contact?.pinnedMessageId.orEmpty()
                val pinnedText = contact?.pinnedMessageText.orEmpty()
                if (pinnedId.isNotBlank() && pinnedText.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(VirgoSurfaceElevated)
                            .clickable {
                                val targetIdx = visibleMessages.indexOfFirst { it.id == pinnedId }
                                if (targetIdx >= 0) {
                                    scope.launch {
                                        listState.animateScrollToItem(targetIdx)
                                        highlightedMsgId = pinnedId
                                        kotlinx.coroutines.delay(1600L)
                                        if (highlightedMsgId == pinnedId) highlightedMsgId = null
                                    }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PushPin, contentDescription = "Pinned", tint = VirgoGold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = pinnedText,
                            color = VirgoText,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onPinMessage("", "") }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Unpin", tint = VirgoMuted, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
    ) { padding ->
        val showScrollToBottom by remember {
            derivedStateOf { listState.canScrollForward }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
        val inviteUrl = pendingChatWatchInviteUrl
        if (inviteUrl != null) {
            Surface(
                color = VirgoSurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.8.dp, VirgoGold.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "$peerTitle wants to Watch Together",
                        color = VirgoText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        pendingChatWatchInviteUrl = null
                        VirgoWebSocketManager.sendChatWatchSignal(peerId, "decline", inviteUrl, 0L)
                    }) {
                        Text("Decline", color = VirgoMuted, fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            pendingChatWatchInviteUrl = null
                            chatWatchUrl = inviteUrl
                            chatWatchPlaying = true
                            chatWatchSeekMs = 0L
                            chatWatchSeekVer++
                            VirgoWebSocketManager.sendChatWatchSignal(peerId, "accept", inviteUrl, 0L)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("Accept", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        val activeChatWatch = chatWatchUrl
        if (activeChatWatch != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (chatWatchExpanded) 380.dp else 220.dp)
            ) {
                WatchTogetherStage(
                    modifier = Modifier.fillMaxSize(),
                    url = activeChatWatch,
                    isPlaying = chatWatchPlaying,
                    seekTargetMs = chatWatchSeekMs,
                    seekVersion = chatWatchSeekVer,
                    isFullscreen = chatWatchExpanded,
                    isLandscape = false,
                    controlsBottomPadding = 8.dp,
                    onSwapPosition = {},
                    onToggleFullscreen = { chatWatchExpanded = !chatWatchExpanded },
                    onTogglePlay = { posMs ->
                        val next = !chatWatchPlaying
                        chatWatchPlaying = next
                        VirgoWebSocketManager.sendChatWatchSignal(
                            peerId, if (next) "play" else "pause", activeChatWatch, posMs
                        )
                    },
                    onSeek = { posMs ->
                        chatWatchSeekMs = posMs
                        chatWatchSeekVer++
                        VirgoWebSocketManager.sendChatWatchSignal(peerId, "seek", activeChatWatch, posMs)
                    },
                    onClose = {
                        chatWatchUrl = null
                        chatWatchPlaying = false
                        chatWatchExpanded = false
                        VirgoWebSocketManager.sendChatWatchSignal(peerId, "stop", "", 0L)
                    }
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
        val wp = wallpaperPath
        if (!wp.isNullOrBlank() && File(wp).exists()) {
            AsyncImage(
                model = File(wp),
                contentDescription = "Chat Wallpaper",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            val unreadStartIdx = if (initialUnreadCount in 1..visibleMessages.size) {
                visibleMessages.size - initialUnreadCount
            } else -1
            items(visibleMessages.size, key = { visibleMessages[it].id }) { idx ->
                val msg = visibleMessages[idx]
                val prev = if (idx > 0) visibleMessages[idx - 1] else null
                val next = if (idx + 1 < visibleMessages.size) visibleMessages[idx + 1] else null
                val showDateDivider = prev == null || !isSameDay(prev.timestamp, msg.timestamp)
                val showUnreadDivider = idx == unreadStartIdx
                val isGroupStart = prev == null || showDateDivider || showUnreadDivider ||
                    prev.direction != msg.direction || prev.senderId != msg.senderId ||
                    kotlin.math.abs(msg.timestamp - prev.timestamp) > 120_000L
                val nextHasDateDivider = next != null && !isSameDay(msg.timestamp, next.timestamp)
                val nextHasUnreadDivider = next != null && (idx + 1) == unreadStartIdx
                val isGroupEnd = next == null || nextHasDateDivider || nextHasUnreadDivider ||
                    next.direction != msg.direction || next.senderId != msg.senderId ||
                    kotlin.math.abs(next.timestamp - msg.timestamp) > 120_000L

                if (isGroupStart && idx > 0 && !showDateDivider && !showUnreadDivider) {
                    Spacer(Modifier.height(6.dp))
                }
                if (showDateDivider) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = VirgoSurfaceElevated.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.border(0.6.dp, VirgoBorder, RoundedCornerShape(14.dp))
                        ) {
                            Text(
                                text = formatDateDivider(msg.timestamp),
                                color = VirgoMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                if (showUnreadDivider) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = VirgoGold.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.border(0.7.dp, VirgoGold.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        ) {
                            Text(
                                text = if (initialUnreadCount == 1) "1 Unread Message" else "$initialUnreadCount Unread Messages",
                                color = VirgoGold,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                MessageBubble(
                    msg = msg,
                    peerTitle = peerTitle,
                    mySenderId = mySenderId,
                    isHighlighted = highlightedMsgId == msg.id,
                    isGroupStart = isGroupStart,
                    isGroupEnd = isGroupEnd,
                    onReplyQuoteClick = {
                        val targetIdx = visibleMessages.indexOfFirst { m ->
                            (msg.replyToId.isNotBlank() && m.id == msg.replyToId) ||
                                (msg.replyToText.isNotBlank() && m.content == msg.replyToText)
                        }
                        if (targetIdx >= 0) {
                            val targetId = visibleMessages[targetIdx].id
                            scope.launch {
                                listState.animateScrollToItem(targetIdx)
                                highlightedMsgId = targetId
                                kotlinx.coroutines.delay(1600L)
                                if (highlightedMsgId == targetId) highlightedMsgId = null
                            }
                        }
                    },
                    onImageClick = {
                        lightboxUrl = msg.content
                        lightboxName = msg.fileName ?: "photo_${msg.id}.jpg"
                        lightboxCanSave = true
                    },
                    onVideoClick = {
                        videoPlaybackUrl = msg.content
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
                    onSwipeInfo = { if (!msg.isDeleted) infoTarget = msg },
                    onLongPress = {
                        keyboardController?.hide()
                        actionTarget = msg
                    }
                )
                if (!msg.isDeleted && msg.mediaType == null) {
                    val foundUrl = chatUrlRegex.find(msg.content)?.value
                    if (foundUrl != null) {
                        val isSentMsg = msg.direction == "sent"
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                            horizontalArrangement = if (isSentMsg) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                color = VirgoGold.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .border(0.6.dp, VirgoGold.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        VirgoWebSocketManager.sendChatWatchSignal(peerId, "invite", foundUrl, 0L)
                                        Toast.makeText(context, "Sent Watch Together invite to $peerTitle", Toast.LENGTH_SHORT).show()
                                    }
                            ) {
                                Text(
                                    "▶ Watch Together",
                                    color = VirgoGold,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (isPeerTyping) {
                item(key = "typing_indicator") {
                    Spacer(Modifier.height(6.dp))
                    TypingIndicatorBubble()
                }
            }
        }
        if (showScrollToBottom) {
            SmallFloatingActionButton(
                onClick = {
                    if (visibleMessages.isNotEmpty()) {
                        scope.launch { listState.animateScrollToItem(visibleMessages.size - 1) }
                    }
                },
                containerColor = VirgoSurface,
                contentColor = VirgoMuted,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 12.dp)
                    .border(0.6.dp, VirgoBorder, CircleShape)
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Scroll to bottom")
            }
        }
        }
        val density = LocalDensity.current
        val isImeVisible = WindowInsets.ime.getBottom(density) > 0
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(VirgoSurface)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
        ) {
            if (contact?.isBlocked == true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleBlock(false) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Block, contentDescription = null, tint = VirgoDangerRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("You blocked this contact. Tap to unblock.", color = VirgoMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            } else {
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
                            val replyAuthor = if (rep.direction == "sent") "You" else peerTitle
                            Text("Replying to $replyAuthor", color = VirgoGold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Text(rep.content.take(70), color = VirgoMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { replyTarget = null }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel Reply", tint = VirgoMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (showEmojiPicker) {
                    BackHandler { showEmojiPicker = false }
                    var emojiSearch by remember { mutableStateOf("") }
                    val filteredEmojis = remember(emojiSearch) {
                        if (emojiSearch.isBlank()) emptyList() else EmojiPack.search(emojiSearch)
                    }
                    Surface(
                        color = VirgoSurface,
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isImeVisible) Modifier.wrapContentHeight() else Modifier.height(275.dp))
                            .border(0.8.dp, VirgoGlassHighlight, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    ) {
                        Column(
                            modifier = if (isImeVisible) Modifier.fillMaxWidth() else Modifier.fillMaxSize()
                        ) {
                            TextField(
                                value = emojiSearch,
                                onValueChange = { emojiSearch = it },
                                placeholder = { Text("Search emojis...", color = VirgoMuted, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = VirgoMuted, modifier = Modifier.size(18.dp)) },
                                trailingIcon = {
                                    if (emojiSearch.isNotEmpty()) {
                                        IconButton(onClick = { emojiSearch = "" }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = VirgoMuted, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(18.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = if (virgoIsLightActive) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.08f),
                                    unfocusedContainerColor = if (virgoIsLightActive) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.08f),
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = VirgoText,
                                    unfocusedTextColor = VirgoText
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                            if (isImeVisible) {
                                val rowEmojis = if (emojiSearch.isNotBlank()) filteredEmojis else listOf("👍", "❤️", "😂", "🥰", "😮", "😢", "🙏", "🔥", "🎉", "😍", "😭", "😎")
                                if (rowEmojis.isEmpty()) {
                                    Text(
                                        "No matching emojis",
                                        color = VirgoMuted,
                                        fontSize = 12.5.sp,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                } else {
                                    LazyRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(rowEmojis) { em ->
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        inputText += em
                                                        onTyping()
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(text = em, fontSize = 23.sp)
                                            }
                                        }
                                    }
                                }
                            } else if (emojiSearch.isNotBlank()) {
                                if (filteredEmojis.isEmpty()) {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("No matching emojis", color = VirgoMuted, fontSize = 13.sp)
                                    }
                                } else {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(8),
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        items(filteredEmojis) { em ->
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        inputText += em
                                                        onTyping()
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(text = em, fontSize = 23.sp)
                                            }
                                        }
                                    }
                                }
                            } else {
                                AndroidView(
                                    factory = { ctx ->
                                        EmojiPickerView(ctx).apply {
                                            emojiGridColumns = 8
                                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                            setOnEmojiPickedListener { item ->
                                                inputText += item.emoji
                                                onTyping()
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Surface(
                        color = VirgoSurface,
                        shape = RoundedCornerShape(24.dp),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .border(0.8.dp, VirgoGlassHighlight, RoundedCornerShape(24.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (showEmojiPicker) {
                                        showEmojiPicker = false
                                        inputFocusRequester.requestFocus()
                                        keyboardController?.show()
                                    } else {
                                        keyboardController?.hide()
                                        showEmojiPicker = true
                                    }
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (showEmojiPicker) Icons.Default.Close else Icons.Default.EmojiEmotions,
                                    contentDescription = "Emojis",
                                    tint = if (showEmojiPicker) VirgoGold else VirgoMuted
                                )
                            }
                            if (isRecording) {
                                val recTrans = rememberInfiniteTransition(label = "recBar")
                                val pulseAlpha by recTrans.animateFloat(
                                    initialValue = 0.35f,
                                    targetValue = 1f,
                                    animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
                                    label = "recDot"
                                )
                                val barScale by recTrans.animateFloat(
                                    initialValue = 0.45f,
                                    targetValue = 1.15f,
                                    animationSpec = infiniteRepeatable(tween(320), RepeatMode.Reverse),
                                    label = "recWave"
                                )
                                val mins = recordingSeconds / 60
                                val secs = recordingSeconds % 60
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(VirgoDangerRed.copy(alpha = pulseAlpha))
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = String.format(Locale.getDefault(), "%d:%02d", mins, secs),
                                        color = VirgoText,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val bars = remember { listOf(8, 14, 10, 18, 12, 16, 9, 15, 11, 17, 10, 13) }
                                        bars.forEachIndexed { idx, bh ->
                                            val h = if (idx % 2 == 0) (bh * barScale).coerceIn(5f, 19f)
                                            else (bh * (1.6f - barScale)).coerceIn(5f, 19f)
                                            Box(
                                                modifier = Modifier
                                                    .width(2.5.dp)
                                                    .height(h.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(VirgoGold)
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            runCatching {
                                                recorder?.stop()
                                                recorder?.release()
                                            }
                                            recorder = null
                                            isRecording = false
                                            recFile?.delete()
                                            recFile = null
                                            Toast.makeText(context, "Recording discarded", Toast.LENGTH_SHORT).show()
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text("Cancel", color = VirgoDangerRed, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            } else {
                                TextField(
                                    value = inputText,
                                    onValueChange = {
                                        inputText = it
                                        if (it.isNotEmpty()) onTyping()
                                    },
                                    placeholder = {
                                        Text("Message", color = VirgoMuted, fontSize = 15.sp)
                                    },
                                    maxLines = 4,
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                        focusedTextColor = VirgoText,
                                        unfocusedTextColor = VirgoText
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(inputFocusRequester)
                                        .onFocusChanged { if (it.isFocused) showEmojiPicker = false }
                                )
                            }
                            IconButton(
                                onClick = { runLibraInChat("Summarize the recent messages in this chat.", recentChatContext(15), "summarize") },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = "Ask Libra AI", tint = VirgoGold, modifier = Modifier.size(19.dp))
                            }
                            IconButton(
                                onClick = { showAttachMenu = !showAttachMenu },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.AttachFile, contentDescription = "Attach", tint = VirgoMuted)
                            }
                            IconButton(
                                onClick = {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                        launchCameraCapture()
                                    } else {
                                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = "Camera", tint = VirgoMuted)
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    if (inputText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(VirgoGoldDim)
                                .combinedClickable(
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
                                            } else if (txt.startsWith("@libra", ignoreCase = true)) {
                                                val q = txt.substring(6).trim().ifBlank { "Help me with this conversation" }
                                                runLibraInChat(q, recentChatContext(12), "ask")
                                            } else {
                                                onSendText(txt, repMsg)
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        if (inputText.isNotBlank() && editTarget == null) {
                                            showScheduleDialog = true
                                        }
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send (Long press to schedule)",
                                tint = if (virgoIsLightActive) Color.White else Color(0xFF0B141A),
                                modifier = Modifier.size(20.dp)
                            )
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
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }.onFailure {
                                        Toast.makeText(context, "Mic error: ${it.message}", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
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
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(if (isRecording) VirgoDangerRed else VirgoGoldDim)
                        ) {
                            Icon(
                                imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = "Voice Note",
                                tint = if (isRecording || virgoIsLightActive) Color.White else Color(0xFF0B141A)
                            )
                        }
                    }
                }
            }
            }
        }
        }
    }

    if (showAttachMenu) {
        Dialog(onDismissRequest = { showAttachMenu = false }) {
            Surface(
                color = VirgoSurface,
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.8.dp, VirgoBorder, RoundedCornerShape(22.dp))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        AttachGridItem("Document", Icons.AutoMirrored.Filled.InsertDriveFile, Color(0xFF7F66FF)) {
                            showAttachMenu = false
                            filePicker.launch(arrayOf("*/*"))
                        }
                        AttachGridItem("Camera", Icons.Default.CameraAlt, Color(0xFFFF2E74)) {
                            showAttachMenu = false
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                launchCameraCapture()
                            } else {
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                        AttachGridItem("Gallery", Icons.Default.PhotoLibrary, Color(0xFFC861F9)) {
                            showAttachMenu = false
                            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                        }
                        AttachGridItem("Audio", Icons.Default.Headphones, Color(0xFFFA6533)) {
                            showAttachMenu = false
                            filePicker.launch(arrayOf("audio/*"))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        AttachGridItem("Location", Icons.Default.LocationOn, Color(0xFF1FA855)) {
                            showAttachMenu = false
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                                shareCurrentLocation(context, onSendLocation)
                            } else {
                                locPermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                            }
                        }
                        AttachGridItem("Poll", Icons.Default.Poll, Color(0xFF009DE2)) {
                            showAttachMenu = false
                            showPollDialog = true
                        }
                        AttachGridItem("View Once", Icons.Default.Visibility, Color(0xFFF59E0B)) {
                            showAttachMenu = false
                            viewOncePicker.launch("image/*")
                        }
                        AttachGridItem("Contact", Icons.Default.Person, Color(0xFF14B8A6)) {
                            showAttachMenu = false
                            showContactShareDialog = true
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Box(modifier = Modifier.padding(start = 10.dp)) {
                            AttachGridItem("GIF", Icons.Default.GifBox, Color(0xFFEC4899)) {
                                showAttachMenu = false
                                showGifPicker = true
                            }
                        }
                    }
                }
            }
        }
    }

    pendingEditPhotoUri?.let { editUri ->
        PhotoEditorDialog(
            imageUri = editUri,
            onDismiss = { pendingEditPhotoUri = null },
            onSend = { editedUri ->
                pendingEditPhotoUri = null
                onSendMediaUri(editedUri)
            }
        )
    }

    if (showGifPicker) {
        GifPickerSheet(
            onDismiss = { showGifPicker = false },
            onSelectGif = { gifUri ->
                showGifPicker = false
                onSendMediaUri(gifUri)
            }
        )
    }

    if (showStarredInChat) {
        val chatStarred = remember(messages) { messages.filter { it.isStarred && !it.isDeleted } }
        AlertDialog(
            onDismissRequest = { showStarredInChat = false },
            containerColor = VirgoSurfaceElevated,
            title = { Text("Starred Messages (${chatStarred.size})", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                if (chatStarred.isEmpty()) {
                    Text("No starred messages in this chat yet.", color = VirgoMuted, fontSize = 13.sp)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        chatStarred.take(12).forEach { sm ->
                            val preview = when (sm.mediaType) {
                                "image" -> "📷 Photo"
                                "video" -> "🎥 Video"
                                "audio" -> "🎵 Voice Note"
                                "file" -> "📄 ${sm.fileName ?: "Document"}"
                                else -> sm.content.take(90)
                            }
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showStarredInChat = false
                                        val idx = visibleMessages.indexOfFirst { it.id == sm.id }
                                        if (idx >= 0) {
                                            scope.launch {
                                                listState.animateScrollToItem(idx)
                                                highlightedMsgId = sm.id
                                            }
                                        }
                                    }
                            ) {
                                Text(
                                    preview,
                                    color = VirgoText,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStarredInChat = false }) { Text("Close", color = VirgoMuted) }
            }
        )
    }

    if (showWallpaperDialog) {
        AlertDialog(
            onDismissRequest = { showWallpaperDialog = false },
            containerColor = VirgoSurfaceElevated,
            title = { Text("Chat Theme & Wallpaper", color = VirgoText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Chat Theme Preset", color = VirgoMuted, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("doodle" to "Virgo", "ocean" to "Ocean", "emerald" to "Emerald", "sand" to "Sand").forEach { (wKey, wLabel) ->
                            val selected = virgoWallpaperMode == wKey
                            Surface(
                                color = if (selected) VirgoGold else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.dp, if (selected) VirgoGold else VirgoBorder, RoundedCornerShape(12.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        virgoWallpaperMode = wKey
                                        saveChatWallpaper(context, peerId, wKey, "")
                                        wallpaperPrefs.edit().remove("wp_$peerId").apply()
                                        wallpaperPath = null
                                        Toast.makeText(context, "Theme: $wLabel", Toast.LENGTH_SHORT).show()
                                    }
                            ) {
                                Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = wLabel,
                                        color = if (selected) Color.White else VirgoMuted,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                    Button(
                        onClick = {
                            showWallpaperDialog = false
                            wallpaperPicker.launch("image/*")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pick Photo from Gallery")
                    }
                    if (!wallpaperPath.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = {
                                wallpaperPrefs.edit().remove("wp_$peerId").apply()
                                wallpaperPath = null
                                showWallpaperDialog = false
                                Toast.makeText(context, "Wallpaper reset", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Reset to Default", color = VirgoDangerRed)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWallpaperDialog = false }) { Text("Close", color = VirgoMuted) }
            }
        )
    }

    if (showScheduleDialog) {
        AlertDialog(
            onDismissRequest = { showScheduleDialog = false },
            containerColor = VirgoSurfaceElevated,
            title = { Text("Schedule Message", color = VirgoText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "\"${inputText.trim().take(80)}\"",
                        color = VirgoGold,
                        fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("5m" to 5L, "30m" to 30L, "1h" to 60L, "3h" to 180L).forEach { (label, mins) ->
                            OutlinedButton(
                                onClick = {
                                    val txt = inputText.trim()
                                    if (txt.isNotBlank()) {
                                        val sendAt = System.currentTimeMillis() + mins * 60_000L
                                        scope.launch {
                                            db.scheduledMessageDao().insert(
                                                com.virgo.chat.data.local.ScheduledMessageEntity(
                                                    id = "sched_${System.currentTimeMillis()}",
                                                    chatWith = peerId,
                                                    content = txt,
                                                    sendAt = sendAt
                                                )
                                            )
                                        }
                                        inputText = ""
                                        showScheduleDialog = false
                                        Toast.makeText(context, "Scheduled for $label from now", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                            ) {
                                Text(label, fontSize = 12.sp, color = VirgoText)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = scheduleCustomMinutes,
                        onValueChange = { if (it.all { ch -> ch.isDigit() }) scheduleCustomMinutes = it },
                        label = { Text("Or custom delay (minutes)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val mins = scheduleCustomMinutes.toLongOrNull()?.coerceAtLeast(1L) ?: 10L
                    val txt = inputText.trim()
                    if (txt.isNotBlank()) {
                        scope.launch {
                            db.scheduledMessageDao().insert(
                                com.virgo.chat.data.local.ScheduledMessageEntity(
                                    id = "sched_${System.currentTimeMillis()}",
                                    chatWith = peerId,
                                    content = txt,
                                    sendAt = System.currentTimeMillis() + mins * 60_000L
                                )
                            )
                        }
                        inputText = ""
                        showScheduleDialog = false
                        Toast.makeText(context, "Scheduled for $mins min from now", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("Schedule", color = VirgoGold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showScheduleDialog = false }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }

    if (showContactInfo) {
        val sharedPhotos = remember(messages) { messages.filter { it.mediaType == "image" && !it.isDeleted } }
        val starredCount = remember(messages) { messages.count { it.isStarred && !it.isDeleted } }
        Dialog(
            onDismissRequest = { showContactInfo = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            VirgoGlassBackdrop {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(VirgoSurface)
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showContactInfo = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = VirgoText)
                        }
                        Text(if (peerId.startsWith("group:")) "Group info" else "Contact info", color = VirgoText, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(92.dp)
                                        .clip(CircleShape)
                                        .background(if (virgoIsLightActive) Color(0xFFD9FDD3) else Color(0xFF2A3942)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(peerInitial, color = VirgoGold, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(peerTitle, color = VirgoText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(peerId, color = VirgoMuted, fontSize = 14.sp)
                                Spacer(Modifier.height(14.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    OutlinedButton(onClick = { showContactInfo = false; onStartCall("audio") }) {
                                        Icon(Icons.Default.Call, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Audio", color = VirgoText)
                                    }
                                    OutlinedButton(onClick = { showContactInfo = false; onStartCall("video") }) {
                                        Icon(Icons.Default.Videocam, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Video", color = VirgoText)
                                    }
                                    OutlinedButton(onClick = { showContactInfo = false; searchActive = true }) {
                                        Icon(Icons.Default.Search, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Search", color = VirgoText)
                                    }
                                }
                            }
                        }
                        item {
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("About", color = VirgoMuted, fontSize = 12.sp)
                                    Spacer(Modifier.height(4.dp))
                                    Text(peerAbout, color = VirgoText, fontSize = 15.sp)
                                }
                            }
                        }
                        item {
                            val sharedDocs = remember(messages) {
                                messages.filter { (it.mediaType == "file" || it.mediaType == "audio") && !it.isDeleted }
                            }
                            val urlRegex = remember { Regex("""https?://\S+""") }
                            val sharedLinks = remember(messages) {
                                messages.filter { it.mediaType == null && !it.isDeleted && urlRegex.containsMatchIn(it.content) }
                            }
                            var infoMediaTab by remember { mutableIntStateOf(0) }
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(
                                            "Media (${sharedPhotos.size})",
                                            "Docs (${sharedDocs.size})",
                                            "Links (${sharedLinks.size})"
                                        ).forEachIndexed { idx, label ->
                                            FilterChip(
                                                selected = infoMediaTab == idx,
                                                onClick = { infoMediaTab = idx },
                                                label = { Text(label, fontSize = 12.sp) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = VirgoGold.copy(alpha = 0.22f),
                                                    selectedLabelColor = VirgoGold
                                                )
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    when (infoMediaTab) {
                                        0 -> if (sharedPhotos.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(sharedPhotos, key = { it.id }) { p ->
                                                    AsyncImage(
                                                        model = MediaCacheHelper.resolveSource(p.localPath, p.content),
                                                        contentDescription = "Shared photo",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .size(76.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .clickable {
                                                                showContactInfo = false
                                                                lightboxUrl = p.content
                                                                lightboxName = p.fileName ?: "photo.jpg"
                                                                lightboxCanSave = true
                                                            }
                                                    )
                                                }
                                            }
                                        } else {
                                            Text("No shared media yet", color = VirgoMuted, fontSize = 13.sp)
                                        }
                                        1 -> if (sharedDocs.isNotEmpty()) {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                sharedDocs.take(8).forEach { d ->
                                                    val docName = d.fileName?.takeIf { it.isNotBlank() } ?: "Document"
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(VirgoSurfaceElevated)
                                                            .clickable {
                                                                runCatching {
                                                                    val url = if (d.content.startsWith("/")) "${com.virgo.chat.data.network.VirgoApiClient.BASE_URL}${d.content}" else d.content
                                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                                }
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            if (d.mediaType == "audio") "🎵 $docName" else "📄 $docName",
                                                            color = VirgoText,
                                                            fontSize = 13.sp,
                                                            modifier = Modifier.weight(1f),
                                                            maxLines = 1
                                                        )
                                                        if (d.fileSize > 0L) {
                                                            Text(
                                                                "${(d.fileSize / 1024).coerceAtLeast(1)} KB",
                                                                color = VirgoMuted,
                                                                fontSize = 11.sp
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            Text("No shared documents yet", color = VirgoMuted, fontSize = 13.sp)
                                        }
                                        else -> if (sharedLinks.isNotEmpty()) {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                sharedLinks.take(8).forEach { l ->
                                                    val link = urlRegex.find(l.content)?.value ?: l.content
                                                    Text(
                                                        link,
                                                        color = VirgoGold,
                                                        fontSize = 13.sp,
                                                        maxLines = 1,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(VirgoSurfaceElevated)
                                                            .clickable {
                                                                runCatching {
                                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                                                                }
                                                            }
                                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                                    )
                                                }
                                            }
                                        } else {
                                            Text("No shared links yet", color = VirgoMuted, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Star, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Text("Starred messages", color = VirgoText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                        Text("$starredCount", color = VirgoMuted, fontSize = 14.sp)
                                    }
                                    HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val nextMs = when (contact?.disappearMs ?: 0L) {
                                                    0L -> 86_400_000L
                                                    86_400_000L -> 604_800_000L
                                                    604_800_000L -> 7_776_000_000L
                                                    else -> 0L
                                                }
                                                onSetDisappearMs(nextMs)
                                            }
                                    ) {
                                        Icon(Icons.Default.Timer, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Text("Disappearing messages", color = VirgoText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                        Text(
                                            text = when (contact?.disappearMs ?: 0L) {
                                                86_400_000L -> "24h"
                                                604_800_000L -> "7d"
                                                7_776_000_000L -> "90d"
                                                else -> "Off"
                                            },
                                            color = VirgoGold,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            val currentChatWp = virgoChatWallpapers[peerId]?.first ?: "default"
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Chat Theme & Wallpaper", color = VirgoText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(
                                            "default" to "Default",
                                            "doodle" to "Glass",
                                            "ocean" to "Ocean",
                                            "emerald" to "Emerald",
                                            "sand" to "Sand"
                                        ).forEach { (wKey, wLabel) ->
                                            val sel = currentChatWp == wKey
                                            Surface(
                                                color = if (sel) VirgoGold else Color.Transparent,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .border(0.8.dp, if (sel) VirgoGold else VirgoBorder, RoundedCornerShape(12.dp))
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable { saveChatWallpaper(context, peerId, wKey) }
                                            ) {
                                                Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = wLabel,
                                                        color = if (sel) Color.White else VirgoMuted,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { chatWpPicker.launch(arrayOf("image/*")) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            if (currentChatWp == "custom") "Custom Photo Active ✓ (Change)" else "Choose Custom Photo for This Chat",
                                            color = VirgoGold,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                        if (peerId.startsWith("group:")) {
                            item {
                                var showAddMemberDialog by remember { mutableStateOf(false) }
                                var newMemberInput by remember { mutableStateOf("") }
                                var groupBusy by remember { mutableStateOf(false) }
                                Surface(
                                    color = VirgoSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Group Management", color = VirgoText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            OutlinedButton(
                                                onClick = { showAddMemberDialog = true },
                                                enabled = !groupBusy,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Add Member", color = VirgoGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val myUid = context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE).getString("userId", "") ?: ""
                                                    if (myUid.isNotBlank()) {
                                                        groupBusy = true
                                                        scope.launch {
                                                            val res = VirgoApiClient.leaveGroup(peerId, myUid)
                                                            groupBusy = false
                                                            res.onSuccess {
                                                                Toast.makeText(context, "Left group", Toast.LENGTH_SHORT).show()
                                                                showContactInfo = false
                                                                onBack()
                                                            }.onFailure { err ->
                                                                Toast.makeText(context, err.message ?: "Failed to leave group", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    }
                                                },
                                                enabled = !groupBusy,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Leave Group", color = Color(0xFFEF4444), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                                if (showAddMemberDialog) {
                                    AlertDialog(
                                        containerColor = VirgoSurface,
                                        onDismissRequest = { if (!groupBusy) showAddMemberDialog = false },
                                        title = { Text("Add Group Member", color = VirgoGold, fontWeight = FontWeight.Bold) },
                                        text = {
                                            OutlinedTextField(
                                                value = newMemberInput,
                                                onValueChange = { newMemberInput = it },
                                                label = { Text("User ID / Phone") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        },
                                        confirmButton = {
                                            Button(
                                                onClick = {
                                                    val target = newMemberInput.trim().lowercase()
                                                    if (target.isNotBlank()) {
                                                        groupBusy = true
                                                        scope.launch {
                                                            val res = VirgoApiClient.addGroupMember(peerId, target)
                                                            groupBusy = false
                                                            res.onSuccess {
                                                                Toast.makeText(context, "Added $target", Toast.LENGTH_SHORT).show()
                                                                newMemberInput = ""
                                                                showAddMemberDialog = false
                                                            }.onFailure { err ->
                                                                Toast.makeText(context, err.message ?: "Failed to add member", Toast.LENGTH_SHORT).show()
                                                            }
                                                        }
                                                    }
                                                },
                                                enabled = !groupBusy && newMemberInput.isNotBlank(),
                                                colors = ButtonDefaults.buttonColors(containerColor = VirgoGold)
                                            ) {
                                                Text("Add", color = Color.Black, fontWeight = FontWeight.Bold)
                                            }
                                        },
                                        dismissButton = {
                                            TextButton(onClick = { showAddMemberDialog = false }, enabled = !groupBusy) {
                                                Text("Cancel", color = VirgoMuted)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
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
        val clipboard = LocalClipboardManager.current
        val isSentAct = act.direction == "sent"
        var customReactionMode by remember(act.id) { mutableStateOf(false) }
        var customReactionInput by remember(act.id) { mutableStateOf("") }
        val reactionFocusRequester = remember { FocusRequester() }
        BackHandler { actionTarget = null }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (virgoIsLightActive) Color(0xFF0F172A).copy(alpha = 0.18f) else Color(0xFF03050C).copy(alpha = 0.40f))
                .systemBarsPadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { actionTarget = null }
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isSentAct) Alignment.End else Alignment.Start
                ) {
                    // Floating Glass Emoji Reaction Pill (WhatsApp iOS style)
                    Surface(
                        color = VirgoSurface,
                        shape = RoundedCornerShape(28.dp),
                        shadowElevation = 10.dp,
                        modifier = Modifier.border(1.dp, VirgoGlassHighlight, RoundedCornerShape(28.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf("👍", "❤️", "🥰", "😂", "😮", "😢").forEach { emoji ->
                                Text(
                                    text = emoji,
                                    fontSize = 23.sp,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            actionTarget = null
                                            onSendReaction(act.id, emoji)
                                        }
                                        .padding(4.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(if (virgoIsLightActive) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.14f))
                                    .clickable { customReactionMode = !customReactionMode },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "More emojis",
                                    tint = VirgoText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    if (customReactionMode) {
                        Spacer(Modifier.height(8.dp))
                        var reactSearch by remember(act.id) { mutableStateOf("") }
                        val filteredReact = remember(reactSearch) {
                            if (reactSearch.isBlank()) emptyList() else EmojiPack.search(reactSearch)
                        }
                        Surface(
                            color = VirgoSurface,
                            shape = RoundedCornerShape(22.dp),
                            shadowElevation = 0.dp,
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .height(280.dp)
                                .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(22.dp))
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                TextField(
                                    value = reactSearch,
                                    onValueChange = { reactSearch = it },
                                    placeholder = { Text("Search emojis...", color = VirgoMuted, fontSize = 13.sp) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = VirgoMuted, modifier = Modifier.size(18.dp)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = if (virgoIsLightActive) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.08f),
                                        unfocusedContainerColor = if (virgoIsLightActive) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.08f),
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                        focusedTextColor = VirgoText,
                                        unfocusedTextColor = VirgoText
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                                if (reactSearch.isNotBlank()) {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(8),
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        items(filteredReact) { em ->
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        actionTarget = null
                                                        onSendReaction(act.id, em)
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(text = em, fontSize = 22.sp)
                                            }
                                        }
                                    }
                                } else {
                                    AndroidView(
                                        factory = { ctx ->
                                            EmojiPickerView(ctx).apply {
                                                emojiGridColumns = 8
                                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                                setOnEmojiPickedListener { item ->
                                                    actionTarget = null
                                                    onSendReaction(act.id, item.emoji)
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Highlighted Glass Message Preview Bubble
                    Surface(
                        color = if (isSentAct) VirgoSentBubble else VirgoReceivedBubble,
                        shape = RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 18.dp,
                            bottomStart = if (isSentAct) 18.dp else 4.dp,
                            bottomEnd = if (isSentAct) 4.dp else 18.dp
                        ),
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .border(
                                1.dp,
                                VirgoGlassHighlight,
                                RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = if (isSentAct) 18.dp else 4.dp,
                                    bottomEnd = if (isSentAct) 4.dp else 18.dp
                                )
                            )
                    ) {
                        Text(
                            text = if (act.isDeleted) "This message was deleted" else act.content.take(180),
                            color = VirgoText,
                            fontSize = 14.5.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Frosted Glass Context Menu Card (Text Left, Icon Right)
                    if (!customReactionMode) {
                    Surface(
                        color = VirgoSurface,
                        shape = RoundedCornerShape(18.dp),
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .width(235.dp)
                            .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(18.dp))
                    ) {
                        Column {
                            ContextMenuActionRow("Reply", Icons.AutoMirrored.Filled.Reply, VirgoText) {
                                replyTarget = act
                                actionTarget = null
                            }
                            if (!act.isDeleted && (act.mediaType == null || act.mediaType == "image" || act.mediaType == "file" || act.mediaType == "audio")) {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Forward", Icons.AutoMirrored.Filled.Forward, VirgoText) {
                                    forwardTarget = act
                                    actionTarget = null
                                }
                            }
                            if (!act.isDeleted && act.mediaType == "audio") {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Transcribe Voice (Libra)", Icons.Default.AutoAwesome, VirgoGold) {
                                    val audioUrl = act.content
                                    actionTarget = null
                                    libraLoading = true
                                    scope.launch {
                                        val tr = VirgoApiClient.transcribeVoiceNote(audioUrl)
                                        libraLoading = false
                                        tr.onSuccess { text ->
                                            libraResultText = text.ifBlank { "No speech detected" }
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "Transcription failed", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }
                            if (!act.isDeleted && act.mediaType == null) {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Copy", Icons.Default.ContentCopy, VirgoText) {
                                    clipboard.setText(AnnotatedString(act.content))
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                    actionTarget = null
                                }
                            }
                            HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                            ContextMenuActionRow(
                                label = if (act.isStarred) "Unstar" else "Star",
                                icon = Icons.Default.Star,
                                tint = VirgoGold
                            ) {
                                onToggleStar(act)
                                actionTarget = null
                            }
                            if (!act.isDeleted) {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                val isPinned = contact?.pinnedMessageId == act.id
                                ContextMenuActionRow(
                                    label = if (isPinned) "Unpin" else "Pin",
                                    icon = Icons.Default.PushPin,
                                    tint = VirgoGold
                                ) {
                                    val preview = when (act.mediaType) {
                                        "image" -> "📷 Photo"
                                        "video" -> "🎥 Video"
                                        "audio" -> "🎤 Voice Note"
                                        "file" -> "📄 ${act.fileName ?: "File"}"
                                        else -> act.content.take(80)
                                    }
                                    if (isPinned) onPinMessage("", "") else onPinMessage(act.id, preview)
                                    actionTarget = null
                                }
                            }
                            if (!act.isDeleted && act.mediaType == "audio") {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Transcribe Voice (Libra)", Icons.Default.AutoAwesome, VirgoGold) {
                                    val audioUrl = act.content
                                    actionTarget = null
                                    libraLoading = true
                                    scope.launch {
                                        val tr = VirgoApiClient.transcribeVoiceNote(audioUrl)
                                        libraLoading = false
                                        tr.onSuccess { text ->
                                            libraResultText = text.ifBlank { "No speech detected" }
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "Transcription failed", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }
                            if (!act.isDeleted && act.mediaType == null) {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Ask Libra AI", Icons.Default.AutoAwesome, VirgoGold) {
                                    libraAskTarget = act
                                    actionTarget = null
                                }
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Save to Libra Memory", Icons.Default.Bookmark, VirgoGold) {
                                    val factText = act.content
                                    actionTarget = null
                                    scope.launch {
                                        val ok = VirgoApiClient.saveLibraMemory(libraMyUid, factText, "chat")
                                        Toast.makeText(
                                            context,
                                            if (ok) "Saved to Libra Memory ✦" else "Could not save memory",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                            if (isSentAct && !act.isDeleted && act.mediaType == null) {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Edit", Icons.Default.Edit, VirgoText) {
                                    editTarget = act
                                    inputText = act.content
                                    actionTarget = null
                                }
                            }
                            if (isSentAct && !act.isDeleted) {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                ContextMenuActionRow("Delete", Icons.Default.Delete, VirgoDangerRed) {
                                    onDeleteMessage(act.id)
                                    actionTarget = null
                                }
                            }
                        }
                    }
                    }
                }
            }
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

    if (showContactShareDialog) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showContactShareDialog = false },
            title = { Text("Share Contact Card", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                if (allContacts.isEmpty()) {
                    Text("No contacts available", color = VirgoMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(allContacts, key = { it.userId }) { c ->
                            val cName = c.displayName.ifBlank { c.userId }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showContactShareDialog = false
                                        onSendText("📇 Contact: $cName\n📞 ${c.userId}", null)
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(cName, color = VirgoText, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                                    Text(c.userId, color = VirgoMuted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showContactShareDialog = false }) { Text("Cancel", color = VirgoMuted) } }
        )
    }

    var lastInfoMessage by remember { mutableStateOf<MessageEntity?>(null) }
    if (infoTarget != null) lastInfoMessage = infoTarget

    AnimatedVisibility(
        visible = infoTarget != null,
        enter = slideInHorizontally(initialOffsetX = { it }),
        exit = slideOutHorizontally(targetOffsetX = { it })
    ) {
        val info = infoTarget ?: lastInfoMessage
        if (info != null) {
            BackHandler { infoTarget = null }
            val formatInfoTime: (Long) -> String = { ts ->
                val cal = Calendar.getInstance().apply { timeInMillis = ts }
                val today = Calendar.getInstance()
                val sameDay = cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                    cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
                if (sameDay) {
                    "Today, " + SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(ts))
                } else {
                    SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(ts))
                }
            }
            val isSentMsg = info.direction == "sent"
            val isDelivered = info.status == "delivered" || info.status == "read"
            val isRead = info.status == "read"

            Scaffold(
                containerColor = VirgoBg,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = VirgoSurface),
                        navigationIcon = {
                            IconButton(onClick = { infoTarget = null }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = VirgoText)
                            }
                        },
                        title = {
                            Text("Message info", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        }
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(VirgoBg)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(VirgoSurfaceElevated.copy(alpha = 0.45f))
                            .padding(horizontal = 14.dp, vertical = 18.dp)
                    ) {
                        MessageBubble(
                            msg = info,
                            peerTitle = peerTitle,
                            mySenderId = mySenderId,
                            isHighlighted = false,
                            onReplyQuoteClick = {},
                            onImageClick = {},
                            onVideoClick = {},
                            onViewOnceClick = {},
                            onVotePoll = {},
                            onDownloadClick = {},
                            onSwipeReply = {},
                            onSwipeInfo = {},
                            onLongPress = {}
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Surface(
                        color = VirgoSurface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .border(0.7.dp, VirgoBorder, RoundedCornerShape(16.dp))
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            if (isSentMsg) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "✓✓",
                                        color = if (isRead) VirgoReadBlue else VirgoMuted,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text("Read", color = VirgoText, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Text(
                                        text = when {
                                            isRead && info.readAt > 0L -> formatInfoTime(info.readAt)
                                            isRead -> "Read"
                                            else -> "—"
                                        },
                                        color = if (isRead) VirgoText else VirgoMuted,
                                        fontSize = 13.5.sp
                                    )
                                }
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "✓✓",
                                        color = if (isDelivered) VirgoText else VirgoMuted,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text("Delivered", color = VirgoText, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Text(
                                        text = when {
                                            isDelivered && info.deliveredAt > 0L -> formatInfoTime(info.deliveredAt)
                                            isDelivered -> formatInfoTime(info.timestamp)
                                            else -> "Pending"
                                        },
                                        color = if (isDelivered) VirgoText else VirgoMuted,
                                        fontSize = 13.5.sp
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("From", color = VirgoMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    Text(peerTitle, color = VirgoText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                }
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Received", color = VirgoMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    Text(formatInfoTime(info.timestamp), color = VirgoText, fontSize = 14.sp)
                                }
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "✓✓",
                                        color = VirgoReadBlue,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text("Read", color = VirgoText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                    Text("Read", color = VirgoReadBlue, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            if (info.isEdited) {
                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                                Text(
                                    "Edited",
                                    color = VirgoGold,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val vidUrl = videoPlaybackUrl
    if (vidUrl != null) {
        Dialog(
            onDismissRequest = { videoPlaybackUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setVideoURI(Uri.parse(vidUrl))
                            val mc = MediaController(ctx)
                            mc.setAnchorView(this)
                            setMediaController(mc)
                            setOnPreparedListener { start() }
                        }
                    },
                    modifier = Modifier.fillMaxSize().align(Alignment.Center)
                )
                IconButton(
                    onClick = { videoPlaybackUrl = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close Video", tint = Color.White)
                }
            }
        }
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

    if (libraLoading) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = {},
            title = { Text("✦ Libra AI", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = VirgoGold, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Thinking...", color = VirgoText)
                }
            },
            confirmButton = {}
        )
    }

    libraAskTarget?.let { targetMsg ->
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { libraAskTarget = null },
            title = { Text("✦ Ask Libra AI", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(targetMsg.content.take(120), color = VirgoMuted, fontSize = 12.sp)
                    listOf(
                        "Translate" to "translate",
                        "Explain" to "explain",
                        "Draft Reply" to "draft_reply",
                        "Summarize Recent Chat" to "summarize"
                    ).forEach { (label, action) ->
                        Button(
                            onClick = {
                                val ctx = if (action == "summarize") recentChatContext(15) else targetMsg.content
                                libraAskTarget = null
                                runLibraInChat(label, ctx, action)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = VirgoSurfaceElevated, contentColor = VirgoText)
                        ) {
                            Text(label, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { libraAskTarget = null }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }

    libraResultText?.let { reply ->
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { libraResultText = null },
            title = { Text("✦ Libra AI", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.heightIn(max = 320.dp)) {
                    Text(reply, color = VirgoText, fontSize = 14.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        inputText = reply
                        libraResultText = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = Color.Black)
                ) { Text("Insert Reply") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onSendText(reply, null)
                        libraResultText = null
                    }) { Text("Send", color = VirgoGold) }
                    TextButton(onClick = { libraResultText = null }) { Text("Close", color = VirgoMuted) }
                }
            }
        )
    }

    if (libraPinPrompt) {
        var pinInput by remember { mutableStateOf("") }
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { libraPinPrompt = false },
            title = { Text("Enter Libra AI PIN", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    placeholder = { Text("Libra PIN", color = VirgoMuted) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        libraPrefs.edit().putString("libra_pin", pinInput.trim()).apply()
                        libraPinPrompt = false
                        Toast.makeText(context, "Libra PIN saved — try again", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = Color.Black)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { libraPinPrompt = false }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }
}
