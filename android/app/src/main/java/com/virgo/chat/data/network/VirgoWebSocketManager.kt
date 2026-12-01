package com.virgo.chat.data.network

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import com.virgo.chat.NotificationHelper
import com.virgo.chat.R
import com.virgo.chat.VirgoCallActivity
import com.virgo.chat.data.local.CallLogEntity
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.data.local.VirgoDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.UUID

class VirgoWebSocketManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val db = VirgoDatabase.getInstance(context)
    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    private var currentUserId: String = ""
    private var currentToken: String = ""

    @Volatile
    var activeChatId: String = ""

    @Volatile
    var isForeground: Boolean = true

    private val _connectionState = MutableStateFlow("Disconnected")
    val connectionState: StateFlow<String> = _connectionState

    fun connect(userId: String, token: String) {
        val cleanId = userId.trim().lowercase()
        if (cleanId.isBlank()) return
        if (currentUserId == cleanId && webSocket != null && _connectionState.value == "Connected") return

        currentUserId = cleanId
        currentToken = token
        disconnectInternal()

        _connectionState.value = "Connecting..."
        val url = "${VirgoApiClient.WS_BASE_URL}/ws?userId=${Uri.encode(cleanId)}" +
            if (token.isNotBlank()) "&token=${Uri.encode(token)}" else ""

        val req = Request.Builder().url(url).build()
        webSocket = VirgoApiClient.httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                _connectionState.value = "Connected"
                Log.d("VirgoWS", "Connected as $cleanId")
                ws.send(JSONObject().apply {
                    put("type", "fetch_offline")
                    put("from", cleanId)
                }.toString())
                startHeartbeat(ws)
                scope.launch { flushPendingOutbox() }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                scope.launch { handleIncomingJson(text) }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                _connectionState.value = "Disconnected"
                heartbeatJob?.cancel()
                scheduleReconnect()
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                _connectionState.value = "Offline"
                heartbeatJob?.cancel()
                Log.w("VirgoWS", "WS failure: ${t.message}")
                scheduleReconnect()
            }
        })
    }

    fun disconnect() {
        currentUserId = ""
        reconnectJob?.cancel()
        disconnectInternal()
        _connectionState.value = "Disconnected"
    }

    private fun disconnectInternal() {
        heartbeatJob?.cancel()
        webSocket?.close(1000, "Client reset")
        webSocket = null
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                delay(20_000)
                runCatching {
                    ws.send(JSONObject().apply {
                        put("type", "heartbeat")
                        put("from", currentUserId)
                    }.toString())
                }
            }
        }
    }

    private fun scheduleReconnect() {
        if (currentUserId.isBlank()) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(3_000)
            if (currentUserId.isNotBlank() && _connectionState.value != "Connected") {
                connect(currentUserId, currentToken)
            }
        }
    }

    suspend fun sendTextMessage(
        toUserId: String,
        text: String,
        replyTo: MessageEntity? = null
    ) {
        val target = toUserId.trim().lowercase()
        if (target.isBlank() || text.isBlank() || currentUserId.isBlank()) return
        val msgId = "msg-${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(5)}"
        val now = System.currentTimeMillis()
        val isOnline = webSocket != null && _connectionState.value == "Connected"

        val msg = MessageEntity(
            id = msgId,
            chatWith = target,
            senderId = currentUserId,
            content = text,
            direction = "sent",
            timestamp = now,
            status = if (isOnline) "sent" else "pending",
            replyToId = replyTo?.id ?: "",
            replyToText = replyTo?.content?.take(80) ?: "",
            replyToSender = replyTo?.senderId ?: ""
        )
        db.messageDao().upsert(msg)
        updateContactLastMessage(target, text, now, incrementUnread = false)

        if (isOnline) {
            val payload = JSONObject().apply {
                put("text", text)
                put("plain", true)
                if (replyTo != null) {
                    put("replyTo", JSONObject().apply {
                        put("id", replyTo.id)
                        put("text", replyTo.content.take(80))
                        put("sender", replyTo.senderId)
                    })
                }
            }
            val pkt = JSONObject().apply {
                put("id", msgId)
                put("from", currentUserId)
                put("to", target)
                put("type", "chat")
                put("timestamp", now)
                put("payload", payload)
            }.toString()
            webSocket?.send(pkt)
        }
    }

    suspend fun sendMediaMessage(
        toUserId: String,
        remoteUrl: String,
        mediaType: String,
        fileName: String,
        fileSize: Long
    ) {
        val target = toUserId.trim().lowercase()
        if (target.isBlank() || remoteUrl.isBlank() || currentUserId.isBlank()) return
        val msgId = "media-${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(5)}"
        val now = System.currentTimeMillis()
        val isOnline = webSocket != null && _connectionState.value == "Connected"

        val msg = MessageEntity(
            id = msgId,
            chatWith = target,
            senderId = currentUserId,
            content = remoteUrl,
            direction = "sent",
            mediaType = mediaType,
            fileName = fileName,
            fileSize = fileSize,
            timestamp = now,
            status = if (isOnline) "sent" else "pending"
        )
        db.messageDao().upsert(msg)
        val preview = when (mediaType) {
            "image" -> "📷 Photo"
            "video" -> "🎥 Video"
            "audio" -> "🎵 Voice note"
            else -> "📄 $fileName"
        }
        updateContactLastMessage(target, preview, now, incrementUnread = false)

        if (isOnline) {
            val pkt = JSONObject().apply {
                put("id", msgId)
                put("from", currentUserId)
                put("to", target)
                put("type", "media")
                put("timestamp", now)
                put("payload", JSONObject().apply {
                    put("url", remoteUrl)
                    put("mediaType", mediaType)
                    put("fileName", fileName)
                    put("fileSize", fileSize)
                })
            }.toString()
            webSocket?.send(pkt)
        }
    }

    suspend fun sendReaction(peerId: String, msgId: String, emoji: String) {
        val existing = db.messageDao().getById(msgId) ?: return
        val current = existing.reactions.split(",").filter { it.isNotBlank() }.toMutableSet()
        val added = if (current.contains(emoji)) {
            current.remove(emoji); false
        } else {
            current.add(emoji); true
        }
        db.messageDao().updateReactions(msgId, current.joinToString(","))
        webSocket?.send(JSONObject().apply {
            put("id", "react-${System.currentTimeMillis()}")
            put("from", currentUserId)
            put("to", peerId.trim().lowercase())
            put("type", "reaction")
            put("payload", JSONObject().apply {
                put("msgId", msgId)
                put("emoji", emoji)
                put("action", if (added) "add" else "remove")
            })
        }.toString())
    }

    fun startOutgoingCall(peerId: String, callType: String = "audio") {
        val target = peerId.trim().lowercase()
        if (target.isBlank() || currentUserId.isBlank()) return
        val callId = "call-${System.currentTimeMillis()}"
        scope.launch {
            db.callLogDao().upsert(
                CallLogEntity(
                    id = callId,
                    peerId = target,
                    callType = callType,
                    direction = "outgoing",
                    status = "completed"
                )
            )
        }
        webSocket?.send(JSONObject().apply {
            put("id", callId)
            put("from", currentUserId)
            put("to", target)
            put("type", "call_request")
            put("payload", JSONObject().apply {
                put("callId", callId)
                put("callType", callType)
            })
        }.toString())
        launchCallUi(target, callId, callType, isIncoming = false)
    }

    private fun launchCallUi(peerId: String, callId: String, callType: String, isIncoming: Boolean) {
        VirgoCallActivity.onAcceptCallback = { peer, cid ->
            webSocket?.send(JSONObject().apply {
                put("id", cid)
                put("from", currentUserId)
                put("to", peer)
                put("type", "call_accepted")
                put("payload", JSONObject().apply { put("callId", cid) })
            }.toString())
        }
        VirgoCallActivity.onEndCallback = { peer, cid ->
            webSocket?.send(JSONObject().apply {
                put("id", cid)
                put("from", currentUserId)
                put("to", peer)
                put("type", if (isIncoming) "call_rejected" else "call_ended")
                put("payload", JSONObject().apply { put("callId", cid) })
            }.toString())
        }
        VirgoCallActivity.onSendOfferCallback = { peer, cid, ctype, sdp ->
            webSocket?.send(JSONObject().apply {
                put("id", "offer-${System.currentTimeMillis()}")
                put("from", currentUserId)
                put("to", peer)
                put("type", "webrtc_offer")
                put("payload", JSONObject().apply {
                    put("sdp", JSONObject().apply { put("type", "offer"); put("sdp", sdp) })
                    put("callId", cid)
                    put("callType", ctype)
                })
            }.toString())
        }
        VirgoCallActivity.onSendAnswerCallback = { peer, cid, sdp ->
            webSocket?.send(JSONObject().apply {
                put("id", "ans-${System.currentTimeMillis()}")
                put("from", currentUserId)
                put("to", peer)
                put("type", "webrtc_answer")
                put("payload", JSONObject().apply {
                    put("sdp", JSONObject().apply { put("type", "answer"); put("sdp", sdp) })
                    put("callId", cid)
                })
            }.toString())
        }
        VirgoCallActivity.onSendIceCallback = { peer, cid, cand ->
            webSocket?.send(JSONObject().apply {
                put("id", "ice-${System.currentTimeMillis()}")
                put("from", currentUserId)
                put("to", peer)
                put("type", "webrtc_candidate")
                put("payload", JSONObject().apply {
                    put("candidate", cand)
                    put("callId", cid)
                })
            }.toString())
        }
        val intent = Intent(context, VirgoCallActivity::class.java).apply {
            putExtra("peerId", peerId)
            putExtra("callId", callId)
            putExtra("callType", callType)
            putExtra("isIncoming", isIncoming)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    suspend fun editMessage(peerId: String, msgId: String, newText: String) {
        db.messageDao().updateEdited(msgId, newText)
        webSocket?.send(JSONObject().apply {
            put("id", "edit-${System.currentTimeMillis()}")
            put("from", currentUserId)
            put("to", peerId.trim().lowercase())
            put("type", "msg_edit")
            put("payload", JSONObject().apply {
                put("msgId", msgId)
                put("newContent", newText)
            })
        }.toString())
    }

    suspend fun deleteMessage(peerId: String, msgId: String) {
        db.messageDao().markDeleted(msgId)
        webSocket?.send(JSONObject().apply {
            put("id", "del-${System.currentTimeMillis()}")
            put("from", currentUserId)
            put("to", peerId.trim().lowercase())
            put("type", "msg_delete")
            put("payload", JSONObject().apply { put("msgId", msgId) })
        }.toString())
    }

    fun sendReadReceipt(peerId: String, msgId: String? = null) {
        val ws = webSocket ?: return
        val pkt = JSONObject().apply {
            if (!msgId.isNullOrBlank()) put("id", msgId)
            put("from", currentUserId)
            put("to", peerId.trim().lowercase())
            put("type", "read_receipt")
            put("timestamp", System.currentTimeMillis())
            if (msgId.isNullOrBlank()) {
                put("payload", JSONObject().apply { put("all", true) })
            }
        }.toString()
        ws.send(pkt)
    }

    private fun playChime() {
        runCatching {
            val mp = MediaPlayer.create(context, R.raw.virgo_chime) ?: return
            mp.setOnCompletionListener { it.release() }
            mp.start()
        }
    }

    private suspend fun flushPendingOutbox() {
        val ws = webSocket ?: return
        val pending = db.messageDao().getPendingOutbox()
        for (m in pending) {
            db.messageDao().updateStatus(m.id, "sent")
            val pkt = if (m.mediaType != null) {
                JSONObject().apply {
                    put("id", m.id)
                    put("from", currentUserId)
                    put("to", m.chatWith)
                    put("type", "media")
                    put("timestamp", m.timestamp)
                    put("payload", JSONObject().apply {
                        put("url", m.content)
                        put("mediaType", m.mediaType)
                        put("fileName", m.fileName ?: "file")
                        put("fileSize", m.fileSize)
                    })
                }.toString()
            } else {
                JSONObject().apply {
                    put("id", m.id)
                    put("from", currentUserId)
                    put("to", m.chatWith)
                    put("type", "chat")
                    put("timestamp", m.timestamp)
                    put("payload", JSONObject().apply {
                        put("text", m.content)
                        put("plain", true)
                    })
                }.toString()
            }
            ws.send(pkt)
        }
    }

    private suspend fun handleIncomingJson(raw: String) {
        try {
            val env = JSONObject(raw)
            val type = env.optString("type", "")
            val from = env.optString("from", "").trim().lowercase()
            val msgId = env.optString("id", "").ifBlank { "in-${System.currentTimeMillis()}" }
            val ts = env.optLong("timestamp", System.currentTimeMillis())

            when (type) {
                "heartbeat_ack", "app_version" -> return
                "ack" -> if (msgId.isNotBlank()) db.messageDao().updateStatus(msgId, "sent")
                "delivery_receipt" -> if (msgId.isNotBlank()) db.messageDao().updateStatus(msgId, "delivered")
                "read_receipt" -> {
                    val payload = env.optJSONObject("payload")
                    if (payload?.optBoolean("all", false) == true && from.isNotBlank()) {
                        db.messageDao().markAllSentRead(from)
                    } else if (msgId.isNotBlank()) {
                        db.messageDao().updateStatus(msgId, "read")
                    }
                }
                "reaction" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val targetId = payload.optString("msgId", "")
                    val emoji = payload.optString("emoji", "")
                    val action = payload.optString("action", "add")
                    if (targetId.isNotBlank() && emoji.isNotBlank()) {
                        val m = db.messageDao().getById(targetId) ?: return
                        val set = m.reactions.split(",").filter { it.isNotBlank() }.toMutableSet()
                        if (action == "remove") set.remove(emoji) else set.add(emoji)
                        db.messageDao().updateReactions(targetId, set.joinToString(","))
                    }
                }
                "call_request" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: JSONObject()
                    val callId = payload.optString("callId", msgId)
                    val callType = payload.optString("callType", "audio")
                    db.callLogDao().upsert(
                        CallLogEntity(
                            id = callId,
                            peerId = from,
                            callType = callType,
                            direction = "incoming",
                            status = "completed"
                        )
                    )
                    launchCallUi(from, callId, callType, isIncoming = true)
                }
                "call_accepted" -> {
                    VirgoCallActivity.activeInstance?.onCallAcceptedByPeer()
                }
                "webrtc_offer" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val sdpObj = payload.optJSONObject("sdp")
                    val sdp = sdpObj?.optString("sdp", "") ?: payload.optString("sdp", "")
                    if (sdp.isNotBlank()) VirgoCallActivity.activeInstance?.onRemoteOffer(sdp)
                }
                "webrtc_answer" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val sdpObj = payload.optJSONObject("sdp")
                    val sdp = sdpObj?.optString("sdp", "") ?: payload.optString("sdp", "")
                    if (sdp.isNotBlank()) VirgoCallActivity.activeInstance?.onRemoteAnswer(sdp)
                }
                "webrtc_candidate" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val cand = payload.optJSONObject("candidate") ?: return
                    VirgoCallActivity.activeInstance?.onRemoteIce(cand)
                }
                "msg_edit" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val targetId = payload.optString("msgId", "")
                    val newText = payload.optString("newContent", "")
                    if (targetId.isNotBlank() && newText.isNotBlank()) {
                        db.messageDao().updateEdited(targetId, newText)
                    }
                }
                "msg_delete" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val targetId = payload.optString("msgId", "")
                    if (targetId.isNotBlank()) {
                        db.messageDao().markDeleted(targetId)
                    }
                }
                "call_ended", "call_rejected" -> {
                    VirgoCallActivity.activeInstance?.finish()
                }
                "presence" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val isOnline = payload.optString("status") == "online"
                    val lastSeen = payload.optLong("last_seen", System.currentTimeMillis())
                    if (from.isNotBlank()) {
                        val existing = db.contactDao().getById(from)
                        if (existing != null) {
                            db.contactDao().updatePresence(from, isOnline, lastSeen)
                        }
                    }
                }
                "chat" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    val text = payload.optString("text", "")
                        .ifBlank { payload.optString("message", "") }
                        .ifBlank { if (payload.has("ciphertext")) "🔒 Encrypted message" else "" }
                    if (text.isBlank()) return

                    val replyObj = payload.optJSONObject("replyTo")
                    db.messageDao().upsert(
                        MessageEntity(
                            id = msgId,
                            chatWith = from,
                            senderId = from,
                            content = text,
                            direction = "received",
                            timestamp = ts,
                            status = "received",
                            replyToId = replyObj?.optString("id", "") ?: "",
                            replyToText = replyObj?.optString("text", "") ?: "",
                            replyToSender = replyObj?.optString("sender", "") ?: ""
                        )
                    )
                    val inThisChat = isForeground && activeChatId.equals(from, ignoreCase = true)
                    updateContactLastMessage(from, text, ts, incrementUnread = !inThisChat)
                    if (inThisChat) {
                        playChime()
                        sendReadReceipt(from, msgId)
                    } else {
                        NotificationHelper.postMessageNotification(context, msgId, from, text)
                    }
                }
                "media" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    var mediaUrl = payload.optString("url", "")
                    if (mediaUrl.startsWith("/")) mediaUrl = "${VirgoApiClient.BASE_URL}$mediaUrl"
                    if (mediaUrl.isBlank()) return

                    val mediaType = payload.optString("mediaType", "image")
                    val fileName = payload.optString("fileName", "attachment")
                    val fileSize = payload.optLong("fileSize", 0L)

                    db.messageDao().upsert(
                        MessageEntity(
                            id = msgId,
                            chatWith = from,
                            senderId = from,
                            content = mediaUrl,
                            direction = "received",
                            mediaType = mediaType,
                            fileName = fileName,
                            fileSize = fileSize,
                            timestamp = ts,
                            status = "received"
                        )
                    )
                    val preview = when (mediaType) {
                        "image" -> "📷 Photo"
                        "video" -> "🎥 Video"
                        "audio" -> "🎵 Voice note"
                        else -> "📄 $fileName"
                    }
                    val inThisChat = isForeground && activeChatId.equals(from, ignoreCase = true)
                    updateContactLastMessage(from, preview, ts, incrementUnread = !inThisChat)
                    if (inThisChat) {
                        playChime()
                        sendReadReceipt(from, msgId)
                    } else {
                        NotificationHelper.postMessageNotification(context, msgId, from, preview)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("VirgoWS", "Parse error: ${e.message}")
        }
    }

    private suspend fun updateContactLastMessage(
        peerId: String,
        preview: String,
        ts: Long,
        incrementUnread: Boolean
    ) {
        val existing = db.contactDao().getById(peerId)
        val updated = (existing ?: ContactEntity(userId = peerId, displayName = peerId)).copy(
            lastMessage = preview,
            lastMessageTime = ts,
            unreadCount = if (incrementUnread) (existing?.unreadCount ?: 0) + 1 else (existing?.unreadCount ?: 0)
        )
        db.contactDao().upsert(updated)
    }
}
