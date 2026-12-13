package com.assistant.gemini.apps

import com.assistant.gemini.data.DirectActionLaunchType
import com.assistant.gemini.data.DirectAppAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomAppActionExecutorTest {

    @Test
    fun extractsUniquePlaceholderNamesAcrossUriAndExtras() {
        val action = DirectAppAction(
            id = "sms",
            name = "Send SMS",
            launchType = DirectActionLaunchType.VIEW_URI,
            uriTemplate = "smsto:{number}",
            extrasTemplates = mapOf("sms_body" to "Hi {recipient}: {message} ({number})")
        )

        assertEquals(
            listOf("number", "recipient", "message"),
            CustomAppActionExecutor.extractPlaceholderNames(action)
        )
    }

    @Test
    fun resolvesUriTemplatesWithPercentEncodingAndPlainTemplatesWithoutEncoding() {
        val params = mapOf(
            "phone" to "15551234567",
            "message" to "On my way home & picking up coffee!"
        )
        val uri = CustomAppActionExecutor.resolveUriTemplate(
            "https://api.whatsapp.com/send?phone={phone}&text={message}",
            params
        )
        assertEquals(
            "https://api.whatsapp.com/send?phone=15551234567&text=On%20my%20way%20home%20%26%20picking%20up%20coffee%21",
            uri
        )

        val plain = CustomAppActionExecutor.resolvePlainTemplate("Msg: {MESSAGE}", params)
        assertEquals("Msg: On my way home & picking up coffee!", plain)
    }

    @Test
    fun providesBuiltInTemplatesForPopularAppsPlusUniversalFallbacks() {
        val waTemplates = DirectAppTemplates.suggestionsFor("com.whatsapp", "WhatsApp")
        assertTrue(waTemplates.any { it.uriTemplate.contains("api.whatsapp.com/send") })

        val spotifyTemplates = DirectAppTemplates.suggestionsFor("com.spotify.music", "Spotify")
        assertTrue(spotifyTemplates.any { it.intentAction == "android.media.action.MEDIA_PLAY_FROM_SEARCH" })

        val sheetsTemplates = DirectAppTemplates.suggestionsFor("com.google.android.apps.docs.editors.sheets", "Sheets")
        assertTrue(sheetsTemplates.any { it.uriTemplate.contains("docs.google.com/spreadsheets/create") })
        assertTrue(sheetsTemplates.any { it.uriTemplate.contains("docs.google.com/spreadsheets/d/{sheet_id}/edit") })

        val genericTemplates = DirectAppTemplates.suggestionsFor("com.example.custom", "My Custom App")
        assertTrue(genericTemplates.isNotEmpty())
    }

    @Test
    fun bubbleTextScalesProportionallyWithBubbleSize() {
        val small = com.assistant.gemini.overlay.FloatingBubbleOverlayService.computeTextSp(40)
        val medium = com.assistant.gemini.overlay.FloatingBubbleOverlayService.computeTextSp(56)
        val large = com.assistant.gemini.overlay.FloatingBubbleOverlayService.computeTextSp(96)
        assertTrue(small >= 9f)
        assertTrue(medium > small)
        assertTrue(large > medium && large <= 18f)
    }
}
