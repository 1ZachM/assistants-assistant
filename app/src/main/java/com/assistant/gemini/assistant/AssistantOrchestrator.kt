package com.assistant.gemini.assistant

import com.assistant.gemini.accessibility.AssistantAccessibilityService
import com.assistant.gemini.ai.AiReply
import com.assistant.gemini.ai.AiRouterClient
import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.ai.AiTurn
import com.assistant.gemini.apps.InstalledAppsRepository
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.gemini.AssistantTools
import com.assistant.gemini.porter.PorterController
import com.assistant.gemini.tasker.TaskerController
import com.assistant.gemini.voice.ConversationFlowPolicy
import com.assistant.gemini.voice.TtsManager
import com.assistant.gemini.voice.TurnFollowUpMode
import com.assistant.gemini.voice.TurnOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

enum class ChatRole {
    USER,
    ASSISTANT,
    TOOL,
    ERROR
}

data class ChatEntry(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole,
    val text: String,
    val badge: String? = null
)

class AssistantOrchestrator(
    private val preferences: AppPreferences,
    private val aiClient: AiRouterClient,
    private val toolExecutor: ToolExecutor,
    private val ttsManager: TtsManager,
    private val taskerController: TaskerController,
    private val porterController: PorterController,
    private val installedAppsRepository: InstalledAppsRepository,
    private val memoryRepository: com.assistant.gemini.memory.MemoryRepository? = null,
    private val osmAndFavoritesRepository: com.assistant.gemini.navigation.OsmAndFavoritesRepository? = null,
    private val knowledgeBaseManager: com.assistant.gemini.memory.KnowledgeBaseManager? = null,
    private val multiAppRouter: com.assistant.gemini.navigation.MultiAppRouter? = null,
    private val isOsmAndInstalled: () -> Boolean = { false },
    private val isTdLibReady: () -> Boolean = { false }
) {
    private val conversationHistory = mutableListOf<AiTurn>()
    private val backgroundMemoryScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )
    @Volatile
    private var currentTurnSpeakOverride: Boolean? = null

    private val _entries = MutableStateFlow<List<ChatEntry>>(
        listOf(
            ChatEntry(
                role = ChatRole.ASSISTANT,
                text = "Ready. Tap the mic, use your trigger button, or say your wake phrase (e.g. \"okay Friday\"). Try Telegram, OsmAnd, Google Maps, Tasker tasks, Porter controls, flashlight, or ask me to remember a preference."
            )
        )
    )
    val entries: StateFlow<List<ChatEntry>> = _entries.asStateFlow()

    private val _pendingAction = MutableStateFlow<PendingAction?>(null)
    val pendingAction: StateFlow<PendingAction?> = _pendingAction.asStateFlow()

    private val _pendingDisambiguation = MutableStateFlow<PendingDisambiguation?>(null)
    val pendingDisambiguation: StateFlow<PendingDisambiguation?> = _pendingDisambiguation.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    suspend fun handleUserInput(transcript: String, speakOverride: Boolean? = null): TurnOutcome {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return TurnOutcome(TurnFollowUpMode.NONE)

        val previousOverride = currentTurnSpeakOverride
        currentTurnSpeakOverride = speakOverride
        try {
            appendEntry(ChatEntry(role = ChatRole.USER, text = cleaned))

            // 1. Check if we are currently waiting for Yes/No confirmation
            val pending = _pendingAction.value
            if (pending != null) {
                return when (ConfirmationPolicy.parseConfirmationResponse(cleaned)) {
                    ConfirmationDecision.APPROVE -> {
                        executePendingActionInternal(pending)
                        ConversationFlowPolicy.shouldReopenForFollowUp(
                            conversationModeEnabled = preferences.conversationModeEnabled,
                            timeoutSec = preferences.conversationFollowUpTimeoutSec,
                            userTranscript = cleaned,
                            executedToolNames = listOf(pending.toolCall.name),
                            hadError = false,
                            allowBackgroundOverlayFollowUp = preferences.backgroundVoiceNoFocusSteal
                        )
                    }

                    ConfirmationDecision.CANCEL -> {
                        _pendingAction.value = null
                        dropDanglingPendingToolCall()
                        val msg = "Okay, cancelled."
                        appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = msg))
                        speakIfEnabled(msg)
                        TurnOutcome(TurnFollowUpMode.NONE)
                    }

                    ConfirmationDecision.OTHER -> {
                        _pendingAction.value = null
                        dropDanglingPendingToolCall()
                        appendEntry(
                            ChatEntry(
                                role = ChatRole.TOOL,
                                text = "Replacing previous pending action with new instruction...",
                                badge = "Updated"
                            )
                        )
                        processWithAi(cleaned)
                    }
                }
            }

            // 2. Check if we are waiting for a navigation app or messaging service choice
            val disambig = _pendingDisambiguation.value
            if (disambig != null) {
                return when (val resolution = DisambiguationPolicy.resolveUserReply(cleaned, disambig)) {
                    is DisambiguationResolution.ExecuteTool -> {
                        _pendingDisambiguation.value = null
                        conversationHistory.add(AiTurn.User(cleaned))
                        handleToolCalls(
                            calls = listOf(resolution.toolCall),
                            spokenText = null,
                            originalUtterance = cleaned,
                            remainingHops = 2,
                            executedTools = mutableListOf(),
                            allowDisambiguation = false
                        )
                    }

                    is DisambiguationResolution.AskMessageBody -> {
                        _pendingDisambiguation.value = null
                        conversationHistory.add(AiTurn.User("Use ${resolution.service} to message ${resolution.recipient}"))
                        val askBody = "What should I say to ${resolution.recipient} on ${resolution.service}?"
                        conversationHistory.add(AiTurn.AssistantText(askBody))
                        appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = askBody))
                        speakIfEnabled(askBody)
                        TurnOutcome(
                            followUpMode = TurnFollowUpMode.CONVERSATION_FOLLOW_UP,
                            timeoutSec = resolveQuickReplyTimeout()
                        )
                    }

                    is DisambiguationResolution.Cancelled -> {
                        _pendingDisambiguation.value = null
                        appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = resolution.reply))
                        speakIfEnabled(resolution.reply)
                        TurnOutcome(TurnFollowUpMode.NONE)
                    }

                    DisambiguationResolution.UnrelatedNewTurn -> {
                        _pendingDisambiguation.value = null
                        processWithAi(cleaned)
                    }
                }
            }

            // 3. Send to active AI provider
            return processWithAi(cleaned)
        } finally {
            currentTurnSpeakOverride = previousOverride
        }
    }

    private fun resolveQuickReplyTimeout(): Int {
        val configured = preferences.conversationFollowUpTimeoutSec
        return when {
            configured == AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS -> configured
            configured >= 15 -> configured
            else -> 15
        }
    }

    suspend fun confirmPendingAction() {
        val pending = _pendingAction.value ?: return
        executePendingActionInternal(pending)
    }

    suspend fun cancelPendingAction() {
        if (_pendingAction.value == null && _pendingDisambiguation.value == null) return
        _pendingAction.value = null
        _pendingDisambiguation.value = null
        dropDanglingPendingToolCall()
        val msg = "Cancelled."
        appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = msg))
        speakIfEnabled(msg)
    }

    suspend fun bookmarkLatestExchangeToMemory(): String {
        val repo = memoryRepository ?: return "Memory database unavailable."
        val lastUser = _entries.value.lastOrNull { it.role == ChatRole.USER }?.text
        val lastAssistant = _entries.value.lastOrNull { it.role == ChatRole.ASSISTANT }?.text
        val factText = when {
            !lastUser.isNullOrBlank() && !lastAssistant.isNullOrBlank() ->
                "Bookmarked: User asked \"${lastUser.take(100)}\" → \"${lastAssistant.take(120)}\""
            !lastUser.isNullOrBlank() -> "Bookmarked note: ${lastUser.take(160)}"
            else -> return "No recent conversation to save to memory yet."
        }
        repo.upsertFact(
            category = com.assistant.gemini.memory.MemoryCategory.GENERAL_FACT,
            factText = factText,
            sourceContext = "nose_touch_gesture",
            confidence = 1.0f
        )
        val msg = "Saved to AI memory."
        appendEntry(ChatEntry(role = ChatRole.TOOL, text = factText, badge = "Saved Memory"))
        speakIfEnabled(msg)
        return msg
    }

    fun clearHistory() {
        conversationHistory.clear()
        _pendingAction.value = null
        _pendingDisambiguation.value = null
        _entries.value = listOf(
            ChatEntry(
                role = ChatRole.ASSISTANT,
                text = "Conversation cleared. Ready for your next command."
            )
        )
    }

    private suspend fun buildSystemPrompt(): String {
        val learnedBlock = memoryRepository?.formatForSystemPrompt(limit = 25).orEmpty()
        val enabledApps = preferences.getEnabledAppConfigs()
        val favorites = osmAndFavoritesRepository?.getAll().orEmpty()
        val knowledgeBlock = knowledgeBaseManager?.formatForSystemPrompt(maxChars = 3400).orEmpty()
        val knowledgeCount = knowledgeBaseManager?.docs?.value?.count { it.enabled } ?: 0
        val porterUi = porterController.uiState.value
        val taskerOk = preferences.taskerEnabled && taskerController.isInstalled() && taskerController.hasRunTasksPermission()
        val porterOk = preferences.porterEnabled && porterUi.isReady

        val liveCaps = AssistantTools.LiveAppCapabilities(
            accessibilityConnected = AssistantAccessibilityService.isConnected.value,
            foregroundPackage = AssistantAccessibilityService.currentPackage.value,
            tdLibReady = isTdLibReady(),
            osmandInstalled = isOsmAndInstalled(),
            osmandFavoriteCount = favorites.size,
            taskerAvailable = taskerOk,
            porterAvailable = porterOk,
            porterIdentity = porterUi.identityLabel,
            customAppActionCount = enabledApps.sumOf { it.directActions.size },
            knowledgeDocCount = knowledgeCount
        )

        val basePrompt = AssistantTools.systemPrompt(
            defaultOsmAndProfile = preferences.osmandDefaultProfile,
            enabledApps = enabledApps,
            taskerAvailable = taskerOk,
            porterAvailable = porterOk,
            learnedMemoriesBlock = learnedBlock,
            osmandFavorites = favorites,
            knowledgeBaseBlock = knowledgeBlock,
            liveCapabilities = liveCaps
        )
        val ridingContextBlock = if (preferences.contextSensitiveAssistantEnabled) {
            com.assistant.gemini.gesture.VehicleTelemetryBridge.rideContext.value.formatForSystemPrompt()
        } else {
            ""
        }
        return if (ridingContextBlock.isBlank()) basePrompt else "$basePrompt\n$ridingContextBlock"
    }

    private fun scheduleBackgroundMemoryExtraction(userUtterance: String, assistantReply: String) {
        val repo = memoryRepository ?: return
        if (!preferences.memoryAutoLearnEnabled) return
        if (!com.assistant.gemini.memory.MemoryExtractor.shouldAttemptExtraction(userUtterance)) return

        backgroundMemoryScope.launch {
            runCatching {
                val raw = aiClient.generatePlainText(
                    systemPrompt = com.assistant.gemini.memory.MemoryExtractor.buildExtractionSystemPrompt(),
                    userPrompt = com.assistant.gemini.memory.MemoryExtractor.buildExtractionUserPrompt(
                        userUtterance = userUtterance,
                        assistantReply = assistantReply
                    )
                ) ?: return@launch
                val candidate = com.assistant.gemini.memory.MemoryExtractor.parseExtractedOutput(raw)
                    ?: return@launch
                repo.upsertFact(
                    category = candidate.category,
                    factText = candidate.factText,
                    sourceContext = userUtterance.take(180),
                    confidence = 0.9f
                )
            }.onFailure { err ->
                AppLogger.warn("Memory", "Background fact extraction skipped: ${err.message}")
            }
        }
    }

    private fun resolveConfirmationOptions(call: AiToolCall): ConfirmationOptions {
        val targetPkg: String? = when (call.name) {
            AssistantTools.TOOL_OPEN_APP,
            AssistantTools.TOOL_RUN_CUSTOM_APP_ACTION -> {
                val appName = call.args["app_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                installedAppsRepository.resolvePackageForQuery(appName)?.first
            }

            AssistantTools.TOOL_SCREEN_ACTION -> {
                AssistantAccessibilityService.currentPackage.value.ifBlank { null }
            }

            else -> null
        }

        return ConfirmationOptions(
            telegramAutoRun = preferences.telegramAutoRunWithoutConfirmation,
            porterAutoRun = preferences.porterAutoRunWithoutConfirmation,
            taskerAutoRun = preferences.taskerAutoRunWithoutConfirmation,
            osmandAutoRun = preferences.osmandAutoRunWithoutConfirmation,
            targetAppAutoRun = preferences.isAutoRunAllowedForPackage(targetPkg)
        )
    }

    private suspend fun processWithAi(userText: String): TurnOutcome {
        _isBusy.value = true
        val executedTools = mutableListOf<String>()
        val historyCheckpoint = conversationHistory.size
        try {
            conversationHistory.add(AiTurn.User(userText))
            trimHistorySafely()

            val reply = aiClient.generate(
                systemInstruction = buildSystemPrompt(),
                history = conversationHistory.toList()
            )

            if (reply is AiReply.Error) {
                // Roll back the failed User turn so consecutive User turns never pile up
                while (conversationHistory.size > historyCheckpoint && conversationHistory.lastOrNull() is AiTurn.User) {
                    conversationHistory.removeAt(conversationHistory.lastIndex)
                }
            }

            return handleAiReply(
                reply = reply,
                originalUtterance = userText,
                remainingHops = MAX_TOOL_HOPS,
                executedTools = executedTools
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            val msg = "Unexpected assistant error: ${e.message ?: e.javaClass.simpleName}"
            AppLogger.error("Orchestrator", msg, e)
            appendEntry(ChatEntry(role = ChatRole.ERROR, text = msg))
            speakIfEnabled(msg)
            return TurnOutcome(TurnFollowUpMode.NONE)
        } finally {
            _isBusy.value = false
        }
    }

    private suspend fun handleAiReply(
        reply: AiReply,
        originalUtterance: String,
        remainingHops: Int,
        executedTools: MutableList<String>
    ): TurnOutcome {
        return when (reply) {
            is AiReply.Error -> {
                AppLogger.error("AI", reply.message)
                appendEntry(ChatEntry(role = ChatRole.ERROR, text = reply.message))
                speakIfEnabled(reply.message)
                TurnOutcome(TurnFollowUpMode.NONE)
            }

            is AiReply.Text -> {
                conversationHistory.add(AiTurn.AssistantText(reply.text, reply.thoughtSignature))
                appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = reply.text))
                speakIfEnabled(reply.text)
                if (AssistantTools.TOOL_SAVE_MEMORY !in executedTools) {
                    scheduleBackgroundMemoryExtraction(originalUtterance, reply.text)
                }
                ConversationFlowPolicy.shouldReopenForFollowUp(
                    conversationModeEnabled = preferences.conversationModeEnabled,
                    timeoutSec = preferences.conversationFollowUpTimeoutSec,
                    userTranscript = originalUtterance,
                    executedToolNames = executedTools,
                    hadError = false,
                    allowBackgroundOverlayFollowUp = preferences.backgroundVoiceNoFocusSteal
                )
            }

            is AiReply.ToolCalls -> {
                handleToolCalls(
                    calls = reply.calls,
                    spokenText = reply.spokenText,
                    originalUtterance = originalUtterance,
                    remainingHops = remainingHops,
                    executedTools = executedTools
                )
            }
        }
    }

    private suspend fun handleToolCalls(
        calls: List<AiToolCall>,
        spokenText: String?,
        originalUtterance: String,
        remainingHops: Int,
        executedTools: MutableList<String>,
        allowDisambiguation: Boolean = true
    ): TurnOutcome {
        // 0. Enforce navigation app / messaging service disambiguation BEFORE confirmation or execution!
        if (allowDisambiguation && preferences.askDisambiguationEnabled) {
            val recentUserText = conversationHistory
                .filterIsInstance<AiTurn.User>()
                .takeLast(2)
                .joinToString(" ") { it.text }
                .ifBlank { originalUtterance }
            val installedNavs = multiAppRouter?.detectInstalledNavApps() ?: listOf("OsmAnd+", "Google Maps")
            val installedMsgServices = multiAppRouter?.detectInstalledMessagingServices() ?: listOf("Telegram", "SMS")

            val firstDisambig = calls.firstNotNullOfOrNull { call ->
                DisambiguationPolicy.checkNeedsDisambiguation(
                    enabled = true,
                    toolCall = call,
                    recentUserContext = recentUserText,
                    installedNavApps = installedNavs,
                    installedMessagingServices = installedMsgServices
                )
            }
            if (firstDisambig != null) {
                _pendingDisambiguation.value = firstDisambig
                conversationHistory.add(AiTurn.AssistantText(firstDisambig.prompt))
                appendEntry(
                    ChatEntry(
                        role = ChatRole.ASSISTANT,
                        text = firstDisambig.prompt,
                        badge = "Choose App"
                    )
                )
                speakIfEnabled(firstDisambig.prompt)
                return TurnOutcome(
                    followUpMode = TurnFollowUpMode.CONVERSATION_FOLLOW_UP,
                    timeoutSec = resolveQuickReplyTimeout()
                )
            }
        }

        // 1. Check if any call in this batch needs confirmation BEFORE committing AssistantToolCalls
        val firstNeedingConfirm = calls.firstOrNull { call ->
            ConfirmationPolicy.requiresConfirmation(
                toolCall = call,
                originalUtterance = originalUtterance,
                options = resolveConfirmationOptions(call)
            )
        }

        if (firstNeedingConfirm != null) {
            // Only record the single pending call so when confirmed, 1 call == 1 response cleanly
            conversationHistory.add(AiTurn.AssistantToolCalls(listOf(firstNeedingConfirm), spokenText))
            val pending = ConfirmationPolicy.buildPendingAction(firstNeedingConfirm)
            _pendingAction.value = pending
            appendEntry(
                ChatEntry(
                    role = ChatRole.ASSISTANT,
                    text = pending.confirmationPrompt,
                    badge = "Confirm?"
                )
            )
            speakIfEnabled(pending.confirmationPrompt)
            return if (preferences.autoListenForConfirmation) {
                TurnOutcome(TurnFollowUpMode.AWAIT_CONFIRMATION)
            } else {
                TurnOutcome(TurnFollowUpMode.NONE)
            }
        }

        // All calls execute immediately: record AssistantToolCalls followed by ALL matching ToolResults
        conversationHistory.add(AiTurn.AssistantToolCalls(calls, spokenText))

        var needsFollowUp = false
        var hadToolError = false
        var lastSpokenSummary: String? = null

        for (call in calls) {
            executedTools += call.name
            val result = toolExecutor.execute(call)
            if (!result.success) {
                hadToolError = true
                AppLogger.warn("Tool:${call.name}", result.spokenSummary)
            } else {
                AppLogger.info("Tool:${call.name}", result.spokenSummary)
            }
            conversationHistory.add(AiTurn.ToolResult(call.id, call.name, result.payload))
            appendEntry(
                ChatEntry(
                    role = if (result.success) ChatRole.TOOL else ChatRole.ERROR,
                    text = result.spokenSummary,
                    badge = call.name
                )
            )
            if (result.feedBackToGemini) {
                needsFollowUp = true
            } else {
                lastSpokenSummary = result.spokenSummary
            }
        }

        if (needsFollowUp && remainingHops > 0) {
            val followUp = aiClient.generate(
                systemInstruction = buildSystemPrompt(),
                history = conversationHistory.toList()
            )
            if (followUp is AiReply.Error && !lastSpokenSummary.isNullOrBlank()) {
                AppLogger.warn("AI", "Post-tool follow-up failed (${followUp.message}); using tool summary.")
                speakIfEnabled(lastSpokenSummary)
            } else {
                return handleAiReply(
                    reply = followUp,
                    originalUtterance = originalUtterance,
                    remainingHops = remainingHops - 1,
                    executedTools = executedTools
                )
            }
        } else if (!lastSpokenSummary.isNullOrBlank()) {
            speakIfEnabled(lastSpokenSummary)
        }

        return ConversationFlowPolicy.shouldReopenForFollowUp(
            conversationModeEnabled = preferences.conversationModeEnabled,
            timeoutSec = preferences.conversationFollowUpTimeoutSec,
            userTranscript = originalUtterance,
            executedToolNames = executedTools,
            hadError = hadToolError,
            allowBackgroundOverlayFollowUp = preferences.backgroundVoiceNoFocusSteal
        )
    }

    private suspend fun executePendingActionInternal(pending: PendingAction) {
        _pendingAction.value = null
        _isBusy.value = true
        try {
            val result = toolExecutor.execute(pending.toolCall)
            if (!result.success) {
                AppLogger.warn("Tool:${pending.toolCall.name}", result.spokenSummary)
            } else {
                AppLogger.info("Tool:${pending.toolCall.name}", result.spokenSummary)
            }

            // Only append ToolResult if the preceding turn is actually its AssistantToolCalls
            if (conversationHistory.lastOrNull() is AiTurn.AssistantToolCalls) {
                conversationHistory.add(
                    AiTurn.ToolResult(pending.toolCall.id, pending.toolCall.name, result.payload)
                )
            }

            appendEntry(
                ChatEntry(
                    role = if (result.success) ChatRole.TOOL else ChatRole.ERROR,
                    text = result.spokenSummary,
                    badge = pending.toolCall.name
                )
            )

            if (result.feedBackToGemini && conversationHistory.lastOrNull() is AiTurn.ToolResult) {
                val followUp = aiClient.generate(
                    systemInstruction = buildSystemPrompt(),
                    history = conversationHistory.toList()
                )
                handleAiReply(
                    reply = followUp,
                    originalUtterance = "",
                    remainingHops = 1,
                    executedTools = mutableListOf(pending.toolCall.name)
                )
            } else {
                speakIfEnabled(result.spokenSummary)
            }
        } finally {
            _isBusy.value = false
        }
    }

    /**
     * Removes any trailing unmatched AssistantToolCalls turn (and its preceding User turn if
     * cancelled) so Gemini never receives a broken functionCall/functionResponse sequence.
     */
    private fun dropDanglingPendingToolCall() {
        while (conversationHistory.lastOrNull() is AiTurn.AssistantToolCalls) {
            conversationHistory.removeAt(conversationHistory.lastIndex)
        }
    }

    private suspend fun speakIfEnabled(text: String) {
        val shouldSpeak = currentTurnSpeakOverride ?: preferences.speakResponses
        if (shouldSpeak) {
            ttsManager.speakAndAwait(text)
        }
    }

    private fun appendEntry(entry: ChatEntry) {
        _entries.value = _entries.value + entry
    }

    /**
     * Trims history ONLY at safe AiTurn.User boundaries so we never split a
     * User -> AssistantToolCalls -> ToolResult sequence.
     */
    private fun trimHistorySafely() {
        if (conversationHistory.size <= 24) return
        val dropTarget = conversationHistory.size - 20
        var safeStart = dropTarget
        while (safeStart < conversationHistory.size && conversationHistory[safeStart] !is AiTurn.User) {
            safeStart++
        }
        if (safeStart in 1 until conversationHistory.size) {
            conversationHistory.subList(0, safeStart).clear()
        }
    }

    companion object {
        private const val MAX_TOOL_HOPS = 4
    }
}
