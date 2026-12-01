package com.virgo.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.local.VirgoDatabase
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.data.network.VirgoWebSocketManager
import com.virgo.chat.ui.screens.ChatScreen
import com.virgo.chat.ui.screens.ChatsListScreen
import com.virgo.chat.ui.screens.LoginScreen
import com.virgo.chat.ui.theme.VirgoTheme
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    companion object {
        @JvmField
        var isAppInForeground: Boolean = false
    }

    private lateinit var db: VirgoDatabase
    private lateinit var wsManager: VirgoWebSocketManager
    private var openChatTrigger by mutableStateOf("")

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        db = VirgoDatabase.getInstance(this)
        wsManager = VirgoWebSocketManager(this)
        NotificationHelper.createNotificationChannel(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            VirgoTelecomService.registerPhoneAccount(this)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        handleDeepLink(intent)

        val prefs = getSharedPreferences("virgo_native_auth", MODE_PRIVATE)

        setContent {
            VirgoTheme {
                var myUserId by remember { mutableStateOf(prefs.getString("userId", "") ?: "") }
                var authToken by remember { mutableStateOf(prefs.getString("token", "") ?: "") }
                var selectedPeer by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(openChatTrigger) {
                    if (openChatTrigger.isNotBlank() && myUserId.isNotBlank()) {
                        selectedPeer = openChatTrigger
                        openChatTrigger = ""
                    }
                }

                LaunchedEffect(myUserId, authToken) {
                    if (myUserId.isNotBlank()) {
                        wsManager.connect(myUserId, authToken)
                        startForegroundPoller(myUserId)
                    } else {
                        wsManager.disconnect()
                    }
                }

                LaunchedEffect(selectedPeer) {
                    val peer = selectedPeer.orEmpty()
                    wsManager.activeChatId = peer
                    if (peer.isNotBlank()) {
                        db.contactDao().clearUnread(peer)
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
                    if (peer == null) {
                        val contacts by db.contactDao().observeAll().collectAsState(initial = emptyList())
                        val callLogs by db.callLogDao().observeAll().collectAsState(initial = emptyList())
                        val connState by wsManager.connectionState.collectAsState()
                        ChatsListScreen(
                            myUserId = myUserId,
                            connectionState = connState,
                            contacts = contacts,
                            callLogs = callLogs,
                            onOpenChat = { selectedPeer = it },
                            onStartNewChat = { newPeer ->
                                lifecycleScope.launch {
                                    if (db.contactDao().getById(newPeer) == null) {
                                        db.contactDao().upsert(ContactEntity(userId = newPeer, displayName = newPeer))
                                    }
                                    selectedPeer = newPeer
                                }
                            },
                            onStartCall = { p, callType ->
                                wsManager.startOutgoingCall(p, callType)
                            },
                            onLogout = {
                                prefs.edit().clear().apply()
                                wsManager.disconnect()
                                myUserId = ""
                                authToken = ""
                                selectedPeer = null
                            }
                        )
                    } else {
                        val contacts by db.contactDao().observeAll().collectAsState(initial = emptyList())
                        val contact = contacts.find { it.userId == peer }
                        val messages by db.messageDao().observeChatMessages(peer).collectAsState(initial = emptyList())
                        ChatScreen(
                            peerId = peer,
                            contact = contact,
                            messages = messages,
                            onBack = { selectedPeer = null },
                            onSendText = { txt, replyTo ->
                                lifecycleScope.launch { wsManager.sendTextMessage(peer, txt, replyTo) }
                            },
                            onSendMediaUri = { uri ->
                                handleMediaUploadAndSend(peer, uri)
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
                            onSendReaction = { msgId, emoji ->
                                lifecycleScope.launch { wsManager.sendReaction(peer, msgId, emoji) }
                            },
                            onStartCall = { callType ->
                                wsManager.startOutgoingCall(peer, callType)
                            }
                        )
                    }
                }
            }
        }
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
    }

    override fun onPause() {
        super.onPause()
        isAppInForeground = false
        wsManager.isForeground = false
        VirgoForegroundService.isActivityInForeground = false
    }

    private fun handleDeepLink(intent: Intent?) {
        val chat = intent?.getStringExtra("openChat")?.trim()?.lowercase()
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
                val mediaType = when {
                    mime.startsWith("image/") -> "image"
                    mime.startsWith("video/") -> "video"
                    mime.startsWith("audio/") -> "audio"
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
