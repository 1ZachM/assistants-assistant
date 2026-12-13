package com.assistant.gemini.assistant

import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.gemini.AssistantTools
import com.assistant.gemini.porter.PorterCommandBuilder
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

enum class ConfirmationDecision {
    APPROVE,
    CANCEL,
    OTHER
}

data class PendingAction(
    val toolCall: AiToolCall,
    val summary: String,
    val confirmationPrompt: String
)

/**
 * Per-app / per-integration "Auto-run without confirmation" settings.
 * When `true`, the corresponding tool executes immediately without asking Yes/No.
 * When `false` (unchecked), the assistant asks for confirmation unless the user says "immediately".
 */
data class ConfirmationOptions(
    val telegramAutoRun: Boolean = false,
    val porterAutoRun: Boolean = true,
    val taskerAutoRun: Boolean = true,
    val osmandAutoRun: Boolean = true,
    val targetAppAutoRun: Boolean = true
)

object ConfirmationPolicy {

    private val IMMEDIATE_REGEX = Regex(
        pattern = """\b(send\s+immediately|send\s+right\s+away|run\s+immediately|without\s+asking|without\s+confirm\w*|no\s+confirmation|don't\s+ask|dont\s+ask|skip\s+confirmation|immediately)\b""",
        option = RegexOption.IGNORE_CASE
    )

    private val APPROVE_PHRASES = setOf(
        "yes", "yeah", "yep", "yup", "sure", "ok", "okay", "confirm", "confirmed",
        "send", "send it", "please send", "go ahead", "do it", "affirmative", "yes please",
        "yes send it", "yes confirm", "send now", "run it", "execute"
    )

    private val CANCEL_PHRASES = setOf(
        "no", "nope", "nah", "cancel", "stop", "abort", "never mind", "nevermind",
        "don't send", "dont send", "do not send", "no thanks", "discard", "forget it"
    )

    fun userRequestedImmediateExecution(utterance: String): Boolean =
        IMMEDIATE_REGEX.containsMatchIn(utterance)

    fun requiresConfirmation(
        toolCall: AiToolCall,
        originalUtterance: String,
        porterRequireConfirmation: Boolean = true
    ): Boolean = requiresConfirmation(
        toolCall = toolCall,
        originalUtterance = originalUtterance,
        options = ConfirmationOptions(
            telegramAutoRun = false,
            porterAutoRun = !porterRequireConfirmation,
            taskerAutoRun = true,
            osmandAutoRun = true,
            targetAppAutoRun = true
        )
    )

    fun requiresConfirmation(
        toolCall: AiToolCall,
        originalUtterance: String,
        options: ConfirmationOptions
    ): Boolean {
        val utteranceImmediate = userRequestedImmediateExecution(originalUtterance)
        if (utteranceImmediate) return false

        return when (toolCall.name) {
            AssistantTools.TOOL_SEND_TELEGRAM -> {
                if (options.telegramAutoRun) return false
                val modelImmediate = toolCall.args["send_immediately"]
                    ?.jsonPrimitive?.booleanOrNull ?: false
                !modelImmediate
            }

            AssistantTools.TOOL_SEND_MESSAGE_WITH_APP -> {
                val service = toolCall.args["service"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                if (service.contains("telegram") && options.telegramAutoRun) return false
                if (!service.contains("telegram") && options.targetAppAutoRun) return false
                val modelImmediate = toolCall.args["send_immediately"]
                    ?.jsonPrimitive?.booleanOrNull ?: false
                !modelImmediate
            }

            AssistantTools.TOOL_PORTER_ACTION -> {
                if (options.porterAutoRun) return false
                val action = toolCall.args["action"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!PorterCommandBuilder.isMutatingAction(action)) return false
                val modelImmediate = toolCall.args["run_immediately"]
                    ?.jsonPrimitive?.booleanOrNull ?: false
                !modelImmediate
            }

            AssistantTools.TOOL_RUN_TASKER_TASK -> !options.taskerAutoRun

            AssistantTools.TOOL_NAVIGATE_OSMAND,
            AssistantTools.TOOL_CONTROL_OSMAND -> !options.osmandAutoRun

            AssistantTools.TOOL_NAVIGATE_WITH_APP -> {
                val appName = toolCall.args["app_name"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                if (appName.contains("osmand")) !options.osmandAutoRun else !options.targetAppAutoRun
            }

            AssistantTools.TOOL_OPEN_APP,
            AssistantTools.TOOL_RUN_CUSTOM_APP_ACTION -> !options.targetAppAutoRun

            AssistantTools.TOOL_SCREEN_ACTION -> {
                val action = toolCall.args["action"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                if (action == "read_screen") false else !options.targetAppAutoRun
            }

            // Read-only listing and flashlight run directly
            else -> false
        }
    }

    fun buildPendingAction(toolCall: AiToolCall): PendingAction {
        return when (toolCall.name) {
            AssistantTools.TOOL_SEND_TELEGRAM -> {
                val recipient = toolCall.args["recipient"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val message = toolCall.args["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                PendingAction(
                    toolCall = toolCall,
                    summary = "Telegram → $recipient: \"$message\"",
                    confirmationPrompt = "Send \"$message\" to $recipient on Telegram? Say yes to confirm or no to cancel."
                )
            }

            AssistantTools.TOOL_SEND_MESSAGE_WITH_APP -> {
                val recipient = toolCall.args["recipient"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val message = toolCall.args["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val service = toolCall.args["service"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "messaging app" }
                PendingAction(
                    toolCall = toolCall,
                    summary = "$service → $recipient: \"$message\"",
                    confirmationPrompt = "Send \"$message\" to $recipient via $service? Say yes to confirm or no to cancel."
                )
            }

            AssistantTools.TOOL_PORTER_ACTION -> {
                val action = toolCall.args["action"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val detail = toolCall.args["command"]?.jsonPrimitive?.contentOrNull
                    ?: toolCall.args["package_name"]?.jsonPrimitive?.contentOrNull
                    ?: toolCall.args["setting_key"]?.jsonPrimitive?.contentOrNull
                    ?: action
                PendingAction(
                    toolCall = toolCall,
                    summary = "Porter ($action): $detail",
                    confirmationPrompt = "Run Porter $action ($detail)? Say yes to confirm or no to cancel."
                )
            }

            AssistantTools.TOOL_RUN_TASKER_TASK -> {
                val taskName = toolCall.args["task_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                PendingAction(
                    toolCall = toolCall,
                    summary = "Tasker → $taskName",
                    confirmationPrompt = "Run Tasker task \"$taskName\"? Say yes to confirm or no to cancel."
                )
            }

            AssistantTools.TOOL_NAVIGATE_OSMAND -> {
                val dest = toolCall.args["destination"]?.jsonPrimitive?.contentOrNull.orEmpty()
                PendingAction(
                    toolCall = toolCall,
                    summary = "OsmAnd → Navigate to $dest",
                    confirmationPrompt = "Start OsmAnd navigation to $dest? Say yes to confirm or no to cancel."
                )
            }

            AssistantTools.TOOL_NAVIGATE_WITH_APP -> {
                val dest = toolCall.args["destination"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val appName = toolCall.args["app_name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "navigation app" }
                PendingAction(
                    toolCall = toolCall,
                    summary = "$appName → Navigate to $dest",
                    confirmationPrompt = "Start $appName navigation to $dest? Say yes to confirm or no to cancel."
                )
            }

            AssistantTools.TOOL_OPEN_APP -> {
                val appName = toolCall.args["app_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                PendingAction(
                    toolCall = toolCall,
                    summary = "Open app: $appName",
                    confirmationPrompt = "Open $appName? Say yes to confirm or no to cancel."
                )
            }

            AssistantTools.TOOL_RUN_CUSTOM_APP_ACTION -> {
                val appName = toolCall.args["app_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val actionName = toolCall.args["action_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                PendingAction(
                    toolCall = toolCall,
                    summary = "$appName → $actionName",
                    confirmationPrompt = "Run \"$actionName\" in $appName? Say yes to confirm or no to cancel."
                )
            }

            else -> PendingAction(
                toolCall = toolCall,
                summary = "Run ${toolCall.name}",
                confirmationPrompt = "Do you want me to run ${toolCall.name}? Say yes to confirm or no to cancel."
            )
        }
    }

    fun parseConfirmationResponse(transcript: String): ConfirmationDecision {
        val normalized = transcript
            .trim()
            .lowercase()
            .replace(Regex("[^a-z0-9'\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (normalized.isEmpty()) return ConfirmationDecision.OTHER

        if (normalized in APPROVE_PHRASES) return ConfirmationDecision.APPROVE
        if (normalized in CANCEL_PHRASES) return ConfirmationDecision.CANCEL

        if (normalized.startsWith("yes ") || normalized.startsWith("yeah ") ||
            normalized.startsWith("confirm ") || normalized.startsWith("send it") ||
            normalized.startsWith("run it")
        ) {
            return ConfirmationDecision.APPROVE
        }
        if (normalized.startsWith("no ") || normalized.startsWith("cancel ") ||
            normalized.startsWith("don't ") || normalized.startsWith("dont ") ||
            normalized.startsWith("stop ")
        ) {
            return ConfirmationDecision.CANCEL
        }

        return ConfirmationDecision.OTHER
    }
}
