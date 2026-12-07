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
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.platform.LocalClipboardManager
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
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
    var showContactInfo by remember { mutableStateOf(false) }
    var peerAbout by remember { mutableStateOf("Hey there! I am using Virgo ✦") }
    var liveOnline by remember(peerId) { mutableStateOf(contact?.isOnline == true) }
    var liveLastSeen by remember(peerId) { mutableLongStateOf(contact?.lastSeen ?: 0L) }
    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var highlightedMsgId by remember { mutableStateOf<String?>(null) }
    var videoPlaybackUrl by remember { mutableStateOf<String?>(null) }
    var recordingSeconds by remember { mutableIntStateOf(0) }

    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recFile by remember { mutableStateOf<File?>(null) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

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

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendMediaUri(uri)
    }
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onSendMediaUri(uri)
    }
    val viewOncePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onSendViewOnceUri(uri)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        if (ok && u != null) onSendMediaUri(u)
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
    val peerInitial = peerTitle.firstOrNull()?.uppercaseChar()?.toString() ?: "V"

    VirgoWhatsAppWallpaper {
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
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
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

                if (showStickers) {
                    val pages = EmojiPack.pages
                    val pagerState = rememberPagerState(pageCount = { pages.size })
                    var emojiSearch by remember { mutableStateOf("") }
                    val filteredEmojis = remember(emojiSearch) { EmojiPack.search(emojiSearch) }
                    Surface(
                        color = VirgoSurface,
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.8.dp, VirgoGlassHighlight, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    ) {
                        Column {
                            // Search bar at top of Emoji Drawer
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextField(
                                    value = emojiSearch,
                                    onValueChange = { emojiSearch = it },
                                    placeholder = { Text("Search emojis...", color = VirgoMuted, fontSize = 12.5.sp) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = VirgoMuted, modifier = Modifier.size(17.dp)) },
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
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
                                )
                            }

                            if (emojiSearch.isNotBlank()) {
                                val searchPages = remember(filteredEmojis) { filteredEmojis.chunked(24) }
                                val searchPager = rememberPagerState(pageCount = { maxOf(1, searchPages.size) })
                                HorizontalPager(
                                    state = searchPager,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(175.dp)
                                ) { sp ->
                                    val chunk = searchPages.getOrNull(sp).orEmpty()
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        if (chunk.isEmpty()) {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                Text("No matching emojis", color = VirgoMuted, fontSize = 13.sp)
                                            }
                                        } else {
                                            chunk.chunked(8).forEach { rowEmojis ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceEvenly
                                                ) {
                                                    for (i in 0 until 8) {
                                                        val em = rowEmojis.getOrNull(i)
                                                        if (em != null) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(38.dp)
                                                                    .clip(CircleShape)
                                                                    .clickable { inputText += em },
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Text(text = em, fontSize = 23.sp)
                                                            }
                                                        } else {
                                                            Spacer(Modifier.size(38.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                // Pure Left/Right swipe HorizontalPager (24 emojis per page, zero vertical scroll)
                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                ) { page ->
                                    val pageData = pages[page]
                                    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                                        Text(
                                            text = pageData.title.uppercase(),
                                            color = VirgoMuted,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 1.sp,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                        Column(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            pageData.emojis.chunked(8).forEach { rowEmojis ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceEvenly
                                                ) {
                                                    for (i in 0 until 8) {
                                                        val em = rowEmojis.getOrNull(i)
                                                        if (em != null) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(38.dp)
                                                                    .clip(CircleShape)
                                                                    .clickable { inputText += em },
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Text(text = em, fontSize = 23.sp)
                                                            }
                                                        } else {
                                                            Spacer(Modifier.size(38.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)

                                // WhatsApp-style bottom category icon bar + Backspace
                                val activeCatIdx = pages.getOrNull(pagerState.currentPage)?.categoryIndex ?: 0
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        EmojiPack.categories.forEachIndexed { idx, cat ->
                                            val sel = activeCatIdx == idx
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(if (sel) VirgoGold.copy(alpha = 0.22f) else Color.Transparent)
                                                    .clickable {
                                                        val targetPage = EmojiPack.categoryStartPage.getOrElse(idx) { 0 }
                                                        scope.launch { pagerState.animateScrollToPage(targetPage) }
                                                    }
                                                    .padding(horizontal = 7.dp, vertical = 5.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(text = cat.icon, fontSize = 16.sp)
                                            }
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            if (inputText.isNotEmpty()) {
                                                val lastCodePointStart = inputText.offsetByCodePoints(inputText.length, -1)
                                                inputText = inputText.substring(0, lastCodePointStart)
                                            }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                                            contentDescription = "Backspace",
                                            tint = VirgoMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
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
                                onClick = { showStickers = !showStickers },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    Icons.Default.EmojiEmotions,
                                    contentDescription = "Emojis",
                                    tint = if (showStickers) VirgoGold else VirgoMuted
                                )
                            }
                            TextField(
                                value = inputText,
                                onValueChange = {
                                    inputText = it
                                    if (it.isNotEmpty()) onTyping()
                                },
                                placeholder = {
                                    Text(
                                        if (isRecording) "Recording voice note (${recordingSeconds}s)..." else "Message",
                                        color = if (isRecording) VirgoDangerRed else VirgoMuted,
                                        fontSize = 15.sp
                                    )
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
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { showAttachMenu = !showAttachMenu },
                                modifier = Modifier.size(38.dp)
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
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(VirgoGoldDim)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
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
    ) { padding ->
        val showScrollToBottom by remember {
            derivedStateOf { listState.canScrollForward }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            items(visibleMessages.size, key = { visibleMessages[it].id }) { idx ->
                val msg = visibleMessages[idx]
                val showDateDivider = idx == 0 || !isSameDay(visibleMessages[idx - 1].timestamp, msg.timestamp)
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
                MessageBubble(
                    msg = msg,
                    isHighlighted = highlightedMsgId == msg.id,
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
                    onSwipeForward = { if (!msg.isDeleted) forwardTarget = msg },
                    onLongPress = { actionTarget = msg }
                )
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
                            filePicker.launch("*/*")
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
                            filePicker.launch("audio/*")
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
                        Spacer(Modifier.width(56.dp))
                    }
                }
            }
        }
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
                        Text("Contact info", color = VirgoText, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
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
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("Media (${sharedPhotos.size})", color = VirgoMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    if (sharedPhotos.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(sharedPhotos, key = { it.id }) { p ->
                                                AsyncImage(
                                                    model = p.content,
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
                                        Spacer(Modifier.height(4.dp))
                                        Text("No shared media yet", color = VirgoMuted, fontSize = 13.sp)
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
        var showAllEmojis by remember(act.id) { mutableStateOf(false) }
        val allReactionEmojis = EmojiPack.allEmojis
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
                                    .clickable { showAllEmojis = !showAllEmojis },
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

                    if (showAllEmojis) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = VirgoSurface,
                            shape = RoundedCornerShape(22.dp),
                            shadowElevation = 10.dp,
                            modifier = Modifier
                                .fillMaxWidth(0.88f)
                                .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(22.dp))
                        ) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(8),
                                modifier = Modifier
                                    .heightIn(max = 190.dp)
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(allReactionEmojis) { emoji ->
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                actionTarget = null
                                                onSendReaction(act.id, emoji)
                                            }
                                            .padding(4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(text = emoji, fontSize = 22.sp)
                                    }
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
                    Surface(
                        color = VirgoSurface,
                        shape = RoundedCornerShape(18.dp),
                        shadowElevation = 10.dp,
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
    }
}

private fun isSameDay(ts1: Long, ts2: Long): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = ts1 }
    val c2 = Calendar.getInstance().apply { timeInMillis = ts2 }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

private fun formatDateDivider(ts: Long): String {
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
private fun ContextMenuActionRow(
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
    isHighlighted: Boolean = false,
    onReplyQuoteClick: () -> Unit = {},
    onImageClick: () -> Unit,
    onVideoClick: () -> Unit = {},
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
                    width = if (isHighlighted) 2.dp else 0.8.dp,
                    color = if (isHighlighted) VirgoGoldDim else if (isSent) VirgoGold.copy(alpha = 0.22f) else VirgoBorder,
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
                            .clickable(onClick = onReplyQuoteClick)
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
                                Text("Voice Note", color = VirgoText, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                                Text(if (isPlaying) "Playing..." else "Tap to play", color = VirgoMuted, fontSize = 11.sp)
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
    }
    }
}

@Composable
private fun AttachGridItem(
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

private fun formatWhatsAppText(raw: String): AnnotatedString {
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
