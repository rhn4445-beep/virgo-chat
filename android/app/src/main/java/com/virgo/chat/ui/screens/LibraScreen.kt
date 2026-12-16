package com.virgo.chat.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    fun sendToLibra(promptText: String) {
        val clean = promptText.trim()
        if (clean.isBlank() || loading) return
        messages.add(LibraMsg(true, clean))
        input = ""
        loading = true
        scope.launch {
            val res = VirgoApiClient.askLibra(myUserId, clean, action = "ask", pin = savedPin)
            loading = false
            if (res.ok) {
                messages.add(LibraMsg(false, res.reply))
            } else if (res.pinRequired) {
                showPinDialog = true
                messages.add(LibraMsg(false, "🔒 Please enter your Libra PIN to unlock AI."))
            } else {
                messages.add(LibraMsg(false, "⚠️ ${res.error.ifBlank { "Unable to reach Libra" }}"))
            }
            if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Ask Libra anything...", color = VirgoMuted, fontSize = 14.sp) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VirgoGold,
                    unfocusedBorderColor = VirgoBorder,
                    focusedTextColor = VirgoText,
                    unfocusedTextColor = VirgoText
                )
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { sendToLibra(input) },
                modifier = Modifier.size(46.dp).clip(CircleShape).background(VirgoGold)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.Black)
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
