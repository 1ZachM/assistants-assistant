package com.assistant.gemini.telegram

enum class TelegramEngine(val label: String) {
    TDLIB("TDLib"),
    ACCESSIBILITY("Accessibility")
}

data class TelegramSendResult(
    val success: Boolean,
    val engine: TelegramEngine,
    val message: String,
    val resolvedRecipient: String? = null
)

sealed class TdAuthUiState {
    data object NotConfigured : TdAuthUiState()
    data object Starting : TdAuthUiState()
    data object WaitPhoneNumber : TdAuthUiState()
    data class WaitCode(val hint: String = "") : TdAuthUiState()
    data class WaitPassword(val passwordHint: String = "") : TdAuthUiState()
    data class Ready(val userDisplayName: String = "Connected") : TdAuthUiState()
    data object LoggingOut : TdAuthUiState()
    data object Closed : TdAuthUiState()
    data class Error(val message: String) : TdAuthUiState()
}

data class ContactCandidate(
    val id: Long,
    val displayName: String,
    val username: String = "",
    val isChat: Boolean = true
)

object ContactMatcher {
    /**
     * Picks the best contact/chat match for a spoken recipient name (e.g. "Mander").
     */
    fun findBestMatch(query: String, candidates: List<ContactCandidate>): ContactCandidate? {
        val needle = query.trim().lowercase().removePrefix("@")
        if (needle.isEmpty() || candidates.isEmpty()) return null

        val scored = candidates.mapNotNull { candidate ->
            val name = candidate.displayName.trim().lowercase()
            val user = candidate.username.trim().lowercase().removePrefix("@")
            val words = name.split(Regex("\\s+")).filter { it.isNotEmpty() }

            val score = when {
                name == needle || (user.isNotEmpty() && user == needle) -> 100
                words.any { it == needle } -> 90
                name.startsWith(needle) || (user.isNotEmpty() && user.startsWith(needle)) -> 80
                words.any { it.startsWith(needle) } -> 70
                name.contains(needle) || (user.isNotEmpty() && user.contains(needle)) -> 55
                else -> 0
            }
            if (score > 0) candidate to (score + if (candidate.isChat) 2 else 0) else null
        }

        return scored.maxByOrNull { it.second }?.first
    }
}
