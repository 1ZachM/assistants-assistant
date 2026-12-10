package com.assistant.gemini.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    OLED_DARK("OLED Black"),
    LIGHT("Light")
}

data class AccentPreset(
    val name: String,
    val argb: Long
)

data class ThemeSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val oledBlackEnabled: Boolean = false,
    val accentArgb: Long = 0xFF38BDF8L
)

/**
 * Pure color & contrast utilities for dynamic theming (Light, Dark, and Pure OLED Black) and
 * custom HSV/Hex accent color picking.
 */
object ThemePaletteBuilder {

    val ACCENT_PRESETS: List<AccentPreset> = listOf(
        AccentPreset("Sky", 0xFF38BDF8L),
        AccentPreset("Emerald", 0xFF34D399L),
        AccentPreset("Violet", 0xFFA78BFAL),
        AccentPreset("Rose", 0xFFFB7185L),
        AccentPreset("Amber", 0xFFFBBF24L),
        AccentPreset("Orange", 0xFFFB923CL),
        AccentPreset("Teal", 0xFF2DD4BFL),
        AccentPreset("Indigo", 0xFF818CF8L),
        AccentPreset("Lime", 0xFFA3E635L),
        AccentPreset("Silver", 0xFFE2E8F0L)
    )

    fun parseHexColor(raw: String): Long? {
        val cleaned = raw.trim().removePrefix("#").uppercase()
        val hex = when (cleaned.length) {
            6 -> "FF$cleaned"
            8 -> cleaned
            else -> return null
        }
        return hex.toLongOrNull(16)
    }

    fun formatHexRgb(argb: Long): String {
        val rgb = (argb and 0x00FFFFFFL)
        return String.format("#%06X", rgb)
    }

    /**
     * Relative luminance [0.0..1.0] used to pick readable dark or light foreground text on top of
     * any user-selected accent color.
     */
    fun relativeLuminance(argb: Long): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun shouldUseDarkTextOn(argb: Long): Boolean = relativeLuminance(argb) > 0.52

    /**
     * Converts HSV (h in 0..360, s in 0..1, v in 0..1) into an opaque ARGB Long (0xFFRRGGBB).
     */
    fun hsvToArgb(hue: Float, saturation: Float, value: Float): Long {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)

        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c

        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)

        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    /**
     * Converts an opaque ARGB Long into Triple(hue 0..360, saturation 0..1, value 0..1).
     */
    fun argbToHsv(argb: Long): Triple<Float, Float, Float> {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val hue = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = if (maxC == 0f) 0f else delta / maxC
        return Triple(hue, sat, maxC)
    }

    fun blendArgb(baseArgb: Long, overlayArgb: Long, ratio: Float): Long {
        val t = ratio.coerceIn(0f, 1f)
        val r1 = (baseArgb shr 16) and 0xFF
        val g1 = (baseArgb shr 8) and 0xFF
        val b1 = baseArgb and 0xFF

        val r2 = (overlayArgb shr 16) and 0xFF
        val g2 = (overlayArgb shr 8) and 0xFF
        val b2 = overlayArgb and 0xFF

        val r = (r1 + (r2 - r1) * t).roundToInt().coerceIn(0, 255)
        val g = (g1 + (g2 - g1) * t).roundToInt().coerceIn(0, 255)
        val b = (b1 + (b2 - b1) * t).roundToInt().coerceIn(0, 255)
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
}
