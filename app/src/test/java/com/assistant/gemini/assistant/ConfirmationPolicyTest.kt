package com.assistant.gemini.assistant

import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.gemini.AssistantTools
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmationPolicyTest {

    @Test
    fun telegramMessageRequiresConfirmationByDefault() {
        val call = AiToolCall(
            id = "call_1",
            name = AssistantTools.TOOL_SEND_TELEGRAM,
            args = buildJsonObject {
                put("recipient", "Mander")
                put("message", "Heading home. Do you need anything sweetheart?")
                put("send_immediately", false)
            }
        )
        assertTrue(
            ConfirmationPolicy.requiresConfirmation(
                call,
                "Text Mander with Telegram: Heading home. Do you need anything sweetheart?"
            )
        )
        val pending = ConfirmationPolicy.buildPendingAction(call)
        assertTrue(pending.confirmationPrompt.contains("Mander"))
        assertTrue(pending.confirmationPrompt.contains("Heading home. Do you need anything sweetheart?"))
    }

    @Test
    fun telegramMessageBypassesConfirmationWhenModelSetsImmediate() {
        val call = AiToolCall(
            id = "call_2",
            name = AssistantTools.TOOL_SEND_TELEGRAM,
            args = buildJsonObject {
                put("recipient", "Mander")
                put("message", "Heading home now")
                put("send_immediately", true)
            }
        )
        assertFalse(
            ConfirmationPolicy.requiresConfirmation(
                call,
                "Text Mander on Telegram immediately: Heading home now"
            )
        )
    }

    @Test
    fun telegramMessageBypassesConfirmationWhenUtteranceSaysImmediatelyEvenIfModelForgot() {
        val call = AiToolCall(
            id = "call_3",
            name = AssistantTools.TOOL_SEND_TELEGRAM,
            args = buildJsonObject {
                put("recipient", "Mander")
                put("message", "Outside now")
                put("send_immediately", false)
            }
        )
        assertFalse(
            ConfirmationPolicy.requiresConfirmation(
                call,
                "Send immediately to Mander on Telegram: Outside now"
            )
        )
        assertFalse(
            ConfirmationPolicy.requiresConfirmation(
                call,
                "Text Mander on Telegram without asking: Outside now"
            )
        )
    }

    @Test
    fun osmandNavigationDoesNotRequireConfirmation() {
        val call = AiToolCall(
            id = "call_4",
            name = AssistantTools.TOOL_NAVIGATE_OSMAND,
            args = buildJsonObject {
                put("destination", "Central Park")
                put("profile", "car")
            }
        )
        assertFalse(ConfirmationPolicy.requiresConfirmation(call, "Navigate to Central Park with OsmAnd"))
    }

    @Test
    fun parsesSpokenConfirmationResponses() {
        assertEquals(ConfirmationDecision.APPROVE, ConfirmationPolicy.parseConfirmationResponse("Yes"))
        assertEquals(ConfirmationDecision.APPROVE, ConfirmationPolicy.parseConfirmationResponse("Yes, send it!"))
        assertEquals(ConfirmationDecision.APPROVE, ConfirmationPolicy.parseConfirmationResponse("go ahead"))
        assertEquals(ConfirmationDecision.CANCEL, ConfirmationPolicy.parseConfirmationResponse("No"))
        assertEquals(ConfirmationDecision.CANCEL, ConfirmationPolicy.parseConfirmationResponse("Cancel please"))
        assertEquals(ConfirmationDecision.CANCEL, ConfirmationPolicy.parseConfirmationResponse("Never mind"))
        assertEquals(
            ConfirmationDecision.OTHER,
            ConfirmationPolicy.parseConfirmationResponse("Change the message to see you soon")
        )
    }

    @Test
    fun porterMutatingActionsRequireConfirmationWhenEnabled() {
        val forceStop = AiToolCall(
            id = "call_p1",
            name = AssistantTools.TOOL_PORTER_ACTION,
            args = buildJsonObject {
                put("action", "force_stop_app")
                put("package_name", "com.spotify.music")
            }
        )
        assertTrue(
            ConfirmationPolicy.requiresConfirmation(
                toolCall = forceStop,
                originalUtterance = "Force stop Spotify",
                porterRequireConfirmation = true
            )
        )
        assertFalse(
            ConfirmationPolicy.requiresConfirmation(
                toolCall = forceStop,
                originalUtterance = "Force stop Spotify immediately",
                porterRequireConfirmation = true
            )
        )
        assertFalse(
            ConfirmationPolicy.requiresConfirmation(
                toolCall = forceStop,
                originalUtterance = "Force stop Spotify",
                porterRequireConfirmation = false
            )
        )

        val readOnly = AiToolCall(
            id = "call_p2",
            name = AssistantTools.TOOL_PORTER_ACTION,
            args = buildJsonObject {
                put("action", "get_setting")
                put("namespace", "system")
                put("setting_key", "screen_brightness")
            }
        )
        assertFalse(
            ConfirmationPolicy.requiresConfirmation(
                toolCall = readOnly,
                originalUtterance = "Check screen brightness",
                porterRequireConfirmation = true
            )
        )
    }
}
