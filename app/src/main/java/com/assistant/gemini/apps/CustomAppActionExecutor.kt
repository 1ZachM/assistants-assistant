package com.assistant.gemini.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.assistant.gemini.data.AppInteractionConfig
import com.assistant.gemini.data.DirectActionLaunchType
import com.assistant.gemini.data.DirectAppAction
import com.assistant.gemini.diagnostics.AppLogger
import java.net.URLEncoder

data class CustomAppActionResult(
    val success: Boolean,
    val message: String,
    val resolvedUri: String? = null
)

/**
 * Executes user-configured direct integrations (deep links, Android Intents, or broadcasts)
 * for any installed app — giving any user-chosen app direct first-class AI control just like
 * Telegram and OsmAnd!
 */
class CustomAppActionExecutor(private val context: Context) {

    fun execute(
        appConfig: AppInteractionConfig,
        action: DirectAppAction,
        params: Map<String, String>
    ): CustomAppActionResult {
        val resolvedUriStr = resolveUriTemplate(action.uriTemplate, params)
        val resolvedExtras = action.extrasTemplates.mapValues { (_, v) ->
            resolvePlainTemplate(v, params)
        }

        val intentAction = action.intentAction.trim().ifEmpty {
            when (action.launchType) {
                DirectActionLaunchType.VIEW_URI -> Intent.ACTION_VIEW
                DirectActionLaunchType.INTENT_ACTION -> Intent.ACTION_VIEW
                DirectActionLaunchType.BROADCAST -> "com.assistant.gemini.CUSTOM_ACTION"
            }
        }

        val intent = Intent(intentAction).apply {
            if (resolvedUriStr.isNotBlank()) {
                data = Uri.parse(resolvedUriStr)
            }
            if (action.targetComponentClass.isNotBlank()) {
                component = ComponentName(appConfig.packageName, action.targetComponentClass.trim())
            } else if (appConfig.packageName.isNotBlank()) {
                setPackage(appConfig.packageName)
            }
            resolvedExtras.forEach { (k, v) ->
                if (k.isNotBlank()) putExtra(k, v)
            }
            if (action.launchType != DirectActionLaunchType.BROADCAST) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        return try {
            if (action.launchType == DirectActionLaunchType.BROADCAST) {
                context.sendBroadcast(intent)
                val msg = "Sent direct broadcast '${action.name}' to ${appConfig.displayName}."
                AppLogger.info("CustomApp", msg)
                CustomAppActionResult(true, msg, resolvedUriStr.ifBlank { null })
            } else {
                try {
                    context.startActivity(intent)
                } catch (pkgMiss: Exception) {
                    // Some URI schemes (tel:, mailto:, sms:, https:) route better without strict setPackage
                    if (resolvedUriStr.isNotBlank()) {
                        val fallback = Intent(intent).apply { setPackage(null) }
                        context.startActivity(fallback)
                    } else {
                        throw pkgMiss
                    }
                }
                val msg = "Ran '${action.name}' in ${appConfig.displayName}."
                AppLogger.info("CustomApp", "$msg (uri=${resolvedUriStr.take(120)})")
                CustomAppActionResult(true, msg, resolvedUriStr.ifBlank { null })
            }
        } catch (e: Exception) {
            val msg = "Failed running '${action.name}' in ${appConfig.displayName}: ${e.message ?: e.javaClass.simpleName}"
            AppLogger.error("CustomApp", msg, e)
            CustomAppActionResult(false, msg, resolvedUriStr.ifBlank { null })
        }
    }

    companion object {
        private val PLACEHOLDER_REGEX = Regex("""\{([a-zA-Z0-9_]+)\}""")

        fun extractPlaceholderNames(action: DirectAppAction): List<String> {
            val found = linkedSetOf<String>()
            PLACEHOLDER_REGEX.findAll(action.uriTemplate).forEach { found += it.groupValues[1] }
            action.extrasTemplates.values.forEach { template ->
                PLACEHOLDER_REGEX.findAll(template).forEach { found += it.groupValues[1] }
            }
            return found.toList()
        }

        fun resolveUriTemplate(template: String, params: Map<String, String>): String {
            if (template.isBlank()) return ""
            return PLACEHOLDER_REGEX.replace(template) { match ->
                val key = match.groupValues[1]
                val raw = params[key] ?: params.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value.orEmpty()
                if (raw.isEmpty()) "" else URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
            }
        }

        fun resolvePlainTemplate(template: String, params: Map<String, String>): String {
            if (template.isBlank()) return ""
            return PLACEHOLDER_REGEX.replace(template) { match ->
                val key = match.groupValues[1]
                params[key] ?: params.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value.orEmpty()
            }
        }
    }
}

/**
 * Curated one-tap Direct Integration presets for popular Android apps so users can give any
 * installed app Telegram/OsmAnd-level direct functionality with a single tap!
 */
object DirectAppTemplates {

    fun suggestionsFor(packageName: String, displayName: String): List<DirectAppAction> {
        val pkg = packageName.lowercase()
        val name = displayName.lowercase()
        val list = mutableListOf<DirectAppAction>()

        when {
            pkg.contains("whatsapp") -> {
                list += DirectAppAction(
                    id = "wa_send",
                    name = "Send WhatsApp Message",
                    description = "Open a WhatsApp chat with phone number (digits with country code) and prefilled message text.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "https://api.whatsapp.com/send?phone={phone}&text={message}",
                    intentAction = Intent.ACTION_VIEW
                )
            }

            pkg.contains("spotify") -> {
                list += DirectAppAction(
                    id = "spotify_search",
                    name = "Search & Play on Spotify",
                    description = "Search or play a song, artist, album, or playlist on Spotify.",
                    launchType = DirectActionLaunchType.INTENT_ACTION,
                    intentAction = "android.media.action.MEDIA_PLAY_FROM_SEARCH",
                    extrasTemplates = mapOf("query" to "{query}")
                )
                list += DirectAppAction(
                    id = "spotify_uri",
                    name = "Open Spotify Search",
                    description = "Open Spotify search results for a query.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "spotify:search:{query}",
                    intentAction = Intent.ACTION_VIEW
                )
            }

            pkg.contains("youtube") -> {
                list += DirectAppAction(
                    id = "yt_search",
                    name = "Search YouTube",
                    description = "Search YouTube videos or music by query.",
                    launchType = DirectActionLaunchType.INTENT_ACTION,
                    intentAction = Intent.ACTION_SEARCH,
                    extrasTemplates = mapOf("query" to "{query}")
                )
            }

            pkg.contains("maps") || pkg.contains("waze") -> {
                list += DirectAppAction(
                    id = "geo_nav",
                    name = "Navigate / Search Place",
                    description = "Open map search or directions to a place or address.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "geo:0,0?q={destination}",
                    intentAction = Intent.ACTION_VIEW
                )
            }

            pkg.contains("dialer") || pkg.contains("phone") || name == "phone" -> {
                list += DirectAppAction(
                    id = "dial_number",
                    name = "Dial Phone Number",
                    description = "Open the phone dialer with a phone number ready to call.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "tel:{number}",
                    intentAction = Intent.ACTION_DIAL
                )
            }

            pkg.contains("messaging") || pkg.contains("mms") || name == "messages" -> {
                list += DirectAppAction(
                    id = "send_sms",
                    name = "Draft SMS Text Message",
                    description = "Open SMS composer to a phone number with message body.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "smsto:{number}",
                    intentAction = Intent.ACTION_SENDTO,
                    extrasTemplates = mapOf("sms_body" to "{message}")
                )
            }

            pkg.contains("gm") || pkg.contains("mail") || pkg.contains("k9") || pkg.contains("thunderbird") -> {
                list += DirectAppAction(
                    id = "compose_email",
                    name = "Compose Email",
                    description = "Open email composer with recipient, subject, and body.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "mailto:{to}?subject={subject}&body={body}",
                    intentAction = Intent.ACTION_SENDTO
                )
            }

            pkg.contains("obsidian") -> {
                list += DirectAppAction(
                    id = "obsidian_note",
                    name = "Create Obsidian Note",
                    description = "Create a new note in Obsidian with title and content.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "obsidian://new?name={title}&content={content}",
                    intentAction = Intent.ACTION_VIEW
                )
            }

            pkg.contains("chrome") || pkg.contains("firefox") || pkg.contains("brave") || pkg.contains("browser") -> {
                list += DirectAppAction(
                    id = "web_search",
                    name = "Web Search",
                    description = "Search the web in this browser.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "https://www.google.com/search?q={query}",
                    intentAction = Intent.ACTION_VIEW
                )
            }

            pkg.contains("homeassistant") -> {
                list += DirectAppAction(
                    id = "ha_assist",
                    name = "Open Home Assistant Dashboard",
                    description = "Open a specific Home Assistant path (e.g. lovelace/default_view).",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "homeassistant://navigate/{path}",
                    intentAction = Intent.ACTION_VIEW
                )
            }
        }

        // Universal direct templates available for ANY installed Android app
        list += DirectAppAction(
            id = "share_text_${pkg.hashCode()}",
            name = "Share Text Into $displayName",
            description = "Send plain text directly into $displayName via Android ACTION_SEND.",
            launchType = DirectActionLaunchType.INTENT_ACTION,
            intentAction = Intent.ACTION_SEND,
            extrasTemplates = mapOf(Intent.EXTRA_TEXT to "{text}")
        )
        list += DirectAppAction(
            id = "search_in_${pkg.hashCode()}",
            name = "Search Inside $displayName",
            description = "Send an Android ACTION_SEARCH query directly into $displayName.",
            launchType = DirectActionLaunchType.INTENT_ACTION,
            intentAction = Intent.ACTION_SEARCH,
            extrasTemplates = mapOf("query" to "{query}")
        )

        return list
    }
}
