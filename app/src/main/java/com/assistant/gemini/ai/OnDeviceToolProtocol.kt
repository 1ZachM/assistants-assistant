package com.assistant.gemini.ai

import com.assistant.gemini.gemini.AssistantTools
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * Compact prompt builder and JSON tool-call bridge shared by on-device AI backends
 * (ML Kit Gemini Nano and LiteRT-LM local models).
 *
 * Small on-device models work best with a short, explicit tool grammar and bounded history.
 */
object OnDeviceToolProtocol {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val KNOWN_TOOLS = setOf(
        AssistantTools.TOOL_TOGGLE_FLASHLIGHT,
        AssistantTools.TOOL_OPEN_APP,
        AssistantTools.TOOL_NAVIGATE_OSMAND,
        AssistantTools.TOOL_CONTROL_OSMAND,
        AssistantTools.TOOL_SEND_TELEGRAM,
        AssistantTools.TOOL_LIST_TASKER_TASKS,
        AssistantTools.TOOL_RUN_TASKER_TASK,
        AssistantTools.TOOL_PORTER_ACTION,
        AssistantTools.TOOL_SCREEN_ACTION
    )

    private val THINK_BLOCK_REGEX = Regex(
        pattern = """<(think|thought)>[\s\S]*?</\1>""",
        option = RegexOption.IGNORE_CASE
    )

    private val CODE_FENCE_REGEX = Regex(
        pattern = """```(?:json)?\s*(\{[\s\S]*?\})\s*```""",
        option = RegexOption.IGNORE_CASE
    )

    fun buildCompactSystemPrompt(baseSystemInstruction: String): String {
        val enabledAppsHint = baseSystemInstruction
            .lineSequence()
            .filter { it.trimStart().startsWith("- ") && it.contains("(pkg:") }
            .take(12)
            .joinToString("\n")

        return buildString {
            appendLine("You are Assistant's Assistant, a concise, helpful on-device Android voice assistant.")
            appendLine("Keep spoken replies short (1-2 sentences).")
            appendLine()
            appendLine("To run a phone action, reply ONLY with a single JSON object (no extra text):")
            appendLine("""{"tool":"<tool_name>","args":{...}}""")
            appendLine()
            appendLine("Available tools:")
            appendLine("""- toggle_flashlight: {"enabled": true|false} (use for flashlight/torch)""")
            appendLine("""- open_app: {"app_name": "<name>"}""")
            appendLine("""- navigate_osmand: {"destination": "<place>", "profile": "car|pedestrian|bicycle"}""")
            appendLine("""- send_telegram_message: {"recipient": "<name>", "message": "<text>", "send_immediately": false}""")
            appendLine("""- list_tasker_tasks: {}""")
            appendLine("""- run_tasker_task: {"task_name": "<name>"}""")
            appendLine("""- porter_device_action: {"action": "toggle_wifi|toggle_bluetooth|force_stop_app|shell|get_setting|put_setting|input_keyevent", ...}""")
            appendLine("""- screen_action: {"action": "read_screen|click_text|scroll_down|scroll_up|back|home", "text": "..."}""")
            if (enabledAppsHint.isNotBlank()) {
                appendLine()
                appendLine("Selected user apps:")
                appendLine(enabledAppsHint)
            }
            appendLine()
            append("If no phone tool is needed, reply normally in plain text.")
        }
    }

    /**
     * Renders recent turns into a compact transcript suitable for single-prompt models
     * (like Gemini Nano) while staying well under a 4,000-token context budget.
     */
    fun buildSinglePromptTranscript(
        systemInstruction: String,
        history: List<AiTurn>,
        maxTurns: Int = 8
    ): String {
        val recent = if (history.size > maxTurns) history.takeLast(maxTurns) else history
        return buildString {
            appendLine(buildCompactSystemPrompt(systemInstruction))
            appendLine()
            appendLine("Conversation:")
            for (turn in recent) {
                when (turn) {
                    is AiTurn.User -> appendLine("User: ${turn.text}")
                    is AiTurn.AssistantText -> appendLine("Assistant: ${turn.text}")
                    is AiTurn.AssistantToolCalls -> {
                        val summary = turn.calls.joinToString(", ") { "${it.name}(${it.args})" }
                        appendLine("Assistant called tool: $summary")
                    }
                    is AiTurn.ToolResult -> {
                        appendLine("Tool ${turn.toolName} result: ${turn.payload.toString().take(400)}")
                    }
                }
            }
            append("Assistant:")
        }
    }

    /**
     * Renders the latest prompt for a stateful conversation session (LiteRT-LM),
     * including a compact summary of recent context.
     */
    fun buildConversationUserMessage(history: List<AiTurn>, maxPriorTurns: Int = 6): String {
        if (history.isEmpty()) return ""
        val recent = if (history.size > maxPriorTurns) history.takeLast(maxPriorTurns) else history
        if (recent.size == 1 && recent.first() is AiTurn.User) {
            return (recent.first() as AiTurn.User).text
        }
        return buildString {
            for (turn in recent) {
                when (turn) {
                    is AiTurn.User -> appendLine("User: ${turn.text}")
                    is AiTurn.AssistantText -> appendLine("Assistant: ${turn.text}")
                    is AiTurn.AssistantToolCalls -> {
                        val summary = turn.calls.joinToString(", ") { "${it.name}(${it.args})" }
                        appendLine("Assistant called tool: $summary")
                    }
                    is AiTurn.ToolResult -> {
                        appendLine("Tool ${turn.toolName} result: ${turn.payload.toString().take(400)}")
                    }
                }
            }
            append("Respond concisely to the latest User message or Tool result above.")
        }.trim()
    }

    /**
     * Strips model thinking tags and detects either a structured tool-call JSON block
     * or a normal spoken text reply.
     */
    fun parseModelOutput(rawOutput: String): AiReply {
        val cleaned = THINK_BLOCK_REGEX.replace(rawOutput, "").trim()
        if (cleaned.isEmpty()) {
            return AiReply.Error("On-device model returned an empty response.")
        }

        val jsonCandidate = extractToolJsonCandidate(cleaned)
        if (jsonCandidate != null) {
            val parsedCall = tryParseToolCall(jsonCandidate)
            if (parsedCall != null) {
                return AiReply.ToolCalls(calls = listOf(parsedCall))
            }
        }

        return AiReply.Text(cleaned)
    }

    private fun extractToolJsonCandidate(text: String): String? {
        // 1. Check fenced ```json { ... } ``` block
        CODE_FENCE_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it.trim() }

        // 2. Check raw JSON object anywhere in the response when it contains "tool"
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start >= 0 && end > start) {
            val slice = text.substring(start, end + 1).trim()
            if (slice.contains("\"tool\"") || slice.contains("\"name\"")) {
                return slice
            }
        }
        return null
    }

    private fun tryParseToolCall(jsonStr: String): AiToolCall? = runCatching {
        val obj = json.parseToJsonElement(jsonStr).jsonObject
        val toolName = (obj["tool"]?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull)
            ?.trim()
            .orEmpty()
        if (toolName !in KNOWN_TOOLS) return null

        val args: JsonObject = obj["args"]?.jsonObject
            ?: obj["arguments"]?.jsonObject
            ?: buildJsonObject {}

        AiToolCall(
            id = "local_${UUID.randomUUID()}",
            name = toolName,
            args = args
        )
    }.getOrNull()
}
