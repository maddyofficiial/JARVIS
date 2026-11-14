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

/**
 * Local Room entity caching critical 'Jarvis' voice commands for fast recall and zero-latency
 * offline execution of common tasks (apps, battery/power status, hardware toggles, navigation, timers).
 */
@Entity(tableName = "cached_voice_commands")
data class CachedVoiceCommandEntity(
    @PrimaryKey val normalizedCommandKey: String,
    val displayPhrase: String,
    val actionCategory: String,
    val canonicalCommand: String,
    val cachedSpokenResponse: String,
    val hitCount: Int = 1,
    val isPinnedCritical: Boolean = false,
    val lastUsedAtMs: Long = System.currentTimeMillis()
)

/**
 * Local Room entity persisting 'Jarvis' voice & system task execution history with status,
 * offline/online badge, latency, and battery level at execution time.
 */
@Entity(tableName = "task_execution_history")
data class TaskExecutionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: String,
    val spokenOrTypedCommand: String,
    val actionCategory: String,
    val executionStatus: String,
    val resultSummary: String,
    val executedOffline: Boolean = false,
    val latencyMs: Long = 0L,
    val batteryLevelAtRun: Int = 100,
    val timestampMs: Long = System.currentTimeMillis()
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

    // --- CACHED VOICE COMMANDS (ROOM FAST RECALL & OFFLINE EXECUTION) ---

    @Query("SELECT * FROM cached_voice_commands ORDER BY isPinnedCritical DESC, hitCount DESC, lastUsedAtMs DESC LIMIT :limit")
    fun observeTopCachedVoiceCommands(limit: Int = 16): Flow<List<CachedVoiceCommandEntity>>

    @Query("SELECT * FROM cached_voice_commands WHERE normalizedCommandKey = :normalizedKey LIMIT 1")
    suspend fun findCachedVoiceCommand(normalizedKey: String): CachedVoiceCommandEntity?

    @Query(
        "SELECT * FROM cached_voice_commands " +
            "WHERE normalizedCommandKey LIKE '%' || :query || '%' OR displayPhrase LIKE '%' || :query || '%' " +
            "ORDER BY isPinnedCritical DESC, hitCount DESC LIMIT 10"
    )
    suspend fun searchCachedVoiceCommands(query: String): List<CachedVoiceCommandEntity>

    @Query("SELECT COUNT(*) FROM cached_voice_commands")
    suspend fun countCachedVoiceCommands(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedVoiceCommand(command: CachedVoiceCommandEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedVoiceCommands(commands: List<CachedVoiceCommandEntity>)

    @Query(
        "UPDATE cached_voice_commands " +
            "SET hitCount = hitCount + 1, lastUsedAtMs = :timestampMs " +
            "WHERE normalizedCommandKey = :normalizedKey"
    )
    suspend fun incrementCachedCommandHit(normalizedKey: String, timestampMs: Long = System.currentTimeMillis())

    // --- TASK EXECUTION HISTORY (ROOM AUDIT & FAST REPLAY) ---

    @Query("SELECT * FROM task_execution_history WHERE userId = :userId ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecentTaskHistory(userId: String, limit: Int = 25): Flow<List<TaskExecutionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTaskHistory(entry: TaskExecutionHistoryEntity)

    @Query("DELETE FROM task_execution_history WHERE userId = :userId")
    suspend fun clearTaskHistoryForUser(userId: String)
}

@Database(
    entities = [
        VaultNoteEntity::class,
        ChatMessageEntity::class,
        CachedVoiceCommandEntity::class,
        TaskExecutionHistoryEntity::class
    ],
    version = 2,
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
