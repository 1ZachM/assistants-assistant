package com.assistant.gemini.memory

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

object MemoryCategory {
    const val CONTACT_ALIAS = "CONTACT_ALIAS"
    const val ROUTING_PREF = "ROUTING_PREF"
    const val APP_RULE = "APP_RULE"
    const val CAPABILITY_KNOWLEDGE = "CAPABILITY_KNOWLEDGE"
    const val GENERAL_FACT = "GENERAL_FACT"

    val ALL = listOf(CONTACT_ALIAS, ROUTING_PREF, APP_RULE, CAPABILITY_KNOWLEDGE, GENERAL_FACT)

    fun normalize(raw: String?): String {
        val cleaned = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
        return when {
            cleaned in ALL -> cleaned
            cleaned.contains("CONTACT") || cleaned.contains("ALIAS") || cleaned.contains("PERSON") -> CONTACT_ALIAS
            cleaned.contains("ROUT") || cleaned.contains("NAV") || cleaned.contains("OSMAND") -> ROUTING_PREF
            cleaned.contains("CAPAB") || cleaned.contains("KNOWLEDGE") || cleaned.contains("GUIDE") || cleaned.contains("SKILL") -> CAPABILITY_KNOWLEDGE
            cleaned.contains("APP") || cleaned.contains("RULE") || cleaned.contains("TASK") -> APP_RULE
            else -> GENERAL_FACT
        }
    }

    fun label(category: String): String = when (normalize(category)) {
        CONTACT_ALIAS -> "Contact Alias"
        ROUTING_PREF -> "Routing Pref"
        APP_RULE -> "App Rule"
        CAPABILITY_KNOWLEDGE -> "Capability / Knowledge"
        else -> "General Fact"
    }
}

@Entity(tableName = "memory_facts")
data class MemoryFact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val factText: String,
    val sourceContext: String = "",
    val confidence: Float = 1.0f,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    fun observeAllFacts(): Flow<List<MemoryFact>>

    @Query("SELECT * FROM memory_facts ORDER BY confidence DESC, updatedAt DESC LIMIT :limit")
    suspend fun getTopFacts(limit: Int = 25): List<MemoryFact>

    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    suspend fun getAllFacts(): List<MemoryFact>

    @Query(
        "SELECT * FROM memory_facts " +
            "WHERE LOWER(factText) LIKE '%' || LOWER(:query) || '%' " +
            "OR LOWER(category) LIKE '%' || LOWER(:query) || '%' " +
            "ORDER BY updatedAt DESC LIMIT :limit"
    )
    suspend fun searchFacts(query: String, limit: Int = 15): List<MemoryFact>

    @Query("SELECT * FROM memory_facts WHERE LOWER(factText) = LOWER(:factText) LIMIT 1")
    suspend fun findByExactText(factText: String): MemoryFact?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: MemoryFact): Long

    @Delete
    suspend fun delete(fact: MemoryFact)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM memory_facts")
    suspend fun count(): Int
}

@Database(entities = [MemoryFact::class], version = 1, exportSchema = false)
abstract class MemoryDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao

    companion object {
        const val DB_NAME = "assistant_memory.db"

        @Volatile
        private var INSTANCE: MemoryDatabase? = null

        fun getInstance(context: Context): MemoryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): MemoryDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                MemoryDatabase::class.java,
                DB_NAME
            )
                // Critical: prevents -wal / -shm split sidecar files so Google Drive syncs
                // a single atomic assistant_memory.db file without losing recent learned facts.
                .setJournalMode(JournalMode.TRUNCATE)
                .build()
        }

        @Synchronized
        fun closeAndReset() {
            INSTANCE?.close()
            INSTANCE = null
        }
    }
}
