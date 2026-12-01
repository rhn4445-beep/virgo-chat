package com.virgo.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsListScreen(
    myUserId: String,
    connectionState: String,
    contacts: List<ContactEntity>,
    onOpenChat: (String) -> Unit,
    onStartNewChat: (String) -> Unit,
    onLogout: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Chats, 1=Updates, 2=Calls, 3=Settings
    var searchQuery by remember { mutableStateOf("") }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var newPeerInput by remember { mutableStateOf("") }

    val filtered = remember(contacts, searchQuery) {
        if (searchQuery.isBlank()) contacts
        else contacts.filter {
            it.userId.contains(searchQuery, ignoreCase = true) ||
                it.displayName.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = VirgoBg,
        topBar = {
            if (selectedTab != 3) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = VirgoSurface),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim))),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("✦", color = VirgoBg, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("VIRGO", color = VirgoGold, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, letterSpacing = 2.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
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
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = connectionState,
                                        color = VirgoMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = VirgoSurface, tonalElevation = 0.dp) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Chat, contentDescription = "Chats") },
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
            }
        }
    ) { padding ->
        when (selectedTab) {
            0 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search chats or contacts...", color = VirgoMuted, fontSize = 14.sp) },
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
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )

                    if (filtered.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("✦", color = VirgoGold, fontSize = 36.sp)
                                Spacer(Modifier.height(8.dp))
                                Text("No chats yet", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("Tap the gold button below to start a chat", color = VirgoMuted, fontSize = 13.sp)
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 88.dp)
                        ) {
                            items(filtered, key = { it.userId }) { contact ->
                                ContactRow(contact = contact, onClick = { onOpenChat(contact.userId) })
                            }
                        }
                    }
                }
            }
            1 -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("✨ Moments & Status", color = VirgoGold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("Coming in Phase 2 of Native Compose", color = VirgoMuted, fontSize = 13.sp)
                    }
                }
            }
            2 -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("📞 Voice & Video Calls", color = VirgoGold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("Native WebRTC Calling coming in Phase 3", color = VirgoMuted, fontSize = 13.sp)
                    }
                }
            }
            3 -> {
                SettingsScreen(
                    myUserId = myUserId,
                    connectionState = connectionState,
                    onLogout = onLogout,
                    modifier = Modifier.padding(padding)
                )
            }
        }
    }

    if (showNewChatDialog) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showNewChatDialog = false },
            title = { Text("Start New Chat", color = VirgoText, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPeerInput,
                    onValueChange = { newPeerInput = it },
                    label = { Text("Username or Email") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        val clean = newPeerInput.trim().lowercase()
                        if (clean.isNotBlank()) {
                            showNewChatDialog = false
                            newPeerInput = ""
                            onStartNewChat(clean)
                        }
                    }
                ) { Text("Start Chat", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }
}

@Composable
private fun ContactRow(contact: ContactEntity, onClick: () -> Unit) {
    val label = contact.displayName.ifBlank { contact.userId }
    val initial = label.firstOrNull()?.uppercaseChar()?.toString() ?: "V"
    val timeStr = remember(contact.lastMessageTime) {
        if (contact.lastMessageTime <= 0L) ""
        else SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(contact.lastMessageTime))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(VirgoSurfaceElevated)
                    .border(1.5.dp, VirgoGold.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(initial, color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 19.sp)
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
                    text = label,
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
                        fontSize = 11.sp,
                        fontWeight = if (contact.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = contact.lastMessage.ifBlank { "Tap to start chatting" },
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
