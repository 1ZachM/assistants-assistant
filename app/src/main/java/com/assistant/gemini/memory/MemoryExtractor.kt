package com.assistant.gemini.memory

data class ExtractedMemoryCandidate(
    val category: String,
    val factText: String
)

/**
 * Pure heuristic pre-filter, prompt builder, and response parser for lightweight background
 * memory fact extraction after voice turns or user corrections.
 */
object MemoryExtractor {

    private val PREFERENCE_OR_CORRECTION_REGEX = Regex(
        pattern = """\b(remember|don't forget|dont forget|always use|prefer|preference|my\s+(?:wife|husband|partner|mom|dad|brother|sister|home|work|motorcycle|bike|car|truck|nickname|alias|contact|favorite)|call\s+\w+\s+\w+|nickname\s+for|alias\s+for|is\s+actually|i\s+meant|use\s+(?:motorcycle|bicycle|pedestrian|car|hiking|truck|offroad)\s+profile|from\s+now\s+on|next\s+time|whenever\s+i)\b""",
        option = RegexOption.IGNORE_CASE
    )

    private val CATEGORY_LINE_REGEX = Regex(
        pattern = """^(CONTACT_ALIAS|ROUTING_PREF|APP_RULE|GENERAL_FACT)\s*[:|\-]\s*(.+)$""",
        option = RegexOption.IGNORE_CASE
    )

    /**
     * Returns true when a user turn likely contains a durable preference, contact alias,
     * routing rule, or correction worth passing through the lightweight extractor.
     * Avoids wasting cloud tokens or local GPU inference on one-off commands like "turn on flashlight".
     */
    fun shouldAttemptExtraction(userUtterance: String): Boolean {
        val trimmed = userUtterance.trim()
        if (trimmed.length < 10) return false
        return PREFERENCE_OR_CORRECTION_REGEX.containsMatchIn(trimmed)
    }

    fun buildExtractionSystemPrompt(): String = """
        You extract permanent personal preferences, contact aliases, routing rules, or app rules from a voice assistant exchange.
        Output ONLY a single line in the exact format:
        CATEGORY: concise permanent fact
        Where CATEGORY is one of: CONTACT_ALIAS, ROUTING_PREF, APP_RULE, GENERAL_FACT.
        If there is NO permanent preference, alias, rule, or correction to remember, output ONLY:
        NONE
        Do not include markdown, quotes, or extra commentary.
    """.trimIndent()

    fun buildExtractionUserPrompt(
        userUtterance: String,
        assistantReply: String
    ): String = buildString {
        appendLine("User said: $userUtterance")
        if (assistantReply.isNotBlank()) {
            appendLine("Assistant replied: ${assistantReply.take(260)}")
        }
        append("Extract one permanent fact or output NONE:")
    }

    fun parseExtractedOutput(rawOutput: String): ExtractedMemoryCandidate? {
        val cleaned = rawOutput
            .replace(Regex("""<(think|thought)>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.isEmpty()) return null

        val firstLine = cleaned.lineSequence()
            .map { it.trim().trimStart('-', '*', '•').trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: return null

        if (firstLine.equals("NONE", ignoreCase = true) ||
            firstLine.startsWith("NONE", ignoreCase = true) ||
            firstLine.contains("no permanent", ignoreCase = true)
        ) {
            return null
        }

        val match = CATEGORY_LINE_REGEX.find(firstLine) ?: return null
        val category = MemoryCategory.normalize(match.groupValues[1])
        val fact = match.groupValues[2].trim().trim('"', '\'')
        if (fact.length < 6 || fact.length > 260) return null
        return ExtractedMemoryCandidate(category = category, factText = fact)
    }
}
