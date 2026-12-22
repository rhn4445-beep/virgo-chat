package com.virgo.chat.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatWith: String,
    val senderId: String,
    val content: String,
    val direction: String, // "sent" or "received"
    val mediaType: String? = null, // null, "image", "video", "audio", "file"
    val fileName: String? = null,
    val fileSize: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    val status: String = "sent", // "sending", "pending", "sent", "delivered", "read"
    val isDeleted: Boolean = false,
    val isEdited: Boolean = false,
    val replyToId: String = "",
    val replyToText: String = "",
    val replyToSender: String = "",
    val reactions: String = "", // comma-separated emojis e.g. "❤️,👍"
    val isStarred: Boolean = false,
    val deliveredAt: Long = 0L,
    val readAt: Long = 0L,
    val localPath: String = ""
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val userId: String,
    val displayName: String = "",
    val about: String = "",
    val avatarUrl: String = "",
    val isOnline: Boolean = false,
    val lastSeen: Long = 0L,
    val unreadCount: Int = 0,
    val lastMessage: String = "",
    val lastMessageTime: Long = 0L,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isLocked: Boolean = false,
    val disappearMs: Long = 0L,
    val isBlocked: Boolean = false,
    val draftText: String = "",
    val pinnedMessageId: String = "",
    val pinnedMessageText: String = ""
)

@Entity(tableName = "call_logs")
data class CallLogEntity(
    @PrimaryKey val id: String,
    val peerId: String,
    val callType: String, // "audio" or "video"
    val direction: String, // "outgoing" or "incoming"
    val status: String, // "completed", "missed", "rejected"
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "scheduled_messages")
data class ScheduledMessageEntity(
    @PrimaryKey val id: String,
    val chatWith: String,
    val content: String,
    val sendAt: Long,
    val createdAt: Long = System.currentTimeMillis()
)
