package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "vault_notes_local")
data class VaultNoteEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val fileName: String,
    val title: String,
    val category: String,
    val content: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_history_local")
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val role: String,
    val content: String,
    val modelUsed: String,
    val skillCommand: String,
    val groundingSummary: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Dao
interface JarvisVaultLocalDao {
    @Query("SELECT * FROM vault_notes_local WHERE userId = :userId ORDER BY updatedAtMs DESC")
    fun observeLocalNotes(userId: String): Flow<List<VaultNoteEntity>>

    @Query("SELECT * FROM vault_notes_local WHERE userId = :userId ORDER BY updatedAtMs DESC")
    suspend fun getLocalNotesSnapshot(userId: String): List<VaultNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: VaultNoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotes(notes: List<VaultNoteEntity>)

    @Query("DELETE FROM vault_notes_local WHERE id = :noteId")
    suspend fun deleteNoteById(noteId: String)

    @Query("DELETE FROM vault_notes_local WHERE userId = :userId")
    suspend fun clearAllNotesForUser(userId: String)

    @Query("SELECT * FROM chat_history_local WHERE userId = :userId ORDER BY createdAtMs ASC")
    fun observeLocalChatHistory(userId: String): Flow<List<ChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChatMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_history_local WHERE userId = :userId")
    suspend fun clearChatHistoryForUser(userId: String)
}

@Database(
    entities = [VaultNoteEntity::class, ChatMessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class JarvisLocalDatabase : RoomDatabase() {
    abstract fun vaultLocalDao(): JarvisVaultLocalDao

    companion object {
        @Volatile
        private var INSTANCE: JarvisLocalDatabase? = null

        fun getInstance(context: Context): JarvisLocalDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JarvisLocalDatabase::class.java,
                    "jarvis_vault_memory.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
