package com.virgo.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.virgo.chat.data.network.VirgoApiClient
import java.util.concurrent.ConcurrentHashMap

class VirgoMessagingService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "VirgoFCM"
        private val seenCallIds = ConcurrentHashMap<String, Long>()
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
        val prefs = getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE)
        val userId = prefs.getString("userId", "").orEmpty().trim()
        if (userId.isNotEmpty()) {
            Thread {
                VirgoApiClient.registerFcmTokenSync(userId, token)
            }.start()
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        if (data.isEmpty()) return

        val msgId = data["id"].orEmpty()
        val from = (data["sender"] ?: data["from"]).orEmpty().ifBlank { "Virgo Contact" }
        val type = data["type"].orEmpty().ifBlank { "chat" }
        val callId = data["callId"].orEmpty().ifBlank { msgId }
        val text = data["text"].orEmpty().ifBlank { "New message" }

        val displayFrom = resolveContactName(from)
        Log.d(TAG, "FCM received type=$type from=$from ($displayFrom) id=$msgId")

        when {
            type == "call_request" || text.contains("Call...") -> {
                val now = System.currentTimeMillis()
                val dedupKey = callId.ifBlank { "${from}_$type" }
                val prev = seenCallIds[dedupKey]
                if (prev != null && (now - prev) < 60_000L) {
                    return
                }
                seenCallIds[dedupKey] = now
                if (!MainActivity.isAppInForeground && !VirgoForegroundService.isCallActive) {
                    NotificationHelper.postCallNotification(this, callId, displayFrom, from, text)
                }
            }
            type == "call_ended" || type == "call_rejected" || type == "call_accepted" -> {
                if (callId.isNotBlank()) {
                    seenCallIds[callId] = System.currentTimeMillis()
                }
                NotificationHelper.cancelCallNotification(this)
            }
            text.contains("Missed Voice Call") || text.contains("Missed Video Call") -> {
                NotificationHelper.cancelCallNotification(this)
                NotificationHelper.postMissedCallNotification(this, displayFrom, text)
            }
            else -> {
                if (!MainActivity.isAppInForeground) {
                    NotificationHelper.postMessageNotification(this, msgId, displayFrom, text)
                }
            }
        }
    }

    private fun resolveContactName(senderId: String): String {
        if (senderId.isBlank()) return "Virgo Contact"
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return senderId
        }
        val digits = senderId.replace(Regex("[^0-9]"), "")
        if (digits.length < 10) return senderId
        val targetKey = digits.takeLast(10)

        return runCatching {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val num = if (numIdx >= 0) cursor.getString(numIdx) else null
                    if (name.isNullOrBlank() || num.isNullOrBlank()) continue
                    val cDigits = num.replace(Regex("[^0-9]"), "")
                    if (cDigits.length >= 10 && cDigits.takeLast(10) == targetKey) {
                        return@runCatching name.trim()
                    }
                }
            }
            senderId
        }.getOrDefault(senderId)
    }
}
