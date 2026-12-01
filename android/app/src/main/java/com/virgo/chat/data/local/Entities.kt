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
    val isEdited: Boolean = false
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
    val lastMessageTime: Long = 0L
)
