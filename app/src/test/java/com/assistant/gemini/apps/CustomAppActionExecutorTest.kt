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

        val genericTemplates = DirectAppTemplates.suggestionsFor("com.example.custom", "My Custom App")
        assertTrue(genericTemplates.isNotEmpty())
    }
}
