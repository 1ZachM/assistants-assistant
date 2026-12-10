package com.assistant.gemini.gemini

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
    const val TOOL_NAVIGATE_OSMAND = "navigate_osmand"
    const val TOOL_CONTROL_OSMAND = "control_osmand"
    const val TOOL_OPEN_APP = "open_app"
    const val TOOL_SCREEN_ACTION = "screen_action"

    val ALL_DECLARATIONS: List<ToolDeclarationSpec> = listOf(
        ToolDeclarationSpec(
            name = TOOL_SEND_TELEGRAM,
            description = "Send a Telegram text message to a contact or chat.",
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
            name = TOOL_NAVIGATE_OSMAND,
            description = "Start turn-by-turn navigation to a destination address, place name, POI, or coordinates using OsmAnd.",
            params = listOf(
                ToolParamSpec(
                    name = "destination",
                    type = "string",
                    description = "Destination address, landmark, city, or place name.",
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
            description = "Launch an installed Android app by its display name (e.g. Telegram, OsmAnd, Spotify).",
            params = listOf(
                ToolParamSpec(
                    name = "app_name",
                    type = "string",
                    description = "Human-readable app name.",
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
        )
    )

    fun systemPrompt(defaultOsmAndProfile: String): String = """
        You are an Android voice phone assistant controlled via speech-to-text and responding via text-to-speech.
        Keep spoken replies short, natural, and concise (1-2 sentences) with no markdown formatting.

        Tool rules:
        1. Telegram messages (`$TOOL_SEND_TELEGRAM`):
           - Extract `recipient` (contact or chat name, e.g. "Mander") and `message` (exact message body, cleanly punctuated).
           - Set `send_immediately` to `false` BY DEFAULT.
           - ONLY set `send_immediately` to `true` if the user explicitly asks to send immediately, send right away, send without asking, or skip confirmation.
           - Leave `method` as "auto" unless the user specifically asks for "tdlib" or "accessibility"/"telegram app".
        2. OsmAnd navigation (`$TOOL_NAVIGATE_OSMAND` and `$TOOL_CONTROL_OSMAND`):
           - Whenever the user asks to navigate, drive, walk, bike, or get directions to a place/address, call `$TOOL_NAVIGATE_OSMAND`.
           - Default profile is "$defaultOsmAndProfile" unless the user specifies car/driving, bicycle/cycling, pedestrian/walking, hiking, motorcycle, truck, or boat.
           - For stop/pause/resume/mute/unmute navigation requests, call `$TOOL_CONTROL_OSMAND`.
        3. Other apps (`$TOOL_OPEN_APP`, `$TOOL_SCREEN_ACTION`):
           - Use `$TOOL_OPEN_APP` to launch installed apps by name.
           - Use `$TOOL_SCREEN_ACTION` to read or interact with the current screen via Android Accessibility if requested.
        4. If a required field is missing (for example, the user says "text Mander on Telegram" without a message body), ask a brief clarifying question instead of calling the tool.
    """.trimIndent()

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
                                    put("parameters", buildParametersSchema(decl.params, uppercaseTypes = true))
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
