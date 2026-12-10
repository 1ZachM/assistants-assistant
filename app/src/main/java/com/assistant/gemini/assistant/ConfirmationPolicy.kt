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
    ): Boolean {
        return when (toolCall.name) {
            AssistantTools.TOOL_SEND_TELEGRAM -> {
                val modelImmediate = toolCall.args["send_immediately"]
                    ?.jsonPrimitive?.booleanOrNull ?: false
                val utteranceImmediate = userRequestedImmediateExecution(originalUtterance)
                !(modelImmediate || utteranceImmediate)
            }

            AssistantTools.TOOL_PORTER_ACTION -> {
                if (!porterRequireConfirmation) return false
                val action = toolCall.args["action"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!PorterCommandBuilder.isMutatingAction(action)) return false
                val modelImmediate = toolCall.args["run_immediately"]
                    ?.jsonPrimitive?.booleanOrNull ?: false
                val utteranceImmediate = userRequestedImmediateExecution(originalUtterance)
                !(modelImmediate || utteranceImmediate)
            }

            // Navigation, Tasker, app launching, and read-only actions execute directly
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
