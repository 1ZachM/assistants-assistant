package com.assistant.gemini.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import com.assistant.gemini.accessibility.AssistantAccessibilityService
import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.apps.InstalledAppsRepository
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.gemini.AssistantTools
import com.assistant.gemini.navigation.OsmAndController
import com.assistant.gemini.porter.PorterCommandBuilder
import com.assistant.gemini.porter.PorterController
import com.assistant.gemini.tasker.TaskerController
import com.assistant.gemini.tasker.TaskerIntentBuilder
import com.assistant.gemini.telegram.TelegramRouter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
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
    private val osmAndController: OsmAndController,
    private val taskerController: TaskerController,
    private val porterController: PorterController,
    private val installedAppsRepository: InstalledAppsRepository,
    private val memoryRepository: com.assistant.gemini.memory.MemoryRepository? = null,
    private val osmAndFavoritesRepository: com.assistant.gemini.navigation.OsmAndFavoritesRepository? = null,
    private val knowledgeBaseManager: com.assistant.gemini.memory.KnowledgeBaseManager? = null,
    private val multiAppRouter: com.assistant.gemini.navigation.MultiAppRouter? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun execute(toolCall: AiToolCall): ToolExecutionResult {
        return when (toolCall.name) {
            AssistantTools.TOOL_SEND_TELEGRAM -> executeSendTelegram(toolCall.args)
            AssistantTools.TOOL_SEND_MESSAGE_WITH_APP -> executeSendMessageWithApp(toolCall.args)
            AssistantTools.TOOL_NAVIGATE_OSMAND -> executeNavigateOsmAnd(toolCall.args)
            AssistantTools.TOOL_NAVIGATE_WITH_APP -> executeNavigateWithApp(toolCall.args)
            AssistantTools.TOOL_LIST_OSMAND_FAVORITES -> executeListOsmAndFavorites(toolCall.args)
            AssistantTools.TOOL_CONTROL_OSMAND -> executeControlOsmAnd(toolCall.args)
            AssistantTools.TOOL_OPEN_APP -> executeOpenApp(toolCall.args)
            AssistantTools.TOOL_SCREEN_ACTION -> executeScreenAction(toolCall.args)
            AssistantTools.TOOL_LIST_TASKER_TASKS -> executeListTaskerTasks()
            AssistantTools.TOOL_RUN_TASKER_TASK -> executeRunTaskerTask(toolCall.args)
            AssistantTools.TOOL_PORTER_ACTION -> executePorterAction(toolCall.args)
            AssistantTools.TOOL_TOGGLE_FLASHLIGHT -> executeToggleFlashlight(toolCall.args)
            AssistantTools.TOOL_SAVE_MEMORY -> executeSaveMemory(toolCall.args)
            AssistantTools.TOOL_LOOKUP_MEMORY -> executeLookupMemory(toolCall.args)
            AssistantTools.TOOL_LOOKUP_KNOWLEDGE -> executeLookupKnowledge(toolCall.args)
            AssistantTools.TOOL_RUN_CUSTOM_APP_ACTION -> executeCustomAppAction(toolCall.args)
            else -> ToolExecutionResult(
                success = false,
                spokenSummary = "Unknown tool: ${toolCall.name}",
                payload = buildJsonObject { put("error", "Unknown tool ${toolCall.name}") }
            )
        }
    }

    private fun executeLookupKnowledge(args: JsonObject): ToolExecutionResult {
        val kb = knowledgeBaseManager
            ?: return ToolExecutionResult(
                success = false,
                spokenSummary = "Knowledge base is unavailable.",
                payload = buildJsonObject { put("error", "KnowledgeBaseManager not configured") }
            )
        val query = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val matches = kb.searchKnowledge(query)
        val arr = buildJsonArray {
            matches.forEach { (file, excerpt) ->
                add(
                    buildJsonObject {
                        put("file", file)
                        put("excerpt", excerpt)
                    }
                )
            }
        }
        return ToolExecutionResult(
            success = true,
            spokenSummary = if (matches.isEmpty()) {
                "No matching notes found in your Knowledge folder."
            } else {
                "Found ${matches.size} relevant knowledge note(s)."
            },
            payload = buildJsonObject {
                put("count", matches.size)
                put("matches", arr)
            },
            feedBackToGemini = true
        )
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

    private suspend fun executeSendMessageWithApp(args: JsonObject): ToolExecutionResult {
        val recipient = args["recipient"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val message = args["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val service = args["service"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        if (recipient.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Who would you like me to message?",
                payload = buildJsonObject { put("error", "Missing recipient") }
            )
        }
        if (service.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Message $recipient with which service?",
                payload = buildJsonObject { put("error", "Missing service") }
            )
        }
        if (message.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "What should I say to $recipient on $service?",
                payload = buildJsonObject { put("error", "Missing message") }
            )
        }

        val router = multiAppRouter
            ?: return if (service.contains("telegram", ignoreCase = true)) {
                executeSendTelegram(args)
            } else {
                ToolExecutionResult(
                    success = false,
                    spokenSummary = "Multi-app messaging router is unavailable.",
                    payload = buildJsonObject { put("error", "MultiAppRouter unavailable") }
                )
            }

        val res = router.sendMessageWithService(
            recipient = recipient,
            message = message,
            service = service
        )
        return ToolExecutionResult(
            success = res.success,
            spokenSummary = res.message,
            payload = buildJsonObject {
                put("success", res.success)
                put("service", res.targetApp)
                put("recipient", recipient)
                put("message", res.message)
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

    private fun executeNavigateWithApp(args: JsonObject): ToolExecutionResult {
        val destination = args["destination"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val appName = args["app_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (destination.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Where would you like to navigate?",
                payload = buildJsonObject { put("error", "Missing destination") }
            )
        }
        if (appName.isEmpty()) {
            val navApps = multiAppRouter?.detectInstalledNavApps()?.joinToString(", ") ?: "OsmAnd+, Google Maps"
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Navigate to $destination with which app? ($navApps)",
                payload = buildJsonObject { put("error", "Missing app_name") }
            )
        }
        val profile = args["profile"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: preferences.osmandDefaultProfile
        val lat = args["latitude"]?.jsonPrimitive?.doubleOrNull
        val lon = args["longitude"]?.jsonPrimitive?.doubleOrNull

        val router = multiAppRouter
            ?: return executeNavigateOsmAnd(args)
        val res = router.navigateWithApp(
            destination = destination,
            appName = appName,
            profile = profile,
            latitude = lat,
            longitude = lon
        )
        return ToolExecutionResult(
            success = res.success,
            spokenSummary = res.message,
            payload = buildJsonObject {
                put("success", res.success)
                put("app", res.targetApp)
                put("destination", destination)
                put("message", res.message)
                res.launchedUri?.let { put("uri", it) }
            }
        )
    }

    private fun executeListOsmAndFavorites(args: JsonObject): ToolExecutionResult {
        val repo = osmAndFavoritesRepository
            ?: return ToolExecutionResult(
                success = false,
                spokenSummary = "OsmAnd Favorites repository is unavailable.",
                payload = buildJsonObject { put("error", "Favorites repository not configured") }
            )
        val query = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val matches = if (query.isBlank()) repo.getAll() else repo.search(query)
        val arr = buildJsonArray {
            matches.take(50).forEach { fav ->
                add(
                    buildJsonObject {
                        put("name", fav.name)
                        put("category", fav.category)
                        put("latitude", fav.latitude)
                        put("longitude", fav.longitude)
                        if (fav.address.isNotBlank()) put("address", fav.address)
                    }
                )
            }
        }
        val summary = if (matches.isEmpty()) {
            "No synced OsmAnd favorites found. Sync via Porter or import favorites.gpx in Settings → OsmAnd Navigation."
        } else {
            "Found ${matches.size} OsmAnd favorite(s): ${matches.take(6).joinToString(", ") { it.name }}."
        }
        return ToolExecutionResult(
            success = true,
            spokenSummary = summary,
            payload = buildJsonObject {
                put("count", matches.size)
                put("favorites", arr)
            },
            feedBackToGemini = true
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

        val resolved = installedAppsRepository.resolvePackageForQuery(appName)
        if (resolved == null) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "I couldn't find an installed app named $appName.",
                payload = buildJsonObject { put("error", "App not found: $appName") }
            )
        }

        val (pkg, label) = resolved
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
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
                spokenSummary = "Accessibility service is not enabled. Enable it in Settings first.",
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

    private fun executeListTaskerTasks(): ToolExecutionResult {
        if (!preferences.taskerEnabled) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Tasker integration is disabled in Settings.",
                payload = buildJsonObject { put("error", "Tasker disabled in Settings") }
            )
        }

        val listResult = taskerController.listTasks()
        return ToolExecutionResult(
            success = listResult.success,
            spokenSummary = listResult.message,
            payload = buildJsonObject {
                put("success", listResult.success)
                put("message", listResult.message)
                put(
                    "tasks",
                    buildJsonArray {
                        listResult.tasks.forEach { task ->
                            add(
                                buildJsonObject {
                                    put("name", task.name)
                                    if (task.projectName.isNotBlank()) {
                                        put("project", task.projectName)
                                    }
                                }
                            )
                        }
                    }
                )
            },
            feedBackToGemini = true
        )
    }

    private suspend fun executeRunTaskerTask(args: JsonObject): ToolExecutionResult {
        if (!preferences.taskerEnabled) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Tasker integration is disabled in Settings.",
                payload = buildJsonObject { put("error", "Tasker disabled in Settings") }
            )
        }

        val taskName = args["task_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val par1 = args["par1"]?.jsonPrimitive?.contentOrNull
        val par2 = args["par2"]?.jsonPrimitive?.contentOrNull
        val varsRaw = args["variables_json"]?.jsonPrimitive?.contentOrNull

        val extraVars = parseVariablesJson(varsRaw)

        // If PERMISSION_RUN_TASKS is missing and Porter is ready, try granting it via Porter first
        if (!taskerController.hasRunTasksPermission() &&
            preferences.porterEnabled &&
            porterController.uiState.value.isReady
        ) {
            AppLogger.info("Tasker", "Attempting to grant Tasker permission via Porter.")
            porterController.grantTaskerPermission()
        }

        val result = taskerController.runTask(
            taskName = taskName,
            par1 = par1,
            par2 = par2,
            extraVariables = extraVars
        )
        if (result.success) {
            return ToolExecutionResult(
                success = true,
                spokenSummary = result.message,
                payload = buildJsonObject {
                    put("success", true)
                    put("task_name", taskName)
                    put("message", result.message)
                }
            )
        }

        // Fallback: if Tasker broadcast failed due to permission and Porter is ready, send broadcast via ADB shell
        if (!taskerController.hasRunTasksPermission() &&
            taskName.isNotBlank() &&
            preferences.porterEnabled &&
            porterController.uiState.value.isReady
        ) {
            val safeName = taskName.replace("'", "'\\''")
            val cmd = buildString {
                append("am broadcast -a ${TaskerIntentBuilder.ACTION_TASK} --es task_name '$safeName'")
                if (!par1.isNullOrBlank()) {
                    append(" --es par1 '${par1.replace("'", "'\\''")}'")
                }
                if (!par2.isNullOrBlank()) {
                    append(" --es par2 '${par2.replace("'", "'\\''")}'")
                }
            }
            val porterRes = porterController.execShell(cmd)
            if (porterRes.success) {
                val msg = "Triggered Tasker task \"$taskName\" via Porter."
                return ToolExecutionResult(
                    success = true,
                    spokenSummary = msg,
                    payload = buildJsonObject {
                        put("success", true)
                        put("task_name", taskName)
                        put("via", "porter")
                        put("message", msg)
                    }
                )
            }
        }

        return ToolExecutionResult(
            success = false,
            spokenSummary = result.message,
            payload = buildJsonObject {
                put("success", false)
                put("task_name", taskName)
                put("message", result.message)
            }
        )
    }

    private var lastTorchState: Boolean = false

    private fun executeToggleFlashlight(args: JsonObject): ToolExecutionResult {
        val requested = args["enabled"]?.jsonPrimitive?.booleanOrNull
        val targetState = requested ?: !lastTorchState
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val torchCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (torchCameraId == null) {
                return ToolExecutionResult(
                    success = false,
                    spokenSummary = "No camera flashlight was found on this device.",
                    payload = buildJsonObject { put("error", "No flash unit available") }
                )
            }

            cameraManager.setTorchMode(torchCameraId, targetState)
            lastTorchState = targetState
            val stateLabel = if (targetState) "on" else "off"
            AppLogger.info("Flashlight", "Torch turned $stateLabel (cameraId=$torchCameraId)")
            ToolExecutionResult(
                success = true,
                spokenSummary = "Flashlight turned $stateLabel.",
                payload = buildJsonObject {
                    put("success", true)
                    put("enabled", targetState)
                }
            )
        } catch (e: Exception) {
            AppLogger.error("Flashlight", "Failed to set torch mode.", e)
            val msg = "Couldn't toggle the flashlight: ${e.message ?: e.javaClass.simpleName}"
            ToolExecutionResult(
                success = false,
                spokenSummary = msg,
                payload = buildJsonObject { put("error", msg) }
            )
        }
    }

    private suspend fun executePorterAction(args: JsonObject): ToolExecutionResult {
        if (!preferences.porterEnabled) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Porter control is disabled in Settings.",
                payload = buildJsonObject { put("error", "Porter disabled in Settings") }
            )
        }

        val action = args["action"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val builtCmd = PorterCommandBuilder.buildCommand(
            action = action,
            command = args["command"]?.jsonPrimitive?.contentOrNull,
            packageName = args["package_name"]?.jsonPrimitive?.contentOrNull,
            namespace = args["namespace"]?.jsonPrimitive?.contentOrNull,
            settingKey = args["setting_key"]?.jsonPrimitive?.contentOrNull,
            settingValue = args["setting_value"]?.jsonPrimitive?.contentOrNull,
            x = args["x"]?.jsonPrimitive?.intOrNull ?: args["x"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            y = args["y"]?.jsonPrimitive?.intOrNull ?: args["y"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            x2 = args["x2"]?.jsonPrimitive?.intOrNull ?: args["x2"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            y2 = args["y2"]?.jsonPrimitive?.intOrNull ?: args["y2"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            text = args["text"]?.jsonPrimitive?.contentOrNull,
            keycode = args["keycode"]?.jsonPrimitive?.contentOrNull,
            enabled = args["enabled"]?.jsonPrimitive?.booleanOrNull
        )

        val shellCmd = builtCmd.getOrElse { err ->
            val msg = err.message ?: "Invalid Porter arguments."
            return ToolExecutionResult(
                success = false,
                spokenSummary = msg,
                payload = buildJsonObject { put("error", msg) }
            )
        }

        val execRes = porterController.execShell(shellCmd)
        val feedBack = !PorterCommandBuilder.isMutatingAction(action) ||
            (action.equals("shell", ignoreCase = true) && execRes.output.isNotBlank())

        return ToolExecutionResult(
            success = execRes.success,
            spokenSummary = execRes.summary,
            payload = buildJsonObject {
                put("success", execRes.success)
                put("action", action)
                put("exit_code", execRes.exitCode)
                put("output", execRes.output.take(2000))
                if (execRes.errors.isNotBlank()) {
                    put("errors", execRes.errors.take(1000))
                }
            },
            feedBackToGemini = feedBack
        )
    }

    private suspend fun executeSaveMemory(args: JsonObject): ToolExecutionResult {
        val repo = memoryRepository ?: return ToolExecutionResult(
            success = false,
            spokenSummary = "Local learning memory database is unavailable.",
            payload = buildJsonObject { put("error", "MemoryRepository not initialized") }
        )
        val fact = args["fact"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val category = args["category"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (fact.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "Tell me what preference or fact you'd like me to remember.",
                payload = buildJsonObject { put("error", "Missing fact") }
            )
        }
        val saved = repo.upsertFact(
            category = category,
            factText = fact,
            sourceContext = "Direct tool call"
        )
        return ToolExecutionResult(
            success = true,
            spokenSummary = "Got it, I'll remember that: ${saved.factText}",
            payload = buildJsonObject {
                put("success", true)
                put("category", saved.category)
                put("fact", saved.factText)
            }
        )
    }

    private suspend fun executeLookupMemory(args: JsonObject): ToolExecutionResult {
        val repo = memoryRepository ?: return ToolExecutionResult(
            success = false,
            spokenSummary = "Local learning memory database is unavailable.",
            payload = buildJsonObject { put("error", "MemoryRepository not initialized") }
        )
        val query = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val matches = repo.searchFacts(query, limit = 15)
        val summary = if (matches.isEmpty()) {
            "No saved memories matched."
        } else {
            "Found ${matches.size} saved memories."
        }
        return ToolExecutionResult(
            success = true,
            spokenSummary = summary,
            payload = buildJsonObject {
                put("count", matches.size)
                put(
                    "memories",
                    buildJsonArray {
                        matches.forEach { m ->
                            add(
                                buildJsonObject {
                                    put("category", m.category)
                                    put("fact", m.factText)
                                }
                            )
                        }
                    }
                )
            },
            feedBackToGemini = true
        )
    }

    private fun executeCustomAppAction(args: JsonObject): ToolExecutionResult {
        val appName = args["app_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val actionName = args["action_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val paramsRaw = args["params_json"]?.jsonPrimitive?.contentOrNull
        val params = parseVariablesJson(paramsRaw)

        if (appName.isEmpty() || actionName.isEmpty()) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "I need both the app name and the direct action name to run.",
                payload = buildJsonObject { put("error", "Missing app_name or action_name") }
            )
        }

        val enabledConfigs = preferences.getEnabledAppConfigs()
        val needleApp = appName.lowercase()
        val matchedConfig = enabledConfigs.firstOrNull { cfg ->
            cfg.displayName.equals(appName, ignoreCase = true) ||
                cfg.packageName.equals(appName, ignoreCase = true) ||
                InstalledAppsRepository.splitAliases(cfg.aliases).any { it == needleApp }
        } ?: enabledConfigs.firstOrNull { cfg ->
            cfg.displayName.lowercase().contains(needleApp) ||
                InstalledAppsRepository.splitAliases(cfg.aliases).any { it.contains(needleApp) }
        }

        if (matchedConfig == null) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "No enabled app matching $appName was found in the Apps tab.",
                payload = buildJsonObject { put("error", "App config not found: $appName") }
            )
        }

        val needleAction = actionName.lowercase()
        val matchedAction = matchedConfig.directActions.firstOrNull { act ->
            act.name.equals(actionName, ignoreCase = true) || act.id.equals(actionName, ignoreCase = true)
        } ?: matchedConfig.directActions.firstOrNull { act ->
            act.name.lowercase().contains(needleAction) || needleAction.contains(act.name.lowercase())
        }

        if (matchedAction == null) {
            return ToolExecutionResult(
                success = false,
                spokenSummary = "No direct action named $actionName is configured on ${matchedConfig.displayName}.",
                payload = buildJsonObject { put("error", "Direct action not found: $actionName") }
            )
        }

        val executor = com.assistant.gemini.apps.CustomAppActionExecutor(context)
        val res = executor.execute(matchedConfig, matchedAction, params)
        return ToolExecutionResult(
            success = res.success,
            spokenSummary = res.message,
            payload = buildJsonObject {
                put("success", res.success)
                put("app", matchedConfig.displayName)
                put("action", matchedAction.name)
                res.resolvedUri?.let { put("uri", it) }
                put("message", res.message)
            }
        )
    }

    private fun parseVariablesJson(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj.mapValues { (_, v) -> v.jsonPrimitive.contentOrNull ?: v.toString() }
        }.getOrDefault(emptyMap())
    }
}
