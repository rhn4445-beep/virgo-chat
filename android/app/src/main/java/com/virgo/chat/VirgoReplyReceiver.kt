package com.virgo.chat

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.data.local.VirgoDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class VirgoReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val remoteInput = RemoteInput.getResultsFromIntent(intent) ?: return
        val replyText = remoteInput.getCharSequence("key_text_reply")?.toString()?.trim().orEmpty()
        val peerId = intent.getStringExtra("reply_peer").orEmpty().trim()
        val notifId = intent.getIntExtra("notif_id", 0)
        val notifTag = intent.getStringExtra("notif_tag")
        if (replyText.isBlank() || peerId.isBlank()) return

        val prefs = context.getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE)
        val myUserId = prefs.getString("userId", "").orEmpty().trim()

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val ws = VirgoWebSocketManagerHolder.active
                if (ws != null) {
                    ws.sendTextMessage(peerId, replyText, null)
                } else {
                    val db = VirgoDatabase.getInstance(context)
                    db.messageDao().upsert(
                        MessageEntity(
                            id = "msg_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
                            chatWith = peerId,
                            senderId = myUserId,
                            content = replyText,
                            direction = "sent",
                            timestamp = System.currentTimeMillis(),
                            status = "pending"
                        )
                    )
                }
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null && notifId != 0) {
                    val repliedNotif = NotificationCompat.Builder(context, "virgo_messages_v2")
                        .setSmallIcon(R.drawable.ic_stat_virgo)
                        .setContentTitle(peerId)
                        .setContentText("You: $replyText")
                        .setColor(0xFF008069.toInt())
                        .setAutoCancel(true)
                        .build()
                    if (notifTag != null) nm.notify(notifTag, notifId, repliedNotif)
                    else nm.notify(notifId, repliedNotif)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object VirgoWebSocketManagerHolder {
    @Volatile
    var active: com.virgo.chat.data.network.VirgoWebSocketManager? = null
}
