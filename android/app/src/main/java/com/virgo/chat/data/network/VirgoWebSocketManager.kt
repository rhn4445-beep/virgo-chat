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
import com.virgo.chat.util.MediaCacheHelper
import com.virgo.chat.util.VirgoCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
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
    private val crypto = VirgoCrypto(context)
    private data class PendingEncrypted(val msgId: String, val from: String, val ct: String, val iv: String)
    private val pendingCiphertextQueue = java.util.Collections.synchronizedList(mutableListOf<PendingEncrypted>())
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

    private val _typingPeer = MutableStateFlow("")
    val typingPeer: StateFlow<String> = _typingPeer
    private var typingClearJob: Job? = null

    data class ChatWatchEvent(
        val from: String,
        val action: String,
        val url: String = "",
        val positionMs: Long = 0L
    )

    companion object {
        private val _chatWatchEvents = MutableSharedFlow<ChatWatchEvent>(extraBufferCapacity = 16)
        val chatWatchEvents: SharedFlow<ChatWatchEvent> = _chatWatchEvents
        private var sendChatWatchFn: ((String, String, String, Long) -> Unit)? = null

        fun sendChatWatchSignal(peerId: String, action: String, url: String = "", positionMs: Long = 0L) {
            sendChatWatchFn?.invoke(peerId, action, url, positionMs)
        }
    }

    init {
        sendChatWatchFn = { peerId, action, url, posMs ->
            val target = peerId.trim().lowercase()
            if (target.isNotBlank() && currentUserId.isNotBlank()) {
                sendSignalJson(JSONObject().apply {
                    put("id", "cw-${System.currentTimeMillis()}")
                    put("from", currentUserId)
                    put("to", target)
                    put("type", "chat_watch")
                    put("payload", JSONObject().apply {
                        put("action", action)
                        put("url", url)
                        put("positionMs", posMs)
                    })
                }.toString())
            }
        }
    }

    fun connect(userId: String, token: String) {
        val cleanId = userId.trim().lowercase()
        if (cleanId.isBlank()) return
        if (currentUserId == cleanId && webSocket != null && _connectionState.value == "Connected") return

        currentUserId = cleanId
        currentToken = token
        disconnectInternal()

        _connectionState.value = "Connecting..."
        val url = "${VirgoApiClient.WS_BASE_URL}/ws?userId=${Uri.encode(cleanId)}&client=android" +
            if (token.isNotBlank()) "&token=${Uri.encode(token)}" else ""

        val req = Request.Builder().url(url).build()
        webSocket = VirgoApiClient.wsHttpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                _connectionState.value = "Connected"
                Log.d("VirgoWS", "Connected as $cleanId")
                ws.send(JSONObject().apply {
                    put("type", "fetch_offline")
                    put("from", cleanId)
                }.toString())
                for (pkt in pendingSignalPackets) {
                    ws.send(pkt)
                }
                pendingSignalPackets.clear()
                startHeartbeat(ws)
                scope.launch {
                    flushPendingOutbox()
                    pullPendingMessagesHttp(cleanId, token)
                }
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
                _connectionState.value = if (response?.code == 401) "Session Expired (Re-login)" else "Offline"
                heartbeatJob?.cancel()
                Log.w("VirgoWS", "WS failure (${response?.code}): ${t.message}")
                scheduleReconnect()
            }
        })
    }

    fun ensureConnectedAndSync(userId: String, token: String) {
        val cleanId = userId.trim().lowercase()
        if (cleanId.isBlank()) return
        val ws = webSocket
        if (ws == null || _connectionState.value != "Connected" || currentUserId != cleanId) {
            connect(cleanId, token)
            return
        }
        val sent = runCatching {
            ws.send(JSONObject().apply {
                put("type", "fetch_offline")
                put("from", cleanId)
            }.toString())
        }.getOrDefault(false)
        if (!sent) {
            _connectionState.value = "Disconnected"
            connect(cleanId, token)
        } else {
            scope.launch {
                pullPendingMessagesHttp(cleanId, token)
                syncGroupsFromServer(cleanId)
                processDueScheduledMessages()
            }
        }
    }

    suspend fun syncGroupsFromServer(userId: String) {
        val groups = VirgoApiClient.getGroups(userId)
        for ((gid, gName, members) in groups) {
            val existing = db.contactDao().getById(gid)
            if (existing == null) {
                db.contactDao().upsert(
                    ContactEntity(
                        userId = gid,
                        displayName = gName,
                        about = "${members.size} members",
                        lastMessageTime = System.currentTimeMillis()
                    )
                )
            } else if (existing.displayName != gName || existing.about.isBlank()) {
                db.contactDao().upsert(existing.copy(displayName = gName, about = "${members.size} members"))
            }
        }
    }

    suspend fun processDueScheduledMessages() {
        val due = runCatching { db.scheduledMessageDao().getDue(System.currentTimeMillis()) }.getOrDefault(emptyList())
        for (item in due) {
            sendTextMessage(item.chatWith, item.content)
            db.scheduledMessageDao().deleteById(item.id)
        }
    }

    private suspend fun pullPendingMessagesHttp(userId: String, token: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val url = "${VirgoApiClient.BASE_URL}/api/messages/pull?userId=${Uri.encode(userId)}&client=android" +
                if (token.isNotBlank()) "&token=${Uri.encode(token)}" else ""
            val req = Request.Builder().url(url).get().build()
            VirgoApiClient.httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use
                val arr = JSONObject(res.body?.string().orEmpty()).optJSONArray("messages") ?: return@use
                for (i in 0 until arr.length()) {
                    val raw = arr.optString(i)
                    if (raw.isNotBlank()) handleIncomingJson(raw)
                }
            }
        }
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
            val isGroup = target.startsWith("group:")
            val encrypted = if (isGroup) null else crypto.encrypt(target, text)
            val myJwk = crypto.exportPublicJwk()
            val payload = JSONObject().apply {
                if (isGroup) put("groupId", target)
                if (encrypted != null) {
                    put("ciphertext", encrypted.first)
                    put("iv", encrypted.second)
                    put("senderJwk", myJwk)
                } else {
                    if (!isGroup) sendKeyExchange(target, isAck = false)
                    put("text", text)
                    put("plain", true)
                    put("senderJwk", myJwk)
                }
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
        scope.launch {
            MediaCacheHelper.cacheMediaLocally(context, db, msgId, remoteUrl, fileName)
        }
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
                    if (target.startsWith("group:")) put("groupId", target)
                    put("url", remoteUrl)
                    put("mediaType", mediaType)
                    put("fileName", fileName)
                    put("fileSize", fileSize)
                })
            }.toString()
            val sent = runCatching { webSocket?.send(pkt) == true }.getOrDefault(false)
            if (!sent) {
                db.messageDao().updateStatus(msgId, "pending")
                ensureConnectedAndSync(currentUserId, currentToken)
            }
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

    private val pendingSignalPackets = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val launchedCallIds = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun sendSignalJson(json: String) {
        val ws = webSocket
        if (ws != null && _connectionState.value == "Connected") {
            ws.send(json)
        } else {
            pendingSignalPackets.add(json)
        }
    }

    fun handleIncomingCallIntent(peerId: String, callId: String, callType: String, autoAccept: Boolean = false) {
        val cleanPeer = peerId.trim().lowercase()
        if (cleanPeer.isBlank()) return
        val cleanCid = callId.ifBlank { "call-${System.currentTimeMillis()}" }
        launchCallUi(cleanPeer, cleanCid, callType.ifBlank { "audio" }, isIncoming = true, autoAccept = autoAccept)
    }

    private fun launchCallUi(peerId: String, callId: String, callType: String, isIncoming: Boolean, autoAccept: Boolean = false) {
        val now = System.currentTimeMillis()
        val prevLaunch = launchedCallIds[callId]
        if (prevLaunch != null && (now - prevLaunch) < 30_000L) {
            return
        }
        launchedCallIds[callId] = now
        VirgoCallActivity.onAcceptCallback = { peer, cid ->
            sendSignalJson(JSONObject().apply {
                put("id", cid)
                put("from", currentUserId)
                put("to", peer)
                put("type", "call_accepted")
                put("payload", JSONObject().apply { put("callId", cid) })
            }.toString())
        }
        VirgoCallActivity.onEndCallback = { peer, cid ->
            sendSignalJson(JSONObject().apply {
                put("id", cid)
                put("from", currentUserId)
                put("to", peer)
                put("type", if (isIncoming) "call_rejected" else "call_ended")
                put("payload", JSONObject().apply { put("callId", cid) })
            }.toString())
        }
        VirgoCallActivity.onSendOfferCallback = { peer, cid, ctype, sdp ->
            sendSignalJson(JSONObject().apply {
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
            sendSignalJson(JSONObject().apply {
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
            sendSignalJson(JSONObject().apply {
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
        VirgoCallActivity.onSendWatchTogetherCallback = { peer, cid, action, url, posMs ->
            sendSignalJson(JSONObject().apply {
                put("id", "wt-${System.currentTimeMillis()}")
                put("from", currentUserId)
                put("to", peer)
                put("type", "watch_together")
                put("payload", JSONObject().apply {
                    put("callId", cid)
                    put("action", action)
                    put("url", url)
                    put("positionMs", posMs)
                })
            }.toString())
        }
        val intent = Intent(context, VirgoCallActivity::class.java).apply {
            putExtra("peerId", peerId)
            putExtra("callId", callId)
            putExtra("callType", callType)
            putExtra("isIncoming", isIncoming)
            putExtra("autoAccept", autoAccept)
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

    fun sendTyping(peerId: String) {
        webSocket?.send(JSONObject().apply {
            put("from", currentUserId)
            put("to", peerId.trim().lowercase())
            put("type", "typing")
            put("payload", JSONObject().apply { put("isTyping", true) })
        }.toString())
    }

    suspend fun sendPoll(peerId: String, question: String, options: List<String>) {
        val target = peerId.trim().lowercase()
        val pollId = "poll-${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val optsArr = org.json.JSONArray()
        options.forEachIndexed { idx, txt ->
            optsArr.put(JSONObject().apply {
                put("id", "opt-$idx")
                put("text", txt)
                put("votes", org.json.JSONArray())
            })
        }
        val pollJson = JSONObject().apply {
            put("id", pollId)
            put("question", question)
            put("options", optsArr)
        }
        db.messageDao().upsert(
            MessageEntity(
                id = pollId,
                chatWith = target,
                senderId = currentUserId,
                content = pollJson.toString(),
                direction = "sent",
                mediaType = "poll",
                timestamp = now,
                status = "sent"
            )
        )
        updateContactLastMessage(target, "📊 $question", now, incrementUnread = false)
        webSocket?.send(JSONObject().apply {
            put("id", pollId)
            put("from", currentUserId)
            put("to", target)
            put("type", "poll")
            put("timestamp", now)
            put("payload", pollJson)
        }.toString())
    }

    suspend fun votePoll(peerId: String, pollId: String, optionId: String) {
        applyPollVoteLocal(pollId, optionId, currentUserId)
        webSocket?.send(JSONObject().apply {
            put("from", currentUserId)
            put("to", peerId.trim().lowercase())
            put("type", "poll_vote")
            put("payload", JSONObject().apply {
                put("pollId", pollId)
                put("optionId", optionId)
                put("voterId", currentUserId)
            })
        }.toString())
    }

    private suspend fun applyPollVoteLocal(pollId: String, optionId: String, voterId: String) {
        val msg = db.messageDao().getById(pollId) ?: return
        val json = runCatching { JSONObject(msg.content) }.getOrNull() ?: return
        val opts = json.optJSONArray("options") ?: return
        for (i in 0 until opts.length()) {
            val opt = opts.optJSONObject(i) ?: continue
            val votes = opt.optJSONArray("votes") ?: org.json.JSONArray()
            val newVotes = org.json.JSONArray()
            var already = false
            for (v in 0 until votes.length()) {
                val u = votes.optString(v)
                if (u.equals(voterId, ignoreCase = true)) {
                    already = true
                } else {
                    newVotes.put(u)
                }
            }
            if (opt.optString("id") == optionId && !already) {
                newVotes.put(voterId)
            }
            opt.put("votes", newVotes)
        }
        db.messageDao().updateContent(pollId, json.toString())
    }

    suspend fun sendLocation(peerId: String, lat: Double, lng: Double) {
        val target = peerId.trim().lowercase()
        val msgId = "loc-${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val locJson = JSONObject().apply {
            put("msgId", msgId)
            put("lat", lat)
            put("lng", lng)
        }
        db.messageDao().upsert(
            MessageEntity(
                id = msgId,
                chatWith = target,
                senderId = currentUserId,
                content = locJson.toString(),
                direction = "sent",
                mediaType = "location",
                timestamp = now,
                status = "sent"
            )
        )
        updateContactLastMessage(target, "📍 Location", now, incrementUnread = false)
        webSocket?.send(JSONObject().apply {
            put("id", msgId)
            put("from", currentUserId)
            put("to", target)
            put("type", "location")
            put("timestamp", now)
            put("payload", locJson)
        }.toString())
    }

    suspend fun sendViewOnce(peerId: String, remoteUrl: String, fileName: String, fileSize: Long) {
        val target = peerId.trim().lowercase()
        val msgId = "vo-${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val voJson = JSONObject().apply {
            put("msgId", msgId)
            put("url", remoteUrl)
            put("innerType", "image")
            put("opened", false)
            put("fileName", fileName)
            put("fileSize", fileSize)
        }
        db.messageDao().upsert(
            MessageEntity(
                id = msgId,
                chatWith = target,
                senderId = currentUserId,
                content = voJson.toString(),
                direction = "sent",
                mediaType = "view_once",
                fileName = fileName,
                fileSize = fileSize,
                timestamp = now,
                status = "sent"
            )
        )
        updateContactLastMessage(target, "① View Once Photo", now, incrementUnread = false)
        webSocket?.send(JSONObject().apply {
            put("id", msgId)
            put("from", currentUserId)
            put("to", target)
            put("type", "view_once")
            put("timestamp", now)
            put("payload", voJson)
        }.toString())
    }

    suspend fun markViewOnceOpened(peerId: String, msgId: String) {
        val msg = db.messageDao().getById(msgId) ?: return
        val json = runCatching { JSONObject(msg.content) }.getOrNull() ?: return
        json.put("opened", true)
        json.put("url", "")
        db.messageDao().updateContent(msgId, json.toString())
        webSocket?.send(JSONObject().apply {
            put("from", currentUserId)
            put("to", peerId.trim().lowercase())
            put("type", "view_once_opened")
            put("payload", JSONObject().apply { put("msgId", msgId) })
        }.toString())
    }

    fun sendKeyExchange(peerId: String, isAck: Boolean = false) {
        val target = peerId.trim().lowercase()
        if (target.isBlank() || currentUserId.isBlank()) return
        val myJwk = crypto.exportPublicJwk()
        webSocket?.send(JSONObject().apply {
            put("id", "key-${System.currentTimeMillis()}")
            put("from", currentUserId)
            put("to", target)
            put("type", if (isAck) "key_exchange_ack" else "key_exchange")
            put("payload", JSONObject().apply {
                put("jwk", myJwk)
                put("senderJwk", myJwk)
            })
        }.toString())
    }

    fun sendReadReceipt(peerId: String, msgId: String? = null) {
        val prefs = context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("privacy_read_receipts", true)) return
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
            val rawFrom = env.optString("from", "").trim().lowercase()
            val from = if (!rawFrom.contains("@") && !rawFrom.startsWith("group-")) {
                val digits = rawFrom.filter { it.isDigit() }
                if (digits.length >= 10) digits.takeLast(10) else rawFrom
            } else rawFrom
            val msgId = env.optString("id", "").ifBlank { "in-${System.currentTimeMillis()}" }
            val rawTs = env.optLong("timestamp", 0L)
            val ts = if (rawTs <= 0L) System.currentTimeMillis() else rawTs

            when (type) {
                "heartbeat_ack", "app_version" -> return
                "ack" -> if (msgId.isNotBlank()) db.messageDao().updateStatus(msgId, "sent")
                "delivery_receipt" -> if (msgId.isNotBlank()) db.messageDao().markDelivered(msgId, System.currentTimeMillis())
                "read_receipt" -> {
                    val payload = env.optJSONObject("payload")
                    val now = System.currentTimeMillis()
                    if (payload?.optBoolean("all", false) == true && from.isNotBlank()) {
                        db.messageDao().markAllSentRead(from, now)
                    } else if (msgId.isNotBlank()) {
                        db.messageDao().markRead(msgId, now)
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
                    if (db.contactDao().getById(from)?.isBlocked == true) return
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
                "watch_together" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val action = payload.optString("action", "")
                    val url = payload.optString("url", "")
                    val posMs = payload.optLong("positionMs", 0L)
                    if (action.isNotBlank()) {
                        VirgoCallActivity.activeInstance?.onRemoteWatchTogether(action, url, posMs)
                    }
                }
                "chat_watch" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val action = payload.optString("action", "")
                    val url = payload.optString("url", "")
                    val posMs = payload.optLong("positionMs", 0L)
                    if (action.isNotBlank() && from.isNotBlank()) {
                        _chatWatchEvents.tryEmit(ChatWatchEvent(from, action, url, posMs))
                    }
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
                "typing" -> {
                    if (from.isNotBlank()) {
                        _typingPeer.value = from
                        typingClearJob?.cancel()
                        typingClearJob = scope.launch {
                            delay(3_000)
                            if (_typingPeer.value == from) _typingPeer.value = ""
                        }
                    }
                }
                "poll" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    val pollId = payload.optString("id", msgId)
                    val q = payload.optString("question", "Poll")
                    db.messageDao().upsert(
                        MessageEntity(
                            id = pollId,
                            chatWith = from,
                            senderId = from,
                            content = payload.toString(),
                            direction = "received",
                            mediaType = "poll",
                            timestamp = ts,
                            status = "received"
                        )
                    )
                    val inThisChat = isForeground && activeChatId.equals(from, ignoreCase = true)
                    updateContactLastMessage(from, "📊 $q", ts, incrementUnread = !inThisChat)
                    if (!inThisChat) NotificationHelper.postMessageNotification(context, pollId, from, "📊 Poll: $q")
                }
                "poll_vote" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val pollId = payload.optString("pollId", "")
                    val optId = payload.optString("optionId", "")
                    val voter = payload.optString("voterId", from)
                    if (pollId.isNotBlank() && optId.isNotBlank()) {
                        applyPollVoteLocal(pollId, optId, voter)
                    }
                }
                "location" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    val locId = payload.optString("msgId", msgId)
                    db.messageDao().upsert(
                        MessageEntity(
                            id = locId,
                            chatWith = from,
                            senderId = from,
                            content = payload.toString(),
                            direction = "received",
                            mediaType = "location",
                            timestamp = ts,
                            status = "received"
                        )
                    )
                    val inThisChat = isForeground && activeChatId.equals(from, ignoreCase = true)
                    updateContactLastMessage(from, "📍 Location", ts, incrementUnread = !inThisChat)
                    if (!inThisChat) NotificationHelper.postMessageNotification(context, locId, from, "📍 Shared Location")
                }
                "view_once" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    val voId = payload.optString("msgId", msgId)
                    var u = payload.optString("url", "")
                    if (u.startsWith("/")) u = "${VirgoApiClient.BASE_URL}$u"
                    payload.put("url", u)
                    payload.put("opened", false)
                    db.messageDao().upsert(
                        MessageEntity(
                            id = voId,
                            chatWith = from,
                            senderId = from,
                            content = payload.toString(),
                            direction = "received",
                            mediaType = "view_once",
                            fileName = payload.optString("fileName", "photo.jpg"),
                            fileSize = payload.optLong("fileSize", 0L),
                            timestamp = ts,
                            status = "received"
                        )
                    )
                    val inThisChat = isForeground && activeChatId.equals(from, ignoreCase = true)
                    updateContactLastMessage(from, "① View Once Photo", ts, incrementUnread = !inThisChat)
                    if (!inThisChat) NotificationHelper.postMessageNotification(context, voId, from, "① View Once Media")
                }
                "view_once_opened" -> {
                    val payload = env.optJSONObject("payload") ?: return
                    val voId = payload.optString("msgId", "")
                    val m = db.messageDao().getById(voId) ?: return
                    val json = runCatching { JSONObject(m.content) }.getOrNull() ?: return
                    json.put("opened", true)
                    json.put("url", "")
                    db.messageDao().updateContent(voId, json.toString())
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
                "key_exchange", "key_exchange_ack" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    val peerJwk = payload.optJSONObject("jwk") ?: payload.optJSONObject("senderJwk")
                    if (peerJwk != null && crypto.deriveSharedKey(from, peerJwk)) {
                        if (type == "key_exchange") {
                            sendKeyExchange(from, isAck = true)
                        }
                        val drained = mutableListOf<PendingEncrypted>()
                        synchronized(pendingCiphertextQueue) {
                            val it = pendingCiphertextQueue.iterator()
                            while (it.hasNext()) {
                                val item = it.next()
                                if (item.from == from) {
                                    drained.add(item)
                                    it.remove()
                                }
                            }
                        }
                        for (item in drained) {
                            val plain = crypto.decrypt(from, item.ct, item.iv)
                            if (!plain.isNullOrBlank()) {
                                db.messageDao().updateContent(item.msgId, plain)
                                updateContactLastMessage(from, plain, System.currentTimeMillis(), incrementUnread = false)
                            }
                        }
                    }
                }
                "sync_chat" -> {
                    val toTarget = env.optString("to", "").trim().lowercase()
                    if (toTarget.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    val text = payload.optString("text", "").ifBlank { payload.optString("message", "") }
                    if (text.isBlank()) return
                    val chatKey = payload.optString("groupId").takeIf { it.startsWith("group:") } ?: toTarget
                    db.messageDao().upsert(
                        MessageEntity(
                            id = msgId,
                            chatWith = chatKey,
                            senderId = currentUserId,
                            content = text,
                            direction = "sent",
                            timestamp = ts,
                            status = "sent"
                        )
                    )
                    updateContactLastMessage(chatKey, text, ts, incrementUnread = false)
                }
                "sync_media" -> {
                    val toTarget = env.optString("to", "").trim().lowercase()
                    if (toTarget.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    var mediaUrl = payload.optString("url", "")
                    if (mediaUrl.startsWith("/")) mediaUrl = "${VirgoApiClient.BASE_URL}$mediaUrl"
                    if (mediaUrl.isBlank()) return
                    val mediaType = payload.optString("mediaType", "image")
                    val fileName = payload.optString("fileName", "attachment")
                    val fileSize = payload.optLong("fileSize", 0L)
                    val chatKey = payload.optString("groupId").takeIf { it.startsWith("group:") } ?: toTarget
                    db.messageDao().upsert(
                        MessageEntity(
                            id = msgId,
                            chatWith = chatKey,
                            senderId = currentUserId,
                            content = mediaUrl,
                            direction = "sent",
                            mediaType = mediaType,
                            fileName = fileName,
                            fileSize = fileSize,
                            timestamp = ts,
                            status = "sent"
                        )
                    )
                    scope.launch { MediaCacheHelper.cacheMediaLocally(context, db, msgId, mediaUrl, fileName) }
                }
                "chat" -> {
                    if (from.isBlank()) return
                    if (db.contactDao().getById(from)?.isBlocked == true) return
                    val payload = env.optJSONObject("payload") ?: return
                    val groupId = payload.optString("groupId", "")
                    val chatKey = if (groupId.startsWith("group:")) groupId else from
                    val senderJwk = payload.optJSONObject("senderJwk")
                    if (senderJwk != null) {
                        crypto.deriveSharedKey(from, senderJwk)
                    }
                    var text = payload.optString("text", "").ifBlank { payload.optString("message", "") }
                    if (text.isBlank() && payload.has("ciphertext") && payload.has("iv")) {
                        val ct = payload.optString("ciphertext", "")
                        val iv = payload.optString("iv", "")
                        val decrypted = crypto.decrypt(from, ct, iv)
                        if (!decrypted.isNullOrBlank()) {
                            text = decrypted
                        } else {
                            pendingCiphertextQueue.add(PendingEncrypted(msgId, from, ct, iv))
                            sendKeyExchange(from, isAck = false)
                            text = "🔒 Decrypting message..."
                        }
                    }
                    if (text.isBlank()) return

                    val replyObj = payload.optJSONObject("replyTo")
                    db.messageDao().upsert(
                        MessageEntity(
                            id = msgId,
                            chatWith = chatKey,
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
                    val inThisChat = isForeground && activeChatId.equals(chatKey, ignoreCase = true)
                    updateContactLastMessage(chatKey, text, ts, incrementUnread = !inThisChat)
                    if (inThisChat) {
                        playChime()
                        sendReadReceipt(from, msgId)
                    } else {
                        NotificationHelper.postMessageNotification(context, msgId, chatKey, text)
                    }
                }
                "media" -> {
                    if (from.isBlank()) return
                    val payload = env.optJSONObject("payload") ?: return
                    val groupId = payload.optString("groupId", "")
                    val chatKey = if (groupId.startsWith("group:")) groupId else from
                    var mediaUrl = payload.optString("url", "")
                    if (mediaUrl.startsWith("/")) mediaUrl = "${VirgoApiClient.BASE_URL}$mediaUrl"
                    if (mediaUrl.isBlank()) return

                    val mediaType = payload.optString("mediaType", "image")
                    val fileName = payload.optString("fileName", "attachment")
                    val fileSize = payload.optLong("fileSize", 0L)

                    db.messageDao().upsert(
                        MessageEntity(
                            id = msgId,
                            chatWith = chatKey,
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
                    scope.launch {
                        MediaCacheHelper.cacheMediaLocally(context, db, msgId, mediaUrl, fileName)
                    }
                    val preview = when (mediaType) {
                        "image" -> "📷 Photo"
                        "video" -> "🎥 Video"
                        "audio" -> "🎵 Voice note"
                        else -> "📄 $fileName"
                    }
                    val inThisChat = isForeground && activeChatId.equals(chatKey, ignoreCase = true)
                    updateContactLastMessage(chatKey, preview, ts, incrementUnread = !inThisChat)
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
