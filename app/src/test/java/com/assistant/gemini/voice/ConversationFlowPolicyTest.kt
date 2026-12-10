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
}
