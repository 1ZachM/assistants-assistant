package com.assistant.gemini.assistant

import android.content.Context
import android.content.Intent
import com.assistant.gemini.accessibility.AssistantAccessibilityService
import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gemini.AssistantTools
import com.assistant.gemini.navigation.OsmAndController
import com.assistant.gemini.telegram.TelegramRouter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class ToolExecutionResult(
    val success: Boolean,
    val spokenSummary: String,
    val payload: JsonObject,
    val feedBackToGemini: Boolean = false
)

class ToolExecutor(
    private val context: Context,
    private val preferences: AppPreferences,
    private val telegramRouter: TelegramRouter,
    private val osmAndController: OsmAndController
) {
    suspend fun execute(toolCall: AiToolCall): ToolExecutionResult {
        return when (toolCall.name) {
            AssistantTools.TOOL_SEND_TELEGRAM -> executeSendTelegram(toolCall.args)
            AssistantTools.TOOL_NAVIGATE_OSMAND -> executeNavigateOsmAnd(toolCall.args)
            AssistantTools.TOOL_CONTROL_OSMAND -> executeControlOsmAnd(toolCall.args)
            AssistantTools.TOOL_OPEN_APP -> executeOpenApp(toolCall.args)
            AssistantTools.TOOL_SCREEN_ACTION -> executeScreenAction(toolCall.args)
            else -> ToolExecutionResult(
                success = false,
                spokenSummary = "Unknown tool: ${toolCall.name}",
                payload = buildJsonObject { put("error", "Unknown tool ${toolCall.name}") }
            )
        }
    }

    private suspend fun executeSendTelegram(args: JsonObject): ToolExecutionResult {
        val recipient = args["recipient"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val message = args["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val method = args["method"]?.jsonPrimitive?.contentOrNull

        if (recipient.isEmpty() || message.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "I need both a recipient and a message to send on Telegram.",
                payload = buildJsonObject { put("error", "Missing recipient or message") }
            )
        }

        val result = telegramRouter.sendMessage(
            recipient = recipient,
            message = message,
            requestedMethod = method
        )
        return ToolExecutionResult(
            success = result.success,
            spokenSummary = result.message,
            payload = buildJsonObject {
                put("success", result.success)
                put("engine", result.engine.label)
                put("message", result.message)
                result.resolvedRecipient?.let { put("resolved_recipient", it) }
            }
        )
    }

    private fun executeNavigateOsmAnd(args: JsonObject): ToolExecutionResult {
        val destination = args["destination"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (destination.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Please tell me the destination you want to navigate to.",
                payload = buildJsonObject { put("error", "Missing destination") }
            )
        }

        val profile = args["profile"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: preferences.osmandDefaultProfile
        val showSearchResults = args["show_search_results"]?.jsonPrimitive?.booleanOrNull ?: false
        val lat = args["latitude"]?.jsonPrimitive?.doubleOrNull
        val lon = args["longitude"]?.jsonPrimitive?.doubleOrNull

        val result = osmAndController.navigateTo(
            destination = destination,
            profile = profile,
            showSearchResults = showSearchResults,
            latitude = lat,
            longitude = lon
        )
        return ToolExecutionResult(
            success = result.success,
            spokenSummary = result.message,
            payload = buildJsonObject {
                put("success", result.success)
                put("message", result.message)
                result.launchedUri?.let { put("uri", it) }
            }
        )
    }

    private fun executeControlOsmAnd(args: JsonObject): ToolExecutionResult {
        val action = args["action"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val result = osmAndController.controlNavigation(action)
        return ToolExecutionResult(
            success = result.success,
            spokenSummary = result.message,
            payload = buildJsonObject {
                put("success", result.success)
                put("message", result.message)
            }
        )
    }

    private fun executeOpenApp(args: JsonObject): ToolExecutionResult {
        val appName = args["app_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (appName.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Which app would you like me to open?",
                payload = buildJsonObject { put("error", "Missing app_name") }
            )
        }

        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val needle = appName.lowercase()

        val match = apps.firstOrNull {
            it.loadLabel(pm).toString().trim().lowercase() == needle
        } ?: apps.firstOrNull {
            it.loadLabel(pm).toString().trim().lowercase().contains(needle)
        }

        if (match == null) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "I couldn't find an installed app named $appName.",
                payload = buildJsonObject { put("error", "App not found: $appName") }
            )
        }

        val pkg = match.activityInfo.packageName
        val label = match.loadLabel(pm).toString()
        val launchIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (launchIntent != null) {
            context.startActivity(launchIntent)
            ToolExecutionResult(
                success = true,
                spokenSummary = "Opening $label.",
                payload = buildJsonObject {
                    put("success", true)
                    put("package", pkg)
                    put("label", label)
                }
            )
        } else {
            ToolExecutionResult(
                success = false,
                spokenSummary = "Found $label, but couldn't launch it.",
                payload = buildJsonObject { put("error", "No launch intent for $pkg") }
            )
        }
    }

    private fun executeScreenAction(args: JsonObject): ToolExecutionResult {
        val service = AssistantAccessibilityService.instance
            ?: return ToolExecutionResult(
                success = false,
                spokenSummary = "Accessibility service is not enabled. Enable it in the Telegram tab first.",
                payload = buildJsonObject { put("error", "Accessibility service disconnected") }
            )

        val action = args["action"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
        val targetText = args["target_text"]?.jsonPrimitive?.contentOrNull
        val inputText = args["input_text"]?.jsonPrimitive?.contentOrNull.orEmpty()

        return when (action) {
            "read_screen" -> {
                val summary = service.dumpScreenSummary()
                ToolExecutionResult(
                    success = true,
                    spokenSummary = "Read current screen.",
                    payload = buildJsonObject { put("screen", summary) },
                    feedBackToGemini = true
                )
            }

            "click" -> {
                val ok = !targetText.isNullOrBlank() && service.clickByText(targetText)
                ToolExecutionResult(
                    success = ok,
                    spokenSummary = if (ok) "Tapped $targetText." else "Couldn't find $targetText on screen.",
                    payload = buildJsonObject { put("success", ok) }
                )
            }

            "type" -> {
                val ok = service.typeIntoField(targetText, inputText)
                ToolExecutionResult(
                    success = ok,
                    spokenSummary = if (ok) "Typed text on screen." else "Couldn't find an editable field.",
                    payload = buildJsonObject { put("success", ok) }
                )
            }

            "scroll_down" -> {
                val ok = service.scrollScreen(forward = true)
                ToolExecutionResult(
                    success = ok,
                    spokenSummary = if (ok) "Scrolled down." else "Nothing scrollable found.",
                    payload = buildJsonObject { put("success", ok) }
                )
            }

            "scroll_up" -> {
                val ok = service.scrollScreen(forward = false)
                ToolExecutionResult(
                    success = ok,
                    spokenSummary = if (ok) "Scrolled up." else "Nothing scrollable found.",
                    payload = buildJsonObject { put("success", ok) }
                )
            }

            "back" -> {
                val ok = service.pressBack()
                ToolExecutionResult(
                    success = ok,
                    spokenSummary = if (ok) "Went back." else "Back action failed.",
                    payload = buildJsonObject { put("success", ok) }
                )
            }

            "home" -> {
                val ok = service.pressHome()
                ToolExecutionResult(
                    success = ok,
                    spokenSummary = if (ok) "Went to Home screen." else "Home action failed.",
                    payload = buildJsonObject { put("success", ok) }
                )
            }

            else -> ToolExecutionResult(
                success = false,
                spokenSummary = "Unsupported screen action: $action",
                payload = buildJsonObject { put("error", "Unsupported action $action") }
            )
        }
    }
}
