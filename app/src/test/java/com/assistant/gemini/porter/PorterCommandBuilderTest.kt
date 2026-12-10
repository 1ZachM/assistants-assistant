package com.assistant.gemini.porter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PorterCommandBuilderTest {

    @Test
    fun classifiesReadOnlyVsMutatingActions() {
        assertFalse(PorterCommandBuilder.isMutatingAction("get_setting"))
        assertFalse(PorterCommandBuilder.isMutatingAction("list_packages"))
        assertFalse(PorterCommandBuilder.isMutatingAction("whoami"))

        assertTrue(PorterCommandBuilder.isMutatingAction("shell"))
        assertTrue(PorterCommandBuilder.isMutatingAction("put_setting"))
        assertTrue(PorterCommandBuilder.isMutatingAction("force_stop_app"))
        assertTrue(PorterCommandBuilder.isMutatingAction("toggle_wifi"))
    }

    @Test
    fun buildsStructuredAdbCommandsSafely() {
        assertEquals(
            "am force-stop com.spotify.music",
            PorterCommandBuilder.buildCommand("force_stop_app", packageName = "com.spotify.music").getOrThrow()
        )
        assertEquals(
            "svc wifi disable",
            PorterCommandBuilder.buildCommand("toggle_wifi", enabled = false).getOrThrow()
        )
        assertEquals(
            "settings get system screen_brightness",
            PorterCommandBuilder.buildCommand(
                "get_setting",
                namespace = "system",
                settingKey = "screen_brightness"
            ).getOrThrow()
        )
        assertEquals(
            "input text 'hello%sworld'",
            PorterCommandBuilder.buildCommand("input_text", text = "hello world").getOrThrow()
        )
        assertEquals(
            "input tap 540 1200",
            PorterCommandBuilder.buildCommand("tap", x = 540, y = 1200).getOrThrow()
        )
    }

    @Test
    fun rejectsUnsafePackageNameAndInvalidNamespace() {
        assertTrue(
            PorterCommandBuilder.buildCommand("force_stop_app", packageName = "com.bad; rm -rf /").isFailure
        )
        assertTrue(
            PorterCommandBuilder.buildCommand("get_setting", namespace = "invalid", settingKey = "foo").isFailure
        )
    }
}
