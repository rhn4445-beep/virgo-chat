package com.virgo.chat.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chatWith = :chatWith ORDER BY timestamp ASC")
    fun observeChatMessages(chatWith: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(msg: MessageEntity)

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE messages SET status = 'delivered', deliveredAt = CASE WHEN deliveredAt = 0 THEN :ts ELSE deliveredAt END WHERE id = :id")
    suspend fun markDelivered(id: String, ts: Long)

    @Query("UPDATE messages SET status = 'read', deliveredAt = CASE WHEN deliveredAt = 0 THEN :ts ELSE deliveredAt END, readAt = CASE WHEN readAt = 0 THEN :ts ELSE readAt END WHERE id = :id")
    suspend fun markRead(id: String, ts: Long)

    @Query("UPDATE messages SET reactions = :reactions WHERE id = :id")
    suspend fun updateReactions(id: String, reactions: String)

    @Query("UPDATE messages SET content = :newContent, isEdited = 1 WHERE id = :id")
    suspend fun updateEdited(id: String, newContent: String)

    @Query("UPDATE messages SET isDeleted = 1, content = 'This message was deleted', mediaType = null WHERE id = :id")
    suspend fun markDeleted(id: String)

    @Query("UPDATE messages SET isStarred = :starred WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean)

    @Query("SELECT * FROM messages WHERE isStarred = 1 ORDER BY timestamp DESC")
    fun observeStarred(): Flow<List<MessageEntity>>

    @Query("UPDATE messages SET content = :newContent WHERE id = :id")
    suspend fun updateContent(id: String, newContent: String)

    @Query("DELETE FROM messages WHERE chatWith = :chatWith AND timestamp < :cutoffTs")
    suspend fun purgeOlderThan(chatWith: String, cutoffTs: Long)

    @Query("UPDATE messages SET status = 'read', deliveredAt = CASE WHEN deliveredAt = 0 THEN :ts ELSE deliveredAt END, readAt = CASE WHEN readAt = 0 THEN :ts ELSE readAt END WHERE chatWith = :chatWith AND direction = 'sent'")
    suspend fun markAllSentRead(chatWith: String, ts: Long)

    @Query("SELECT * FROM messages WHERE direction = 'sent' AND status = 'pending' ORDER BY timestamp ASC")
    suspend fun getPendingOutbox(): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY timestamp ASC")
    suspend fun getAllMessagesOnce(): List<MessageEntity>

    @Query("DELETE FROM messages WHERE chatWith = :chatWith")
    suspend fun deleteChat(chatWith: String)

    @Query("UPDATE messages SET localPath = :localPath WHERE id = :id")
    suspend fun updateLocalPath(id: String, localPath: String)

    @Query("UPDATE messages SET localPath = ''")
    suspend fun clearAllLocalPaths()
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY isPinned DESC, lastMessageTime DESC, userId ASC")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts")
    suspend fun getAllContactsOnce(): List<ContactEntity>

    @Query("SELECT * FROM contacts WHERE userId = :userId LIMIT 1")
    suspend fun getById(userId: String): ContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Query("UPDATE contacts SET unreadCount = 0 WHERE userId = :userId")
    suspend fun clearUnread(userId: String)

    @Query("UPDATE contacts SET isOnline = :isOnline, lastSeen = :lastSeen WHERE userId = :userId")
    suspend fun updatePresence(userId: String, isOnline: Boolean, lastSeen: Long)

    @Query("UPDATE contacts SET isPinned = :pinned WHERE userId = :userId")
    suspend fun setPinned(userId: String, pinned: Boolean)

    @Query("UPDATE contacts SET isArchived = :archived WHERE userId = :userId")
    suspend fun setArchived(userId: String, archived: Boolean)

    @Query("UPDATE contacts SET isLocked = :locked WHERE userId = :userId")
    suspend fun setLocked(userId: String, locked: Boolean)

    @Query("UPDATE contacts SET disappearMs = :ms WHERE userId = :userId")
    suspend fun setDisappearMs(userId: String, ms: Long)

    @Query("UPDATE contacts SET isBlocked = :blocked WHERE userId = :userId")
    suspend fun setBlocked(userId: String, blocked: Boolean)

    @Query("UPDATE contacts SET draftText = :draft WHERE userId = :userId")
    suspend fun setDraftText(userId: String, draft: String)

    @Query("UPDATE contacts SET pinnedMessageId = :msgId, pinnedMessageText = :text WHERE userId = :userId")
    suspend fun setPinnedMessage(userId: String, msgId: String, text: String)

    @Query("DELETE FROM contacts WHERE userId = :userId")
    suspend fun deleteById(userId: String)
}

@Dao
interface CallLogDao {
    @Query("SELECT * FROM call_logs ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<CallLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: CallLogEntity)

    @Query("SELECT * FROM call_logs ORDER BY timestamp DESC")
    suspend fun getAllCallLogsOnce(): List<CallLogEntity>
}

@Dao
interface ScheduledMessageDao {
    @Query("SELECT * FROM scheduled_messages WHERE chatWith = :chatWith ORDER BY sendAt ASC")
    fun observeForChat(chatWith: String): Flow<List<ScheduledMessageEntity>>

    @Query("SELECT * FROM scheduled_messages WHERE sendAt <= :now ORDER BY sendAt ASC")
    suspend fun getDue(now: Long): List<ScheduledMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ScheduledMessageEntity)

    @Query("DELETE FROM scheduled_messages WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [MessageEntity::class, ContactEntity::class, CallLogEntity::class, ScheduledMessageEntity::class],
    version = 8,
    exportSchema = false
)
abstract class VirgoDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun contactDao(): ContactDao
    abstract fun callLogDao(): CallLogDao
    abstract fun scheduledMessageDao(): ScheduledMessageDao

    companion object {
        @Volatile
        private var INSTANCE: VirgoDatabase? = null

        private val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN deliveredAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN readAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN isBlocked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE contacts ADD COLUMN draftText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contacts ADD COLUMN pinnedMessageId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE contacts ADD COLUMN pinnedMessageText TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN localPath TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS scheduled_messages (id TEXT NOT NULL PRIMARY KEY, chatWith TEXT NOT NULL, content TEXT NOT NULL, sendAt INTEGER NOT NULL, createdAt INTEGER NOT NULL)"
                )
            }
        }

        fun getInstance(context: Context): VirgoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VirgoDatabase::class.java,
                    "virgo_native.db"
                ).addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
