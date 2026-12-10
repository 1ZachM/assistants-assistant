package com.assistant.gemini.telegram

import com.assistant.gemini.accessibility.AssistantAccessibilityService
import com.assistant.gemini.accessibility.TelegramAccessibilityAutomator
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.data.TelegramDeliveryMode

/**
 * Routes Telegram send requests across BOTH supported engines:
 *   1. TDLib (direct Telegram Client API — instant, works even when locked)
 *   2. Android AccessibilityService (automates the official Telegram UI on screen)
 */
class TelegramRouter(
    private val preferences: AppPreferences,
    val tdLibManager: TdLibTelegramManager,
    val accessibilityAutomator: TelegramAccessibilityAutomator
) {
    suspend fun sendMessage(
        recipient: String,
        message: String,
        requestedMethod: String? = null
    ): TelegramSendResult {
        val effectiveMode = when (requestedMethod?.trim()?.lowercase()) {
            "tdlib", "api", "direct" -> TelegramDeliveryMode.TDLIB_ONLY
            "accessibility", "ui", "app", "screen" -> TelegramDeliveryMode.ACCESSIBILITY_ONLY
            else -> preferences.telegramMode
        }

        return when (effectiveMode) {
            TelegramDeliveryMode.TDLIB_ONLY -> {
                tdLibManager.sendMessage(recipient, message)
            }

            TelegramDeliveryMode.ACCESSIBILITY_ONLY -> {
                accessibilityAutomator.sendMessage(recipient, message)
            }

            TelegramDeliveryMode.AUTO -> {
                if (tdLibManager.isReady) {
                    val tdResult = tdLibManager.sendMessage(recipient, message)
                    if (tdResult.success) {
                        return tdResult
                    }
                    // Fall back to Accessibility if enabled and TDLib failed
                    if (AssistantAccessibilityService.isConnected.value) {
                        val accResult = accessibilityAutomator.sendMessage(recipient, message)
                        if (accResult.success) return accResult
                        return TelegramSendResult(
                            success = false,
                            engine = TelegramEngine.ACCESSIBILITY,
                            message = "TDLib failed (${tdResult.message}); Accessibility fallback also failed (${accResult.message})."
                        )
                    }
                    return tdResult
                }

                if (AssistantAccessibilityService.isConnected.value) {
                    return accessibilityAutomator.sendMessage(recipient, message)
                }

                TelegramSendResult(
                    success = false,
                    engine = TelegramEngine.TDLIB,
                    message = "Neither Telegram TDLib nor Accessibility Service is ready. Sign in to TDLib or enable Accessibility in the Telegram tab."
                )
            }
        }
    }
}
