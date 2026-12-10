package com.assistant.gemini.accessibility

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.assistant.gemini.telegram.TelegramEngine
import com.assistant.gemini.telegram.TelegramSendResult
import kotlinx.coroutines.delay

/**
 * Automates the installed Telegram Android app via [AssistantAccessibilityService]:
 *   1. Launch Telegram
 *   2. Tap Search
 *   3. Enter recipient name
 *   4. Tap matching chat/contact
 *   5. Type message into composer
 *   6. Tap Send
 */
class TelegramAccessibilityAutomator(private val context: Context) {

    companion object {
        val TELEGRAM_PACKAGES = listOf(
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thunderdog.challegram"
        )
    }

    fun findInstalledTelegramPackage(): String? {
        val pm = context.packageManager
        for (pkg in TELEGRAM_PACKAGES) {
            val installed = runCatching {
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    suspend fun sendMessage(recipient: String, message: String): TelegramSendResult {
        val service = AssistantAccessibilityService.instance
            ?: return TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Accessibility Service is not enabled. Enable 'Assistant's Assistant UI Control' in Android Accessibility settings."
            )

        val telegramPkg = findInstalledTelegramPackage()
            ?: return TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Telegram app is not installed on this device."
            )

        // Step 1: Launch Telegram
        val launchIntent = context.packageManager.getLaunchIntentForPackage(telegramPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: return TelegramSendResult(
            success = false,
            engine = TelegramEngine.ACCESSIBILITY,
            message = "Could not create launch intent for Telegram."
        )
        context.startActivity(launchIntent)

        // Wait for Telegram to come to foreground
        val inForeground = waitUntil(timeoutMs = 5_000L) {
            val rootPkg = service.getRootNodeSafe()?.packageName?.toString().orEmpty()
            rootPkg in TELEGRAM_PACKAGES
        }
        if (!inForeground) {
            return TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Timed out waiting for Telegram to open. Ensure the phone is unlocked."
            )
        }
        delay(500)

        // Step 2: Check if already inside the target recipient's chat
        if (!isInRecipientChat(service, recipient)) {
            // If we're deep inside another chat (composer exists without Search icon), press back
            repeat(2) {
                if (findSearchButton(service) == null && findMessageInput(service) != null) {
                    service.pressBack()
                    delay(450)
                }
            }

            // Step 3: Tap Search button
            val searchBtn = waitForNode(timeoutMs = 3_500L) { findSearchButton(service) }
                ?: return TelegramSendResult(
                    success = false,
                    engine = TelegramEngine.ACCESSIBILITY,
                    message = "Could not find the Search button in Telegram."
                )
            service.clickNodeOrClickableParent(searchBtn)
            delay(450)

            // Step 4: Type recipient name in Search input
            val searchField = waitForNode(timeoutMs = 3_500L) { findSearchEditText(service) }
                ?: return TelegramSendResult(
                    success = false,
                    engine = TelegramEngine.ACCESSIBILITY,
                    message = "Could not find the Search input field in Telegram."
                )
            service.setText(searchField, recipient)
            delay(900)

            // Step 5: Pick matching contact/chat result
            val contactNode = waitForNode(timeoutMs = 4_500L) {
                findRecipientResultNode(service, recipient)
            } ?: return TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Could not find a Telegram chat matching '$recipient'."
            )
            service.clickNodeOrClickableParent(contactNode)
            delay(650)
        }

        // Step 6: Enter message into composer
        val composer = waitForNode(timeoutMs = 4_000L) { findMessageInput(service) }
            ?: return TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Opened chat for '$recipient', but could not locate the message input box."
            )
        if (!service.setText(composer, message)) {
            return TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Failed to type the message into Telegram."
            )
        }
        delay(450)

        // Step 7: Click Send button
        val sendButton = waitForNode(timeoutMs = 3_500L) { findSendButton(service) }
            ?: return TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Typed message for '$recipient', but could not find Telegram's Send button."
            )

        val clicked = service.clickNodeOrClickableParent(sendButton)
        return if (clicked) {
            TelegramSendResult(
                success = true,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Sent message to $recipient via Telegram app."
            )
        } else {
            TelegramSendResult(
                success = false,
                engine = TelegramEngine.ACCESSIBILITY,
                message = "Could not tap Telegram's Send button."
            )
        }
    }

    private fun isInRecipientChat(service: AssistantAccessibilityService, recipient: String): Boolean {
        if (findMessageInput(service) == null) return false
        val needle = recipient.trim().lowercase()
        val headerMatch = service.findFirstNode { node ->
            if (node.isEditable) return@findFirstNode false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            // Chat header is near the top of the screen
            rect.top < 350 &&
                (node.text?.toString()?.lowercase()?.contains(needle) == true ||
                    node.contentDescription?.toString()?.lowercase()?.contains(needle) == true)
        }
        return headerMatch != null
    }

    private fun findSearchButton(service: AssistantAccessibilityService): AccessibilityNodeInfo? {
        return service.findFirstNode { node ->
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.lowercase().orEmpty()
            !node.isEditable && (
                desc == "search" ||
                    desc.contains("search") ||
                    text == "search" ||
                    id.contains("search")
                )
        }
    }

    private fun findSearchEditText(service: AssistantAccessibilityService): AccessibilityNodeInfo? {
        val editables = service.findAllNodes { it.isEditable && it.isVisibleToUser }
        if (editables.isEmpty()) return null
        // Prefer editable near top of screen or with "search" hint
        return editables.firstOrNull { node ->
            val hint = node.hintText?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            hint.contains("search") || desc.contains("search")
        } ?: editables.minByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            rect.top
        }
    }

    private fun findRecipientResultNode(
        service: AssistantAccessibilityService,
        recipient: String
    ): AccessibilityNodeInfo? {
        val needle = recipient.trim().lowercase()
        val candidates = service.findAllNodes { node ->
            if (node.isEditable || !node.isVisibleToUser) return@findAllNodes false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            // Exclude top toolbar/search box area
            if (rect.top < 180) return@findAllNodes false
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            text.contains(needle) || desc.contains(needle)
        }

        // Prefer exact match, then startsWith, then contains (highest on screen first)
        return candidates.minWithOrNull(
            compareBy<AccessibilityNodeInfo>(
                { node ->
                    val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "")
                        .trim().lowercase()
                    when {
                        label == needle -> 0
                        label.startsWith(needle) -> 1
                        else -> 2
                    }
                },
                { node ->
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    rect.top
                }
            )
        )
    }

    private fun findMessageInput(service: AssistantAccessibilityService): AccessibilityNodeInfo? {
        val editables = service.findAllNodes { it.isEditable && it.isVisibleToUser }
        if (editables.isEmpty()) return null
        return editables.firstOrNull { node ->
            val hint = node.hintText?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()
            hint.contains("message") || text == "message"
        } ?: editables.maxByOrNull { node ->
            val rect = Rect()
            node.getBoundsInScreen(rect)
            rect.bottom
        }
    }

    private fun findSendButton(service: AssistantAccessibilityService): AccessibilityNodeInfo? {
        return service.findFirstNode { node ->
            if (!node.isVisibleToUser) return@findFirstNode false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            desc == "send" || desc.startsWith("send") || text == "send"
        }
    }

    private suspend fun waitUntil(timeoutMs: Long, pollMs: Long = 200L, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            delay(pollMs)
        }
        return false
    }

    private suspend fun <T> waitForNode(
        timeoutMs: Long,
        pollMs: Long = 220L,
        finder: () -> T?
    ): T? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            finder()?.let { return it }
            delay(pollMs)
        }
        return null
    }
}
