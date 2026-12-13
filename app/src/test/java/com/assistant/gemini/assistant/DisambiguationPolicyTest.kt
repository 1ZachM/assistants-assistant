package com.assistant.gemini.assistant

import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.gemini.AssistantTools
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DisambiguationPolicyTest {

    @Test
    fun asksWhichNavAppWhenUnspecified() {
        val call = AiToolCall(
            id = "c1",
            name = AssistantTools.TOOL_NAVIGATE_OSMAND,
            args = buildJsonObject {
                put("destination", "Costco")
                put("profile", "car")
            }
        )
        val pending = DisambiguationPolicy.checkNeedsDisambiguation(
            enabled = true,
            toolCall = call,
            recentUserContext = "Navigate to Costco",
            installedNavApps = listOf("OsmAnd+", "Google Maps", "Waze")
        )
        assertNotNull(pending)
        assertTrue(pending is PendingDisambiguation.Navigation)
        assertTrue(pending!!.prompt.contains("Navigate to Costco with which app?"))
        assertTrue(pending.prompt.contains("Google Maps"))
    }

    @Test
    fun skipsNavDisambiguationWhenAppExplicitlyNamed() {
        val call = AiToolCall(
            id = "c2",
            name = AssistantTools.TOOL_NAVIGATE_WITH_APP,
            args = buildJsonObject {
                put("destination", "Costco")
                put("app_name", "Google Maps")
            }
        )
        val pending = DisambiguationPolicy.checkNeedsDisambiguation(
            enabled = true,
            toolCall = call,
            recentUserContext = "Navigate to Costco using Google Maps"
        )
        assertNull(pending)
    }

    @Test
    fun asksExactMessagingServiceQuestionWhenUnspecified() {
        val call = AiToolCall(
            id = "c3",
            name = AssistantTools.TOOL_SEND_TELEGRAM,
            args = buildJsonObject {
                put("recipient", "Amanda")
                put("message", "I am on my way")
                put("send_immediately", false)
            }
        )
        val pending = DisambiguationPolicy.checkNeedsDisambiguation(
            enabled = true,
            toolCall = call,
            recentUserContext = "Text Amanda I am on my way"
        )
        assertNotNull(pending)
        assertTrue(pending is PendingDisambiguation.Messaging)
        assertEquals("Message Amanda with which service?", pending!!.prompt)
    }

    @Test
    fun skipsMessagingDisambiguationWhenTelegramExplicit() {
        val call = AiToolCall(
            id = "c4",
            name = AssistantTools.TOOL_SEND_TELEGRAM,
            args = buildJsonObject {
                put("recipient", "Amanda")
                put("message", "Hi")
            }
        )
        val pending = DisambiguationPolicy.checkNeedsDisambiguation(
            enabled = true,
            toolCall = call,
            recentUserContext = "Send a Telegram message to Amanda saying Hi"
        )
        assertNull(pending)
    }

    @Test
    fun resolvesNavigationReplyToChosenApp() {
        val pending = PendingDisambiguation.Navigation(
            destination = "Home",
            profile = "motorcycle",
            latitude = 45.5,
            longitude = -122.6,
            availableApps = listOf("OsmAnd+", "Google Maps", "Waze"),
            prompt = "Navigate to Home with which app?"
        )
        val res = DisambiguationPolicy.resolveUserReply("use Google Maps", pending)
        assertTrue(res is DisambiguationResolution.ExecuteTool)
        val tool = (res as DisambiguationResolution.ExecuteTool).toolCall
        assertEquals(AssistantTools.TOOL_NAVIGATE_WITH_APP, tool.name)
        assertEquals("Google Maps", tool.args["app_name"]?.jsonPrimitive?.contentOrNull)
        assertEquals("Home", tool.args["destination"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun resolvesMessagingReplyForTelegramAndSms() {
        val pending = PendingDisambiguation.Messaging(
            recipient = "Amanda",
            message = "Running 5 min late",
            sendImmediately = false,
            availableServices = listOf("Telegram", "SMS", "WhatsApp"),
            prompt = "Message Amanda with which service?"
        )

        val tgRes = DisambiguationPolicy.resolveUserReply("Telegram", pending)
        assertTrue(tgRes is DisambiguationResolution.ExecuteTool)
        assertEquals(AssistantTools.TOOL_SEND_TELEGRAM, (tgRes as DisambiguationResolution.ExecuteTool).toolCall.name)

        val smsRes = DisambiguationPolicy.resolveUserReply("SMS", pending)
        assertTrue(smsRes is DisambiguationResolution.ExecuteTool)
        val smsTool = (smsRes as DisambiguationResolution.ExecuteTool).toolCall
        assertEquals(AssistantTools.TOOL_SEND_MESSAGE_WITH_APP, smsTool.name)
        assertEquals("SMS", smsTool.args["service"]?.jsonPrimitive?.contentOrNull)

        val cancelRes = DisambiguationPolicy.resolveUserReply("never mind", pending)
        assertTrue(cancelRes is DisambiguationResolution.Cancelled)
    }
}
