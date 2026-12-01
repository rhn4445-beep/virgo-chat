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

    @Query("UPDATE messages SET reactions = :reactions WHERE id = :id")
    suspend fun updateReactions(id: String, reactions: String)

    @Query("UPDATE messages SET status = 'read' WHERE chatWith = :chatWith AND direction = 'sent'")
    suspend fun markAllSentRead(chatWith: String)

    @Query("SELECT * FROM messages WHERE direction = 'sent' AND status = 'pending' ORDER BY timestamp ASC")
    suspend fun getPendingOutbox(): List<MessageEntity>

    @Query("DELETE FROM messages WHERE chatWith = :chatWith")
    suspend fun deleteChat(chatWith: String)
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY lastMessageTime DESC, userId ASC")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE userId = :userId LIMIT 1")
    suspend fun getById(userId: String): ContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Query("UPDATE contacts SET unreadCount = 0 WHERE userId = :userId")
    suspend fun clearUnread(userId: String)

    @Query("UPDATE contacts SET isOnline = :isOnline, lastSeen = :lastSeen WHERE userId = :userId")
    suspend fun updatePresence(userId: String, isOnline: Boolean, lastSeen: Long)
}

@Dao
interface CallLogDao {
    @Query("SELECT * FROM call_logs ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<CallLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: CallLogEntity)
}

@Database(
    entities = [MessageEntity::class, ContactEntity::class, CallLogEntity::class],
    version = 2,
    exportSchema = false
)
abstract class VirgoDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun contactDao(): ContactDao
    abstract fun callLogDao(): CallLogDao

    companion object {
        @Volatile
        private var INSTANCE: VirgoDatabase? = null

        fun getInstance(context: Context): VirgoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VirgoDatabase::class.java,
                    "virgo_native.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
