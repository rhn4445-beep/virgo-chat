package com.virgo.chat.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.launch

data class LibraMsg(val isUser: Boolean, val text: String)

@Composable
fun LibraTabContent(myUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE) }
    var savedPin by remember { mutableStateOf(prefs.getString("libra_pin", "") ?: "") }
    var showPinDialog by remember { mutableStateOf(false) }
    var showMemoriesDialog by remember { mutableStateOf(false) }
    var memories by remember { mutableStateOf<List<VirgoApiClient.LibraMemoryItem>>(emptyList()) }

    var showEmojiPicker by remember { mutableStateOf(false) }
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    val messages = remember {
        mutableStateListOf(
            LibraMsg(false, "✦ Hi! I'm Libra, your Personal AI inside Virgo. Ask me anything, or tap Memories to see what you've saved from chats.")
        )
    }
    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val quickPrompts = remember {
        listOf("What do you remember about me?", "Draft a polite message", "Give me 3 productivity tips")
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun sendToLibra(promptText: String) {
        val clean = promptText.trim()
        if (clean.isBlank() || loading) return
        messages.add(LibraMsg(true, clean))
        input = ""
        showEmojiPicker = false
        loading = true
        scope.launch {
            val pName = prefs.getString("profile_display_name", "").orEmpty()
            val pAbout = prefs.getString("profile_about", "").orEmpty()
            val profileCtx = buildString {
                if (pName.isNotBlank()) append("My Name: $pName\n")
                if (pAbout.isNotBlank()) append("My Profile Details: $pAbout\n")
            }.trim()
            val res = VirgoApiClient.askLibra(myUserId, clean, context = profileCtx, action = "ask", pin = savedPin)
            loading = false
            if (res.ok) {
                messages.add(LibraMsg(false, res.reply))
            } else if (res.pinRequired) {
                showPinDialog = true
                messages.add(LibraMsg(false, "🔒 Please enter your Libra PIN to unlock AI."))
            } else {
                messages.add(LibraMsg(false, "⚠️ ${res.error.ifBlank { "Unable to reach Libra" }}"))
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("✦ Personal AI", color = VirgoGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    scope.launch {
                        memories = VirgoApiClient.getLibraMemories(myUserId)
                        showMemoriesDialog = true
                    }
                }) {
                    Icon(Icons.Default.Bookmark, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Memories", color = VirgoGold, fontSize = 12.sp)
                }
                IconButton(onClick = { showPinDialog = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Lock, contentDescription = "Libra PIN", tint = VirgoMuted, modifier = Modifier.size(18.dp))
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            items(quickPrompts) { qp ->
                FilterChip(
                    selected = false,
                    onClick = { sendToLibra(qp) },
                    label = { Text(qp, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(containerColor = VirgoSurfaceElevated, labelColor = VirgoText)
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(messages) { m ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (m.isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (m.isUser) VirgoGoldDim else VirgoSurfaceElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .widthIn(max = 300.dp)
                            .border(1.dp, if (m.isUser) VirgoGold else VirgoBorder, RoundedCornerShape(16.dp))
                    ) {
                        Text(
                            text = m.text,
                            color = if (m.isUser) Color.Black else VirgoText,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            if (loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                        CircularProgressIndicator(color = VirgoGold, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Libra is thinking...", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
            }
        }

        if (showEmojiPicker) {
            BackHandler { showEmojiPicker = false }
            Surface(
                color = VirgoSurface,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                modifier = Modifier.fillMaxWidth().height(260.dp)
            ) {
                AndroidView(
                    factory = { ctx ->
                        EmojiPickerView(ctx).apply {
                            emojiGridColumns = 8
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            setOnEmojiPickedListener { item -> input += item.emoji }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Virgo Glass Input Capsule Bar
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
                    TextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Ask Libra anything...", color = VirgoMuted, fontSize = 15.sp) },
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
            }
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = { sendToLibra(input) },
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
        }
    }

    if (showPinDialog) {
        var pinInput by remember { mutableStateOf(savedPin) }
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showPinDialog = false },
            title = { Text("Libra AI PIN", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    placeholder = { Text("Enter your Libra PIN", color = VirgoMuted) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        savedPin = pinInput.trim()
                        prefs.edit().putString("libra_pin", savedPin).apply()
                        showPinDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = Color.Black)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Cancel", color = VirgoMuted) }
            }
        )
    }

    if (showMemoriesDialog) {
        AlertDialog(
            containerColor = VirgoSurface,
            onDismissRequest = { showMemoriesDialog = false },
            title = { Text("✦ Saved Libra Memories", color = VirgoGold, fontWeight = FontWeight.Bold) },
            text = {
                if (memories.isEmpty()) {
                    Text("No saved memories yet. Long-press any message in a chat and tap 'Save to Libra Memory'.", color = VirgoMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(memories, key = { it.id }) { mem ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VirgoSurfaceElevated)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(mem.fact, color = VirgoText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            VirgoApiClient.deleteLibraMemory(mem.id)
                                            memories = memories.filterNot { it.id == mem.id }
                                        }
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = VirgoDangerRed, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMemoriesDialog = false }) { Text("Close", color = VirgoGold) }
            }
        )
    }
}
