package com.assistant.gemini.tasker

data class TaskerTaskSpec(
    val taskName: String,
    val varNames: List<String>,
    val varValues: List<String>
)

/**
 * Pure helper for formatting Tasker ACTION_TASK parameters and local variable names.
 */
object TaskerIntentBuilder {
    const val ACTION_TASK = "net.dinglisch.android.tasker.ACTION_TASK"
    const val ACTION_OPEN_PREFS = "net.dinglisch.android.tasker.ACTION_OPEN_PREFS"
    const val PERMISSION_RUN_TASKS = "net.dinglisch.android.tasker.PERMISSION_RUN_TASKS"
    const val TASKS_CONTENT_URI = "content://net.dinglisch.android.tasker/tasks"
    const val TASKER_MARKET_PACKAGE = "net.dinglisch.android.taskerm"
    const val TASKER_DIRECT_PACKAGE = "net.dinglisch.android.tasker"

    const val EXTRA_TASK_NAME = "task_name"
    const val EXTRA_VERSION_NUMBER = "version_number"
    const val EXTRA_DATA_BUNDLE = "dataBundle"
    const val EXTRA_VAR_NAMES = "varNames"
    const val EXTRA_VAR_VALUES = "varValues"
    const val PROTOCOL_VERSION = "1.1"

    fun buildTaskSpec(
        taskName: String,
        par1: String? = null,
        par2: String? = null,
        extraVariables: Map<String, String> = emptyMap()
    ): TaskerTaskSpec {
        val names = mutableListOf<String>()
        val values = mutableListOf<String>()

        if (!par1.isNullOrBlank()) {
            names += "%par1"
            values += par1
        }
        if (!par2.isNullOrBlank()) {
            names += "%par2"
            values += par2
        }
        extraVariables.forEach { (rawKey, value) ->
            val normalizedKey = normalizeVariableName(rawKey)
            if (normalizedKey.isNotEmpty() && normalizedKey !in names) {
                names += normalizedKey
                values += value
            }
        }

        return TaskerTaskSpec(
            taskName = taskName.trim(),
            varNames = names,
            varValues = values
        )
    }

    fun normalizeVariableName(raw: String): String {
        val cleaned = raw.trim().removePrefix("%").replace(Regex("[^a-zA-Z0-9_]"), "")
        return if (cleaned.isEmpty()) "" else "%$cleaned"
    }
}
