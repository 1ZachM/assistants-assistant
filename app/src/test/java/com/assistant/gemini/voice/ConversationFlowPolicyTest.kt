package com.assistant.gemini.voice

import com.assistant.gemini.gemini.AssistantTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationFlowPolicyTest {

    @Test
    fun reopensMicForFollowUpWhenConversationModeEnabled() {
        val outcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = true,
            timeoutSec = 8,
            userTranscript = "What is the weather like?",
            executedToolNames = emptyList(),
            hadError = false
        )
        assertEquals(TurnFollowUpMode.CONVERSATION_FOLLOW_UP, outcome.followUpMode)
        assertEquals(8, outcome.timeoutSec)
    }

    @Test
    fun endsConversationOnNaturalExitPhrases() {
        assertTrue(ConversationFlowPolicy.isConversationEndUtterance("Thanks!"))
        assertTrue(ConversationFlowPolicy.isConversationEndUtterance("That's all, Friday"))
        assertTrue(ConversationFlowPolicy.isConversationEndUtterance("stop listening"))
        assertTrue(ConversationFlowPolicy.isConversationEndUtterance("goodbye"))
        assertFalse(ConversationFlowPolicy.isConversationEndUtterance("Tell me a joke"))

        val outcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = true,
            timeoutSec = 10,
            userTranscript = "Thanks, that's all",
            executedToolNames = emptyList(),
            hadError = false
        )
        assertEquals(TurnFollowUpMode.NONE, outcome.followUpMode)
    }

    @Test
    fun doesNotStealFocusAfterLaunchingExternalAppsOrOnError() {
        val navOutcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = true,
            timeoutSec = 8,
            userTranscript = "Navigate to Central Park",
            executedToolNames = listOf(AssistantTools.TOOL_NAVIGATE_OSMAND),
            hadError = false
        )
        assertEquals(TurnFollowUpMode.NONE, navOutcome.followUpMode)

        val errOutcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = true,
            timeoutSec = 8,
            userTranscript = "Run task",
            executedToolNames = emptyList(),
            hadError = true
        )
        assertEquals(TurnFollowUpMode.NONE, errOutcome.followUpMode)

        val disabledOutcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = false,
            timeoutSec = 8,
            userTranscript = "Hello",
            executedToolNames = emptyList(),
            hadError = false
        )
        assertEquals(TurnFollowUpMode.NONE, disabledOutcome.followUpMode)
    }

    @Test
    fun supportsExtendedWindowsOver30SecondsAndContinuousMode() {
        val longOutcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = true,
            timeoutSec = 120,
            userTranscript = "Tell me about Gemma 4",
            executedToolNames = emptyList(),
            hadError = false
        )
        assertEquals(TurnFollowUpMode.CONVERSATION_FOLLOW_UP, longOutcome.followUpMode)
        assertEquals(120, longOutcome.timeoutSec)

        val continuousOutcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = true,
            timeoutSec = com.assistant.gemini.data.AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS,
            userTranscript = "Stay with me while I pack",
            executedToolNames = emptyList(),
            hadError = false
        )
        assertEquals(TurnFollowUpMode.CONVERSATION_FOLLOW_UP, continuousOutcome.followUpMode)
        assertEquals(com.assistant.gemini.data.AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS, continuousOutcome.timeoutSec)
    }

    @Test
    fun backgroundOverlayModeKeepsFollowUpAliveAcrossExternalAppLaunches() {
        val outcome = ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = true,
            timeoutSec = 60,
            userTranscript = "Open Google Maps",
            executedToolNames = listOf(AssistantTools.TOOL_OPEN_APP),
            hadError = false,
            allowBackgroundOverlayFollowUp = true
        )
        assertEquals(TurnFollowUpMode.CONVERSATION_FOLLOW_UP, outcome.followUpMode)
        assertEquals(60, outcome.timeoutSec)
    }
}
