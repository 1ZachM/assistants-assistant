package com.assistant.gemini.assistant

import com.assistant.gemini.ai.AiReply
import com.assistant.gemini.ai.AiRouterClient
import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.ai.AiTurn
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gemini.AssistantTools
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
    private val ttsManager: TtsManager
) {
    private val conversationHistory = mutableListOf<AiTurn>()

    private val _entries = MutableStateFlow<List<ChatEntry>>(
        listOf(
            ChatEntry(
                role = ChatRole.ASSISTANT,
                text = "Ready. Tap the mic and try: \"Text Mander with Telegram: Heading home. Do you need anything sweetheart?\" or \"Navigate to Central Park with OsmAnd\"."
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

    private suspend fun processWithAi(userText: String): Boolean {
        _isBusy.value = true
        try {
            conversationHistory.add(AiTurn.User(userText))
            trimHistoryIfNeeded()

            val reply = aiClient.generate(
                systemInstruction = AssistantTools.systemPrompt(preferences.osmandDefaultProfile),
                history = conversationHistory.toList()
            )

            return when (reply) {
                is AiReply.Error -> {
                    appendEntry(ChatEntry(role = ChatRole.ERROR, text = reply.message))
                    speakIfEnabled(reply.message)
                    false
                }

                is AiReply.Text -> {
                    conversationHistory.add(AiTurn.AssistantText(reply.text))
                    appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = reply.text))
                    speakIfEnabled(reply.text)
                    false
                }

                is AiReply.ToolCalls -> {
                    conversationHistory.add(AiTurn.AssistantToolCalls(reply.calls, reply.spokenText))
                    handleToolCalls(reply.calls, originalUtterance = userText)
                }
            }
        } finally {
            _isBusy.value = false
        }
    }

    private suspend fun handleToolCalls(
        calls: List<AiToolCall>,
        originalUtterance: String
    ): Boolean {
        var shouldListenForConfirmation = false

        for (call in calls) {
            if (ConfirmationPolicy.requiresConfirmation(call, originalUtterance)) {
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
                shouldListenForConfirmation = preferences.autoListenForConfirmation
                break
            } else {
                executeToolAndRecord(call)
            }
        }

        return shouldListenForConfirmation
    }

    private suspend fun executePendingActionInternal(pending: PendingAction) {
        _pendingAction.value = null
        _isBusy.value = true
        try {
            executeToolAndRecord(pending.toolCall)
        } finally {
            _isBusy.value = false
        }
    }

    private suspend fun executeToolAndRecord(call: AiToolCall) {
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
            val followUp = aiClient.generate(
                systemInstruction = AssistantTools.systemPrompt(preferences.osmandDefaultProfile),
                history = conversationHistory.toList()
            )
            when (followUp) {
                is AiReply.Text -> {
                    conversationHistory.add(AiTurn.AssistantText(followUp.text))
                    appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = followUp.text))
                    speakIfEnabled(followUp.text)
                }

                is AiReply.Error -> {
                    appendEntry(ChatEntry(role = ChatRole.ERROR, text = followUp.message))
                    speakIfEnabled(followUp.message)
                }

                is AiReply.ToolCalls -> {
                    conversationHistory.add(AiTurn.AssistantToolCalls(followUp.calls, followUp.spokenText))
                    followUp.spokenText?.let {
                        appendEntry(ChatEntry(role = ChatRole.ASSISTANT, text = it))
                        speakIfEnabled(it)
                    }
                }
            }
        } else {
            speakIfEnabled(result.spokenSummary)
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
}
