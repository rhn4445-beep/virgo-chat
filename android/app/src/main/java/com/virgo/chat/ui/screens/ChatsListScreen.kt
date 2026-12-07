package com.virgo.chat.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.roundToInt
import coil.compose.AsyncImage
import com.virgo.chat.data.local.CallLogEntity
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import com.virgo.chat.util.DeviceContact
import com.virgo.chat.util.DeviceContactsHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsListScreen(
    myUserId: String,
    connectionState: String,
    contacts: List<ContactEntity>,
    callLogs: List<CallLogEntity>,
    starredMessages: List<com.virgo.chat.data.local.MessageEntity>,
    deviceContacts: List<DeviceContact>,
    contactNameMap: Map<String, String>,
    savedLockPin: String,
    onSaveLockPin: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    onStartNewChat: (String) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit,
    onReplyToStatus: (String, String, String) -> Unit,
    onTogglePin: (ContactEntity) -> Unit,
    onToggleArchive: (ContactEntity) -> Unit,
    onToggleLock: (ContactEntity) -> Unit,
    onDeleteChat: (ContactEntity) -> Unit,
    onStartCall: (String, String) -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Chats, 1=Updates, 2=Calls, 3=Settings
    var searchQuery by remember { mutableStateOf("") }
    var chatFilter by remember { mutableStateOf("All") } // All, Unread, Pinned, Groups
    var showNewChatDialog by remember { mutableStateOf(false) }
    var newPeerInput by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }

    var contactActionTarget by remember { mutableStateOf<ContactEntity?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<ContactEntity?>(null) }
    var unlockTarget by remember { mutableStateOf<ContactEntity?>(null) }
    var setPinForTarget by remember { mutableStateOf<ContactEntity?>(null) }
    var pinEntry by remember { mutableStateOf("") }

    var moments by remember { mutableStateOf<List<VirgoApiClient.MomentItem>>(emptyList()) }
    var loadingMoments by remember { mutableStateOf(false) }
    var showPostMoment by remember { mutableStateOf(false) }
    var momentCaption by remember { mutableStateOf("") }
    var momentPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var viewingMomentIdx by remember { mutableStateOf<Int?>(null) }

    val momentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        momentPhotoUri = uri
    }

    LaunchedEffect(selectedTab, myUserId) {
        if (selectedTab == 1) {
            loadingMoments = true
            moments = VirgoApiClient.getMomentsFeed(myUserId)
            loadingMoments = false
        }
    }

    val activeContacts = remember(contacts, searchQuery, showArchived, chatFilter, contactNameMap) {
        val archivedFiltered = if (showArchived) contacts.filter { it.isArchived } else contacts.filter { !it.isArchived }
        val base = when (chatFilter) {
            "Unread" -> archivedFiltered.filter { it.unreadCount > 0 }
            "Pinned" -> archivedFiltered.filter { it.isPinned }
            "Groups" -> archivedFiltered.filter { it.userId.startsWith("group-") }
            else -> archivedFiltered
        }
        if (searchQuery.isBlank()) base
        else base.filter {
            val resolved = DeviceContactsHelper.resolveDisplayName(it.userId, it.displayName, contactNameMap)
            it.userId.contains(searchQuery, ignoreCase = true) ||
                it.displayName.contains(searchQuery, ignoreCase = true) ||
                resolved.contains(searchQuery, ignoreCase = true)
        }
    }
    val archivedCount = remember(contacts) { contacts.count { it.isArchived } }

    fun tryOpenContact(c: ContactEntity) {
        if (c.isLocked && savedLockPin.isNotBlank()) {
            pinEntry = ""
            unlockTarget = c
        } else {
            onOpenChat(c.userId)
        }
    }

    val totalUnread = remember(contacts) { contacts.sumOf { it.unreadCount } }

    VirgoGlassBackdrop {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (selectedTab != 3) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (selectedTab) {
                                0 -> "Virgo"
                                1 -> "Updates"
                                else -> "Calls"
                            },
                            color = if (selectedTab == 0) VirgoGold else VirgoText,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        if (connectionState != "Connected") {
                            Surface(
                                color = VirgoSurfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (connectionState == "Connecting...") VirgoGold else VirgoDangerRed)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(text = connectionState, color = VirgoMuted, fontSize = 10.5.sp)
                                }
                            }
                        }
                        if (selectedTab == 0) {
                            IconButton(
                                onClick = { showPostMoment = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = "Camera", tint = VirgoText, modifier = Modifier.size(22.dp))
                            }
                        }
                        IconButton(
                            onClick = { selectedTab = 3 },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Settings", tint = VirgoText, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.statusBarsPadding())
            }
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Surface(
                    color = VirgoSurfaceElevated,
                    shape = RoundedCornerShape(30.dp),
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(30.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    val navItems = listOf(
                        Triple(0, "Chats", Icons.AutoMirrored.Filled.Chat),
                        Triple(1, "Updates", Icons.Default.Update),
                        Triple(2, "Calls", Icons.Default.Call),
                        Triple(3, "Settings", Icons.Default.Settings)
                    )
                    navItems.forEach { (idx, label, icon) ->
                        val sel = selectedTab == idx
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { selectedTab = idx }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Box(
                                    modifier = Modifier
                                        .width(56.dp)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(if (sel) VirgoGold.copy(alpha = 0.20f) else Color.Transparent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (sel) VirgoGold else VirgoMuted,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                if (idx == 0 && totalUnread > 0) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = (-4).dp, y = (-2).dp)
                                            .clip(CircleShape)
                                            .background(VirgoGoldDim)
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (totalUnread > 99) "99+" else totalUnread.toString(),
                                            color = if (virgoIsLightActive) Color.White else Color(0xFF0B141A),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = label,
                                color = if (sel) VirgoGold else VirgoMuted,
                                fontSize = 11.5.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
            }
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showNewChatDialog = true },
                    containerColor = VirgoGoldDim,
                    contentColor = if (virgoIsLightActive) Color.White else Color(0xFF0B141A),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Default.AddComment, contentDescription = "New Chat")
                }
            } else if (selectedTab == 1) {
                FloatingActionButton(
                    onClick = { showPostMoment = true },
                    containerColor = VirgoGoldDim,
                    contentColor = if (virgoIsLightActive) Color.White else Color(0xFF0B141A),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Post Status")
                }
            }
        }
    ) { padding ->
        when (selectedTab) {
            0 -> {
                Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search...", color = VirgoMuted, fontSize = 14.5.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = VirgoMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = VirgoSurfaceElevated,
                            unfocusedContainerColor = VirgoSurfaceElevated,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = VirgoText,
                            unfocusedTextColor = VirgoText
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    )

                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(listOf("All", "Unread", "Pinned", "Groups")) { f ->
                            val sel = chatFilter == f
                            Surface(
                                color = if (sel) VirgoGold.copy(alpha = 0.22f) else VirgoSurfaceElevated,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.clickable { chatFilter = f }
                            ) {
                                Text(
                                    text = f,
                                    color = if (sel) VirgoGold else VirgoMuted,
                                    fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (archivedCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showArchived = !showArchived }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Archive, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(18.dp))
                            Text(
                                text = if (showArchived) "← Back to Active Chats" else "Archived",
                                color = VirgoText,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                modifier = Modifier.weight(1f)
                            )
                            if (!showArchived) {
                                Text(text = archivedCount.toString(), color = VirgoGold, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (activeContacts.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("💬", fontSize = 36.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(if (showArchived) "No archived chats" else "No chats yet", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("Tap the green button below to start a chat", color = VirgoMuted, fontSize = 13.sp)
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 2.dp, bottom = 88.dp)
                        ) {
                            items(activeContacts, key = { it.userId }) { contact ->
                                val resolvedName = DeviceContactsHelper.resolveDisplayName(contact.userId, contact.displayName, contactNameMap)
                                ContactRow(
                                    contact = contact,
                                    displayLabel = resolvedName,
                                    onClick = { tryOpenContact(contact) },
                                    onLongClick = { contactActionTarget = contact },
                                    onSwipePin = { onTogglePin(contact) },
                                    onSwipeDelete = { deleteConfirmTarget = contact }
                                )
                            }
                        }
                    }
                }
            }
            1 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    item {
                        Text(
                            text = "Status",
                            color = VirgoText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                        val myLatestMomentIdx = remember(moments, myUserId) {
                            moments.indexOfFirst { it.userId.equals(myUserId, ignoreCase = true) }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (myLatestMomentIdx >= 0) viewingMomentIdx = myLatestMomentIdx
                                    else showPostMoment = true
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(contentAlignment = Alignment.BottomEnd) {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .then(
                                            if (myLatestMomentIdx >= 0) Modifier.border(2.dp, VirgoGoldDim, CircleShape).padding(3.dp).clip(CircleShape)
                                            else Modifier
                                        )
                                        .background(VirgoSurfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = myUserId.firstOrNull()?.uppercaseChar()?.toString() ?: "M",
                                        color = VirgoGold,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 19.sp
                                    )
                                }
                                if (myLatestMomentIdx < 0) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(VirgoBg)
                                            .padding(1.5.dp)
                                            .clip(CircleShape)
                                            .background(VirgoGoldDim),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = "Add Status",
                                            tint = if (virgoIsLightActive) Color.White else Color(0xFF0B141A),
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("My status", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Text(
                                    if (myLatestMomentIdx >= 0) "Tap to view my status" else "Tap to add status update",
                                    color = VirgoMuted,
                                    fontSize = 13.sp
                                )
                            }
                            IconButton(onClick = { showPostMoment = true }) {
                                Icon(Icons.Default.CameraAlt, contentDescription = "Add Status", tint = VirgoGold)
                            }
                        }
                        if (moments.isNotEmpty()) {
                            Text(
                                text = "Recent updates",
                                color = VirgoMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                    if (loadingMoments) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = VirgoGold)
                            }
                        }
                    } else if (moments.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                                Text("No recent status updates from contacts", color = VirgoMuted, fontSize = 13.5.sp)
                            }
                        }
                    } else {
                        items(moments.size, key = { moments[it].id }) { mIdx ->
                            val m = moments[mIdx]
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .border(0.6.dp, VirgoBorder, RoundedCornerShape(16.dp))
                                    .clickable { viewingMomentIdx = mIdx }
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .border(2.dp, VirgoGoldDim, CircleShape)
                                                .padding(3.dp)
                                                .clip(CircleShape)
                                                .background(VirgoSurfaceElevated),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = m.displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "U",
                                                color = VirgoGold,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(m.displayName, color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    }
                                    if (m.mediaUrl.isNotBlank()) {
                                        Spacer(Modifier.height(10.dp))
                                        AsyncImage(
                                            model = m.mediaUrl,
                                            contentDescription = "Status",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp))
                                        )
                                    }
                                    if (m.text.isNotBlank()) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(m.text, color = VirgoText, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                if (callLogs.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("📞 Recent Calls", color = VirgoText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text("Tap the Call icon inside any chat to start a call", color = VirgoMuted, fontSize = 13.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(padding),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(callLogs, key = { it.id }) { log ->
                            val timeStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(log.timestamp))
                            val isOutgoing = log.direction.equals("outgoing", ignoreCase = true)
                            val callPeerName = DeviceContactsHelper.resolveDisplayName(log.peerId, "", contactNameMap)
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(18.dp))
                            ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(VirgoSurfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = callPeerName.firstOrNull()?.uppercaseChar()?.toString() ?: "C",
                                        color = VirgoGold,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(callPeerName, color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isOutgoing) Icons.AutoMirrored.Filled.CallMade else Icons.AutoMirrored.Filled.CallReceived,
                                            contentDescription = null,
                                            tint = VirgoGoldDim,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(timeStr, color = VirgoMuted, fontSize = 12.5.sp)
                                    }
                                }
                                IconButton(onClick = { onStartCall(log.peerId, "audio") }) {
                                    Icon(Icons.Default.Call, contentDescription = "Audio Call", tint = VirgoGold)
                                }
                                IconButton(onClick = { onStartCall(log.peerId, "video") }) {
                                    Icon(Icons.Default.Videocam, contentDescription = "Video Call", tint = VirgoGold)
                                }
                            }
                            }
                        }
                    }
                }
            }
            3 -> {
                SettingsScreen(
                    myUserId = myUserId,
                    connectionState = connectionState,
                    starredMessages = starredMessages,
                    onLogout = onLogout,
                    modifier = Modifier.padding(padding)
                )
            }
        }
    }

    val act = contactActionTarget
    if (act != null) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { contactActionTarget = null },
            title = { Text(act.displayName.ifBlank { act.userId }, color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onTogglePin(act); contactActionTarget = null }) {
                        Icon(Icons.Default.PushPin, contentDescription = null, tint = VirgoGold)
                        Spacer(Modifier.width(10.dp))
                        Text(if (act.isPinned) "Unpin Chat" else "Pin Chat", color = VirgoText)
                    }
                    TextButton(onClick = { onToggleArchive(act); contactActionTarget = null }) {
                        Icon(Icons.Default.Archive, contentDescription = null, tint = VirgoGold)
                        Spacer(Modifier.width(10.dp))
                        Text(if (act.isArchived) "Unarchive Chat" else "Archive Chat", color = VirgoText)
                    }
                    TextButton(onClick = {
                        contactActionTarget = null
                        if (!act.isLocked && savedLockPin.isBlank()) {
                            pinEntry = ""
                            setPinForTarget = act
                        } else {
                            onToggleLock(act)
                        }
                    }) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = VirgoGold)
                        Spacer(Modifier.width(10.dp))
                        Text(if (act.isLocked) "Unlock Chat" else "Lock Chat with PIN", color = VirgoText)
                    }
                    TextButton(onClick = {
                        contactActionTarget = null
                        deleteConfirmTarget = act
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = VirgoDangerRed)
                        Spacer(Modifier.width(10.dp))
                        Text("Delete Chat", color = VirgoDangerRed)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { contactActionTarget = null }) { Text("Close", color = VirgoMuted) }
            }
        )
    }

    val delTarget = deleteConfirmTarget
    if (delTarget != null) {
        val delName = DeviceContactsHelper.resolveDisplayName(delTarget.userId, delTarget.displayName, contactNameMap)
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Delete Chat?", color = VirgoDangerRed, fontWeight = FontWeight.Bold) },
            text = { Text("Delete all messages with $delName from this device?", color = VirgoText) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoDangerRed, contentColor = Color.White),
                    onClick = {
                        deleteConfirmTarget = null
                        onDeleteChat(delTarget)
                    }
                ) { Text("Delete", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }

    val unl = unlockTarget
    if (unl != null) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { unlockTarget = null },
            title = { Text("🔒 Chat Locked", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pinEntry,
                    onValueChange = { if (it.length <= 4) pinEntry = it },
                    label = { Text("Enter 4-digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    onClick = {
                        if (pinEntry == savedLockPin) {
                            unlockTarget = null
                            onOpenChat(unl.userId)
                        } else {
                            Toast.makeText(context, "Incorrect PIN", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Unlock", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { unlockTarget = null }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }

    val setPin = setPinForTarget
    if (setPin != null) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { setPinForTarget = null },
            title = { Text("Set 4-Digit Chat Lock PIN", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pinEntry,
                    onValueChange = { if (it.length <= 4) pinEntry = it },
                    label = { Text("4-digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    onClick = {
                        if (pinEntry.length == 4) {
                            onSaveLockPin(pinEntry)
                            onToggleLock(setPin)
                            setPinForTarget = null
                        } else {
                            Toast.makeText(context, "Enter 4 digits", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Lock Chat", fontWeight = FontWeight.Bold) }
            }
        )
    }

    if (showPostMoment) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showPostMoment = false },
            title = { Text("✨ Post Moment (24h)", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = momentCaption,
                        onValueChange = { momentCaption = it },
                        label = { Text("What's on your mind?") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = { momentPicker.launch("image/*") }) {
                        Text(if (momentPhotoUri == null) "Attach Photo (Optional)" else "Photo Selected ✓", color = VirgoGold)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    onClick = {
                        val cap = momentCaption.trim()
                        val uri = momentPhotoUri
                        if (cap.isBlank() && uri == null) return@Button
                        showPostMoment = false
                        momentCaption = ""
                        momentPhotoUri = null
                        scope.launch {
                            var mediaUrl = ""
                            var mType = "text"
                            if (uri != null) {
                                val up = VirgoApiClient.uploadFile(context, uri)
                                if (up.ok) {
                                    mediaUrl = up.url
                                    mType = "photo"
                                }
                            }
                            VirgoApiClient.createMoment(myUserId, mediaUrl, mType, cap)
                            moments = VirgoApiClient.getMomentsFeed(myUserId)
                        }
                    }
                ) { Text("Post", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showPostMoment = false }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }

    if (showNewChatDialog) {
        var isGroupMode by remember { mutableStateOf(false) }
        val selectedMembers = remember { mutableStateListOf<String>() }
        val matchingDeviceContacts = remember(deviceContacts, newPeerInput, isGroupMode) {
            if (newPeerInput.isBlank() || isGroupMode) deviceContacts.take(30)
            else deviceContacts.filter {
                it.name.contains(newPeerInput, ignoreCase = true) ||
                    it.phoneE164.contains(newPeerInput, ignoreCase = true)
            }.take(30)
        }
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showNewChatDialog = false },
            title = { Text(if (isGroupMode) "Create Group Chat" else "Start New Chat", color = VirgoText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !isGroupMode, onClick = { isGroupMode = false }, label = { Text("Direct Chat") })
                        FilterChip(selected = isGroupMode, onClick = { isGroupMode = true }, label = { Text("Group Chat") })
                    }
                    OutlinedTextField(
                        value = newPeerInput,
                        onValueChange = { newPeerInput = it },
                        label = { Text(if (isGroupMode) "Group Subject (${selectedMembers.size} selected)" else "Search name or enter +91...") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (matchingDeviceContacts.isNotEmpty()) {
                        Text(
                            if (isGroupMode) "Select Group Members" else "Phone Contacts",
                            color = VirgoGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                            items(matchingDeviceContacts, key = { it.matchKey }) { dc ->
                                val checked = selectedMembers.contains(dc.phoneE164)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (isGroupMode) {
                                                if (checked) selectedMembers.remove(dc.phoneE164)
                                                else selectedMembers.add(dc.phoneE164)
                                            } else {
                                                showNewChatDialog = false
                                                newPeerInput = ""
                                                onStartNewChat(dc.phoneE164)
                                            }
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isGroupMode) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = {
                                                if (checked) selectedMembers.remove(dc.phoneE164)
                                                else selectedMembers.add(dc.phoneE164)
                                            },
                                            colors = CheckboxDefaults.colors(checkedColor = VirgoGold)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(dc.name, color = VirgoText, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                                        Text(dc.phoneE164, color = VirgoMuted, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        val raw = newPeerInput.trim()
                        if (raw.isNotBlank()) {
                            showNewChatDialog = false
                            newPeerInput = ""
                            if (isGroupMode) {
                                onCreateGroup(raw, selectedMembers.toList())
                            } else {
                                val lower = raw.lowercase()
                                val target = if (lower.all { it.isDigit() || it == '+' || it == ' ' }) DeviceContactsHelper.formatE164(lower) else lower
                                onStartNewChat(target)
                            }
                        }
                    }
                ) { Text(if (isGroupMode) "Create Group" else "Start Chat", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }

    val curIdx = viewingMomentIdx
    if (curIdx != null && curIdx in moments.indices) {
        val m = moments[curIdx]
        val isMine = m.userId.equals(myUserId, ignoreCase = true)
        var liked by remember(m.id) { mutableStateOf(false) }
        var viewers by remember(m.id) { mutableStateOf<List<String>>(emptyList()) }
        var showViewersSheet by remember(m.id) { mutableStateOf(false) }
        var statusReply by remember(m.id) { mutableStateOf("") }

        LaunchedEffect(m.id) {
            if (!isMine) VirgoApiClient.viewMoment(m.id, myUserId)
            else viewers = VirgoApiClient.getMomentViewers(m.id)
        }
        LaunchedEffect(curIdx) {
            kotlinx.coroutines.delay(5500L)
            if (viewingMomentIdx == curIdx) {
                if (curIdx + 1 < moments.size) viewingMomentIdx = curIdx + 1
                else viewingMomentIdx = null
            }
        }

        Dialog(
            onDismissRequest = { viewingMomentIdx = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0B141A))
                    .systemBarsPadding()
            ) {
                // Tap left/right to navigate stories
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(0.35f)
                            .fillMaxHeight()
                            .clickable {
                                if (curIdx > 0) viewingMomentIdx = curIdx - 1
                                else viewingMomentIdx = null
                            }
                    )
                    Box(
                        modifier = Modifier
                            .weight(0.65f)
                            .fillMaxHeight()
                            .clickable {
                                if (curIdx + 1 < moments.size) viewingMomentIdx = curIdx + 1
                                else viewingMomentIdx = null
                            }
                    )
                }

                // Content
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (m.mediaUrl.isNotBlank()) {
                        AsyncImage(
                            model = m.mediaUrl,
                            contentDescription = "Status",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    }
                    if (m.text.isNotBlank()) {
                        Text(
                            text = m.text,
                            color = Color.White,
                            fontSize = if (m.mediaUrl.isBlank()) 24.sp else 16.sp,
                            fontWeight = if (m.mediaUrl.isBlank()) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                        )
                    }
                }

                // Top progress bars + header
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        moments.indices.forEach { i ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (i <= curIdx) Color.White else Color.White.copy(alpha = 0.3f))
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF008069)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = m.displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "U",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m.displayName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(
                                SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(m.createdAt)),
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 11.5.sp
                            )
                        }
                        if (isMine) {
                            IconButton(onClick = {
                                scope.launch {
                                    VirgoApiClient.deleteMoment(m.id, myUserId)
                                    moments = VirgoApiClient.getMomentsFeed(myUserId)
                                    viewingMomentIdx = null
                                }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Status", tint = Color.White)
                            }
                        }
                        IconButton(onClick = { viewingMomentIdx = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }

                // Bottom bar: Viewers (mine) or Like + Reply (others)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isMine) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showViewersSheet = !showViewersSheet },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("${viewers.size} views", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    } else {
                        TextField(
                            value = statusReply,
                            onValueChange = { statusReply = it },
                            placeholder = { Text("Reply...", color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.White.copy(alpha = 0.14f),
                                unfocusedContainerColor = Color.White.copy(alpha = 0.14f),
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = {
                            liked = !liked
                            scope.launch { VirgoApiClient.likeMoment(m.id, myUserId) }
                        }) {
                            Icon(
                                imageVector = if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Like Status",
                                tint = if (liked) Color(0xFFEF4444) else Color.White
                            )
                        }
                        if (statusReply.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    val txt = statusReply.trim()
                                    statusReply = ""
                                    viewingMomentIdx = null
                                    onReplyToStatus(m.userId, m.text, txt)
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF25D366))
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Reply", tint = Color.Black, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                if (showViewersSheet && isMine) {
                    Surface(
                        color = Color(0xFF1F2C34),
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Viewed by ${viewers.size}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Spacer(Modifier.height(8.dp))
                            if (viewers.isEmpty()) {
                                Text("No views yet", color = Color(0xFF8696A0), fontSize = 13.sp)
                            } else {
                                LazyColumn {
                                    items(viewers) { v ->
                                        Text(
                                            text = DeviceContactsHelper.resolveDisplayName(v, "", contactNameMap),
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            modifier = Modifier.padding(vertical = 6.dp)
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
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactRow(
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

    Box(
        modifier = Modifier.fillMaxWidth()
    ) {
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
                        .background(if (virgoIsLightActive) Color(0xFFD9FDD3) else Color(0xFF2A3942)),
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
                            color = if (virgoIsLightActive) Color(0xFF008069) else Color(0xFFE9EDEF),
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
                        text = (if (contact.isPinned) "📌 " else "") + (if (contact.isLocked) "🔒 " else "") + label,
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
                            color = if (contact.unreadCount > 0) VirgoGoldDim else VirgoMuted,
                            fontSize = 11.5.sp,
                            fontWeight = if (contact.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (contact.isLocked) "Locked chat" else contact.lastMessage.ifBlank { "Tap to start chatting" },
                        color = VirgoMuted,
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
                                .background(VirgoGoldDim)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = contact.unreadCount.toString(),
                                color = if (virgoIsLightActive) Color.White else Color(0xFF0B141A),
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
