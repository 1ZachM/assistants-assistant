package com.assistant.gemini.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable
fun AssistantTheme(
    settings: ThemeSettings = ThemeSettings(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (settings.themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.DARK, AppThemeMode.OLED_DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val useOledBlack = useDark && (settings.themeMode == AppThemeMode.OLED_DARK || settings.oledBlackEnabled)

    val accentArgb = settings.accentArgb
    val accentColor = Color(accentArgb)

    val colorScheme = if (useDark) {
        val bgArgb = if (useOledBlack) 0xFF000000L else 0xFF0F172AL
        val surfaceArgb = if (useOledBlack) 0xFF0A0A0CL else 0xFF1E293BL
        val surfaceVariantArgb = if (useOledBlack) 0xFF16161AL else 0xFF334155L
        val primaryContainerArgb = ThemePaletteBuilder.blendArgb(bgArgb, accentArgb, if (useOledBlack) 0.28f else 0.32f)
        val onPrimaryColor = if (ThemePaletteBuilder.shouldUseDarkTextOn(accentArgb)) Color(0xFF06131E) else Color.White

        darkColorScheme(
            primary = accentColor,
            onPrimary = onPrimaryColor,
            primaryContainer = Color(primaryContainerArgb),
            onPrimaryContainer = Color(0xFFF1F5F9),
            secondary = Color(0xFF34D399),
            onSecondary = Color(0xFF052E24),
            secondaryContainer = if (useOledBlack) Color(0xFF0A241C) else Color(0xFF14332B),
            onSecondaryContainer = Color(0xFFD1FAE5),
            tertiary = Color(0xFFFBBF24),
            onTertiary = Color(0xFF2B1C00),
            tertiaryContainer = if (useOledBlack) Color(0xFF241B08) else Color(0xFF3B2F12),
            onTertiaryContainer = Color(0xFFFEF3C7),
            background = Color(bgArgb),
            onBackground = Color(0xFFF1F5F9),
            surface = Color(surfaceArgb),
            onSurface = Color(0xFFF1F5F9),
            surfaceVariant = Color(surfaceVariantArgb),
            onSurfaceVariant = if (useOledBlack) Color(0xFFA1A1AA) else Color(0xFFCBD5E1),
            error = Color(0xFFF87171),
            onError = Color(0xFF450A0A),
            errorContainer = if (useOledBlack) Color(0xFF2A0C0C) else Color(0xFF451A1A),
            onErrorContainer = Color(0xFFFEE2E2)
        )
    } else {
        // Darken very bright accents slightly in light mode so text/buttons keep crisp contrast
        val lightPrimaryArgb = if (ThemePaletteBuilder.relativeLuminance(accentArgb) > 0.65) {
            ThemePaletteBuilder.blendArgb(accentArgb, 0xFF0F172AL, 0.35f)
        } else {
            accentArgb
        }
        val onPrimaryColor = if (ThemePaletteBuilder.shouldUseDarkTextOn(lightPrimaryArgb)) Color(0xFF0F172A) else Color.White
        val primaryContainerArgb = ThemePaletteBuilder.blendArgb(0xFFFFFFFFL, accentArgb, 0.18f)

        lightColorScheme(
            primary = Color(lightPrimaryArgb),
            onPrimary = onPrimaryColor,
            primaryContainer = Color(primaryContainerArgb),
            onPrimaryContainer = Color(0xFF0F172A),
            secondary = Color(0xFF059669),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFD1FAE5),
            onSecondaryContainer = Color(0xFF064E3B),
            tertiary = Color(0xFFD97706),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFFEF3C7),
            onTertiaryContainer = Color(0xFF78350F),
            background = Color(0xFFF4F6FA),
            onBackground = Color(0xFF0F172A),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF0F172A),
            surfaceVariant = Color(0xFFE2E8F0),
            onSurfaceVariant = Color(0xFF475569),
            error = Color(0xFFDC2626),
            onError = Color.White,
            errorContainer = Color(0xFFFEE2E2),
            onErrorContainer = Color(0xFF7F1D1D)
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = colorScheme.background.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = colorScheme.surface.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
