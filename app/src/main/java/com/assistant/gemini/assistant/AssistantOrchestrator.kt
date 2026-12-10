package com.assistant.gemini.assistant

import com.assistant.gemini.ai.AiReply
import com.assistant.gemini.ai.AiRouterClient
import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.ai.AiTurn
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gemini.AssistantTools
import com.assistant.gemini.porter.PorterController
import com.assistant.gemini.tasker.TaskerController
import com.assistant.gemini.voice.TtsManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private val porterController: PorterController
) {
    private val conversationHistory = mutableListOf<AiTurn>()

    private val _entries = MutableStateFlow<List<ChatEntry>>(
        listOf(
            ChatEntry(
                role = ChatRole.ASSISTANT,
                text = "Ready. Tap the mic, use your trigger button, or say your wake phrase (e.g. \"okay Friday\"). Try Telegram, OsmAnd, Tasker tasks, or Porter controls."
            )
        )
    )
    val entries: StateFlow<List<ChatEntry>> = _entries.asStateFlow()

    private val _pendingAction = MutableStateFlow<PendingAction?>(null)
    val pendingAction: StateFlow<PendingAction?> = _pendingAction.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    /**
     * Processes a user voice transcript (or typed command).
     * Returns true if the caller should immediately reopen the microphone (e.g., awaiting Yes/No confirmation).
     */
    suspend fun handleUserInput(transcript: String): Boolean {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return false

        appendEntry(ChatEntry(role = ChatRole.USER, text = cleaned))

        // 1. Check if we are currently waiting for Yes/No confirmation
        val pending = _pendingAction.value
        if (pending != null) {
            return when (ConfirmationPolicy.parseConfirmationResponse(cleaned)) {
                ConfirmationDecision.APPROVE -> {
                    executePendingActionInternal(pending)
                    false
                }

                ConfirmationDecision.CANCEL -> {
                    _pendingAction.value = null
                    val msg = "Okay, cancelled."
                    appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = msg))
                    speakIfEnabled(msg)
                    false
                }

                ConfirmationDecision.OTHER -> {
                    _pendingAction.value = null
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

        // 2. Send to active AI provider (Gemini or OpenRouter)
        return processWithAi(cleaned)
    }

    suspend fun confirmPendingAction() {
        val pending = _pendingAction.value ?: return
        executePendingActionInternal(pending)
    }

    suspend fun cancelPendingAction() {
        if (_pendingAction.value == null) return
        _pendingAction.value = null
        val msg = "Cancelled."
        appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = msg))
        speakIfEnabled(msg)
    }

    fun clearHistory() {
        conversationHistory.clear()
        _pendingAction.value = null
        _entries.value = listOf(
            ChatEntry(
                role = ChatRole.ASSISTANT,
                text = "Conversation cleared. Ready for your next command."
            )
        )
    }

    private fun buildSystemPrompt(): String = AssistantTools.systemPrompt(
        defaultOsmAndProfile = preferences.osmandDefaultProfile,
        enabledApps = preferences.getEnabledAppConfigs(),
        taskerAvailable = preferences.taskerEnabled && taskerController.isInstalled(),
        porterAvailable = preferences.porterEnabled && porterController.uiState.value.isReady
    )

    private suspend fun processWithAi(userText: String): Boolean {
        _isBusy.value = true
        try {
            conversationHistory.add(AiTurn.User(userText))
            trimHistoryIfNeeded()

            val reply = aiClient.generate(
                systemInstruction = buildSystemPrompt(),
                history = conversationHistory.toList()
            )

            return handleAiReply(reply, originalUtterance = userText, remainingHops = MAX_TOOL_HOPS)
        } finally {
            _isBusy.value = false
        }
    }

    private suspend fun handleAiReply(
        reply: AiReply,
        originalUtterance: String,
        remainingHops: Int
    ): Boolean {
        return when (reply) {
            is AiReply.Error -> {
                appendEntry(ChatEntry(role = ChatRole.ERROR, text = reply.message))
                speakIfEnabled(reply.message)
                false
            }

            is AiReply.Text -> {
                conversationHistory.add(AiTurn.AssistantText(reply.text, reply.thoughtSignature))
                appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = reply.text))
                speakIfEnabled(reply.text)
                false
            }

            is AiReply.ToolCalls -> {
                conversationHistory.add(AiTurn.AssistantToolCalls(reply.calls, reply.spokenText))
                handleToolCalls(
                    calls = reply.calls,
                    originalUtterance = originalUtterance,
                    remainingHops = remainingHops
                )
            }
        }
    }

    private suspend fun handleToolCalls(
        calls: List<AiToolCall>,
        originalUtterance: String,
        remainingHops: Int
    ): Boolean {
        var needsFollowUp = false
        var lastSpokenSummary: String? = null

        for (call in calls) {
            val requiresConfirm = ConfirmationPolicy.requiresConfirmation(
                toolCall = call,
                originalUtterance = originalUtterance,
                porterRequireConfirmation = preferences.porterRequireConfirmation
            )
            if (requiresConfirm) {
                val pending = ConfirmationPolicy.buildPendingAction(call)
                _pendingAction.value = pending
                appendEntry(
                    ChatEntry(
                        role = ChatRole.ASSISTANT,
                        text = pending.confirmationPrompt,
                        badge = "Confirm?"
                    )
                )
                speakIfEnabled(pending.confirmationPrompt)
                return preferences.autoListenForConfirmation
            } else {
                val result = toolExecutor.execute(call)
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
        }

        if (needsFollowUp && remainingHops > 0) {
            val followUp = aiClient.generate(
                systemInstruction = buildSystemPrompt(),
                history = conversationHistory.toList()
            )
            return handleAiReply(
                reply = followUp,
                originalUtterance = originalUtterance,
                remainingHops = remainingHops - 1
            )
        } else if (!lastSpokenSummary.isNullOrBlank()) {
            speakIfEnabled(lastSpokenSummary)
        }

        return false
    }

    private suspend fun executePendingActionInternal(pending: PendingAction) {
        _pendingAction.value = null
        _isBusy.value = true
        try {
            val result = toolExecutor.execute(pending.toolCall)
            conversationHistory.add(
                AiTurn.ToolResult(pending.toolCall.id, pending.toolCall.name, result.payload)
            )
            appendEntry(
                ChatEntry(
                    role = if (result.success) ChatRole.TOOL else ChatRole.ERROR,
                    text = result.spokenSummary,
                    badge = pending.toolCall.name
                )
            )
            if (result.feedBackToGemini) {
                val followUp = aiClient.generate(
                    systemInstruction = buildSystemPrompt(),
                    history = conversationHistory.toList()
                )
                handleAiReply(followUp, originalUtterance = "", remainingHops = 1)
            } else {
                speakIfEnabled(result.spokenSummary)
            }
        } finally {
            _isBusy.value = false
        }
    }

    private suspend fun speakIfEnabled(text: String) {
        if (preferences.speakResponses) {
            ttsManager.speakAndAwait(text)
        }
    }

    private fun appendEntry(entry: ChatEntry) {
        _entries.value = _entries.value + entry
    }

    private fun trimHistoryIfNeeded() {
        while (conversationHistory.size > 24) {
            conversationHistory.removeAt(0)
        }
    }

    companion object {
        private const val MAX_TOOL_HOPS = 4
    }
}
