package com.assistant.gemini.gemini

import com.assistant.gemini.data.AppInteractionConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class ToolParamSpec(
    val name: String,
    val type: String, // "string", "boolean", "number"
    val description: String,
    val required: Boolean = false
)

data class ToolDeclarationSpec(
    val name: String,
    val description: String,
    val params: List<ToolParamSpec>
)

object AssistantTools {

    const val TOOL_SEND_TELEGRAM = "send_telegram_message"
    const val TOOL_SEND_MESSAGE_WITH_APP = "send_message_with_app"
    const val TOOL_NAVIGATE_OSMAND = "navigate_osmand"
    const val TOOL_NAVIGATE_WITH_APP = "navigate_with_app"
    const val TOOL_LIST_OSMAND_FAVORITES = "list_osmand_favorites"
    const val TOOL_CONTROL_OSMAND = "control_osmand"
    const val TOOL_OPEN_APP = "open_app"
    const val TOOL_SCREEN_ACTION = "screen_action"
    const val TOOL_LIST_TASKER_TASKS = "list_tasker_tasks"
    const val TOOL_RUN_TASKER_TASK = "run_tasker_task"
    const val TOOL_PORTER_ACTION = "porter_device_action"
    const val TOOL_TOGGLE_FLASHLIGHT = "toggle_flashlight"
    const val TOOL_SAVE_MEMORY = "save_user_preference"
    const val TOOL_LOOKUP_MEMORY = "lookup_user_memory"
    const val TOOL_LOOKUP_KNOWLEDGE = "lookup_knowledge"
    const val TOOL_RUN_CUSTOM_APP_ACTION = "run_custom_app_action"

    val ALL_DECLARATIONS: List<ToolDeclarationSpec> = listOf(
        ToolDeclarationSpec(
            name = TOOL_SEND_TELEGRAM,
            description = "Send a Telegram text message to a contact or chat (ONLY use after the user specifies Telegram).",
            params = listOf(
                ToolParamSpec(
                    name = "recipient",
                    type = "string",
                    description = "Name or username of the Telegram contact or chat, e.g. 'Mander'.",
                    required = true
                ),
                ToolParamSpec(
                    name = "message",
                    type = "string",
                    description = "The exact text message content to send.",
                    required = true
                ),
                ToolParamSpec(
                    name = "send_immediately",
                    type = "boolean",
                    description = "False by default so the app asks for confirmation. Set to true ONLY if the user explicitly says to send immediately or without confirmation.",
                    required = true
                ),
                ToolParamSpec(
                    name = "method",
                    type = "string",
                    description = "Optional delivery backend: 'auto', 'tdlib', or 'accessibility'."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_SEND_MESSAGE_WITH_APP,
            description = "Send a message to a contact using a user-specified messaging service (Telegram, SMS / Google Messages, WhatsApp, Signal, Discord, etc.). Ask 'Message <name> with which service?' if the user did not specify a service.",
            params = listOf(
                ToolParamSpec(
                    name = "recipient",
                    type = "string",
                    description = "Contact name, username, or phone number.",
                    required = true
                ),
                ToolParamSpec(
                    name = "message",
                    type = "string",
                    description = "The exact message body to send.",
                    required = true
                ),
                ToolParamSpec(
                    name = "service",
                    type = "string",
                    description = "Messaging app/service chosen by the user: 'Telegram', 'SMS', 'WhatsApp', 'Signal', 'Discord', etc.",
                    required = true
                ),
                ToolParamSpec(
                    name = "send_immediately",
                    type = "boolean",
                    description = "False by default; true ONLY if user explicitly asked to send without confirmation."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_NAVIGATE_OSMAND,
            description = "Start turn-by-turn navigation specifically in OsmAnd/OsmAnd+ (ONLY use when the user specifies OsmAnd).",
            params = listOf(
                ToolParamSpec(
                    name = "destination",
                    type = "string",
                    description = "OsmAnd Favorite name (e.g. 'Home', 'Work', 'Cabin'), destination address, landmark, city, or place name.",
                    required = true
                ),
                ToolParamSpec(
                    name = "profile",
                    type = "string",
                    description = "OsmAnd routing profile: car, bicycle, pedestrian, hiking, motorcycle, truck, boat, or default."
                ),
                ToolParamSpec(
                    name = "show_search_results",
                    type = "boolean",
                    description = "If true, show OsmAnd search results to let the user pick; if false (default), navigate directly to the top match."
                ),
                ToolParamSpec(
                    name = "latitude",
                    type = "number",
                    description = "Optional destination latitude if coordinates were given."
                ),
                ToolParamSpec(
                    name = "longitude",
                    type = "number",
                    description = "Optional destination longitude if coordinates were given."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_NAVIGATE_WITH_APP,
            description = "Start turn-by-turn navigation using a user-specified navigation app (OsmAnd+, Google Maps, Waze, Organic Maps, Magic Earth, etc.). Ask which app to use if the user did not specify one.",
            params = listOf(
                ToolParamSpec(
                    name = "destination",
                    type = "string",
                    description = "Destination name, favorite name, address, or place.",
                    required = true
                ),
                ToolParamSpec(
                    name = "app_name",
                    type = "string",
                    description = "Navigation app chosen by user: 'OsmAnd+', 'Google Maps', 'Waze', 'Organic Maps', 'Magic Earth', etc.",
                    required = true
                ),
                ToolParamSpec(
                    name = "profile",
                    type = "string",
                    description = "Optional routing profile: car, motorcycle, bicycle, pedestrian, hiking."
                ),
                ToolParamSpec(
                    name = "latitude",
                    type = "number",
                    description = "Optional destination latitude."
                ),
                ToolParamSpec(
                    name = "longitude",
                    type = "number",
                    description = "Optional destination longitude."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_LIST_OSMAND_FAVORITES,
            description = "Search or list the user's synced OsmAnd Favorites (with exact GPS coordinates & categories) so you can navigate directly to saved favorites.",
            params = listOf(
                ToolParamSpec(
                    name = "query",
                    type = "string",
                    description = "Optional name or category filter (leave empty to list all synced OsmAnd favorites)."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_CONTROL_OSMAND,
            description = "Control active OsmAnd navigation: stop, pause, resume, mute, or unmute voice guidance.",
            params = listOf(
                ToolParamSpec(
                    name = "action",
                    type = "string",
                    description = "One of: stop, pause, resume, mute, unmute.",
                    required = true
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_OPEN_APP,
            description = "Launch an installed Android app by its display name or user-configured alias (e.g. Telegram, OsmAnd, Spotify, Tasker).",
            params = listOf(
                ToolParamSpec(
                    name = "app_name",
                    type = "string",
                    description = "Human-readable app name or alias.",
                    required = true
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_SCREEN_ACTION,
            description = "Inspect or interact with the current Android screen via AccessibilityService.",
            params = listOf(
                ToolParamSpec(
                    name = "action",
                    type = "string",
                    description = "One of: read_screen, click, type, scroll_down, scroll_up, back, home.",
                    required = true
                ),
                ToolParamSpec(
                    name = "target_text",
                    type = "string",
                    description = "Button label or input hint to target for click/type."
                ),
                ToolParamSpec(
                    name = "input_text",
                    type = "string",
                    description = "Text to type when action is 'type'."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_LIST_TASKER_TASKS,
            description = "List all named Tasker automation tasks available on this Android device so you can find the right task name before running it.",
            params = emptyList()
        ),
        ToolDeclarationSpec(
            name = TOOL_RUN_TASKER_TASK,
            description = "Run a Tasker task by exact name, optionally passing %par1, %par2, or extra Tasker local variables.",
            params = listOf(
                ToolParamSpec(
                    name = "task_name",
                    type = "string",
                    description = "Exact name of the Tasker task to run.",
                    required = true
                ),
                ToolParamSpec(
                    name = "par1",
                    type = "string",
                    description = "Optional first parameter passed to Tasker as %par1."
                ),
                ToolParamSpec(
                    name = "par2",
                    type = "string",
                    description = "Optional second parameter passed to Tasker as %par2."
                ),
                ToolParamSpec(
                    name = "variables_json",
                    type = "string",
                    description = "Optional JSON object string of extra local variables, e.g. '{\"brightness\":\"50\"}'."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_PORTER_ACTION,
            description = "Perform privileged Android ADB/shell device or app control through Porter (or Shizuku).",
            params = listOf(
                ToolParamSpec(
                    name = "action",
                    type = "string",
                    description = "One of: shell, tap, swipe, input_text, keyevent, launch_app, force_stop_app, get_setting, put_setting, toggle_wifi, toggle_bluetooth, list_packages, whoami.",
                    required = true
                ),
                ToolParamSpec(
                    name = "command",
                    type = "string",
                    description = "Shell command string when action is 'shell'."
                ),
                ToolParamSpec(
                    name = "package_name",
                    type = "string",
                    description = "Android package name for launch_app or force_stop_app."
                ),
                ToolParamSpec(
                    name = "namespace",
                    type = "string",
                    description = "Settings namespace for get_setting/put_setting: system, secure, or global."
                ),
                ToolParamSpec(
                    name = "setting_key",
                    type = "string",
                    description = "Android settings key for get_setting/put_setting."
                ),
                ToolParamSpec(
                    name = "setting_value",
                    type = "string",
                    description = "New value for put_setting."
                ),
                ToolParamSpec(
                    name = "x",
                    type = "number",
                    description = "Start X coordinate for tap/swipe."
                ),
                ToolParamSpec(
                    name = "y",
                    type = "number",
                    description = "Start Y coordinate for tap/swipe."
                ),
                ToolParamSpec(
                    name = "x2",
                    type = "number",
                    description = "End X coordinate for swipe."
                ),
                ToolParamSpec(
                    name = "y2",
                    type = "number",
                    description = "End Y coordinate for swipe."
                ),
                ToolParamSpec(
                    name = "text",
                    type = "string",
                    description = "Text to inject for input_text."
                ),
                ToolParamSpec(
                    name = "keycode",
                    type = "string",
                    description = "Android keyevent code or name (e.g. KEYCODE_MEDIA_PLAY_PAUSE, KEYCODE_HOME) for keyevent."
                ),
                ToolParamSpec(
                    name = "enabled",
                    type = "boolean",
                    description = "True to enable or false to disable for toggle_wifi / toggle_bluetooth."
                ),
                ToolParamSpec(
                    name = "run_immediately",
                    type = "boolean",
                    description = "Set true only if user explicitly asked to run without confirmation."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_TOGGLE_FLASHLIGHT,
            description = "Turn the Android phone's camera flashlight (torch) on or off immediately.",
            params = listOf(
                ToolParamSpec(
                    name = "enabled",
                    type = "boolean",
                    description = "True to turn the flashlight on, false to turn it off.",
                    required = true
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_SAVE_MEMORY,
            description = "Save a permanent user preference, contact alias, routing preference, or app rule into the persistent onboard AI memory database.",
            params = listOf(
                ToolParamSpec(
                    name = "category",
                    type = "string",
                    description = "One of: CONTACT_ALIAS, ROUTING_PREF, APP_RULE, GENERAL_FACT.",
                    required = true
                ),
                ToolParamSpec(
                    name = "fact",
                    type = "string",
                    description = "Concise statement of the user preference, alias, or rule to remember.",
                    required = true
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_LOOKUP_MEMORY,
            description = "Search the persistent onboard AI learning memory database for saved preferences, contact aliases, routing rules, or facts.",
            params = listOf(
                ToolParamSpec(
                    name = "query",
                    type = "string",
                    description = "Optional keyword to search memories, or empty string to list recent learned memories."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_LOOKUP_KNOWLEDGE,
            description = "Search the user's controlled Knowledge/ folder documents (app capabilities, custom playbooks, manuals, and instructions).",
            params = listOf(
                ToolParamSpec(
                    name = "query",
                    type = "string",
                    description = "Keyword or topic to search inside Knowledge/ documents."
                )
            )
        ),
        ToolDeclarationSpec(
            name = TOOL_RUN_CUSTOM_APP_ACTION,
            description = "Execute a user-configured direct integration action (deep link, intent, or broadcast) for an enabled app from the Apps tab.",
            params = listOf(
                ToolParamSpec(
                    name = "app_name",
                    type = "string",
                    description = "Display name, alias, or package name of the enabled app.",
                    required = true
                ),
                ToolParamSpec(
                    name = "action_name",
                    type = "string",
                    description = "Exact name or ID of the configured direct action on that app.",
                    required = true
                ),
                ToolParamSpec(
                    name = "params_json",
                    type = "string",
                    description = "JSON object string filling the action's {placeholder} parameters, e.g. '{\"query\":\"Daft Punk\"}'."
                )
            )
        )
    )

    data class LiveAppCapabilities(
        val accessibilityConnected: Boolean = false,
        val foregroundPackage: String = "",
        val tdLibReady: Boolean = false,
        val osmandInstalled: Boolean = false,
        val osmandFavoriteCount: Int = 0,
        val taskerAvailable: Boolean = false,
        val porterAvailable: Boolean = false,
        val porterIdentity: String = "",
        val customAppActionCount: Int = 0,
        val knowledgeDocCount: Int = 0
    )

    fun systemPrompt(
        defaultOsmAndProfile: String,
        enabledApps: List<AppInteractionConfig> = emptyList(),
        taskerAvailable: Boolean = false,
        porterAvailable: Boolean = false,
        learnedMemoriesBlock: String = "",
        osmandFavorites: List<com.assistant.gemini.navigation.OsmAndFavorite> = emptyList(),
        knowledgeBaseBlock: String = "",
        liveCapabilities: LiveAppCapabilities? = null
    ): String {
        val caps = liveCapabilities ?: LiveAppCapabilities(
            taskerAvailable = taskerAvailable,
            porterAvailable = porterAvailable,
            osmandFavoriteCount = osmandFavorites.size
        )

        val liveStatusBlock = buildString {
            appendLine("### Live Device & App Capabilities Right Now:")
            appendLine(
                "- Screen Vision & UI Control (`$TOOL_SCREEN_ACTION`): " +
                    if (caps.accessibilityConnected) {
                        "ENABLED ✓ — You CAN see the current screen via `read_screen` and control apps via `click`, `type`, `scroll_down`, `scroll_up`, `back`, `home`." +
                            if (caps.foregroundPackage.isNotBlank()) " Current foreground app: ${caps.foregroundPackage}." else ""
                    } else {
                        "DISABLED (tell user to tap top 'Accessibility' pill to turn on screen vision & app control)."
                    }
            )
            appendLine(
                "- Launch & Direct App Control (`$TOOL_OPEN_APP`, `$TOOL_RUN_CUSTOM_APP_ACTION`): ENABLED ✓ " +
                    "(${enabledApps.size} selected apps, ${caps.customAppActionCount} direct custom actions)."
            )
            appendLine(
                "- Telegram (`$TOOL_SEND_TELEGRAM`): " +
                    when {
                        caps.tdLibReady -> "TDLib Direct API READY ✓ (plus Accessibility fallback=${caps.accessibilityConnected})."
                        caps.accessibilityConnected -> "Accessibility UI control READY ✓."
                        else -> "Not connected yet (TDLib offline & Accessibility disabled)."
                    }
            )
            appendLine(
                "- OsmAnd Navigation (`$TOOL_NAVIGATE_OSMAND`, `$TOOL_LIST_OSMAND_FAVORITES`, `$TOOL_CONTROL_OSMAND`): " +
                    if (caps.osmandInstalled) "INSTALLED ✓ (${caps.osmandFavoriteCount} synced OsmAnd favorites)." else "Not detected."
            )
            appendLine(
                "- Tasker (`$TOOL_LIST_TASKER_TASKS`, `$TOOL_RUN_TASKER_TASK`): " +
                    if (caps.taskerAvailable) "AVAILABLE ✓." else "Not detected or permission pending."
            )
            appendLine(
                "- Porter / Shizuku Privileged Control (`$TOOL_PORTER_ACTION`): " +
                    if (caps.porterAvailable) "CONNECTED & GRANTED ✓ ${caps.porterIdentity}." else "Not connected."
            )
            appendLine("- Flashlight (`$TOOL_TOGGLE_FLASHLIGHT`): ENABLED ✓.")
            appendLine(
                "- Persistent Memory & Controlled Knowledge/ Folder (`$TOOL_SAVE_MEMORY`, `$TOOL_LOOKUP_MEMORY`, `$TOOL_LOOKUP_KNOWLEDGE`): " +
                    "ENABLED ✓ (${caps.knowledgeDocCount} knowledge docs)."
            )
        }.trim()

        val knowledgeSection = if (knowledgeBaseBlock.isNotBlank()) {
            "$knowledgeBaseBlock\n\n"
        } else {
            ""
        }

        val memoryPrefix = if (learnedMemoriesBlock.isNotBlank()) {
            "$learnedMemoriesBlock\n\n"
        } else {
            ""
        }

        val favoritesSection = if (osmandFavorites.isNotEmpty()) {
            buildString {
                appendLine()
                appendLine("Synced OsmAnd Favorites (pass exact favorite name or lat/lon to `$TOOL_NAVIGATE_OSMAND`):")
                osmandFavorites.take(40).forEach { fav ->
                    val cat = if (fav.category.isNotBlank()) " [${fav.category}]" else ""
                    appendLine("- ${fav.name}$cat (${String.format(java.util.Locale.US, "%.5f, %.5f", fav.latitude, fav.longitude)})")
                }
            }
        } else {
            ""
        }

        val appsSection = if (enabledApps.isNotEmpty()) {
            buildString {
                appendLine()
                appendLine("User-selected apps & direct custom integrations (from Apps tab):")
                enabledApps.take(25).forEach { cfg ->
                    val extras = buildList {
                        add("mode=${cfg.interactionMode.label}")
                        if (cfg.aliases.isNotBlank()) add("aliases=\"${cfg.aliases}\"")
                        if (cfg.requireConfirmation) add("confirm_first=true")
                        if (cfg.customNotes.isNotBlank()) add("notes=\"${cfg.customNotes}\"")
                    }.joinToString(", ")
                    appendLine("- ${cfg.displayName} (${cfg.packageName}): $extras")
                    cfg.directActions.forEach { act ->
                        val placeholders = com.assistant.gemini.apps.CustomAppActionExecutor.extractPlaceholderNames(act)
                        val paramList = if (placeholders.isEmpty()) "no params" else "params: ${placeholders.joinToString(", ")}"
                        appendLine("    * direct_action=\"${act.name}\" ($paramList) — ${act.description}")
                    }
                }
            }
        } else {
            ""
        }

        val taskerStatus = if (caps.taskerAvailable) "available" else "not detected or disabled"
        val porterStatus = if (caps.porterAvailable) "connected and granted" else "not connected or disabled"

        return "$liveStatusBlock\n\n$knowledgeSection$memoryPrefix" + """
            You are Assistant's Assistant, an Android voice phone assistant running natively on the user's phone with direct tool access.
            Keep spoken replies short, natural, and concise (1-2 sentences) with no markdown formatting.
            IMPORTANT SELF-AWARENESS RULE: Always use the Live Device & App Capabilities list and Knowledge Base above to understand what you CAN do. Never falsely claim you cannot see the screen, open apps, or control the device when those tools are enabled!

            Tool rules:
            1. Messaging (`$TOOL_SEND_MESSAGE_WITH_APP`, `$TOOL_SEND_TELEGRAM`):
               - CRITICAL DISAMBIGUATION RULE: If the user asks to text or message a contact (e.g. "text Amanda I'm on my way" or "message Mom") WITHOUT specifying which messaging service (Telegram, SMS/Google Messages, WhatsApp, Signal, etc.), DO NOT call a messaging tool yet! Reply concisely with: "Message <name> with which service?"
               - Once the user specifies Telegram, call `$TOOL_SEND_TELEGRAM` (or `$TOOL_SEND_MESSAGE_WITH_APP(service="Telegram")`). For SMS/Google Messages, WhatsApp, Signal, Discord, etc., call `$TOOL_SEND_MESSAGE_WITH_APP` with `service`.
               - Set `send_immediately` to `false` BY DEFAULT. ONLY set `true` if the user explicitly asks to send immediately or without confirmation.
            2. Multi-App Navigation (`$TOOL_NAVIGATE_WITH_APP`, `$TOOL_NAVIGATE_OSMAND`, `$TOOL_LIST_OSMAND_FAVORITES`, `$TOOL_CONTROL_OSMAND`):
               - CRITICAL DISAMBIGUATION RULE: If the user asks to navigate, drive, walk, bike, or get directions to a place WITHOUT specifying which navigation app (e.g. OsmAnd+, Google Maps, Waze, Organic Maps), DO NOT launch OsmAnd automatically! Ask concisely: "Navigate to <destination> with which app? (OsmAnd+, Google Maps, Waze, etc.)"
               - Once the user specifies an app (e.g. "Google Maps", "OsmAnd", "Waze"), call `$TOOL_NAVIGATE_WITH_APP` with `app_name` (or `$TOOL_NAVIGATE_OSMAND` for OsmAnd). Synced OsmAnd Favorites below automatically resolve to exact GPS coordinates in ANY navigation app!
               - Use `$TOOL_LIST_OSMAND_FAVORITES` if the user asks what OsmAnd favorites they have or wants to find a favorite by name/category.
               - Default profile is "$defaultOsmAndProfile" unless the user specifies car/driving, bicycle/cycling, pedestrian/walking, hiking, motorcycle, truck, or boat.
               - For stop/pause/resume/mute/unmute OsmAnd guidance requests, call `$TOOL_CONTROL_OSMAND`.
            3. Flashlight (`$TOOL_TOGGLE_FLASHLIGHT`):
               - Whenever the user asks to turn the flashlight / torch on or off, ALWAYS call `$TOOL_TOGGLE_FLASHLIGHT` directly (faster and more reliable than shell commands).
            4. Tasker automations (`$TOOL_LIST_TASKER_TASKS`, `$TOOL_RUN_TASKER_TASK`) [currently $taskerStatus]:
               - When the user asks to run a Tasker task, routine, or automation, call `$TOOL_LIST_TASKER_TASKS` first if you don't know the exact task name, then call `$TOOL_RUN_TASKER_TASK` with the matching name and optional `par1`/`par2`.
            5. Porter / Shizuku privileged control (`$TOOL_PORTER_ACTION`) [currently $porterStatus]:
               - Use `$TOOL_PORTER_ACTION` for deeper system/app control (Wi-Fi/Bluetooth toggles, Android settings get/put, force-stopping apps, ADB input taps/keyevents, or shell commands) when Porter is connected.
               - Prefer structured actions (`toggle_wifi`, `put_setting`, `force_stop_app`, `keyevent`, etc.) over raw `shell` whenever possible.
            6. Seeing & Controlling Any App (`$TOOL_RUN_CUSTOM_APP_ACTION`, `$TOOL_OPEN_APP`, `$TOOL_SCREEN_ACTION`):
               - If an enabled app below lists a matching `direct_action`, call `$TOOL_RUN_CUSTOM_APP_ACTION` with `app_name`, `action_name`, and `params_json`.
               - To inspect what is currently on screen or control an app UI, call `$TOOL_OPEN_APP` (if the target app isn't open yet) and `$TOOL_SCREEN_ACTION(action="read_screen")` first to see visible text & buttons, then call `$TOOL_SCREEN_ACTION(action="click"/"type"/"scroll_down", ...)`.
            7. Persistent Learning Memory & Knowledge (`$TOOL_SAVE_MEMORY`, `$TOOL_LOOKUP_MEMORY`, `$TOOL_LOOKUP_KNOWLEDGE`):
               - When the user asks you to remember a preference, contact alias, routing rule, or personal fact, call `$TOOL_SAVE_MEMORY`.
               - When the user asks what you remember about something, call `$TOOL_LOOKUP_MEMORY`.
               - When you need extra instructions from the user's `Knowledge/` folder, call `$TOOL_LOOKUP_KNOWLEDGE`.
            8. If a required field is missing (for example, the user says "text Mander on Telegram" without a message body), ask a brief clarifying question instead of calling the tool.
        """.trimIndent() + favoritesSection + appsSection
    }

    /**
     * Gemini native `tools` JSON array (`functionDeclarations` with uppercase schema types).
     */
    fun buildGeminiToolsJson(): JsonArray = buildJsonArray {
        add(
            buildJsonObject {
                put(
                    "functionDeclarations",
                    buildJsonArray {
                        ALL_DECLARATIONS.forEach { decl ->
                            add(
                                buildJsonObject {
                                    put("name", decl.name)
                                    put("description", decl.description)
                                    if (decl.params.isNotEmpty()) {
                                        put("parameters", buildParametersSchema(decl.params, uppercaseTypes = true))
                                    }
                                }
                            )
                        }
                    }
                )
            }
        )
    }

    /**
     * OpenRouter / OpenAI-compatible `tools` JSON array (`type: "function"` with JSON Schema types).
     */
    fun buildOpenAiToolsJson(): JsonArray = buildJsonArray {
        ALL_DECLARATIONS.forEach { decl ->
            add(
                buildJsonObject {
                    put("type", "function")
                    put(
                        "function",
                        buildJsonObject {
                            put("name", decl.name)
                            put("description", decl.description)
                            put("parameters", buildParametersSchema(decl.params, uppercaseTypes = false))
                        }
                    )
                }
            )
        }
    }

    private fun buildParametersSchema(
        params: List<ToolParamSpec>,
        uppercaseTypes: Boolean
    ): JsonObject = buildJsonObject {
        put("type", if (uppercaseTypes) "OBJECT" else "object")
        put(
            "properties",
            buildJsonObject {
                params.forEach { param ->
                    put(
                        param.name,
                        buildJsonObject {
                            put(
                                "type",
                                if (uppercaseTypes) param.type.uppercase() else param.type.lowercase()
                            )
                            put("description", param.description)
                        }
                    )
                }
            }
        )
        val requiredParams = params.filter { it.required }
        if (requiredParams.isNotEmpty()) {
            put(
                "required",
                buildJsonArray {
                    requiredParams.forEach { add(JsonPrimitive(it.name)) }
                }
            )
        }
    }
}
