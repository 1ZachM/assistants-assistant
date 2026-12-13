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

        val intent = buildIntent(
            packageName = appConfig.packageName,
            action = action,
            resolvedUriStr = resolvedUriStr,
            resolvedExtras = resolvedExtras
        )

        return try {
            if (action.launchType == DirectActionLaunchType.BROADCAST) {
                context.sendBroadcast(intent)
                val msg = "Sent direct broadcast '${action.name}' to ${appConfig.displayName}."
                AppLogger.info("CustomApp", msg)
                CustomAppActionResult(true, msg, resolvedUriStr.ifBlank { null })
            } else {
                // Verify an EXPORTED activity actually matches this intent before launching so
                // internal unexported activities (like Google Sheets' DocListManagedDeviceActivity)
                // never crash with SecurityException: Permission Denial (not exported)!
                val exportedTarget = findExportedActivity(intent)
                if (exportedTarget != null) {
                    intent.component = exportedTarget
                    context.startActivity(intent)
                    val msg = "Ran '${action.name}' in ${appConfig.displayName}."
                    AppLogger.info("CustomApp", "$msg (uri=${resolvedUriStr.take(120)})")
                    CustomAppActionResult(true, msg, resolvedUriStr.ifBlank { null })
                } else if (resolvedUriStr.isNotBlank()) {
                    // Some URI schemes (https://docs.google.com/..., tel:, mailto:, sms:) resolve via Android App Links without strict setPackage
                    val fallback = Intent(intent).apply {
                        setPackage(null)
                        component = null
                    }
                    val fallbackExported = findExportedActivity(fallback)
                    if (fallbackExported != null) {
                        context.startActivity(fallback)
                        val msg = "Ran '${action.name}' for ${appConfig.displayName}."
                        AppLogger.info("CustomApp", "$msg (fallback uri=${resolvedUriStr.take(120)})")
                        CustomAppActionResult(true, msg, resolvedUriStr.ifBlank { null })
                    } else {
                        val msg = "${appConfig.displayName} does not expose a public activity for '${action.name}'. " +
                            "Use Open App + Accessibility screen_action (read_screen/click/type) to control inside ${appConfig.displayName}."
                        AppLogger.warn("CustomApp", msg)
                        CustomAppActionResult(false, msg, resolvedUriStr.ifBlank { null })
                    }
                } else {
                    // Fallback: if this app doesn't export ACTION_SEARCH or ACTION_SEND (e.g. Google Sheets),
                    // open the app cleanly and tell the AI / user to use Accessibility screen control!
                    val launch = context.packageManager.getLaunchIntentForPackage(appConfig.packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (launch != null) {
                        runCatching { context.startActivity(launch) }
                    }
                    val msg = "${appConfig.displayName} blocks external '${intent.action}' intents (not exported). " +
                        "Opened ${appConfig.displayName} instead — use Accessibility screen control (read_screen / click / type) to interact inside it."
                    AppLogger.warn("CustomApp", msg)
                    CustomAppActionResult(false, msg, null)
                }
            }
        } catch (e: Exception) {
            val msg = "Failed running '${action.name}' in ${appConfig.displayName}: ${e.message ?: e.javaClass.simpleName}"
            AppLogger.error("CustomApp", msg, e)
            CustomAppActionResult(false, msg, resolvedUriStr.ifBlank { null })
        }
    }

    private fun findExportedActivity(intent: Intent): ComponentName? {
        val matches = runCatching {
            context.packageManager.queryIntentActivities(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrDefault(emptyList())
        val exported = matches.firstOrNull { ri ->
            val ai = ri.activityInfo ?: return@firstOrNull false
            ai.exported && ai.permission == null
        } ?: return null
        return ComponentName(exported.activityInfo.packageName, exported.activityInfo.name)
    }

    companion object {
        private val PLACEHOLDER_REGEX = Regex("""\{([a-zA-Z0-9_]+)\}""")

        fun buildIntent(
            packageName: String,
            action: DirectAppAction,
            resolvedUriStr: String,
            resolvedExtras: Map<String, String>
        ): Intent {
            val intentAction = action.intentAction.trim().ifEmpty {
                when (action.launchType) {
                    DirectActionLaunchType.VIEW_URI -> Intent.ACTION_VIEW
                    DirectActionLaunchType.INTENT_ACTION -> Intent.ACTION_VIEW
                    DirectActionLaunchType.BROADCAST -> "com.assistant.gemini.CUSTOM_ACTION"
                }
            }

            return Intent(intentAction).apply {
                if (resolvedUriStr.isNotBlank()) {
                    data = Uri.parse(resolvedUriStr)
                } else if (intentAction == Intent.ACTION_SEND || intentAction == Intent.ACTION_SEND_MULTIPLE) {
                    // Android requires an explicit MIME type for ACTION_SEND to resolve ANY activity!
                    type = "text/plain"
                }
                if (action.targetComponentClass.isNotBlank()) {
                    component = ComponentName(packageName, action.targetComponentClass.trim())
                } else if (packageName.isNotBlank()) {
                    setPackage(packageName)
                }
                resolvedExtras.forEach { (k, v) ->
                    if (k.isNotBlank()) putExtra(k, v)
                }
                if (action.launchType != DirectActionLaunchType.BROADCAST) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        /**
         * Returns true if [packageName] actually exposes an exported, permission-free Activity
         * capable of handling [action] — preventing broken universal templates (like ACTION_SEARCH
         * or ACTION_SEND on Google Sheets) from being offered!
         */
        fun isActionSupportedByPackage(
            context: Context,
            packageName: String,
            action: DirectAppAction
        ): Boolean {
            if (action.launchType == DirectActionLaunchType.BROADCAST) return true
            val sampleParams = extractPlaceholderNames(action).associateWith { "test" }
            val uri = resolveUriTemplate(action.uriTemplate, sampleParams)
            val extras = action.extrasTemplates.mapValues { (_, v) -> resolvePlainTemplate(v, sampleParams) }
            val targeted = buildIntent(packageName, action, uri, extras)
            val pm = context.packageManager
            val hasTargeted = runCatching {
                pm.queryIntentActivities(targeted, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                    .any { it.activityInfo?.exported == true && it.activityInfo?.permission == null }
            }.getOrDefault(false)
            if (hasTargeted) return true
            if (uri.startsWith("http://") || uri.startsWith("https://")) {
                val generic = Intent(targeted).apply {
                    setPackage(null)
                    component = null
                }
                return runCatching {
                    pm.queryIntentActivities(generic, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                        .any { it.activityInfo?.exported == true && it.activityInfo?.permission == null }
                }.getOrDefault(false)
            }
            return false
        }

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

    fun suggestionsFor(packageName: String, displayName: String, context: Context? = null): List<DirectAppAction> {
        val pkg = packageName.lowercase()
        val name = displayName.lowercase()
        val list = mutableListOf<DirectAppAction>()

        when {
            pkg.contains("editors.sheets") || name == "sheets" || name == "google sheets" -> {
                list += DirectAppAction(
                    id = "sheets_new",
                    name = "Create New Spreadsheet",
                    description = "Create and open a brand new Google Sheet directly in Sheets.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "https://docs.google.com/spreadsheets/create",
                    intentAction = Intent.ACTION_VIEW
                )
                list += DirectAppAction(
                    id = "sheets_open_id",
                    name = "Open Spreadsheet by ID",
                    description = "Open a specific Google Sheet using its spreadsheet ID.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "https://docs.google.com/spreadsheets/d/{sheet_id}/edit",
                    intentAction = Intent.ACTION_VIEW
                )
            }

            pkg.contains("editors.docs") || name == "docs" || name == "google docs" -> {
                list += DirectAppAction(
                    id = "docs_new",
                    name = "Create New Google Doc",
                    description = "Create and open a new Google Document directly in Docs.",
                    launchType = DirectActionLaunchType.VIEW_URI,
                    uriTemplate = "https://docs.google.com/document/create",
                    intentAction = Intent.ACTION_VIEW
                )
            }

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

        // Universal templates: only suggest them when context confirms the target app actually exports them!
        val universal = listOf(
            DirectAppAction(
                id = "share_text_${pkg.hashCode()}",
                name = "Share Text Into $displayName",
                description = "Send plain text directly into $displayName via Android ACTION_SEND (text/plain).",
                launchType = DirectActionLaunchType.INTENT_ACTION,
                intentAction = Intent.ACTION_SEND,
                extrasTemplates = mapOf(Intent.EXTRA_TEXT to "{text}")
            ),
            DirectAppAction(
                id = "search_in_${pkg.hashCode()}",
                name = "Search Inside $displayName",
                description = "Send an Android ACTION_SEARCH query directly into $displayName.",
                launchType = DirectActionLaunchType.INTENT_ACTION,
                intentAction = Intent.ACTION_SEARCH,
                extrasTemplates = mapOf("query" to "{query}")
            )
        )
        universal.forEach { tpl ->
            if (context == null || CustomAppActionExecutor.isActionSupportedByPackage(context, packageName, tpl)) {
                list += tpl
            }
        }

        return list
    }
}
