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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Videocam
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

    val activeContacts = remember(contacts, searchQuery, showArchived, contactNameMap) {
        val base = if (showArchived) contacts.filter { it.isArchived } else contacts.filter { !it.isArchived }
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

    VirgoGlassBackdrop {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            if (selectedTab != 3) {
                Surface(
                    color = VirgoSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim))),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("✦", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = when (selectedTab) {
                                    0 -> "Chats"
                                    1 -> "Updates"
                                    else -> "Calls"
                                },
                                color = VirgoText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 22.sp
                            )
                        }
                        Surface(
                            color = if (virgoIsLightActive) Color.Black.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.07f),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.border(0.6.dp, VirgoBorder, RoundedCornerShape(20.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when (connectionState) {
                                                "Connected" -> VirgoOnlineGreen
                                                "Connecting..." -> VirgoGold
                                                else -> VirgoDangerRed
                                            }
                                        )
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(text = connectionState, color = VirgoText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = VirgoSurfaceElevated,
                shape = RoundedCornerShape(30.dp),
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(30.dp))
            ) {
                NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "Chats") },
                    label = { Text("Chats", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = VirgoBg,
                        selectedTextColor = VirgoGold,
                        indicatorColor = VirgoGold,
                        unselectedIconColor = VirgoMuted,
                        unselectedTextColor = VirgoMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Update, contentDescription = "Updates") },
                    label = { Text("Updates", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = VirgoBg,
                        selectedTextColor = VirgoGold,
                        indicatorColor = VirgoGold,
                        unselectedIconColor = VirgoMuted,
                        unselectedTextColor = VirgoMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Call, contentDescription = "Calls") },
                    label = { Text("Calls", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = VirgoBg,
                        selectedTextColor = VirgoGold,
                        indicatorColor = VirgoGold,
                        unselectedIconColor = VirgoMuted,
                        unselectedTextColor = VirgoMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                    label = { Text("Settings", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = VirgoBg,
                        selectedTextColor = VirgoGold,
                        indicatorColor = VirgoGold,
                        unselectedIconColor = VirgoMuted,
                        unselectedTextColor = VirgoMuted
                    )
                )
            }
            }
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showNewChatDialog = true },
                    containerColor = VirgoGold,
                    contentColor = VirgoBg,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Default.AddComment, contentDescription = "New Chat")
                }
            } else if (selectedTab == 1) {
                FloatingActionButton(
                    onClick = { showPostMoment = true },
                    containerColor = VirgoGold,
                    contentColor = VirgoBg,
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Default.Update, contentDescription = "Post Moment")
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
                        placeholder = { Text("Search chats or contacts...", color = VirgoMuted, fontSize = 14.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = VirgoMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = VirgoSurface,
                            unfocusedContainerColor = VirgoSurface,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = VirgoText,
                            unfocusedTextColor = VirgoText
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .border(0.8.dp, VirgoGlassHighlight, RoundedCornerShape(24.dp))
                    )

                    if (archivedCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showArchived = !showArchived }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Archive, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (showArchived) "← Back to Active Chats" else "Archived ($archivedCount)",
                                color = VirgoGold,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            )
                        }
                    }

                    if (activeContacts.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("✦", color = VirgoGold, fontSize = 36.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(if (showArchived) "No archived chats" else "No chats yet", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("Tap the gold button below to start a chat", color = VirgoMuted, fontSize = 13.sp)
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                if (loadingMoments) {
                    Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = VirgoGold)
                    }
                } else if (moments.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("✨ Moments & Status", color = VirgoGold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text("Tap the gold button below to post a 24h story", color = VirgoMuted, fontSize = 13.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(padding),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(moments, key = { it.id }) { m ->
                            Surface(
                                color = VirgoSurface,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth().border(1.dp, VirgoBorder, RoundedCornerShape(18.dp))
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(m.displayName, color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    if (m.mediaUrl.isNotBlank()) {
                                        Spacer(Modifier.height(8.dp))
                                        AsyncImage(
                                            model = m.mediaUrl,
                                            contentDescription = "Moment",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp))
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
                            Text("📞 Call History", color = VirgoGold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text("Tap the Call icon inside any chat to start a call", color = VirgoMuted, fontSize = 13.sp)
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                        items(callLogs, key = { it.id }) { log ->
                            val timeStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(log.timestamp))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val callPeerName = DeviceContactsHelper.resolveDisplayName(log.peerId, "", contactNameMap)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(callPeerName, color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                    Text("${log.direction} ${log.callType} • $timeStr", color = VirgoMuted, fontSize = 12.sp)
                                }
                                IconButton(onClick = { onStartCall(log.peerId, "audio") }) {
                                    Icon(Icons.Default.Call, contentDescription = "Audio Call", tint = VirgoGold)
                                }
                                IconButton(onClick = { onStartCall(log.peerId, "video") }) {
                                    Icon(Icons.Default.Videocam, contentDescription = "Video Call", tint = VirgoGold)
                                }
                            }
                            HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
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
        val matchingDeviceContacts = remember(deviceContacts, newPeerInput, isGroupMode) {
            if (isGroupMode) emptyList()
            else if (newPeerInput.isBlank()) deviceContacts.take(30)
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
                        label = { Text(if (isGroupMode) "Group Name" else "Search name or enter +91...") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (matchingDeviceContacts.isNotEmpty()) {
                        Text("Phone Contacts", color = VirgoGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                            items(matchingDeviceContacts, key = { it.matchKey }) { dc ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showNewChatDialog = false
                                            newPeerInput = ""
                                            onStartNewChat(dc.phoneE164)
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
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
                        val raw = newPeerInput.trim().lowercase()
                        if (raw.isNotBlank()) {
                            val target = if (isGroupMode && !raw.startsWith("group-")) "group-$raw"
                            else if (!isGroupMode && raw.all { it.isDigit() || it == '+' || it == ' ' }) DeviceContactsHelper.formatE164(raw)
                            else raw
                            showNewChatDialog = false
                            newPeerInput = ""
                            onStartNewChat(target)
                        }
                    }
                ) { Text(if (isGroupMode) "Create Group" else "Start Chat", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) { Text("Cancel", color = VirgoMuted) }
            }
        )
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
    ) {
        if (offsetX.value != 0f) {
            val isPinSide = offsetX.value > 0f
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (isPinSide) VirgoGold.copy(alpha = 0.22f) else VirgoDangerRed.copy(alpha = 0.22f))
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(VirgoSurfaceElevated, VirgoBg)))
                        .border(1.5.dp, Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim)), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(initial, color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                }
                if (contact.isOnline) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(VirgoSurface)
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
                        fontSize = 15.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (timeStr.isNotBlank()) {
                        Text(
                            text = timeStr,
                            color = if (contact.unreadCount > 0) VirgoGold else VirgoMuted,
                            fontSize = 11.sp,
                            fontWeight = if (contact.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (contact.isLocked) "Locked chat" else contact.lastMessage.ifBlank { "Tap to start chatting" },
                        color = VirgoMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (contact.unreadCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(VirgoGold)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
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
