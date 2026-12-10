package com.assistant.gemini.trigger

data class WakeWordMatch(
    val matchedPhrase: String,
    val trailingCommand: String
)

/**
 * Matches customizable wake phrases (e.g. "okay Friday", "hey Jarvis", "computer") in speech
 * transcripts and extracts any inline command spoken immediately after the wake phrase.
 */
object WakeWordMatcher {

    fun match(transcript: String, wakePhrases: List<String>): WakeWordMatch? {
        val rawTranscript = transcript.trim()
        if (rawTranscript.isEmpty() || wakePhrases.isEmpty()) return null

        val normalizedTokens = tokenizeWithSpans(rawTranscript)
        if (normalizedTokens.isEmpty()) return null

        // Try longest phrases first so "okay friday" wins over "friday" if both are configured
        val candidates = wakePhrases
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedByDescending { it.length }

        for (phrase in candidates) {
            val phraseTokens = tokenize(phrase)
            if (phraseTokens.isEmpty()) continue
            if (phraseTokens.size > normalizedTokens.size) continue

            for (startIdx in 0..(normalizedTokens.size - phraseTokens.size)) {
                var allMatch = true
                for (offset in phraseTokens.indices) {
                    if (normalizedTokens[startIdx + offset].normalized != phraseTokens[offset]) {
                        allMatch = false
                        break
                    }
                }
                if (allMatch) {
                    val endCharIndex = normalizedTokens[startIdx + phraseTokens.size - 1].endIndex
                    val trailing = rawTranscript
                        .substring(endCharIndex)
                        .trimStart(' ', ',', ':', ';', '.', '!', '?', '-', '—')
                        .trim()
                    return WakeWordMatch(
                        matchedPhrase = phrase,
                        trailingCommand = trailing
                    )
                }
            }
        }
        return null
    }

    private data class TokenSpan(
        val normalized: String,
        val endIndex: Int
    )

    private fun tokenize(input: String): List<String> =
        tokenizeWithSpans(input).map { it.normalized }

    private fun tokenizeWithSpans(input: String): List<TokenSpan> {
        val regex = Regex("[\\p{L}\\p{N}']+")
        return regex.findAll(input).map { matchResult ->
            TokenSpan(
                normalized = normalizeWord(matchResult.value),
                endIndex = matchResult.range.last + 1
            )
        }.filter { it.normalized.isNotEmpty() }.toList()
    }

    private fun normalizeWord(word: String): String {
        val cleaned = word.lowercase().replace("'", "")
        return when (cleaned) {
            "ok", "okey", "okay" -> "okay"
            else -> cleaned
        }
    }
}
