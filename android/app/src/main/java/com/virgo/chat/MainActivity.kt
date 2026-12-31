package com.virgo.chat

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.google.firebase.messaging.FirebaseMessaging
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.local.VirgoDatabase
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.data.network.VirgoWebSocketManager
import com.virgo.chat.ui.screens.ChatScreen
import com.virgo.chat.ui.screens.ChatsListScreen
import com.virgo.chat.ui.screens.LoginScreen
import com.virgo.chat.ui.theme.*
import com.virgo.chat.util.DeviceContact
import com.virgo.chat.util.DeviceContactsHelper
import com.virgo.chat.util.InAppUpdater
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    companion object {
        @JvmField
        var isAppInForeground: Boolean = false
    }

    private lateinit var db: VirgoDatabase
    private lateinit var wsManager: VirgoWebSocketManager
    private data class IncomingCallIntentData(val callerId: String, val callId: String, val callType: String, val autoAccept: Boolean)
    private var openChatTrigger by mutableStateOf("")
    private var pendingCallIntent by mutableStateOf<IncomingCallIntentData?>(null)
    private var contactsReloadTrigger by mutableIntStateOf(0)

    private val runtimePermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.READ_CONTACTS] == true) {
            contactsReloadTrigger++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        db = VirgoDatabase.getInstance(this)
        coil.Coil.setImageLoader {
            coil.ImageLoader.Builder(this)
                .components {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        add(coil.decode.ImageDecoderDecoder.Factory())
                    } else {
                        add(coil.decode.GifDecoder.Factory())
                    }
                }
                .build()
        }
        InAppUpdater.cleanupOldUpdateApk(this)
        wsManager = VirgoWebSocketManager(this)
        NotificationHelper.createNotificationChannel(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            VirgoTelecomService.registerPhoneAccount(this)
        }

        val permsToRequest = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.READ_CONTACTS)
        }
        if (permsToRequest.isNotEmpty()) {
            runtimePermLauncher.launch(permsToRequest.toTypedArray())
        }

        handleDeepLink(intent)

        val prefs = getSharedPreferences("virgo_native_auth", MODE_PRIVATE)
        virgoThemeMode = prefs.getString("theme_mode", "system") ?: "system"
        virgoWallpaperMode = prefs.getString("wallpaper_mode", "doodle") ?: "doodle"
        virgoWallpaperCustomUri = prefs.getString("wallpaper_custom_uri", "") ?: ""
        val installedVer = "v" + (runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "3.1.2")

        setContent {
            VirgoTheme {
                val view = LocalView.current
                val isLight = virgoIsLightActive
                SideEffect {
                    val w = (view.context as? ComponentActivity)?.window ?: return@SideEffect
                    val ctrl = WindowCompat.getInsetsController(w, view)
                    ctrl.isAppearanceLightStatusBars = isLight
                    ctrl.isAppearanceLightNavigationBars = isLight
                }
                var myUserId by remember { mutableStateOf(prefs.getString("userId", "") ?: "") }
                var authToken by remember { mutableStateOf(prefs.getString("token", "") ?: "") }
                var savedLockPin by remember { mutableStateOf(prefs.getString("chatLockPin", "") ?: "") }
                var selectedPeer by remember { mutableStateOf<String?>(null) }
                var availableUpdateVer by remember { mutableStateOf<String?>(null) }
                var showFullScreenPermDialog by remember {
                    mutableStateOf(
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                            (getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == false) &&
                            !prefs.getBoolean("dismissed_fsi_prompt", false)
                    )
                }
                var deviceContacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }

                LaunchedEffect(contactsReloadTrigger, myUserId) {
                    deviceContacts = DeviceContactsHelper.loadDeviceContacts(this@MainActivity)
                }
                val contactNameMap = remember(deviceContacts) {
                    deviceContacts.associate { it.matchKey to it.name }
                }

                LaunchedEffect(wsManager) {
                    VirgoWebSocketManagerHolder.active = wsManager
                }
                LaunchedEffect(Unit) {
                    VirgoApiClient.initServerEndpoint(this@MainActivity)
                    VirgoApiClient.refreshServerEndpoint(this@MainActivity)
                    val serverVer = VirgoApiClient.getServerVersion()
                    if (!serverVer.isNullOrBlank() && isNewerVersion(serverVer, installedVer)) {
                        availableUpdateVer = serverVer
                    }
                }

                LaunchedEffect(openChatTrigger) {
                    if (openChatTrigger.isNotBlank() && myUserId.isNotBlank()) {
                        selectedPeer = openChatTrigger
                        openChatTrigger = ""
                    }
                }

                LaunchedEffect(pendingCallIntent, myUserId) {
                    val call = pendingCallIntent
                    if (call != null && myUserId.isNotBlank()) {
                        pendingCallIntent = null
                        wsManager.handleIncomingCallIntent(call.callerId, call.callId, call.callType, call.autoAccept)
                    }
                }

                LaunchedEffect(myUserId, authToken) {
                    VirgoApiClient.AUTH_TOKEN = authToken
                    if (myUserId.isNotBlank()) {
                        VirgoApiClient.initServerEndpoint(this@MainActivity)
                        VirgoApiClient.refreshServerEndpoint(this@MainActivity)
                        wsManager.connect(myUserId, authToken)
                        // Stop legacy 24/7 foreground service so no permanent notification is shown
                        runCatching {
                            startService(Intent(this@MainActivity, VirgoForegroundService::class.java).apply {
                                action = "ACTION_STOP_SERVICE"
                            })
                        }
                        // Register FCM push token for zero-notification background wakeups
                        runCatching {
                            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                                if (!token.isNullOrBlank()) {
                                    lifecycleScope.launch {
                                        VirgoApiClient.registerFcmToken(myUserId, token)
                                    }
                                }
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !prefs.getBoolean("battery_opt_prompted", false)) {
                            val pm = getSystemService(POWER_SERVICE) as? PowerManager
                            if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
                                prefs.edit().putBoolean("battery_opt_prompted", true).apply()
                                runCatching {
                                    val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:$packageName")
                                    }
                                    startActivity(i)
                                }
                            }
                        }
                    } else {
                        wsManager.disconnect()
                    }
                }

                LaunchedEffect(selectedPeer) {
                    val peer = selectedPeer.orEmpty()
                    wsManager.activeChatId = peer
                    if (peer.isNotBlank()) {
                        db.contactDao().clearUnread(peer)
                        val c = db.contactDao().getById(peer)
                        if (c != null && c.disappearMs > 0L) {
                            db.messageDao().purgeOlderThan(peer, System.currentTimeMillis() - c.disappearMs)
                        }
                        wsManager.sendReadReceipt(peer)
                        NotificationHelper.cancelNotificationsForSender(this@MainActivity, peer)
                    }
                }

                if (myUserId.isBlank()) {
                    LoginScreen(
                        onLoginSuccess = { uid, tok ->
                            prefs.edit().putString("userId", uid).putString("token", tok).apply()
                            myUserId = uid
                            authToken = tok
                        }
                    )
                } else {
                    val peer = selectedPeer
                    val starredMessages by db.messageDao().observeStarred().collectAsState(initial = emptyList())
                    if (peer == null) {
                        val contacts by db.contactDao().observeAll().collectAsState(initial = emptyList())
                        val callLogs by db.callLogDao().observeAll().collectAsState(initial = emptyList())
                        val connState by wsManager.connectionState.collectAsState()
                        ChatsListScreen(
                            myUserId = myUserId,
                            connectionState = connState,
                            contacts = contacts,
                            callLogs = callLogs,
                            starredMessages = starredMessages,
                            deviceContacts = deviceContacts,
                            contactNameMap = contactNameMap,
                            savedLockPin = savedLockPin,
                            onSaveLockPin = { pin ->
                                savedLockPin = pin
                                prefs.edit().putString("chatLockPin", pin).apply()
                            },
                            onOpenChat = { selectedPeer = it },
                            onStartNewChat = { newPeer ->
                                lifecycleScope.launch {
                                    if (db.contactDao().getById(newPeer) == null) {
                                        db.contactDao().upsert(ContactEntity(userId = newPeer, displayName = newPeer))
                                    }
                                    selectedPeer = newPeer
                                }
                            },
                            onCreateGroup = { groupName, members ->
                                lifecycleScope.launch {
                                    val cleanName = groupName.trim()
                                    val res = VirgoApiClient.createGroup(cleanName, myUserId, members)
                                    val groupId = res.getOrNull() ?: run {
                                        val cleanSlug = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                                        "group:$cleanSlug"
                                    }
                                    if (db.contactDao().getById(groupId) == null) {
                                        db.contactDao().upsert(
                                            ContactEntity(
                                                userId = groupId,
                                                displayName = cleanName,
                                                about = "${members.size + 1} members"
                                            )
                                        )
                                    }
                                    if (members.isNotEmpty()) {
                                        wsManager.sendTextMessage(groupId, "Group \"$cleanName\" created", null)
                                    }
                                    selectedPeer = groupId
                                }
                            },
                            onSendBroadcast = { msg, members ->
                                lifecycleScope.launch {
                                    members.forEach { m ->
                                        wsManager.sendTextMessage(m, msg, null)
                                    }
                                    Toast.makeText(this@MainActivity, "Broadcast sent to ${members.size} contacts", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onReplyToStatus = { peerId, statusPreview, replyText ->
                                lifecycleScope.launch {
                                    if (db.contactDao().getById(peerId) == null) {
                                        db.contactDao().upsert(ContactEntity(userId = peerId, displayName = peerId))
                                    }
                                    val prefix = if (statusPreview.isNotBlank()) "Replying to status \"${statusPreview.take(30)}\": " else "Replying to status: "
                                    wsManager.sendTextMessage(peerId, prefix + replyText, null)
                                    selectedPeer = peerId
                                }
                            },
                            onTogglePin = { c ->
                                lifecycleScope.launch { db.contactDao().setPinned(c.userId, !c.isPinned) }
                            },
                            onToggleArchive = { c ->
                                lifecycleScope.launch { db.contactDao().setArchived(c.userId, !c.isArchived) }
                            },
                            onToggleLock = { c ->
                                lifecycleScope.launch { db.contactDao().setLocked(c.userId, !c.isLocked) }
                            },
                            onDeleteChat = { c ->
                                lifecycleScope.launch {
                                    db.messageDao().deleteChat(c.userId)
                                    db.contactDao().deleteById(c.userId)
                                }
                            },
                            onStartCall = { p, callType ->
                                wsManager.startOutgoingCall(p, callType)
                            },
                            onLogout = {
                                val oldUserId = myUserId
                                lifecycleScope.launch { VirgoApiClient.unregisterFcmToken(oldUserId) }
                                prefs.edit().clear().apply()
                                wsManager.disconnect()
                                runCatching {
                                    startService(Intent(this@MainActivity, VirgoForegroundService::class.java).apply {
                                        action = "ACTION_STOP_SERVICE"
                                    })
                                }
                                myUserId = ""
                                authToken = ""
                                selectedPeer = null
                            }
                        )
                    } else {
                        val contacts by db.contactDao().observeAll().collectAsState(initial = emptyList())
                        val contact = contacts.find { it.userId == peer }
                        val messages by db.messageDao().observeChatMessages(peer).collectAsState(initial = emptyList())
                        val typingPeer by wsManager.typingPeer.collectAsState()
                        ChatScreen(
                            peerId = peer,
                            contact = contact,
                            resolvedPeerName = DeviceContactsHelper.resolveDisplayName(
                                peer,
                                contact?.displayName.orEmpty(),
                                contactNameMap
                            ),
                            allContacts = contacts,
                            messages = messages,
                            isPeerTyping = typingPeer.equals(peer, ignoreCase = true),
                            onBack = { selectedPeer = null },
                            onTyping = { wsManager.sendTyping(peer) },
                            onSendText = { txt, replyTo ->
                                lifecycleScope.launch { wsManager.sendTextMessage(peer, txt, replyTo) }
                            },
                            onSendMediaUri = { uri ->
                                handleMediaUploadAndSend(peer, uri)
                            },
                            onSendViewOnceUri = { uri ->
                                lifecycleScope.launch {
                                    Toast.makeText(this@MainActivity, "Sending View Once...", Toast.LENGTH_SHORT).show()
                                    val res = VirgoApiClient.uploadFile(this@MainActivity, uri)
                                    if (res.ok) {
                                        wsManager.sendViewOnce(peer, res.url, res.fileName, res.fileSize)
                                    }
                                }
                            },
                            onSendVoiceFile = { voiceFile ->
                                lifecycleScope.launch {
                                    Toast.makeText(this@MainActivity, "Sending voice note...", Toast.LENGTH_SHORT).show()
                                    val res = VirgoApiClient.uploadLocalFile(voiceFile, "audio/mp4")
                                    if (res.ok) {
                                        wsManager.sendMediaMessage(peer, res.url, "audio", res.fileName, res.fileSize)
                                    } else {
                                        Toast.makeText(this@MainActivity, "Voice upload failed: ${res.error}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onSendSticker = { stickerFile ->
                                lifecycleScope.launch {
                                    val bytes = runCatching { assets.open("stickers/$stickerFile").use { it.readBytes() } }.getOrNull()
                                    if (bytes != null) {
                                        val res = VirgoApiClient.uploadBytes(bytes, stickerFile, "image/png")
                                        if (res.ok) {
                                            wsManager.sendMediaMessage(peer, res.url, "image", stickerFile, res.fileSize)
                                        }
                                    }
                                }
                            },
                            onSendPoll = { q, opts ->
                                lifecycleScope.launch { wsManager.sendPoll(peer, q, opts) }
                            },
                            onVotePoll = { pollId, optId ->
                                lifecycleScope.launch { wsManager.votePoll(peer, pollId, optId) }
                            },
                            onSendLocation = { lat, lng ->
                                lifecycleScope.launch { wsManager.sendLocation(peer, lat, lng) }
                            },
                            onOpenViewOnce = { msgId ->
                                lifecycleScope.launch { wsManager.markViewOnceOpened(peer, msgId) }
                            },
                            onSendReaction = { msgId, emoji ->
                                lifecycleScope.launch { wsManager.sendReaction(peer, msgId, emoji) }
                            },
                            onToggleStar = { m ->
                                lifecycleScope.launch { db.messageDao().setStarred(m.id, !m.isStarred) }
                            },
                            onForwardMessage = { m, targetPeer ->
                                lifecycleScope.launch {
                                    if (m.mediaType != null) {
                                        wsManager.sendMediaMessage(
                                            toUserId = targetPeer,
                                            remoteUrl = m.content,
                                            mediaType = m.mediaType,
                                            fileName = m.fileName ?: "file",
                                            fileSize = m.fileSize
                                        )
                                    } else {
                                        wsManager.sendTextMessage(targetPeer, m.content)
                                    }
                                }
                            },
                            onEditMessage = { msgId, newText ->
                                lifecycleScope.launch { wsManager.editMessage(peer, msgId, newText) }
                            },
                            onDeleteMessage = { msgId ->
                                lifecycleScope.launch { wsManager.deleteMessage(peer, msgId) }
                            },
                            onSetDisappearMs = { ms ->
                                lifecycleScope.launch { db.contactDao().setDisappearMs(peer, ms) }
                            },
                            onToggleBlock = { blocked ->
                                lifecycleScope.launch { db.contactDao().setBlocked(peer, blocked) }
                            },
                            onSaveDraft = { draft ->
                                lifecycleScope.launch { db.contactDao().setDraftText(peer, draft) }
                            },
                            onPinMessage = { msgId, text ->
                                lifecycleScope.launch { db.contactDao().setPinnedMessage(peer, msgId, text) }
                            },
                            onStartCall = { callType ->
                                wsManager.startOutgoingCall(peer, callType)
                            }
                        )
                    }
                }

                if (showFullScreenPermDialog) {
                    AlertDialog(
                        containerColor = VirgoSurface,
                        onDismissRequest = {
                            prefs.edit().putBoolean("dismissed_fsi_prompt", true).apply()
                            showFullScreenPermDialog = false
                        },
                        title = { Text("Allow Full-Screen Calls", color = VirgoGold, fontWeight = FontWeight.Bold) },
                        text = {
                            Text(
                                "Enable \"Full screen notifications\" for Virgo so incoming calls show Answer / Decline and the caller name even when your phone is locked or closed.",
                                color = VirgoText
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    prefs.edit().putBoolean("dismissed_fsi_prompt", true).apply()
                                    showFullScreenPermDialog = false
                                    runCatching {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                            startActivity(
                                                Intent(
                                                    android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                                    Uri.parse("package:$packageName")
                                                )
                                            )
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = VirgoGoldDim, contentColor = androidx.compose.ui.graphics.Color(0xFF0B141A))
                            ) {
                                Text("Open Settings", fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                prefs.edit().putBoolean("dismissed_fsi_prompt", true).apply()
                                showFullScreenPermDialog = false
                            }) {
                                Text("Later", color = VirgoMuted)
                            }
                        }
                    )
                }

                val newVer = availableUpdateVer
                if (newVer != null) {
                    var isDownloadingUpdate by remember { mutableStateOf(false) }
                    var downloadProgress by remember { mutableIntStateOf(0) }
                    AlertDialog(
                        containerColor = VirgoSurface,
                        onDismissRequest = { if (!isDownloadingUpdate) availableUpdateVer = null },
                        title = {
                            Text(
                                text = "✦ New Update Available",
                                color = VirgoGold,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Column {
                                Text(
                                    text = "Virgo $newVer is ready to install.\nInstalled version: $installedVer",
                                    color = VirgoText
                                )
                                if (isDownloadingUpdate) {
                                    Spacer(modifier = androidx.compose.ui.Modifier.height(12.dp))
                                    LinearProgressIndicator(
                                        progress = { downloadProgress / 100f },
                                        color = VirgoGold,
                                        trackColor = VirgoSurfaceElevated,
                                        modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = androidx.compose.ui.Modifier.height(6.dp))
                                    Text(
                                        text = "Downloading update... $downloadProgress%",
                                        color = VirgoMuted
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = !isDownloadingUpdate,
                                colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                                shape = RoundedCornerShape(12.dp),
                                onClick = {
                                    isDownloadingUpdate = true
                                    downloadProgress = 0
                                    lifecycleScope.launch {
                                        InAppUpdater.downloadAndInstallApk(
                                            context = this@MainActivity,
                                            onProgress = { downloadProgress = it },
                                            onDone = {
                                                isDownloadingUpdate = false
                                                availableUpdateVer = null
                                            },
                                            onError = { msg ->
                                                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                                            }
                                        )
                                    }
                                }
                            ) {
                                Text(if (isDownloadingUpdate) "$downloadProgress%" else "Update Now", fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            if (!isDownloadingUpdate) {
                                TextButton(onClick = { availableUpdateVer = null }) {
                                    Text("Later", color = VirgoMuted)
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    private fun isNewerVersion(serverVer: String, installedVer: String): Boolean {
        val sParts = serverVer.trim().removePrefix("v").split(".").map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val iParts = installedVer.trim().removePrefix("v").split(".").map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        for (idx in 0 until maxOf(sParts.size, iParts.size)) {
            val s = sParts.getOrElse(idx) { 0 }
            val i = iParts.getOrElse(idx) { 0 }
            if (s > i) return true
            if (s < i) return false
        }
        return false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        isAppInForeground = true
        wsManager.isForeground = true
        VirgoForegroundService.isActivityInForeground = true
        val prefs = getSharedPreferences("virgo_native_auth", MODE_PRIVATE)
        val uid = prefs.getString("userId", "").orEmpty()
        val tok = prefs.getString("token", "").orEmpty()
        if (uid.isNotBlank()) {
            wsManager.ensureConnectedAndSync(uid, tok)
            if (prefs.getBoolean("privacy_last_seen", true)) {
                lifecycleScope.launch { VirgoApiClient.setPresence(uid, true) }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        isAppInForeground = false
        wsManager.isForeground = false
        VirgoForegroundService.isActivityInForeground = false
        val uid = getSharedPreferences("virgo_native_auth", MODE_PRIVATE).getString("userId", "").orEmpty()
        if (uid.isNotBlank()) {
            lifecycleScope.launch { VirgoApiClient.setPresence(uid, false) }
        }
    }

    private fun handleDeepLink(intent: Intent?) {
        if (intent?.getBooleanExtra("incoming_call", false) == true) {
            NotificationHelper.cancelCallNotification(this)
            val callerId = intent.getStringExtra("caller_id")
                ?.trim()
                ?.ifBlank { intent.getStringExtra("caller")?.trim().orEmpty() }
                .orEmpty()
            val callId = intent.getStringExtra("callId")?.trim().orEmpty()
            val callType = intent.getStringExtra("call_type")?.trim().orEmpty().ifBlank { "audio" }
            val autoAccept = intent.getBooleanExtra("auto_accept", false)
            if (callerId.isNotBlank()) {
                pendingCallIntent = IncomingCallIntentData(callerId, callId, callType, autoAccept)
            }
        }
        val chat = (intent?.getStringExtra("openChat") ?: intent?.getStringExtra("open_chat_user"))
            ?.trim()
            ?.lowercase()
        if (!chat.isNullOrBlank()) {
            openChatTrigger = chat
        }
    }

    private fun startForegroundPoller(userId: String) {
        runCatching {
            val serviceIntent = Intent(this, VirgoForegroundService::class.java).apply {
                putExtra("userId", userId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
        }
    }

    private fun handleMediaUploadAndSend(peerId: String, uri: Uri) {
        lifecycleScope.launch {
            Toast.makeText(this@MainActivity, "Uploading...", Toast.LENGTH_SHORT).show()
            val res = VirgoApiClient.uploadFile(this@MainActivity, uri)
            if (res.ok) {
                val mime = contentResolver.getType(uri).orEmpty().lowercase()
                val fn = res.fileName.lowercase()
                val mediaType = when {
                    mime.startsWith("image/") || fn.endsWith(".jpg") || fn.endsWith(".jpeg") || fn.endsWith(".png") || fn.endsWith(".gif") || fn.endsWith(".webp") -> "image"
                    mime.startsWith("video/") || fn.endsWith(".mp4") || fn.endsWith(".mkv") || fn.endsWith(".webm") || fn.endsWith(".mov") -> "video"
                    mime.startsWith("audio/") || fn.endsWith(".mp3") || fn.endsWith(".m4a") || fn.endsWith(".ogg") || fn.endsWith(".wav") -> "audio"
                    else -> "file"
                }
                wsManager.sendMediaMessage(
                    toUserId = peerId,
                    remoteUrl = res.url,
                    mediaType = mediaType,
                    fileName = res.fileName,
                    fileSize = res.fileSize
                )
            } else {
                Toast.makeText(this@MainActivity, "Upload failed: ${res.error}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
