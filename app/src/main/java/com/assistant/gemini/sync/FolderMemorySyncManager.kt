package com.assistant.gemini.sync

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.memory.MemoryDatabase
import com.assistant.gemini.memory.MemoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FolderBackupEntry(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val folderLabel: String
)

data class MemoryDbSizeInfo(
    val localDbBytes: Long = 0L,
    val linkedFileBytes: Long? = null,
    val folderLatestBytes: Long? = null
)

/**
 * Everyday-user zero-OAuth Memory Database sync via Android Storage Access Framework (SAF).
 *
 * Works with whatever Google Drive account(s), Nextcloud, MEGA, OneDrive, or local storage
 * the user is already signed into on their phone — NO Google Cloud Console, OAuth Client ID,
 * or SHA-1 developer setup required!
 *
 * Supports two seamless modes:
 * 1. **Sync Folder (`ACTION_OPEN_DOCUMENT_TREE`)**: Writes both rolling `assistant_memory_latest.db`
 *    and timestamped `assistant_memory_YYYYMMDD_HHMM.db` (plus optional device/SharedMaster subfolders),
 *    and lists all `.db` snapshots for restore or merge.
 * 2. **Linked Google Drive / Cloud File (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`)**:
 *    Because Google Drive's Android document provider exposes file picking (for all signed-in
 *    Google accounts!) rather than tree picking on many devices, linking a Google Drive file once
 *    with persisted Read/Write permissions allows one-tap & automatic WorkManager backup/restore
 *    directly into the user's visible Google Drive folder!
 */
class FolderMemorySyncManager(
    private val context: Context,
    private val preferences: AppPreferences,
    private val memoryRepository: MemoryRepository
) {
    fun hasAnyEverydayTargetConfigured(): Boolean =
        preferences.memorySyncTreeUri.isNotBlank() || preferences.memorySyncLinkedFileUri.isNotBlank()

    fun activeTargetDescription(): String = when {
        preferences.memorySyncLinkedFileUri.isNotBlank() ->
            "Linked Cloud/Drive File: ${preferences.memorySyncLinkedFileLabel.ifBlank { "assistant_memory_latest.db" }}"
        preferences.memorySyncTreeUri.isNotBlank() -> {
            val base = preferences.memorySyncTreeLabel.ifBlank { "Selected Sync Folder" }
            val sub = DriveMemorySyncManager.sanitizeSubfolderName(preferences.driveMemorySubfolder)
            if (sub.isNotEmpty()) "Sync Folder: $base/$sub/" else "Sync Folder: $base/"
        }
        else -> "No sync folder or Google Drive file linked yet."
    }

    /**
     * Reads the current on-disk size of `assistant_memory.db` AND the saved size of the
     * linked Google Drive / cloud file and/or sync folder's `assistant_memory_latest.db`.
     */
    suspend fun readDatabaseSizes(): MemoryDbSizeInfo = withContext(Dispatchers.IO) {
        val dbFile = context.getDatabasePath(MemoryDatabase.DB_NAME)
        val localBytes = if (dbFile.exists()) dbFile.length() else 0L

        val linkedBytes: Long? = preferences.memorySyncLinkedFileUri
            .takeIf { it.isNotBlank() }
            ?.let { resolveUriSizeBytes(Uri.parse(it)) }

        val folderBytes: Long? = preferences.memorySyncTreeUri
            .takeIf { it.isNotBlank() }
            ?.let { treeStr ->
                runCatching {
                    val rootDir = DocumentFile.fromTreeUri(context, Uri.parse(treeStr)) ?: return@runCatching null
                    val targetDir = resolveOrCreateSubfolder(rootDir, preferences.driveMemorySubfolder)
                    val latestDoc = targetDir.findFile(DriveMemorySyncManager.LATEST_DB_NAME)
                    val size = latestDoc?.length() ?: -1L
                    if (size > 0L) size else null
                }.getOrNull()
            }

        MemoryDbSizeInfo(
            localDbBytes = localBytes,
            linkedFileBytes = linkedBytes,
            folderLatestBytes = folderBytes
        )
    }

    private fun resolveUriSizeBytes(uri: Uri): Long? = runCatching {
        val queried = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
        if (queried != null && queried > 0L) return@runCatching queried
        val docLen = DocumentFile.fromSingleUri(context, uri)?.length() ?: -1L
        if (docLen > 0L) docLen else null
    }.getOrNull()

    /**
     * Backs up `assistant_memory.db` cleanly (closing Room TRUNCATE journal first) to the
     * configured Linked Folder and/or Linked Google Drive file.
     *
     * Multi-device conflict protection:
     * Before uploading, if a valid `assistant_memory_latest.db` already exists in the shared
     * folder or linked Drive file, its facts are automatically merged into local Room first
     * so 2+ devices sharing the same folder combine learned facts instead of overwriting each other.
     */
    suspend fun backupNow(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val treeStr = preferences.memorySyncTreeUri
            val linkedFileStr = preferences.memorySyncLinkedFileUri
            require(treeStr.isNotBlank() || linkedFileStr.isNotBlank()) {
                "Pick a Sync Folder or Link a Google Drive File first."
            }

            // 1. Multi-device auto-merge BEFORE upload so Device A & Device B combine facts
            var preMergedNotes = 0
            if (linkedFileStr.isNotBlank()) {
                val targetUri = Uri.parse(linkedFileStr)
                val mergeRes = runCatching {
                    memoryRepository.importLocalDbFromUri(targetUri, mergeOnly = true)
                }.getOrNull()
                if (mergeRes?.isSuccess == true) preMergedNotes++
            }
            if (treeStr.isNotBlank()) {
                val treeUri = Uri.parse(treeStr)
                val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                val targetDir = rootDir?.let { resolveOrCreateSubfolder(it, preferences.driveMemorySubfolder) }
                val existingLatest = targetDir?.findFile(DriveMemorySyncManager.LATEST_DB_NAME)
                if (existingLatest != null && existingLatest.length() > 0L) {
                    val mergeRes = runCatching {
                        memoryRepository.importLocalDbFromUri(existingLatest.uri, mergeOnly = true)
                    }.getOrNull()
                    if (mergeRes?.isSuccess == true) preMergedNotes++
                }
            }

            // 2. Ensure Room DB file exists on disk and snapshot atomically with TRUNCATE journal
            MemoryDatabase.getInstance(context).memoryDao().count()
            val dbFile = context.getDatabasePath(MemoryDatabase.DB_NAME)
            require(dbFile.exists()) { "Local memory database does not exist yet." }

            val tempCopy = File(context.cacheDir, "saf_memory_upload_snapshot.db")
            MemoryDatabase.closeAndReset()
            try {
                dbFile.copyTo(tempCopy, overwrite = true)
            } finally {
                MemoryDatabase.getInstance(context)
            }

            try {
                val outcomes = mutableListOf<String>()
                val deviceTag = preferences.effectiveDeviceSyncName()

                if (linkedFileStr.isNotBlank()) {
                    val targetUri = Uri.parse(linkedFileStr)
                    writeFileToUri(tempCopy, targetUri)
                    val label = preferences.memorySyncLinkedFileLabel.ifBlank { resolveDisplayName(targetUri) }
                    outcomes += "Updated $label"
                }

                if (treeStr.isNotBlank()) {
                    val treeUri = Uri.parse(treeStr)
                    val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                        ?: throw IllegalStateException("Saved sync folder is no longer accessible. Tap 'Choose Sync Folder' again.")
                    val targetDir = resolveOrCreateSubfolder(rootDir, preferences.driveMemorySubfolder)

                    // Update rolling assistant_memory_latest.db with the merged union
                    val latestDoc = targetDir.findFile(DriveMemorySyncManager.LATEST_DB_NAME)
                        ?: targetDir.createFile(SQLITE_MIME, DriveMemorySyncManager.LATEST_DB_NAME)
                        ?: throw IllegalStateException("Could not create ${DriveMemorySyncManager.LATEST_DB_NAME} in sync folder.")
                    writeFileToUri(tempCopy, latestDoc.uri)

                    // Save device-tagged timestamped archive snapshot (zero collision across devices)
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    val archiveName = "assistant_memory_${deviceTag}_$stamp.db"
                    val archiveDoc = targetDir.createFile(SQLITE_MIME, archiveName)
                    if (archiveDoc != null) {
                        writeFileToUri(tempCopy, archiveDoc.uri)
                    }

                    val folderName = targetDir.name ?: preferences.memorySyncTreeLabel.ifBlank { "Sync Folder" }
                    outcomes += "Saved to $folderName/ (${DriveMemorySyncManager.LATEST_DB_NAME} + $archiveName)"
                }

                val mergeNote = if (preMergedNotes > 0) " (auto-merged remote facts first)" else ""
                val summary = outcomes.joinToString(" · ") + mergeNote
                preferences.driveLastMemoryBackupMs = System.currentTimeMillis()
                preferences.driveLastMemoryBackupSummary = summary
                AppLogger.info("MemorySync", summary)
                summary
            } finally {
                runCatching { tempCopy.delete() }
            }
        }.onFailure { err ->
            AppLogger.error("MemorySync", "Folder/Drive backup failed: ${err.message}", err)
        }
    }

    /**
     * Lists all `.db` backup files inside the chosen Sync Folder (including optional subfolder).
     */
    suspend fun listFolderBackups(): Result<List<FolderBackupEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val treeStr = preferences.memorySyncTreeUri
            require(treeStr.isNotBlank()) { "Choose a Sync Folder first." }
            val treeUri = Uri.parse(treeStr)
            val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IllegalStateException("Saved sync folder is no longer accessible.")
            val targetDir = resolveOrCreateSubfolder(rootDir, preferences.driveMemorySubfolder)
            val folderLabel = targetDir.name ?: preferences.memorySyncTreeLabel.ifBlank { "Sync Folder" }

            targetDir.listFiles()
                .filter { it.isFile && it.name.orEmpty().endsWith(".db", ignoreCase = true) }
                .sortedByDescending { it.lastModified() }
                .map { doc ->
                    FolderBackupEntry(
                        uri = doc.uri,
                        name = doc.name ?: "assistant_memory.db",
                        sizeBytes = doc.length(),
                        lastModifiedMs = doc.lastModified(),
                        folderLabel = folderLabel
                    )
                }
        }
    }

    /**
     * Restores or merges from the persisted Linked Google Drive / Cloud file directly.
     */
    suspend fun restoreFromLinkedFile(mergeOnly: Boolean): Result<String> {
        val uriStr = preferences.memorySyncLinkedFileUri
        if (uriStr.isBlank()) {
            return Result.failure(IllegalStateException("No linked Google Drive / cloud file selected yet."))
        }
        return memoryRepository.importLocalDbFromUri(Uri.parse(uriStr), mergeOnly = mergeOnly)
    }

    fun resolveDisplayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: DocumentFile.fromTreeUri(context, uri)?.name
            ?: DocumentFile.fromSingleUri(context, uri)?.name
            ?: uri.lastPathSegment
            ?: "Selected Location"
    }.getOrDefault("Selected Location")

    private fun resolveOrCreateSubfolder(rootDir: DocumentFile, rawSubfolder: String): DocumentFile {
        val cleanSub = DriveMemorySyncManager.sanitizeSubfolderName(rawSubfolder)
        if (cleanSub.isEmpty()) return rootDir
        return rootDir.findFile(cleanSub)?.takeIf { it.isDirectory }
            ?: rootDir.createDirectory(cleanSub)
            ?: rootDir
    }

    private fun writeFileToUri(source: File, targetUri: Uri) {
        val out = context.contentResolver.openOutputStream(targetUri, "wt")
            ?: context.contentResolver.openOutputStream(targetUri, "w")
            ?: throw IllegalStateException("Could not open target file for writing. Re-link your Drive file or folder.")
        out.use { output ->
            FileInputStream(source).use { input ->
                input.copyTo(output)
            }
            output.flush()
        }
    }

    companion object {
        private const val SQLITE_MIME = "application/x-sqlite3"

        fun formatSizeBytes(bytes: Long): String = when {
            bytes <= 0L -> "0 B"
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
