package com.assistant.gemini.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePaletteBuilderTest {

    @Test
    fun parsesAndFormatsHexColors() {
        assertEquals(0xFF38BDF8L, ThemePaletteBuilder.parseHexColor("#38BDF8"))
        assertEquals(0xFF38BDF8L, ThemePaletteBuilder.parseHexColor("38bdf8"))
        assertEquals(0xFF10B981L, ThemePaletteBuilder.parseHexColor("#FF10B981"))
        assertNull(ThemePaletteBuilder.parseHexColor("#123"))
        assertEquals("#38BDF8", ThemePaletteBuilder.formatHexRgb(0xFF38BDF8L))
    }

    @Test
    fun roundTripsHsvToArgbReasonably() {
        val red = ThemePaletteBuilder.hsvToArgb(0f, 1f, 1f)
        assertEquals(0xFFFF0000L, red)
        val (h, s, v) = ThemePaletteBuilder.argbToHsv(red)
        assertEquals(0f, h, 0.5f)
        assertEquals(1f, s, 0.01f)
        assertEquals(1f, v, 0.01f)
    }

    @Test
    fun selectsReadableForegroundTextBasedOnLuminance() {
        assertTrue(ThemePaletteBuilder.shouldUseDarkTextOn(0xFFFBBF24L)) // bright amber
        assertTrue(ThemePaletteBuilder.shouldUseDarkTextOn(0xFFE2E8F0L)) // silver
        assertFalse(ThemePaletteBuilder.shouldUseDarkTextOn(0xFF1E3A8AL)) // deep blue
        assertFalse(ThemePaletteBuilder.shouldUseDarkTextOn(0xFF000000L)) // OLED black
    }
}
