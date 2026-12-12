package com.assistant.gemini.tasker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat

data class TaskerTaskInfo(
    val name: String,
    val projectName: String
)

data class TaskerListResult(
    val success: Boolean,
    val tasks: List<TaskerTaskInfo>,
    val message: String
)

data class TaskerRunResult(
    val success: Boolean,
    val message: String
)

/**
 * Integrates with Tasker via its official External Access ContentProvider and ACTION_TASK
 * broadcast API.
 */
class TaskerController(private val context: Context) {

    fun findInstalledPackage(): String? {
        val pm = context.packageManager
        val candidates = listOf(
            TaskerIntentBuilder.TASKER_MARKET_PACKAGE,
            TaskerIntentBuilder.TASKER_DIRECT_PACKAGE
        )
        return candidates.firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    fun isInstalled(): Boolean = findInstalledPackage() != null

    fun hasRunTasksPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            TaskerIntentBuilder.PERMISSION_RUN_TASKS
        ) == PackageManager.PERMISSION_GRANTED

    fun openTasker(): Boolean {
        val pkg = findInstalledPackage() ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Opens Tasker directly to Preferences → Misc (Allow External Access) when supported,
     * falling back cleanly to launching Tasker.
     */
    fun openExternalAccessSettings(): Boolean {
        val prefsIntent = Intent(TaskerIntentBuilder.ACTION_OPEN_PREFS).apply {
            putExtra("tno", 3) // Misc tab in Tasker Preferences
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openedPrefs = runCatching {
            context.startActivity(prefsIntent)
            true
        }.getOrDefault(false)
        return openedPrefs || openTasker()
    }

    fun listTasks(): TaskerListResult {
        if (!isInstalled()) {
            return TaskerListResult(
                success = false,
                tasks = emptyList(),
                message = "Tasker is not installed on this device."
            )
        }

        return try {
            val uri = Uri.parse(TaskerIntentBuilder.TASKS_CONTENT_URI)
            val tasks = mutableListOf<TaskerTaskInfo>()
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameCol = cursor.getColumnIndex("name")
                val projCol = cursor.getColumnIndex("project_name")
                while (cursor.moveToNext()) {
                    val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty().trim() else ""
                    val project = if (projCol >= 0) cursor.getString(projCol).orEmpty().trim() else ""
                    if (name.isNotEmpty()) {
                        tasks += TaskerTaskInfo(name = name, projectName = project)
                    }
                }
            } ?: return TaskerListResult(
                success = false,
                tasks = emptyList(),
                message = "Could not query Tasker tasks. Make sure 'Allow External Access' is enabled in Tasker → Preferences → Misc."
            )

            TaskerListResult(
                success = true,
                tasks = tasks,
                message = if (tasks.isEmpty()) {
                    "Connected to Tasker, but no named tasks were found."
                } else {
                    "Found ${tasks.size} Tasker task(s)."
                }
            )
        } catch (se: SecurityException) {
            com.assistant.gemini.diagnostics.AppLogger.error("Tasker", "Tasker denied ContentProvider access.", se)
            TaskerListResult(
                success = false,
                tasks = emptyList(),
                message = "Tasker denied access. Enable 'Allow External Access' in Tasker → Preferences → Misc and ensure Assistant's Assistant has Tasker permission."
            )
        } catch (e: Exception) {
            com.assistant.gemini.diagnostics.AppLogger.error("Tasker", "Failed to query Tasker tasks.", e)
            TaskerListResult(
                success = false,
                tasks = emptyList(),
                message = "Failed to query Tasker tasks: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    fun runTask(
        taskName: String,
        par1: String? = null,
        par2: String? = null,
        extraVariables: Map<String, String> = emptyMap()
    ): TaskerRunResult {
        val cleanedName = taskName.trim()
        if (cleanedName.isEmpty()) {
            return TaskerRunResult(false, "Please provide the Tasker task name to run.")
        }
        if (!isInstalled()) {
            return TaskerRunResult(false, "Tasker is not installed on this device.")
        }
        if (!hasRunTasksPermission()) {
            return TaskerRunResult(
                false,
                "Missing Tasker run-tasks permission. Reinstall or grant Tasker permission, and enable 'Allow External Access' in Tasker → Preferences → Misc."
            )
        }

        val spec = TaskerIntentBuilder.buildTaskSpec(
            taskName = cleanedName,
            par1 = par1,
            par2 = par2,
            extraVariables = extraVariables
        )

        val intent = Intent(TaskerIntentBuilder.ACTION_TASK).apply {
            putExtra(TaskerIntentBuilder.EXTRA_VERSION_NUMBER, TaskerIntentBuilder.PROTOCOL_VERSION)
            putExtra(TaskerIntentBuilder.EXTRA_TASK_NAME, spec.taskName)
            if (spec.varNames.isNotEmpty()) {
                val bundle = Bundle().apply {
                    putStringArrayList(TaskerIntentBuilder.EXTRA_VAR_NAMES, ArrayList(spec.varNames))
                    putStringArrayList(TaskerIntentBuilder.EXTRA_VAR_VALUES, ArrayList(spec.varValues))
                }
                putExtra(TaskerIntentBuilder.EXTRA_DATA_BUNDLE, bundle)
            }
        }

        return try {
            context.sendBroadcast(intent)
            TaskerRunResult(
                success = true,
                message = "Triggered Tasker task \"${spec.taskName}\"."
            )
        } catch (e: Exception) {
            TaskerRunResult(
                success = false,
                message = "Failed to trigger Tasker task \"${spec.taskName}\": ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }
}
