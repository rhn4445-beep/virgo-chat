package com.virgo.chat.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import com.virgo.chat.util.BackupHelper
import com.virgo.chat.util.InAppUpdater
import com.virgo.chat.util.MediaCacheHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

@Composable
fun SettingsScreen(
    myUserId: String,
    connectionState: String,
    starredMessages: List<MessageEntity>,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var displayName by remember { mutableStateOf(myUserId) }
    var aboutText by remember { mutableStateOf("Hey there! I am using Virgo ✦") }
    var avatarUrl by remember { mutableStateOf("") }
    var editingProfile by remember { mutableStateOf(false) }
    var showStarred by remember { mutableStateOf(false) }
    var showBlockedDialog by remember { mutableStateOf(false) }
    var mediaCacheBytes by remember { mutableLongStateOf(0L) }
    var showBackupPassphraseDialog by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var backupPassphrase by remember { mutableStateOf("") }
    var backupDialogIsRestore by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            mediaCacheBytes = MediaCacheHelper.getMediaCacheBytes(context)
        }
    }
    val prefs = remember(context) { context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE) }
    var readReceiptsEnabled by remember { mutableStateOf(prefs.getBoolean("privacy_read_receipts", true)) }
    var lastSeenEnabled by remember { mutableStateOf(prefs.getBoolean("privacy_last_seen", true)) }
    val db = remember(context) { com.virgo.chat.data.local.VirgoDatabase.getInstance(context) }
    val allDbContacts by db.contactDao().observeAll().collectAsState(initial = emptyList())
    val blockedContacts = remember(allDbContacts) { allDbContacts.filter { it.isBlocked } }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = BackupHelper.exportEncryptedBackup(context, db, uri, backupPassphrase)
                backupPassphrase = ""
                res.onSuccess { count ->
                    Toast.makeText(context, "Encrypted backup saved ($count messages)", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, "Backup failed: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val head = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }.getOrDefault("")
                if (head.startsWith("VIRGO_BAK_V1:")) {
                    withContext(Dispatchers.Main) {
                        pendingRestoreUri = uri
                        backupDialogIsRestore = true
                        backupPassphrase = ""
                        showBackupPassphraseDialog = true
                    }
                } else {
                    runCatching {
                        val root = JSONObject(head)
                        val cArr = root.optJSONArray("contacts") ?: org.json.JSONArray()
                        for (i in 0 until cArr.length()) {
                            val o = cArr.getJSONObject(i)
                            db.contactDao().upsert(
                                com.virgo.chat.data.local.ContactEntity(
                                    userId = o.getString("userId"),
                                    displayName = o.optString("displayName", ""),
                                    about = o.optString("about", ""),
                                    avatarUrl = o.optString("avatarUrl", ""),
                                    lastMessage = o.optString("lastMessage", ""),
                                    lastMessageTime = o.optLong("lastMessageTime", 0L),
                                    isPinned = o.optBoolean("isPinned", false),
                                    isArchived = o.optBoolean("isArchived", false),
                                    isLocked = o.optBoolean("isLocked", false),
                                    disappearMs = o.optLong("disappearMs", 0L),
                                    isBlocked = o.optBoolean("isBlocked", false)
                                )
                            )
                        }
                        val mArr = root.optJSONArray("messages") ?: org.json.JSONArray()
                        for (i in 0 until mArr.length()) {
                            val o = mArr.getJSONObject(i)
                            db.messageDao().upsert(
                                MessageEntity(
                                    id = o.getString("id"),
                                    chatWith = o.getString("chatWith"),
                                    senderId = o.getString("senderId"),
                                    content = o.getString("content"),
                                    direction = o.getString("direction"),
                                    mediaType = if (o.has("mediaType")) o.optString("mediaType") else null,
                                    fileName = if (o.has("fileName")) o.optString("fileName") else null,
                                    fileSize = o.optLong("fileSize", 0L),
                                    timestamp = o.optLong("timestamp", 0L),
                                    status = o.optString("status", "sent"),
                                    isDeleted = o.optBoolean("isDeleted", false),
                                    isEdited = o.optBoolean("isEdited", false),
                                    replyToId = o.optString("replyToId", ""),
                                    replyToText = o.optString("replyToText", ""),
                                    replyToSender = o.optString("replyToSender", ""),
                                    reactions = o.optString("reactions", ""),
                                    isStarred = o.optBoolean("isStarred", false),
                                    deliveredAt = o.optLong("deliveredAt", 0L),
                                    readAt = o.optLong("readAt", 0L)
                                )
                            )
                        }
                        val clArr = root.optJSONArray("callLogs") ?: org.json.JSONArray()
                        for (i in 0 until clArr.length()) {
                            val o = clArr.getJSONObject(i)
                            db.callLogDao().upsert(
                                com.virgo.chat.data.local.CallLogEntity(
                                    id = o.getString("id"),
                                    peerId = o.getString("peerId"),
                                    callType = o.getString("callType"),
                                    direction = o.getString("direction"),
                                    status = o.getString("status"),
                                    timestamp = o.optLong("timestamp", 0L)
                                )
                            )
                        }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Restored ${mArr.length()} messages & ${cArr.length()} contacts!", Toast.LENGTH_LONG).show()
                        }
                    }.onFailure {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Restore failed: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }
    var saveMsg by remember { mutableStateOf("") }
    var checkingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }

    suspend fun pushProfile(name: String, about: String, avatar: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject().apply {
                    put("userId", myUserId)
                    put("displayName", name)
                    put("about", about)
                    put("avatarUrl", avatar)
                }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val req = Request.Builder().url("${VirgoApiClient.BASE_URL}/api/profile").post(body).build()
                VirgoApiClient.httpClient.newCall(req).execute().close()
            }
        }
    }

    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            virgoWallpaperCustomUri = uri.toString()
            virgoWallpaperMode = "custom"
            context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE)
                .edit()
                .putString("wallpaper_mode", "custom")
                .putString("wallpaper_custom_uri", uri.toString())
                .apply()
            saveMsg = "Custom chat wallpaper set ✨"
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                Toast.makeText(context, "Updating avatar...", Toast.LENGTH_SHORT).show()
                val res = VirgoApiClient.uploadFile(context, uri)
                if (res.ok) {
                    avatarUrl = res.url
                    pushProfile(displayName, aboutText, avatarUrl)
                    saveMsg = "Avatar updated ✨"
                } else {
                    Toast.makeText(context, "Avatar upload failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(myUserId) {
        val prof = VirgoApiClient.getProfile(myUserId)
        if (prof != null) {
            displayName = prof.optString("displayName", myUserId).ifBlank { myUserId }
            aboutText = prof.optString("about", aboutText).ifBlank { aboutText }
            var av = prof.optString("avatarUrl", "")
            if (av.startsWith("/")) av = "${VirgoApiClient.BASE_URL}$av"
            avatarUrl = av
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Settings",
            color = VirgoText,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )

        // Profile Card
        Surface(
            color = VirgoSurface,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(22.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { editingProfile = true }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim)))
                        .clickable { avatarPicker.launch("image/*") },
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = "Avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape)
                        )
                    } else {
                        Text(
                            text = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "V",
                            color = VirgoBg,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(displayName, color = VirgoText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(aboutText, color = VirgoMuted, fontSize = 13.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text("@$myUserId • $connectionState • Tap avatar to change", color = VirgoGold, fontSize = 11.sp)
                }
                Icon(Icons.Default.Edit, contentDescription = "Edit Profile", tint = VirgoGold)
            }
        }

        if (saveMsg.isNotBlank()) {
            Text(saveMsg, color = VirgoOnlineGreen, fontSize = 13.sp)
        }

        // Info & Tools Card
        Text(
            "CHAT SETTINGS",
            color = VirgoGold,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp)
        )
        Surface(
            color = VirgoSurface,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(22.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Chat Wallpaper", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("doodle" to "Virgo Glass", "ocean" to "Ocean", "emerald" to "Emerald", "sand" to "Sand").forEach { (wKey, wLabel) ->
                            val selected = virgoWallpaperMode == wKey
                            Surface(
                                color = if (selected) VirgoGold else Color.Transparent,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.dp, if (selected) VirgoGold else VirgoBorder, RoundedCornerShape(14.dp))
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        virgoWallpaperMode = wKey
                                        context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE)
                                            .edit()
                                            .putString("wallpaper_mode", wKey)
                                            .apply()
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
                    OutlinedButton(
                        onClick = { wallpaperPicker.launch(arrayOf("image/*")) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (virgoWallpaperMode == "custom") "Custom Photo Wallpaper Active ✓ (Change)" else "Choose Custom Photo Wallpaper",
                            color = VirgoGold,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showStarred = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Star, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Starred Messages", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${starredMessages.size} starred message(s)", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DoneAll, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Read Receipts", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Send blue ticks when you read messages", color = VirgoMuted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = readReceiptsEnabled,
                        onCheckedChange = {
                            readReceiptsEnabled = it
                            prefs.edit().putBoolean("privacy_read_receipts", it).apply()
                        }
                    )
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Visibility, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Last Seen & Online", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Share your online presence with contacts", color = VirgoMuted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = lastSeenEnabled,
                        onCheckedChange = {
                            lastSeenEnabled = it
                            prefs.edit().putBoolean("privacy_last_seen", it).apply()
                        }
                    )
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { showBlockedDialog = true }
                ) {
                    Icon(Icons.Default.Block, contentDescription = null, tint = VirgoDangerRed)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Blocked Contacts", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${blockedContacts.size} blocked", color = VirgoMuted, fontSize = 12.sp)
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = VirgoMuted)
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        backupDialogIsRestore = false
                        backupPassphrase = ""
                        showBackupPassphraseDialog = true
                    }
                ) {
                    Icon(Icons.Default.Backup, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Export Encrypted Backup", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Save AES-256 encrypted .virgo backup file", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        restoreBackupLauncher.launch(arrayOf("application/json", "*/*"))
                    }
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Restore Chat Backup", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Import chats from a saved backup file", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            Toast.makeText(context, "Encrypting & uploading cloud backup...", Toast.LENGTH_SHORT).show()
                            val enc = BackupHelper.exportEncryptedBackupString(db, "")
                            enc.onSuccess { (data, msgCount) ->
                                val up = VirgoApiClient.uploadCloudBackup(myUserId, data, msgCount)
                                up.onSuccess {
                                    Toast.makeText(context, "Cloud backup saved ($msgCount messages)!", Toast.LENGTH_LONG).show()
                                }.onFailure {
                                    Toast.makeText(context, "Cloud backup failed: ${it.message}", Toast.LENGTH_LONG).show()
                                }
                            }.onFailure {
                                Toast.makeText(context, "Backup failed: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("1-Tap Cloud Backup", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Save encrypted backup to your private cloud vault", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            Toast.makeText(context, "Downloading cloud backup...", Toast.LENGTH_SHORT).show()
                            val dl = VirgoApiClient.downloadCloudBackup(myUserId)
                            dl.onSuccess { raw ->
                                val res = BackupHelper.importEncryptedBackupString(db, raw, "")
                                res.onSuccess { (cCount, mCount, _) ->
                                    Toast.makeText(context, "Restored $mCount messages & $cCount contacts!", Toast.LENGTH_LONG).show()
                                }.onFailure {
                                    Toast.makeText(context, "Restore failed: ${it.message}", Toast.LENGTH_LONG).show()
                                }
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "No cloud backup found", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Restore from Cloud", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Auto-restore all chats & contacts on a new phone", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
            }
        }

        Text(
            "APP SETTINGS",
            color = VirgoGold,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp)
        )
        Surface(
            color = VirgoSurface,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(22.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Appearance (Glass Theme)", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("system" to "Auto", "light" to "Light Glass", "dark" to "Dark Glass").forEach { (modeKey, modeLabel) ->
                            val selected = virgoThemeMode == modeKey
                            Surface(
                                color = if (selected) VirgoGold else Color.Transparent,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.dp, if (selected) VirgoGold else VirgoBorder, RoundedCornerShape(16.dp))
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        virgoThemeMode = modeKey
                                        context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE)
                                            .edit()
                                            .putString("theme_mode", modeKey)
                                            .apply()
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = modeLabel,
                                        color = if (selected) Color.White else VirgoMuted,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                val cacheMb = String.format("%.1f MB", mediaCacheBytes / (1024f * 1024f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            MediaCacheHelper.clearMediaCache(context, db)
                            mediaCacheBytes = MediaCacheHelper.getMediaCacheBytes(context)
                            Toast.makeText(context, "Media cache cleared (chats kept safe)", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Icon(Icons.Default.Storage, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Storage & Media Cache", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("$cacheMb cached offline · Tap to clear cache", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !checkingUpdate) {
                            checkingUpdate = true
                            downloadProgress = 0
                            scope.launch {
                                val ver = VirgoApiClient.getServerVersion()
                                if (ver.isNullOrBlank()) {
                                    checkingUpdate = false
                                    Toast.makeText(context, "Could not check updates", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Server: $ver • Downloading in app...", Toast.LENGTH_SHORT).show()
                                    InAppUpdater.downloadAndInstallApk(
                                        context = context,
                                        onProgress = { downloadProgress = it },
                                        onDone = { checkingUpdate = false },
                                        onError = { msg ->
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    )
                                }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Check for APK Updates", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            when {
                                checkingUpdate && downloadProgress > 0 -> "Downloading update... $downloadProgress%"
                                checkingUpdate -> "Checking server..."
                                else -> "Tap to download & install latest Virgo APK"
                            },
                            color = VirgoMuted,
                            fontSize = 12.sp
                        )
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                val isUnrestricted = remember(context) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                    } else true
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                runCatching {
                                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            }
                        }
                ) {
                    Icon(Icons.Default.BatteryChargingFull, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Background Data & Battery", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            if (isUnrestricted) "Unrestricted (receives messages & calls when closed)"
                            else "Tap to allow unrestricted background data",
                            color = if (isUnrestricted) VirgoOnlineGreen else VirgoGold,
                            fontSize = 12.sp
                        )
                    }
                }
                HorizontalDivider(color = VirgoBorder, thickness = 0.5.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = VirgoGold)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Virgo Native Android", color = VirgoText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Version 3.33.2 (Kotlin + Jetpack Compose)", color = VirgoMuted, fontSize = 12.sp)
                    }
                }
            }
        }

        if (showBlockedDialog) {
            AlertDialog(
                containerColor = VirgoSurface,
                onDismissRequest = { showBlockedDialog = false },
                title = { Text("Blocked Contacts", color = VirgoGold, fontWeight = FontWeight.Bold) },
                text = {
                    if (blockedContacts.isEmpty()) {
                        Text("No blocked contacts", color = VirgoMuted)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            blockedContacts.forEach { bc ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(bc.displayName.ifBlank { bc.userId }, color = VirgoText, modifier = Modifier.weight(1f))
                                    TextButton(onClick = {
                                        scope.launch { db.contactDao().setBlocked(bc.userId, false) }
                                    }) {
                                        Text("Unblock", color = VirgoGold)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showBlockedDialog = false }) { Text("Close", color = VirgoMuted) }
                }
            )
        }

        Button(
            onClick = onLogout,
            colors = ButtonDefaults.buttonColors(
                containerColor = VirgoDangerRed.copy(alpha = 0.15f),
                contentColor = VirgoDangerRed
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Log Out", fontWeight = FontWeight.Bold)
        }
    }

    if (showBackupPassphraseDialog) {
        AlertDialog(
            onDismissRequest = {
                showBackupPassphraseDialog = false
                pendingRestoreUri = null
            },
            containerColor = VirgoSurfaceElevated,
            title = {
                Text(
                    if (backupDialogIsRestore) "Enter Backup Password" else "Encrypt Chat Backup",
                    color = VirgoText,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (backupDialogIsRestore) "Enter the password used when exporting this .virgo backup (leave blank if none):"
                        else "Optional password to encrypt your .virgo backup (leave blank for default key):",
                        color = VirgoMuted,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it },
                        label = { Text("Backup password (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showBackupPassphraseDialog = false
                    if (backupDialogIsRestore) {
                        val uri = pendingRestoreUri
                        pendingRestoreUri = null
                        if (uri != null) {
                            scope.launch {
                                val res = BackupHelper.importEncryptedBackup(context, db, uri, backupPassphrase)
                                backupPassphrase = ""
                                res.onSuccess { (cCount, mCount, _) ->
                                    Toast.makeText(context, "Restored $mCount messages & $cCount contacts!", Toast.LENGTH_LONG).show()
                                }.onFailure {
                                    Toast.makeText(context, "Restore failed: ${it.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    } else {
                        exportBackupLauncher.launch("virgo_backup_${System.currentTimeMillis()}.virgo")
                    }
                }) {
                    Text(if (backupDialogIsRestore) "Restore" else "Export", color = VirgoGold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBackupPassphraseDialog = false
                    pendingRestoreUri = null
                }) {
                    Text("Cancel", color = VirgoMuted)
                }
            }
        )
    }

    if (showStarred) {
        Dialog(onDismissRequest = { showStarred = false }) {
            Surface(
                color = VirgoSurfaceElevated,
                shape = RoundedCornerShape(26.dp),
                shadowElevation = 14.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(26.dp))
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(VirgoGold.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Star, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("Starred Messages", color = VirgoText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    if (starredMessages.isEmpty()) {
                        Text(
                            text = "Long-press any message in a chat and tap Star to save it here.",
                            color = VirgoMuted,
                            fontSize = 13.5.sp
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(starredMessages, key = { it.id }) { m ->
                                Surface(
                                    color = VirgoSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(0.6.dp, VirgoBorder, RoundedCornerShape(14.dp))
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text("${m.senderId} → ${m.chatWith}", color = VirgoGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(3.dp))
                                        Text(m.content.take(140), color = VirgoText, fontSize = 13.5.sp)
                                    }
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(
                            onClick = { showStarred = false },
                            colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Done", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (editingProfile) {
        var nameDraft by remember { mutableStateOf(displayName) }
        var aboutDraft by remember { mutableStateOf(aboutText) }
        Dialog(onDismissRequest = { editingProfile = false }) {
            Surface(
                color = VirgoSurfaceElevated,
                shape = RoundedCornerShape(26.dp),
                shadowElevation = 14.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, VirgoGlassHighlight, RoundedCornerShape(26.dp))
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(VirgoGold.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, tint = VirgoGold, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("Edit Profile", color = VirgoText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Display Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = aboutDraft,
                        onValueChange = { aboutDraft = it },
                        label = { Text("Bio / About") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { editingProfile = false }) {
                            Text("Cancel", color = VirgoMuted)
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            onClick = {
                                editingProfile = false
                                displayName = nameDraft.trim().ifBlank { myUserId }
                                aboutText = aboutDraft.trim()
                                scope.launch {
                                    pushProfile(displayName, aboutText, avatarUrl)
                                    saveMsg = "Profile saved ✨"
                                }
                            }
                        ) {
                            Text("Save", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
