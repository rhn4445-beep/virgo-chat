package com.virgo.chat.util

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.virgo.chat.data.local.CallLogEntity
import com.virgo.chat.data.local.ContactEntity
import com.virgo.chat.data.local.MessageEntity
import com.virgo.chat.data.local.VirgoDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupHelper {
    private const val PREFIX = "VIRGO_BAK_V1:"

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val secret = passphrase.ifBlank { "virgo-default-backup-key" }.toCharArray()
        val spec = PBEKeySpec(secret, salt, 10000, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    suspend fun exportEncryptedBackupString(
        db: VirgoDatabase,
        passphrase: String
    ): Result<Pair<String, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val contacts = db.contactDao().getAllContactsOnce()
            val messages = db.messageDao().getAllMessagesOnce()
            val calls = db.callLogDao().getAllCallLogsOnce()

            val root = JSONObject().apply {
                put("version", 1)
                put("exportedAt", System.currentTimeMillis())
                put("contacts", JSONArray().apply {
                    contacts.forEach { c ->
                        put(JSONObject().apply {
                            put("userId", c.userId)
                            put("displayName", c.displayName)
                            put("about", c.about)
                            put("avatarUrl", c.avatarUrl)
                            put("lastSeen", c.lastSeen)
                            put("unreadCount", c.unreadCount)
                            put("lastMessage", c.lastMessage)
                            put("lastMessageTime", c.lastMessageTime)
                            put("isPinned", c.isPinned)
                            put("isArchived", c.isArchived)
                            put("isLocked", c.isLocked)
                            put("disappearMs", c.disappearMs)
                            put("isBlocked", c.isBlocked)
                            put("draftText", c.draftText)
                            put("pinnedMessageId", c.pinnedMessageId)
                            put("pinnedMessageText", c.pinnedMessageText)
                        })
                    }
                })
                put("messages", JSONArray().apply {
                    messages.forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id)
                            put("chatWith", m.chatWith)
                            put("senderId", m.senderId)
                            put("content", m.content)
                            put("direction", m.direction)
                            if (m.mediaType != null) put("mediaType", m.mediaType)
                            if (m.fileName != null) put("fileName", m.fileName)
                            put("fileSize", m.fileSize)
                            put("timestamp", m.timestamp)
                            put("status", m.status)
                            put("isDeleted", m.isDeleted)
                            put("isEdited", m.isEdited)
                            put("replyToId", m.replyToId)
                            put("replyToText", m.replyToText)
                            put("replyToSender", m.replyToSender)
                            put("reactions", m.reactions)
                            put("isStarred", m.isStarred)
                            put("deliveredAt", m.deliveredAt)
                            put("readAt", m.readAt)
                        })
                    }
                })
                put("callLogs", JSONArray().apply {
                    calls.forEach { cl ->
                        put(JSONObject().apply {
                            put("id", cl.id)
                            put("peerId", cl.peerId)
                            put("callType", cl.callType)
                            put("direction", cl.direction)
                            put("status", cl.status)
                            put("timestamp", cl.timestamp)
                        })
                    }
                })
            }

            val rng = SecureRandom()
            val salt = ByteArray(16).also { rng.nextBytes(it) }
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            }
            val ct = cipher.doFinal(root.toString().toByteArray(Charsets.UTF_8))
            val combined = ByteArray(salt.size + iv.size + ct.size)
            System.arraycopy(salt, 0, combined, 0, salt.size)
            System.arraycopy(iv, 0, combined, salt.size, iv.size)
            System.arraycopy(ct, 0, combined, salt.size + iv.size, ct.size)
            val encoded = PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
            Pair(encoded, messages.size)
        }
    }

    suspend fun exportEncryptedBackup(
        context: Context,
        db: VirgoDatabase,
        destUri: Uri,
        passphrase: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val (encoded, count) = exportEncryptedBackupString(db, passphrase).getOrThrow()
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                out.write(encoded.toByteArray(Charsets.UTF_8))
            } ?: error("Cannot open destination file")
            count
        }
    }

    suspend fun importEncryptedBackup(
        context: Context,
        db: VirgoDatabase,
        srcUri: Uri,
        passphrase: String
    ): Result<Triple<Int, Int, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(srcUri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: error("Cannot read backup file")
            importEncryptedBackupString(db, raw, passphrase).getOrThrow()
        }
    }

    suspend fun importEncryptedBackupString(
        db: VirgoDatabase,
        raw: String,
        passphrase: String
    ): Result<Triple<Int, Int, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            require(raw.startsWith(PREFIX)) { "Invalid Virgo backup file" }

            val combined = Base64.decode(raw.removePrefix(PREFIX).trim(), Base64.DEFAULT)
            require(combined.size > 28) { "Corrupted backup file" }
            val salt = combined.copyOfRange(0, 16)
            val iv = combined.copyOfRange(16, 28)
            val ct = combined.copyOfRange(28, combined.size)

            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            }
            val plain = String(cipher.doFinal(ct), Charsets.UTF_8)
            val root = JSONObject(plain)

            val contactsArr = root.optJSONArray("contacts") ?: JSONArray()
            for (i in 0 until contactsArr.length()) {
                val o = contactsArr.getJSONObject(i)
                db.contactDao().upsert(
                    ContactEntity(
                        userId = o.getString("userId"),
                        displayName = o.optString("displayName", ""),
                        about = o.optString("about", ""),
                        avatarUrl = o.optString("avatarUrl", ""),
                        lastSeen = o.optLong("lastSeen", 0L),
                        unreadCount = o.optInt("unreadCount", 0),
                        lastMessage = o.optString("lastMessage", ""),
                        lastMessageTime = o.optLong("lastMessageTime", 0L),
                        isPinned = o.optBoolean("isPinned", false),
                        isArchived = o.optBoolean("isArchived", false),
                        isLocked = o.optBoolean("isLocked", false),
                        disappearMs = o.optLong("disappearMs", 0L),
                        isBlocked = o.optBoolean("isBlocked", false),
                        draftText = o.optString("draftText", ""),
                        pinnedMessageId = o.optString("pinnedMessageId", ""),
                        pinnedMessageText = o.optString("pinnedMessageText", "")
                    )
                )
            }

            val msgsArr = root.optJSONArray("messages") ?: JSONArray()
            for (i in 0 until msgsArr.length()) {
                val o = msgsArr.getJSONObject(i)
                db.messageDao().upsert(
                    MessageEntity(
                        id = o.getString("id"),
                        chatWith = o.getString("chatWith"),
                        senderId = o.getString("senderId"),
                        content = o.getString("content"),
                        direction = o.getString("direction"),
                        mediaType = if (o.has("mediaType") && !o.isNull("mediaType")) o.getString("mediaType") else null,
                        fileName = if (o.has("fileName") && !o.isNull("fileName")) o.getString("fileName") else null,
                        fileSize = o.optLong("fileSize", 0L),
                        timestamp = o.optLong("timestamp", System.currentTimeMillis()),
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

            val callsArr = root.optJSONArray("callLogs") ?: JSONArray()
            for (i in 0 until callsArr.length()) {
                val o = callsArr.getJSONObject(i)
                db.callLogDao().upsert(
                    CallLogEntity(
                        id = o.getString("id"),
                        peerId = o.getString("peerId"),
                        callType = o.getString("callType"),
                        direction = o.getString("direction"),
                        status = o.getString("status"),
                        timestamp = o.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }

            Triple(contactsArr.length(), msgsArr.length(), callsArr.length())
        }
    }
}
