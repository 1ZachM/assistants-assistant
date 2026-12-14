package com.assistant.gemini.sync

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.memory.MemoryDatabase
import com.assistant.gemini.memory.MemoryRepository
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.http.FileContent
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import com.google.api.services.drive.model.File as DriveFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DriveBackupEntry(
    val id: String,
    val name: String,
    val modifiedTime: String,
    val sizeBytes: Long,
    val folderPath: String
)

/**
 * Visible Google Drive backup & multi-device restore manager for `assistant_memory.db`.
 *
 * Uses `DriveScopes.DRIVE_FILE` and a visible folder hierarchy (`AssistantBackups/MemoryDatabase/`
 * plus optional `SharedMaster/` or per-device/profile subfolder) rather than hidden `appDataFolder`
 * so backups remain visible in Drive UI, shareable across Pixel / tablet / future builds, and
 * inspectable on Linux with any SQLite viewer.
 */
class DriveMemorySyncManager(
    private val context: Context,
    private val accountName: String,
    private val preferences: AppPreferences? = null,
    private val memoryRepository: MemoryRepository? = null
) {
    private val driveService: Drive by lazy {
        val credential = GoogleAccountCredential.usingOAuth2(
            context.applicationContext,
            listOf(DriveScopes.DRIVE_FILE)
        ).apply {
            selectedAccountName = accountName
        }

        Drive.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance(), credential)
            .setApplicationName("Assistant's Assistant")
            .build()
    }

    private fun escapeQueryValue(value: String): String =
        value.replace("\\", "\\\\").replace("'", "\\'")

    private fun findOrCreateFolder(name: String, parentId: String? = null): String {
        val safeName = escapeQueryValue(name)
        val parentQuery = if (parentId != null) "'$parentId' in parents and " else "'root' in parents and "
        val q = "${parentQuery}mimeType = 'application/vnd.google-apps.folder' and name = '$safeName' and trashed = false"

        val existing = driveService.files().list()
            .setQ(q)
            .setFields("files(id, name)")
            .execute()
            .files

        if (!existing.isNullOrEmpty()) return existing.first().id

        val metadata = DriveFile().apply {
            this.name = name
            this.mimeType = "application/vnd.google-apps.folder"
            if (parentId != null) this.parents = listOf(parentId)
        }
        return driveService.files().create(metadata).setFields("id").execute().id
    }

    private fun resolveTargetFolder(subfolder: String): Pair<String, String> {
        val rootFolderId = findOrCreateFolder(ROOT_FOLDER_NAME)
        val memoryFolderId = findOrCreateFolder(MEMORY_FOLDER_NAME, rootFolderId)
        val cleanSub = sanitizeSubfolderName(subfolder)
        if (cleanSub.isEmpty()) {
            return memoryFolderId to "$ROOT_FOLDER_NAME/$MEMORY_FOLDER_NAME/"
        }
        val subId = findOrCreateFolder(cleanSub, memoryFolderId)
        return subId to "$ROOT_FOLDER_NAME/$MEMORY_FOLDER_NAME/$cleanSub/"
    }

    suspend fun backupDatabase(subfolder: String = ""): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val (folderId, displayPath) = resolveTargetFolder(subfolder)

            // Look up existing rolling assistant_memory_latest.db first so we can auto-merge
            // remote facts from other devices BEFORE uploading (eliminates last-writer-wins data loss).
            val existingLatest = driveService.files().list()
                .setQ("'$folderId' in parents and name = '$LATEST_DB_NAME' and trashed = false")
                .setFields("files(id)")
                .execute()
                .files

            var preMerged = false
            if (!existingLatest.isNullOrEmpty() && memoryRepository != null) {
                val remoteTemp = File(context.cacheDir, "drive_premerge_download.db")
                try {
                    FileOutputStream(remoteTemp).use { out ->
                        driveService.files().get(existingLatest.first().id).executeMediaAndDownloadTo(out)
                        out.flush()
                    }
                    if (MemoryRepository.isValidSqliteFile(remoteTemp)) {
                        val merged = memoryRepository.mergeFromExternalDbFile(remoteTemp)
                        if (merged.isSuccess) preMerged = true
                    }
                } catch (_: Exception) {
                    // Never block local upload if remote pre-merge file is empty/corrupt
                } finally {
                    runCatching { remoteTemp.delete() }
                }
            }

            // Touch Room once so the .db file exists even if empty
            MemoryDatabase.getInstance(context).memoryDao().count()
            val dbFile = context.getDatabasePath(MemoryDatabase.DB_NAME)
            require(dbFile.exists()) { "Local memory database does not exist yet." }

            // Close Room cleanly so all pending writes flush to the single TRUNCATE .db file
            MemoryDatabase.closeAndReset()

            try {
                val tempCopy = File(context.cacheDir, "upload_snapshot.db")
                dbFile.copyTo(tempCopy, overwrite = true)

                // 1. Update or create rolling 'assistant_memory_latest.db' with merged union
                val latestContent = FileContent(SQLITE_MIME, tempCopy)
                if (!existingLatest.isNullOrEmpty()) {
                    driveService.files().update(existingLatest.first().id, null, latestContent).execute()
                } else {
                    val latestMeta = DriveFile().apply {
                        name = LATEST_DB_NAME
                        parents = listOf(folderId)
                    }
                    driveService.files().create(latestMeta, latestContent).execute()
                }

                // 2. Also save a device-tagged timestamped archive snapshot
                val deviceTag = preferences?.effectiveDeviceSyncName()
                    ?: AppPreferences.sanitizeDeviceName(runCatching { Build.MODEL }.getOrNull().orEmpty())
                        .ifEmpty { "AndroidDevice" }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                val archiveName = "assistant_memory_${deviceTag}_$stamp.db"
                val archiveContent = FileContent(SQLITE_MIME, tempCopy)
                val snapshotMeta = DriveFile().apply {
                    name = archiveName
                    parents = listOf(folderId)
                }
                driveService.files().create(snapshotMeta, archiveContent).execute()
                tempCopy.delete()

                val mergeNote = if (preMerged) " (auto-merged remote facts first)" else ""
                val summary = "Backed up to $displayPath ($LATEST_DB_NAME + $archiveName)$mergeNote"
                preferences?.let { prefs ->
                    prefs.driveLastMemoryBackupMs = System.currentTimeMillis()
                    prefs.driveLastMemoryBackupSummary = summary
                }
                AppLogger.info("DriveSync", summary)
                summary
            } finally {
                // Reopen Room immediately for app use
                MemoryDatabase.getInstance(context)
            }
        }.onFailure { err ->
            AppLogger.error("DriveSync", "Memory Drive backup failed: ${err.message}", err)
        }
    }

    suspend fun listBackups(subfolder: String = ""): Result<List<DriveBackupEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (folderId, displayPath) = resolveTargetFolder(subfolder)
                val result = driveService.files().list()
                    .setQ("'$folderId' in parents and mimeType != 'application/vnd.google-apps.folder' and trashed = false")
                    .setOrderBy("modifiedTime desc")
                    .setFields("files(id, name, modifiedTime, size)")
                    .execute()

                result.files.orEmpty()
                    .filter { it.name.orEmpty().endsWith(".db", ignoreCase = true) }
                    .map { file ->
                        DriveBackupEntry(
                            id = file.id,
                            name = file.name ?: "assistant_memory.db",
                            modifiedTime = file.modifiedTime?.toStringRfc3339()?.take(16)?.replace('T', ' ') ?: "",
                            sizeBytes = file.getSize() ?: 0L,
                            folderPath = displayPath
                        )
                    }
            }.onFailure { err ->
                AppLogger.error("DriveSync", "Listing Drive backups failed: ${err.message}", err)
            }
        }

    suspend fun listAvailableSubfolders(): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val rootFolderId = findOrCreateFolder(ROOT_FOLDER_NAME)
            val memoryFolderId = findOrCreateFolder(MEMORY_FOLDER_NAME, rootFolderId)
            val res = driveService.files().list()
                .setQ("'$memoryFolderId' in parents and mimeType = 'application/vnd.google-apps.folder' and trashed = false")
                .setOrderBy("name")
                .setFields("files(id, name)")
                .execute()
            res.files.orEmpty().mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }
        }
    }

    suspend fun restoreDatabase(
        driveFileId: String,
        mergeOnly: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val tempDownload = File(context.cacheDir, "restore_download.db")
            FileOutputStream(tempDownload).use { out ->
                driveService.files().get(driveFileId).executeMediaAndDownloadTo(out)
                out.flush()
            }

            try {
                require(MemoryRepository.isValidSqliteFile(tempDownload)) {
                    "Downloaded Drive file is not a valid SQLite memory database."
                }
                if (mergeOnly && memoryRepository != null) {
                    val merged = memoryRepository.mergeFromExternalDbFile(tempDownload).getOrThrow()
                    merged.summary()
                } else if (memoryRepository != null) {
                    memoryRepository.replaceLocalDatabaseFile(tempDownload)
                    val total = memoryRepository.refreshFacts().size
                    "Restored memory database from Drive ($total learned facts)."
                } else {
                    MemoryDatabase.closeAndReset()
                    try {
                        val targetDb = context.getDatabasePath(MemoryDatabase.DB_NAME)
                        targetDb.parentFile?.mkdirs()
                        tempDownload.copyTo(targetDb, overwrite = true)
                        File(targetDb.path + "-journal").delete()
                        File(targetDb.path + "-wal").delete()
                        File(targetDb.path + "-shm").delete()
                    } finally {
                        MemoryDatabase.getInstance(context)
                    }
                    "Restored memory database from Drive."
                }
            } finally {
                runCatching { tempDownload.delete() }
            }
        }.onFailure { err ->
            AppLogger.error("DriveSync", "Drive memory restore failed: ${err.message}", err)
        }
    }

    /**
     * Separate folder path (`AssistantBackups/SettingsBackups/`) for optional Google Drive
     * settings backup (strictly isolated from `AssistantBackups/MemoryDatabase/`).
     */
    suspend fun uploadSettingsBackupFile(fileName: String, contentBytes: ByteArray): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rootId = findOrCreateFolder(ROOT_FOLDER_NAME)
                val settingsId = findOrCreateFolder(SETTINGS_FOLDER_NAME, rootId)
                val temp = File(context.cacheDir, "settings_drive_upload.tmp")
                temp.writeBytes(contentBytes)
                try {
                    val media = FileContent("application/json", temp)
                    val meta = DriveFile().apply {
                        name = fileName
                        parents = listOf(settingsId)
                    }
                    driveService.files().create(meta, media).execute()
                    "Uploaded $fileName to $ROOT_FOLDER_NAME/$SETTINGS_FOLDER_NAME/"
                } finally {
                    runCatching { temp.delete() }
                }
            }
        }

    companion object {
        const val ROOT_FOLDER_NAME = "AssistantBackups"
        const val MEMORY_FOLDER_NAME = "MemoryDatabase"
        const val SETTINGS_FOLDER_NAME = "SettingsBackups"
        const val SHARED_MASTER_SUBFOLDER = "SharedMaster"
        const val LATEST_DB_NAME = "assistant_memory_latest.db"
        private const val SQLITE_MIME = "application/x-sqlite3"

        fun sanitizeSubfolderName(raw: String): String =
            raw.trim()
                .replace(Regex("[/\\\\:*?\"<>|]"), "_")
                .replace(Regex("\\s+"), "_")
                .trim('_')
                .take(48)

        fun defaultDeviceSubfolderName(): String =
            sanitizeSubfolderName("${Build.MANUFACTURER}_${Build.MODEL}").ifBlank { "MyDevice" }

        @Suppress("DEPRECATION")
        fun buildGoogleSignInClient(context: Context): GoogleSignInClient {
            val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestScopes(Scope(DriveScopes.DRIVE_FILE))
                .build()
            return GoogleSignIn.getClient(context, gso)
        }

        @Suppress("DEPRECATION")
        fun getSignedInEmail(context: Context): String? {
            val acct = GoogleSignIn.getLastSignedInAccount(context) ?: return null
            val hasScope = GoogleSignIn.hasPermissions(acct, Scope(DriveScopes.DRIVE_FILE))
            return if (hasScope) acct.email else null
        }

        /**
         * Returns the installed APK's actual SHA-1 signing certificate fingerprint (AA:BB:...)
         * so the user can copy-paste it directly into Google Cloud Console OAuth 2.0 Android Client setup.
         */
        @Suppress("DEPRECATION")
        fun getAppSha1Fingerprint(context: Context): String = runCatching {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
            } else {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
            }
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            } ?: return "Unavailable"

            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { b -> String.format(Locale.US, "%02X", b) }
        }.getOrElse { "Unavailable" }
    }
}
