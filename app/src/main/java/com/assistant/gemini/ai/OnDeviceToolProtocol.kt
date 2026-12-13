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
 * Compact prompt builder and intent-gated JSON tool-call bridge shared by on-device AI backends
 * (ML Kit Gemini Nano and LiteRT-LM local models like Qwen3 0.6B and Gemma 4 E2B).
 *
 * Key design rule for small on-device models (0.6B–4B):
 * - NEVER inject tool JSON schemas into normal conversational turns (otherwise tiny models
 *   over-trigger random tools like `navigate_osmand` on ordinary questions).
 * - Only expose the specific tool(s) matching the user's explicit intent, AND validate parsed
 *   tool calls against those candidate tools before executing.
 */
object OnDeviceToolProtocol {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val THINK_BLOCK_REGEX = Regex(
        pattern = """<(think|thought)>[\s\S]*?</\1>""",
        option = RegexOption.IGNORE_CASE
    )

    private val CODE_FENCE_REGEX = Regex(
        pattern = """```(?:json)?\s*(\{[\s\S]*?\})\s*```""",
        option = RegexOption.IGNORE_CASE
    )

    private val FLASHLIGHT_REGEX = Regex(
        """\b(flashlight|torch|flash\s*light)\b""",
        RegexOption.IGNORE_CASE
    )
    private val OSMAND_NAV_REGEX = Regex(
        """\b(navigate|navigation|directions?|route\s+to|drive\s+to|take\s+me\s+to|osmand|osm\s*and|google\s+maps?|waze|organic\s+maps?|magic\s+earth|stop\s+nav\w*|cancel\s+nav\w*)\b""",
        RegexOption.IGNORE_CASE
    )
    private val TELEGRAM_REGEX = Regex(
        """\b(telegram|whatsapp|whats\s*app|signal|sms|google\s+messages?|text\s+\w+|send\s+a?\s*message|message\s+\w+)\b""",
        RegexOption.IGNORE_CASE
    )
    private val TASKER_REGEX = Regex(
        """\b(tasker|run\s+(?:my\s+)?task|list\s+(?:my\s+)?tasks|routine)\b""",
        RegexOption.IGNORE_CASE
    )
    private val OPEN_APP_REGEX = Regex(
        """\b(open|launch|start|switch\s+to)\s+[a-z0-9]""",
        RegexOption.IGNORE_CASE
    )
    private val PORTER_REGEX = Regex(
        """\b(porter|shizuku|wi-?fi|bluetooth|force\s*stop|kill\s+app|brightness|airplane|shell|adb|setting|keyevent|mute|unmute|volume)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SCREEN_REGEX = Regex(
        """\b(read\s+(?:the\s+)?screen|what(?:'s|s| is)\s+on\s+(?:my\s+)?screen|see\s+(?:my\s+)?screen|tap\s+|click\s+|type\s+|scroll\s+(?:up|down)|go\s+back|press\s+home)\b""",
        RegexOption.IGNORE_CASE
    )
    private val MEMORY_SAVE_REGEX = Regex(
        """\b(remember\s+that|save\s+(?:my\s+)?(?:preference|rule|alias|memory)|don't\s+forget|dont\s+forget)\b""",
        RegexOption.IGNORE_CASE
    )
    private val MEMORY_LOOKUP_REGEX = Regex(
        """\b(what\s+do\s+you\s+remember|check\s+(?:my\s+)?memor\w+|lookup\s+memory|saved\s+preferences?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val KNOWLEDGE_LOOKUP_REGEX = Regex(
        """\b(knowledge\s*base|knowledge\s+folder|check\s+knowledge|lookup\s+knowledge|my\s+guides?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val TOOL_DOCS = mapOf(
        AssistantTools.TOOL_TOGGLE_FLASHLIGHT to
            """- toggle_flashlight: {"enabled": true|false}""",
        AssistantTools.TOOL_OPEN_APP to
            """- open_app: {"app_name": "<app name>"}""",
        AssistantTools.TOOL_NAVIGATE_WITH_APP to
            """- navigate_with_app: {"destination": "<favorite or place>", "app_name": "OsmAnd+|Google Maps|Waze", "profile": "car|pedestrian|bicycle|motorcycle"}""",
        AssistantTools.TOOL_NAVIGATE_OSMAND to
            """- navigate_osmand: {"destination": "<favorite or place>", "profile": "car|pedestrian|bicycle|motorcycle"}""",
        AssistantTools.TOOL_LIST_OSMAND_FAVORITES to
            """- list_osmand_favorites: {"query": "<optional filter>"}""",
        AssistantTools.TOOL_CONTROL_OSMAND to
            """- control_osmand: {"action": "stop|pause|resume|mute|unmute"}""",
        AssistantTools.TOOL_SEND_MESSAGE_WITH_APP to
            """- send_message_with_app: {"recipient": "<name>", "message": "<text>", "service": "Telegram|SMS|WhatsApp|Signal", "send_immediately": false}""",
        AssistantTools.TOOL_SEND_TELEGRAM to
            """- send_telegram_message: {"recipient": "<name>", "message": "<text>", "send_immediately": false}""",
        AssistantTools.TOOL_LIST_TASKER_TASKS to
            """- list_tasker_tasks: {}""",
        AssistantTools.TOOL_RUN_TASKER_TASK to
            """- run_tasker_task: {"task_name": "<task name>"}""",
        AssistantTools.TOOL_PORTER_ACTION to
            """- porter_device_action: {"action": "toggle_wifi|toggle_bluetooth|force_stop_app|shell|get_setting|put_setting|keyevent", ...}""",
        AssistantTools.TOOL_SCREEN_ACTION to
            """- screen_action: {"action": "read_screen|click|type|scroll_down|scroll_up|back|home", "target_text": "...", "input_text": "..."}""",
        AssistantTools.TOOL_SAVE_MEMORY to
            """- save_user_preference: {"category": "CONTACT_ALIAS|ROUTING_PREF|APP_RULE|CAPABILITY_KNOWLEDGE|GENERAL_FACT", "fact": "<fact>"}""",
        AssistantTools.TOOL_LOOKUP_MEMORY to
            """- lookup_user_memory: {"query": "<keyword>"}""",
        AssistantTools.TOOL_LOOKUP_KNOWLEDGE to
            """- lookup_knowledge: {"query": "<keyword>"}"""
    )

    fun extractLatestUserText(history: List<AiTurn>): String =
        history.lastOrNull { it is AiTurn.User }?.let { (it as AiTurn.User).text }.orEmpty()

    private fun extractSection(baseSystemInstruction: String, marker: String, maxChars: Int): String {
        val start = baseSystemInstruction.indexOf(marker)
        if (start < 0) return ""
        val after = baseSystemInstruction.substring(start)
        val nextHeader = after.indexOf("\n\n### ", startIndex = marker.length)
        val raw = if (nextHeader > 0) after.substring(0, nextHeader) else after.substringBefore("\n\nYou are ")
        return raw.trim().take(maxChars)
    }

    /**
     * Extracts the injected learned-memories block from [baseSystemInstruction] (if present)
     * so on-device models (Gemma 4, Qwen3, Gemini Nano) always benefit from persistent memory.
     */
    fun extractLearnedMemoriesBlock(baseSystemInstruction: String): String =
        extractSection(baseSystemInstruction, "### Learned User Preferences", maxChars = 900)

    fun extractLiveCapabilitiesBlock(baseSystemInstruction: String): String =
        extractSection(baseSystemInstruction, "### Live Device & App Capabilities", maxChars = 950)

    fun extractKnowledgeBaseBlock(baseSystemInstruction: String): String =
        extractSection(baseSystemInstruction, "### Assistant Knowledge Base", maxChars = 1200)

    /**
     * Returns only the phone tools that plausibly match [userText].
     * Returns an empty set for ordinary questions / conversation so tiny local models
     * never hallucinate phone actions (such as launching OsmAnd on every prompt).
     */
    fun detectCandidateTools(userText: String): Set<String> {
        val text = userText.trim()
        if (text.isEmpty()) return emptySet()

        val tools = linkedSetOf<String>()
        if (FLASHLIGHT_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_TOGGLE_FLASHLIGHT
        }
        if (OSMAND_NAV_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_NAVIGATE_WITH_APP
            tools += AssistantTools.TOOL_NAVIGATE_OSMAND
            tools += AssistantTools.TOOL_LIST_OSMAND_FAVORITES
            tools += AssistantTools.TOOL_CONTROL_OSMAND
        }
        if (TELEGRAM_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_SEND_MESSAGE_WITH_APP
            tools += AssistantTools.TOOL_SEND_TELEGRAM
        }
        if (TASKER_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_LIST_TASKER_TASKS
            tools += AssistantTools.TOOL_RUN_TASKER_TASK
        }
        if (OPEN_APP_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_OPEN_APP
        }
        if (PORTER_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_PORTER_ACTION
        }
        if (SCREEN_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_SCREEN_ACTION
        }
        if (MEMORY_SAVE_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_SAVE_MEMORY
        }
        if (MEMORY_LOOKUP_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_LOOKUP_MEMORY
        }
        if (KNOWLEDGE_LOOKUP_REGEX.containsMatchIn(text)) {
            tools += AssistantTools.TOOL_LOOKUP_KNOWLEDGE
        }
        return tools
    }

    fun buildCompactSystemPrompt(
        baseSystemInstruction: String,
        latestUserText: String = ""
    ): String {
        val candidates = detectCandidateTools(latestUserText)
        val liveCaps = extractLiveCapabilitiesBlock(baseSystemInstruction)
        val knowledge = extractKnowledgeBaseBlock(baseSystemInstruction)
        val memories = extractLearnedMemoriesBlock(baseSystemInstruction)

        if (candidates.isEmpty()) {
            return buildString {
                if (liveCaps.isNotBlank()) {
                    appendLine(liveCaps)
                    appendLine()
                }
                if (knowledge.isNotBlank()) {
                    appendLine(knowledge)
                    appendLine()
                }
                if (memories.isNotBlank()) {
                    appendLine(memories)
                    appendLine()
                }
                append(
                    "You are Assistant's Assistant, a concise, helpful on-device Android voice assistant. " +
                        "Use the Live Capabilities and Knowledge Base above to accurately answer questions about what you can see and control on this phone. " +
                        "Answer naturally in plain English in 1-3 short sentences. Do NOT output JSON or call any tools."
                )
            }
        }

        val enabledAppsHint = if (AssistantTools.TOOL_OPEN_APP in candidates) {
            baseSystemInstruction
                .lineSequence()
                .filter { it.trimStart().startsWith("- ") && it.contains("(pkg:") }
                .take(10)
                .joinToString("\n")
        } else {
            ""
        }

        return buildString {
            if (liveCaps.isNotBlank()) {
                appendLine(liveCaps)
                appendLine()
            }
            if (knowledge.isNotBlank()) {
                appendLine(knowledge)
                appendLine()
            }
            if (memories.isNotBlank()) {
                appendLine(memories)
                appendLine()
            }
            appendLine("You are Assistant's Assistant, a concise on-device Android voice assistant.")
            appendLine("If the user wants one of the phone actions below, reply ONLY with a single JSON object:")
            appendLine("""{"tool":"<tool_name>","args":{...}}""")
            appendLine("Otherwise reply normally in 1-2 short plain-English sentences without JSON.")
            appendLine()
            appendLine("Tools for this request:")
            candidates.forEach { name ->
                TOOL_DOCS[name]?.let { appendLine(it) }
            }
            if (enabledAppsHint.isNotBlank()) {
                appendLine()
                appendLine("Selected user apps:")
                appendLine(enabledAppsHint)
            }
        }.trim()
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
        val latestUser = extractLatestUserText(recent)
        val afterToolResult = recent.lastOrNull() is AiTurn.ToolResult
        return buildString {
            appendLine(
                buildCompactSystemPrompt(
                    baseSystemInstruction = systemInstruction,
                    latestUserText = if (afterToolResult) "" else latestUser
                )
            )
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
            append("Respond concisely to the latest message above.")
        }.trim()
    }

    /**
     * Strips model thinking tags and detects either a validated tool-call JSON block
     * (only if matching [latestUserText]'s candidate tools!) or a normal spoken text reply.
     */
    fun parseModelOutput(rawOutput: String, latestUserText: String = ""): AiReply {
        val cleaned = THINK_BLOCK_REGEX.replace(rawOutput, "").trim()
        if (cleaned.isEmpty()) {
            return AiReply.Error("On-device model returned an empty response.")
        }

        val allowedTools = if (latestUserText.isBlank()) {
            TOOL_DOCS.keys
        } else {
            detectCandidateTools(latestUserText)
        }

        if (allowedTools.isNotEmpty()) {
            val jsonCandidate = extractToolJsonCandidate(cleaned)
            if (jsonCandidate != null) {
                val parsedCall = tryParseToolCall(jsonCandidate, allowedTools)
                if (parsedCall != null) {
                    return AiReply.ToolCalls(calls = listOf(parsedCall))
                }
            }
        }

        // If a tiny model still emitted raw tool JSON for a disallowed tool, strip it cleanly
        val stripped = if (cleaned.startsWith("{") && cleaned.contains("\"tool\"")) {
            "I'm here! How can I help?"
        } else {
            cleaned
        }
        return AiReply.Text(stripped)
    }

    private fun extractToolJsonCandidate(text: String): String? {
        CODE_FENCE_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { return it.trim() }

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

    private fun tryParseToolCall(jsonStr: String, allowedTools: Set<String>): AiToolCall? = runCatching {
        val obj = json.parseToJsonElement(jsonStr).jsonObject
        val toolName = (obj["tool"]?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull)
            ?.trim()
            .orEmpty()
        if (toolName !in allowedTools) return null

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
