package com.assistant.gemini.memory

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.sync.MemoryAutoBackupWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class MergeMemoryResult(
    val insertedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int
) {
    fun summary(): String =
        "Merged memories: +$insertedCount new, $updatedCount updated, $skippedCount unchanged."
}

/**
 * High-level repository over [MemoryDatabase] that survives database close/reopen cycles
 * during Google Drive or local `.db` restore/merge operations.
 */
class MemoryRepository(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val _facts = MutableStateFlow<List<MemoryFact>>(emptyList())
    val facts: StateFlow<List<MemoryFact>> = _facts.asStateFlow()

    private fun dao(): MemoryDao = MemoryDatabase.getInstance(context).memoryDao()

    suspend fun refreshFacts(): List<MemoryFact> = withContext(Dispatchers.IO) {
        val list = runCatching { dao().getAllFacts() }.getOrDefault(emptyList())
        _facts.value = list
        list
    }

    suspend fun getTopFacts(limit: Int = 25): List<MemoryFact> = withContext(Dispatchers.IO) {
        runCatching { dao().getTopFacts(limit) }.getOrDefault(emptyList())
    }

    suspend fun searchFacts(query: String, limit: Int = 15): List<MemoryFact> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext getTopFacts(limit)
        runCatching { dao().searchFacts(trimmed, limit) }.getOrDefault(emptyList())
    }

    suspend fun formatForSystemPrompt(limit: Int = 25): String {
        if (!preferences.memoryPromptInjectionEnabled) return ""
        val top = getTopFacts(limit)
        if (top.isEmpty()) return ""
        return buildString {
            appendLine("### Learned User Preferences, Aliases & Rules (persistent onboard memory):")
            top.forEach { fact ->
                appendLine("- [${MemoryCategory.normalize(fact.category)}] ${fact.factText}")
            }
        }.trim()
    }

    suspend fun upsertFact(
        category: String,
        factText: String,
        sourceContext: String = "",
        confidence: Float = 1.0f,
        triggerAutoBackup: Boolean = true
    ): MemoryFact = withContext(Dispatchers.IO) {
        val cleanText = factText.trim().replace(Regex("\\s+"), " ")
        val cleanCat = MemoryCategory.normalize(category)
        val existing = dao().findByExactText(cleanText)
        val fact = if (existing != null) {
            existing.copy(
                category = cleanCat,
                sourceContext = sourceContext.ifBlank { existing.sourceContext },
                confidence = maxOf(existing.confidence, confidence.coerceIn(0.1f, 1.0f)),
                updatedAt = System.currentTimeMillis()
            )
        } else {
            MemoryFact(
                category = cleanCat,
                factText = cleanText,
                sourceContext = sourceContext.take(240),
                confidence = confidence.coerceIn(0.1f, 1.0f),
                updatedAt = System.currentTimeMillis()
            )
        }
        val rowId = dao().upsert(fact)
        refreshFacts()
        AppLogger.info("Memory", "Saved memory [$cleanCat]: $cleanText")
        if (triggerAutoBackup) {
            MemoryAutoBackupWorker.enqueueIfEnabled(context, preferences)
        }
        fact.copy(id = if (fact.id > 0L) fact.id else rowId)
    }

    suspend fun updateExistingFact(fact: MemoryFact): Unit = withContext(Dispatchers.IO) {
        val updated = fact.copy(
            category = MemoryCategory.normalize(fact.category),
            factText = fact.factText.trim(),
            updatedAt = System.currentTimeMillis()
        )
        dao().upsert(updated)
        refreshFacts()
        MemoryAutoBackupWorker.enqueueIfEnabled(context, preferences)
    }

    suspend fun deleteFact(fact: MemoryFact): Unit = withContext(Dispatchers.IO) {
        dao().delete(fact)
        refreshFacts()
        AppLogger.info("Memory", "Deleted memory id=${fact.id}: ${fact.factText}")
        MemoryAutoBackupWorker.enqueueIfEnabled(context, preferences)
    }

    suspend fun clearAllFacts(): Unit = withContext(Dispatchers.IO) {
        dao().clearAll()
        refreshFacts()
        AppLogger.info("Memory", "Cleared all local memory facts.")
    }

    /**
     * Merges facts from an external SQLite `assistant_memory.db` file into this device's
     * Room database WITHOUT deleting or overwriting local-only rules.
     * Supports both full schema (`sourceContext`) and minimal schema (without `sourceContext`).
     */
    suspend fun mergeFromExternalDbFile(sourceDbFile: File): Result<MergeMemoryResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(isValidSqliteFile(sourceDbFile)) {
                    "Selected file is not a valid SQLite memory database."
                }
                val incoming = readFactsFromSqliteFile(sourceDbFile)
                var inserted = 0
                var updated = 0
                var skipped = 0

                val currentDao = dao()
                for (row in incoming) {
                    val cleanText = row.factText.trim()
                    if (cleanText.isEmpty()) {
                        skipped++
                        continue
                    }
                    val existing = currentDao.findByExactText(cleanText)
                    if (existing == null) {
                        currentDao.upsert(
                            MemoryFact(
                                category = MemoryCategory.normalize(row.category),
                                factText = cleanText,
                                sourceContext = row.sourceContext,
                                confidence = row.confidence,
                                updatedAt = row.updatedAt
                            )
                        )
                        inserted++
                    } else if (row.updatedAt > existing.updatedAt) {
                        currentDao.upsert(
                            existing.copy(
                                category = MemoryCategory.normalize(row.category),
                                sourceContext = row.sourceContext.ifBlank { existing.sourceContext },
                                confidence = maxOf(existing.confidence, row.confidence),
                                updatedAt = row.updatedAt
                            )
                        )
                        updated++
                    } else {
                        skipped++
                    }
                }
                refreshFacts()
                val res = MergeMemoryResult(inserted, updated, skipped)
                AppLogger.info("Memory", res.summary())
                res
            }
        }

    /**
     * Exports a clean atomic copy of `assistant_memory.db` to any user-chosen SAF destination
     * (Local storage, Google Drive app, Nextcloud, MEGA, Syncthing, etc.).
     */
    suspend fun exportLocalDbToUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            // Ensure database exists first
            MemoryDatabase.getInstance(context).memoryDao().count()
            val dbFile = context.getDatabasePath(MemoryDatabase.DB_NAME)
            require(dbFile.exists()) { "Local memory database does not exist yet." }

            MemoryDatabase.closeAndReset()
            try {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    FileInputStream(dbFile).use { input ->
                        input.copyTo(out)
                    }
                    out.flush()
                } ?: throw IllegalStateException("Could not open target URI for writing.")
                "Exported ${dbFile.name} (${dbFile.length()} bytes)."
            } finally {
                MemoryDatabase.getInstance(context)
                refreshFacts()
            }
        }
    }

    /**
     * Imports (replace or merge) a `.db` memory file picked via Android Storage Access Framework.
     */
    suspend fun importLocalDbFromUri(uri: Uri, mergeOnly: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tempFile = File(context.cacheDir, "local_memory_import.db")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { out ->
                        input.copyTo(out)
                        out.flush()
                    }
                } ?: throw IllegalStateException("Could not read selected file.")

                try {
                    require(isValidSqliteFile(tempFile)) {
                        "Selected file is not a valid SQLite database (.db)."
                    }
                    if (mergeOnly) {
                        val merged = mergeFromExternalDbFile(tempFile).getOrThrow()
                        merged.summary()
                    } else {
                        replaceLocalDatabaseFile(tempFile)
                        val total = refreshFacts().size
                        "Restored memory database ($total learned facts)."
                    }
                } finally {
                    runCatching { tempFile.delete() }
                }
            }
        }

    suspend fun replaceLocalDatabaseFile(sourceDbFile: File) = withContext(Dispatchers.IO) {
        require(isValidSqliteFile(sourceDbFile)) {
            "Downloaded file is not a valid SQLite database."
        }
        MemoryDatabase.closeAndReset()
        try {
            val targetDb = context.getDatabasePath(MemoryDatabase.DB_NAME)
            targetDb.parentFile?.mkdirs()
            sourceDbFile.copyTo(targetDb, overwrite = true)
            File(targetDb.path + "-journal").delete()
            File(targetDb.path + "-wal").delete()
            File(targetDb.path + "-shm").delete()
        } finally {
            MemoryDatabase.getInstance(context)
            refreshFacts()
        }
    }

    private fun readFactsFromSqliteFile(dbFile: File): List<MemoryFact> {
        val result = mutableListOf<MemoryFact>()
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        db.use { sqlite ->
            val columns = mutableSetOf<String>()
            sqlite.rawQuery("PRAGMA table_info(memory_facts)", null).use { colCursor ->
                val nameIdx = colCursor.getColumnIndex("name")
                while (colCursor.moveToNext()) {
                    if (nameIdx >= 0) columns += colCursor.getString(nameIdx)
                }
            }
            if ("factText" !in columns) {
                throw IllegalArgumentException("Database does not contain a 'memory_facts' table.")
            }
            val hasSource = "sourceContext" in columns
            val hasConfidence = "confidence" in columns
            val hasUpdatedAt = "updatedAt" in columns
            val hasCategory = "category" in columns

            val queryCols = buildList {
                if (hasCategory) add("category")
                add("factText")
                if (hasSource) add("sourceContext")
                if (hasConfidence) add("confidence")
                if (hasUpdatedAt) add("updatedAt")
            }.joinToString(", ")

            sqlite.rawQuery("SELECT $queryCols FROM memory_facts", null).use { cursor ->
                val catIdx = cursor.getColumnIndex("category")
                val textIdx = cursor.getColumnIndex("factText")
                val srcIdx = cursor.getColumnIndex("sourceContext")
                val confIdx = cursor.getColumnIndex("confidence")
                val updIdx = cursor.getColumnIndex("updatedAt")

                while (cursor.moveToNext()) {
                    val factText = if (textIdx >= 0) cursor.getString(textIdx).orEmpty() else ""
                    if (factText.isBlank()) continue
                    result += MemoryFact(
                        category = if (catIdx >= 0) cursor.getString(catIdx).orEmpty() else MemoryCategory.GENERAL_FACT,
                        factText = factText,
                        sourceContext = if (srcIdx >= 0) cursor.getString(srcIdx).orEmpty() else "",
                        confidence = if (confIdx >= 0) cursor.getFloat(confIdx) else 1.0f,
                        updatedAt = if (updIdx >= 0) cursor.getLong(updIdx) else System.currentTimeMillis()
                    )
                }
            }
        }
        return result
    }

    companion object {
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

        fun isValidSqliteFile(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 100L) return false
            val header = ByteArray(16)
            val read = runCatching {
                FileInputStream(file).use { it.read(header) }
            }.getOrDefault(0)
            return read == 16 && header.contentEquals(SQLITE_MAGIC)
        }
    }
}
