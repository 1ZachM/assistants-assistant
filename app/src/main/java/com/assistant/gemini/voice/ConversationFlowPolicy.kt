package com.assistant.gemini.voice

import com.assistant.gemini.gemini.AssistantTools

enum class TurnFollowUpMode {
    NONE,
    AWAIT_CONFIRMATION,
    CONVERSATION_FOLLOW_UP
}

data class TurnOutcome(
    val followUpMode: TurnFollowUpMode,
    val timeoutSec: Int = 0
)

/**
 * Pure policy deciding whether the microphone should automatically reopen after a turn so the user
 * can hold a natural multi-turn conversation without repeatedly pressing buttons or saying the
 * wake phrase.
 */
object ConversationFlowPolicy {

    private val END_CONVERSATION_PHRASES = setOf(
        "thanks",
        "thank you",
        "thanks friday",
        "thank you friday",
        "that's all",
        "thats all",
        "that is all",
        "done",
        "i'm done",
        "im done",
        "all done",
        "stop listening",
        "stop",
        "goodbye",
        "bye",
        "bye bye",
        "good night",
        "goodnight",
        "never mind",
        "nevermind",
        "nothing else",
        "no thanks",
        "dismiss"
    )

    private val EXTERNAL_APP_LAUNCH_TOOLS = setOf(
        AssistantTools.TOOL_OPEN_APP,
        AssistantTools.TOOL_NAVIGATE_OSMAND
    )

    fun isConversationEndUtterance(transcript: String): Boolean {
        val normalized = transcript
            .trim()
            .lowercase()
            .replace(Regex("[^a-z0-9'\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty()) return false
        if (normalized in END_CONVERSATION_PHRASES) return true
        return normalized.startsWith("that's all ") ||
            normalized.startsWith("thats all ") ||
            normalized.endsWith(" that's all") ||
            normalized.endsWith(" thats all") ||
            normalized.startsWith("stop listening") ||
            normalized.startsWith("goodbye ") ||
            normalized.startsWith("thanks ") ||
            normalized.startsWith("thank you ")
    }

    fun shouldReopenForFollowUp(
        conversationModeEnabled: Boolean,
        timeoutSec: Int,
        userTranscript: String,
        executedToolNames: List<String>,
        hadError: Boolean,
        allowBackgroundOverlayFollowUp: Boolean = false
    ): TurnOutcome {
        val isContinuous = timeoutSec == com.assistant.gemini.data.AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS
        if (!conversationModeEnabled || (!isContinuous && timeoutSec <= 0)) {
            return TurnOutcome(TurnFollowUpMode.NONE)
        }
        if (hadError) {
            return TurnOutcome(TurnFollowUpMode.NONE)
        }
        if (isConversationEndUtterance(userTranscript)) {
            return TurnOutcome(TurnFollowUpMode.NONE)
        }
        // Only suppress follow-up after launching an external app when legacy foreground-only mode is active;
        // in background overlay mode the mic stays alive quietly in the camera-cutout pill without stealing focus!
        if (!allowBackgroundOverlayFollowUp && executedToolNames.any { it in EXTERNAL_APP_LAUNCH_TOOLS }) {
            return TurnOutcome(TurnFollowUpMode.NONE)
        }
        return TurnOutcome(
            followUpMode = TurnFollowUpMode.CONVERSATION_FOLLOW_UP,
            timeoutSec = timeoutSec
        )
    }
}
