package com.assistant.gemini.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import java.util.concurrent.TimeUnit

/**
 * WorkManager background worker that automatically backs up `assistant_memory.db`
 * to Google Drive when new memory facts are learned and a network connection is available.
 */
class MemoryAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences(applicationContext)
        if (!prefs.driveAutoBackupMemory) return Result.success()
        val app = applicationContext as? com.assistant.gemini.AssistantApp
        if (app?.batteryGuardManager?.isFeaturePaused(
                com.assistant.gemini.power.BatteryDrainFeature.AUTO_MEMORY_BACKUP
            ) == true
        ) {
            AppLogger.info("BatteryGuard", "Deferred automatic memory backup due to low battery.")
            return Result.success()
        }

        val repo = com.assistant.gemini.memory.MemoryRepository(applicationContext, prefs)
        val folderSync = FolderMemorySyncManager(applicationContext, prefs, repo)

        if (folderSync.hasAnyEverydayTargetConfigured()) {
            val res = folderSync.backupNow()
            return if (res.isSuccess) {
                AppLogger.info("MemorySync", "Auto-backup completed: ${res.getOrNull()}")
                Result.success()
            } else {
                AppLogger.warn("MemorySync", "Folder/Drive auto-backup failed; retrying: ${res.exceptionOrNull()?.message}")
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
        }

        val accountEmail = DriveMemorySyncManager.getSignedInEmail(applicationContext)
            ?: prefs.driveAccountEmail.takeIf { it.isNotBlank() }
            ?: return Result.success()

        val manager = DriveMemorySyncManager(
            context = applicationContext,
            accountName = accountEmail,
            preferences = prefs
        )
        val res = manager.backupDatabase(subfolder = prefs.driveMemorySubfolder)
        return if (res.isSuccess) {
            AppLogger.info("DriveSync", "Auto-backup completed: ${res.getOrNull()}")
            Result.success()
        } else {
            AppLogger.warn("DriveSync", "Auto-backup attempt failed; will retry: ${res.exceptionOrNull()?.message}")
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "memory_db_drive_auto_backup"

        fun enqueueIfEnabled(context: Context, preferences: AppPreferences) {
            if (!preferences.driveAutoBackupMemory) return
            val hasEverydayTarget = preferences.memorySyncTreeUri.isNotBlank() ||
                preferences.memorySyncLinkedFileUri.isNotBlank()
            val hasDriveApiAccount = DriveMemorySyncManager.getSignedInEmail(context) != null ||
                preferences.driveAccountEmail.isNotBlank()
            if (!hasEverydayTarget && !hasDriveApiAccount) return

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<MemoryAutoBackupWorker>()
                .setConstraints(constraints)
                .setInitialDelay(15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
