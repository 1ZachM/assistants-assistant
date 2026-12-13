package com.assistant.gemini.assistant

import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.gemini.AssistantTools
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

sealed class PendingDisambiguation {
    abstract val prompt: String

    data class Navigation(
        val destination: String,
        val profile: String,
        val latitude: Double?,
        val longitude: Double?,
        val availableApps: List<String>,
        override val prompt: String
    ) : PendingDisambiguation()

    data class Messaging(
        val recipient: String,
        val message: String,
        val sendImmediately: Boolean,
        val availableServices: List<String>,
        override val prompt: String
    ) : PendingDisambiguation()
}

sealed class DisambiguationResolution {
    data class ExecuteTool(val toolCall: AiToolCall) : DisambiguationResolution()
    data class Cancelled(val reply: String = "Okay, cancelled.") : DisambiguationResolution()
    data class AskMessageBody(val recipient: String, val service: String) : DisambiguationResolution()
    data object UnrelatedNewTurn : DisambiguationResolution()
}

/**
 * Pure policy enforcing user-requested app/service disambiguation:
 * - Navigation without an explicit app ("Navigate to Costco") -> asks which navigation app to use.
 * - Messaging without an explicit service ("Text Amanda hello") -> asks "Message Amanda with which service?".
 *
 * Works consistently across both cloud and offline models, even if a small local model attempts
 * to jump straight to OsmAnd or Telegram without asking first.
 */
object DisambiguationPolicy {

    private val NAV_APP_PATTERNS: List<Pair<String, Regex>> = listOf(
        "OsmAnd" to Regex("""\b(osmand\+?|osm\s+and)\b""", RegexOption.IGNORE_CASE),
        "Google Maps" to Regex("""\b(google\s+maps?|gmaps?)\b""", RegexOption.IGNORE_CASE),
        "Waze" to Regex("""\bwaze\b""", RegexOption.IGNORE_CASE),
        "Organic Maps" to Regex("""\borganic\s+maps?\b""", RegexOption.IGNORE_CASE),
        "Magic Earth" to Regex("""\bmagic\s+earth\b""", RegexOption.IGNORE_CASE),
        "HERE WeGo" to Regex("""\bhere\s+wego\b""", RegexOption.IGNORE_CASE),
        "Sygic" to Regex("""\bsygic\b""", RegexOption.IGNORE_CASE),
        "CoMaps" to Regex("""\bcomaps?\b""", RegexOption.IGNORE_CASE)
    )

    private val GENERIC_MAPS_REPLY_REGEX = Regex("""^\s*(?:use\s+|with\s+|on\s+|in\s+)?maps\s*$""", RegexOption.IGNORE_CASE)

    private val MESSAGING_SERVICE_PATTERNS: List<Pair<String, Regex>> = listOf(
        "Telegram" to Regex("""\b(telegram|tg|tdlib)\b""", RegexOption.IGNORE_CASE),
        "SMS" to Regex("""\b(sms|google\s+messages?|android\s+messages?|rcs|regular\s+text|carrier\s+text|text\s+app)\b""", RegexOption.IGNORE_CASE),
        "WhatsApp" to Regex("""\bwhats\s*app\b""", RegexOption.IGNORE_CASE),
        "Signal" to Regex("""\bsignal\b""", RegexOption.IGNORE_CASE),
        "Discord" to Regex("""\bdiscord\b""", RegexOption.IGNORE_CASE),
        "Slack" to Regex("""\bslack\b""", RegexOption.IGNORE_CASE),
        "Messenger" to Regex("""\b(facebook\s+messenger|fb\s+messenger|messenger)\b""", RegexOption.IGNORE_CASE)
    )

    private val MESSAGES_SHORT_REPLY_REGEX = Regex(
        """^\s*(?:use\s+|with\s+|on\s+|via\s+)?(messages|texts?|sms)\s*$""",
        RegexOption.IGNORE_CASE
    )

    fun detectExplicitNavigationApp(text: String): String? {
        if (text.isBlank()) return null
        for ((canonical, regex) in NAV_APP_PATTERNS) {
            if (regex.containsMatchIn(text)) return canonical
        }
        if (GENERIC_MAPS_REPLY_REGEX.matches(text)) return "Google Maps"
        return null
    }

    fun detectExplicitMessagingService(text: String): String? {
        if (text.isBlank()) return null
        for ((canonical, regex) in MESSAGING_SERVICE_PATTERNS) {
            if (regex.containsMatchIn(text)) return canonical
        }
        if (MESSAGES_SHORT_REPLY_REGEX.matches(text)) return "SMS"
        return null
    }

    /**
     * Checks whether an AI-proposed [toolCall] should be paused to ask the user which navigation
     * app or messaging service to use because [recentUserContext] never specified one.
     */
    fun checkNeedsDisambiguation(
        enabled: Boolean,
        toolCall: AiToolCall,
        recentUserContext: String,
        installedNavApps: List<String> = listOf("OsmAnd+", "Google Maps"),
        installedMessagingServices: List<String> = listOf("Telegram", "SMS", "WhatsApp", "Signal")
    ): PendingDisambiguation? {
        if (!enabled) return null

        return when (toolCall.name) {
            AssistantTools.TOOL_NAVIGATE_OSMAND,
            AssistantTools.TOOL_NAVIGATE_WITH_APP -> {
                val explicitInUserText = detectExplicitNavigationApp(recentUserContext)
                if (explicitInUserText != null) return null

                val destination = toolCall.args["destination"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (destination.isEmpty()) return null
                val profile = toolCall.args["profile"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val lat = toolCall.args["latitude"]?.jsonPrimitive?.doubleOrNull
                val lon = toolCall.args["longitude"]?.jsonPrimitive?.doubleOrNull

                val apps = installedNavApps.ifEmpty { listOf("OsmAnd+", "Google Maps") }
                val appsListText = apps.take(4).joinToString(", ")
                PendingDisambiguation.Navigation(
                    destination = destination,
                    profile = profile,
                    latitude = lat,
                    longitude = lon,
                    availableApps = apps,
                    prompt = "Navigate to $destination with which app? ($appsListText)"
                )
            }

            AssistantTools.TOOL_SEND_TELEGRAM,
            AssistantTools.TOOL_SEND_MESSAGE_WITH_APP -> {
                val explicitInUserText = detectExplicitMessagingService(recentUserContext)
                if (explicitInUserText != null) return null

                val recipient = toolCall.args["recipient"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (recipient.isEmpty()) return null
                val message = toolCall.args["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val immediate = toolCall.args["send_immediately"]?.jsonPrimitive?.booleanOrNull ?: false

                PendingDisambiguation.Messaging(
                    recipient = recipient,
                    message = message,
                    sendImmediately = immediate,
                    availableServices = installedMessagingServices.ifEmpty { listOf("Telegram", "SMS") },
                    prompt = "Message $recipient with which service?"
                )
            }

            else -> null
        }
    }

    /**
     * Resolves the user's spoken reply after a disambiguation question (e.g., "Google Maps",
     * "OsmAnd", "Telegram", "SMS", "WhatsApp", or "cancel").
     */
    fun resolveUserReply(
        reply: String,
        pending: PendingDisambiguation
    ): DisambiguationResolution {
        val cleaned = reply.trim()
        if (cleaned.isEmpty()) return DisambiguationResolution.UnrelatedNewTurn

        if (ConfirmationPolicy.parseConfirmationResponse(cleaned) == ConfirmationDecision.CANCEL) {
            return DisambiguationResolution.Cancelled()
        }

        return when (pending) {
            is PendingDisambiguation.Navigation -> {
                val chosenApp = detectExplicitNavigationApp(cleaned)
                    ?: pending.availableApps.firstOrNull { appName ->
                        cleaned.contains(appName, ignoreCase = true) ||
                            appName.contains(cleaned, ignoreCase = true) && cleaned.length >= 3
                    }
                    ?: return DisambiguationResolution.UnrelatedNewTurn

                val args = buildJsonObject {
                    put("destination", pending.destination)
                    put("app_name", chosenApp)
                    if (pending.profile.isNotBlank()) put("profile", pending.profile)
                    pending.latitude?.let { put("latitude", it) }
                    pending.longitude?.let { put("longitude", it) }
                }
                DisambiguationResolution.ExecuteTool(
                    AiToolCall(
                        id = "disambig_nav_${UUID.randomUUID().toString().take(8)}",
                        name = AssistantTools.TOOL_NAVIGATE_WITH_APP,
                        args = args
                    )
                )
            }

            is PendingDisambiguation.Messaging -> {
                val chosenService = detectExplicitMessagingService(cleaned)
                    ?: pending.availableServices.firstOrNull { svc ->
                        cleaned.contains(svc, ignoreCase = true) ||
                            svc.contains(cleaned, ignoreCase = true) && cleaned.length >= 3
                    }
                    ?: return DisambiguationResolution.UnrelatedNewTurn

                if (pending.message.isBlank()) {
                    return DisambiguationResolution.AskMessageBody(
                        recipient = pending.recipient,
                        service = chosenService
                    )
                }

                val isTelegram = chosenService.equals("Telegram", ignoreCase = true)
                val toolName = if (isTelegram) {
                    AssistantTools.TOOL_SEND_TELEGRAM
                } else {
                    AssistantTools.TOOL_SEND_MESSAGE_WITH_APP
                }
                val args = buildJsonObject {
                    put("recipient", pending.recipient)
                    put("message", pending.message)
                    put("send_immediately", pending.sendImmediately)
                    if (!isTelegram) {
                        put("service", chosenService)
                    } else {
                        put("method", "auto")
                    }
                }
                DisambiguationResolution.ExecuteTool(
                    AiToolCall(
                        id = "disambig_msg_${UUID.randomUUID().toString().take(8)}",
                        name = toolName,
                        args = args
                    )
                )
            }
        }
    }
}
