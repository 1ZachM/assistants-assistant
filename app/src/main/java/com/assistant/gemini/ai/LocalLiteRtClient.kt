package com.assistant.gemini.ai

import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

data class LocalEngineUiState(
    val isLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val loadedModelName: String = "",
    val activeBackendLabel: String = "",
    val statusMessage: String = "Not loaded yet (loads automatically on first offline command)."
)

/**
 * Runs downloaded or imported `.litertlm` open-weight models locally on any Android phone
 * using Google AI Edge LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android`).
 *
 * Follows LiteRT-LM's single-owner thread mandate: all Engine initialization, conversation
 * calls, and closing happen serially on a dedicated single-thread dispatcher.
 */
class LocalLiteRtClient(
    private val preferences: AppPreferences,
    private val modelManager: OfflineModelManager,
    private val actionTools: AssistantActionTools? = null
) {
    private val engineDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LiteRtLmEngineThread").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private var engine: Engine? = null
    private var loadedModelPath: String? = null
    private var loadedBackendPref: OfflineBackendMode? = null

    private val _uiState = MutableStateFlow(LocalEngineUiState())
    val uiState: StateFlow<LocalEngineUiState> = _uiState.asStateFlow()

    suspend fun warmupSelectedModel(): Result<String> = withContext(engineDispatcher) {
        val file = modelManager.getSelectedModelFile()
            ?: return@withContext Result.failure(
                IllegalStateException("No offline model is downloaded yet. Download one in Settings → AI Provider.")
            )
        val backendPref = OfflineBackendMode.fromPref(preferences.offlineBackendPreference)
        runCatching {
            ensureEngineLoadedLocked(file, backendPref)
            _uiState.value.statusMessage
        }
    }

    suspend fun unloadModel() = withContext(engineDispatcher) {
        closeEngineLocked()
        _uiState.value = LocalEngineUiState(
            isLoaded = false,
            isLoading = false,
            statusMessage = "Offline model unloaded from memory."
        )
    }

    /**
     * Lightweight raw text generation (no tool schemas) used for background memory extraction.
     */
    suspend fun generateRawText(
        systemPrompt: String,
        userPrompt: String
    ): String? = withContext(engineDispatcher) {
        val activeEngine = engine ?: return@withContext null
        runCatching {
            val config = ConversationConfig(
                systemInstruction = Contents.of(systemPrompt),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.1),
                thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)
            )
            activeEngine.createConversation(config).use { conversation ->
                conversation.sendMessage(userPrompt).toString()
            }
        }.getOrNull()
    }

    suspend fun generate(
        systemInstruction: String,
        history: List<AiTurn>
    ): AiReply = withContext(engineDispatcher) {
        val modelFile = modelManager.getSelectedModelFile()
            ?: return@withContext AiReply.Error(
                "No offline model downloaded yet. Open Settings → AI Provider → Offline Model to download Gemma 4 E4B/E2B or Qwen3 (or import a .litertlm file)."
            )

        val backendPref = OfflineBackendMode.fromPref(preferences.offlineBackendPreference)
        val activeEngine = try {
            ensureEngineLoadedLocked(modelFile, backendPref)
        } catch (e: Exception) {
            val msg = "Failed to load offline model (${modelFile.name}): ${e.message ?: e.javaClass.simpleName}"
            AppLogger.error("LiteRT-LM", msg, e)
            return@withContext AiReply.Error(msg)
        }

        val latestUserText = OnDeviceToolProtocol.extractLatestUserText(history)
        val afterToolResult = history.lastOrNull() is AiTurn.ToolResult
        val effectiveUserIntent = if (afterToolResult) "" else latestUserText

        val compactSystem = OnDeviceToolProtocol.buildCompactSystemPrompt(
            baseSystemInstruction = systemInstruction,
            latestUserText = effectiveUserIntent
        )
        val userPrompt = OnDeviceToolProtocol.buildConversationUserMessage(history)
        if (userPrompt.isBlank()) {
            return@withContext AiReply.Error("No input message to send to offline model.")
        }

        // Only pass native LiteRT-LM ToolSet when a Gemma 4 model is active AND the user explicitly
        // asked for a memory action (keeps OsmAnd/Telegram under our ConfirmationPolicy guardrails!)
        val isGemma4 = modelFile.name.contains("gemma-4", ignoreCase = true)
        val nativeTools = if (isGemma4 && actionTools != null &&
            OnDeviceToolProtocol.detectCandidateTools(effectiveUserIntent).any {
                it == com.assistant.gemini.gemini.AssistantTools.TOOL_SAVE_MEMORY ||
                    it == com.assistant.gemini.gemini.AssistantTools.TOOL_LOOKUP_MEMORY
            }
        ) {
            listOf(com.google.ai.edge.litertlm.tool(actionTools))
        } else {
            emptyList()
        }

        return@withContext try {
            val config = ConversationConfig(
                systemInstruction = Contents.of(compactSystem),
                tools = nativeTools,
                samplerConfig = SamplerConfig(
                    topK = 20,
                    topP = 0.95,
                    temperature = 0.4
                ),
                thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)
            )
            val replyText = activeEngine.createConversation(config).use { conversation ->
                val message = conversation.sendMessage(userPrompt)
                message.toString()
            }
            OnDeviceToolProtocol.parseModelOutput(replyText, effectiveUserIntent)
        } catch (e: Exception) {
            val raw = e.message ?: e.javaClass.simpleName
            // If GPU failed at first inference (e.g. missing OpenCL on some phones), auto-fallback to CPU once!
            if (backendPref == OfflineBackendMode.AUTO &&
                _uiState.value.activeBackendLabel == "GPU" &&
                (raw.contains("OpenCL", ignoreCase = true) || raw.contains("GPU", ignoreCase = true))
            ) {
                AppLogger.warn("LiteRT-LM", "GPU inference failed ($raw); falling back to CPU backend.")
                closeEngineLocked()
                return@withContext runWithCpuFallbackLocked(modelFile, compactSystem, userPrompt, effectiveUserIntent)
            }
            val msg = "Offline model inference error: $raw"
            AppLogger.error("LiteRT-LM", msg, e)
            AiReply.Error(msg)
        }
    }

    private fun runWithCpuFallbackLocked(
        modelFile: File,
        compactSystem: String,
        userPrompt: String,
        effectiveUserIntent: String
    ): AiReply {
        return try {
            val cpuEngine = initializeEngineWithBackendLocked(modelFile, Backend.CPU(), "cpu", "CPU")
            val config = ConversationConfig(
                systemInstruction = Contents.of(compactSystem),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.95, temperature = 0.4),
                thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0)
            )
            val replyText = cpuEngine.createConversation(config).use { conversation ->
                conversation.sendMessage(userPrompt).toString()
            }
            OnDeviceToolProtocol.parseModelOutput(replyText, effectiveUserIntent)
        } catch (e: Exception) {
            val msg = "Offline CPU fallback error: ${e.message ?: e.javaClass.simpleName}"
            AppLogger.error("LiteRT-LM", msg, e)
            AiReply.Error(msg)
        }
    }

    private fun ensureEngineLoadedLocked(
        modelFile: File,
        backendPref: OfflineBackendMode
    ): Engine {
        val existing = engine
        if (existing != null &&
            loadedModelPath == modelFile.absolutePath &&
            loadedBackendPref == backendPref
        ) {
            return existing
        }

        closeEngineLocked()

        val displayName = modelManager.getSelectedModelDisplayName()
        _uiState.value = LocalEngineUiState(
            isLoaded = false,
            isLoading = true,
            loadedModelName = displayName,
            statusMessage = "Loading $displayName into memory..."
        )

        val initialized = when (backendPref) {
            OfflineBackendMode.CPU -> initializeEngineWithBackendLocked(modelFile, Backend.CPU(), "cpu", "CPU")
            OfflineBackendMode.GPU -> initializeEngineWithBackendLocked(modelFile, Backend.GPU(), "gpu", "GPU")
            OfflineBackendMode.AUTO -> {
                try {
                    initializeEngineWithBackendLocked(modelFile, Backend.GPU(), "gpu", "GPU")
                } catch (gpuErr: Exception) {
                    AppLogger.warn(
                        "LiteRT-LM",
                        "GPU backend unavailable (${gpuErr.message}); falling back to CPU."
                    )
                    initializeEngineWithBackendLocked(modelFile, Backend.CPU(), "cpu", "CPU")
                }
            }
        }
        loadedBackendPref = backendPref
        return initialized
    }

    private fun initializeEngineWithBackendLocked(
        modelFile: File,
        backend: Backend,
        cacheTag: String,
        backendLabel: String
    ): Engine {
        val cacheDir = modelManager.cacheDirFor(modelFile, cacheTag)
        val config = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = backend,
            cacheDir = cacheDir.absolutePath
        )
        val candidate = Engine(config)
        // Store engine ONLY after initialize() returns without throwing (close() on failed init throws!)
        candidate.initialize()
        engine = candidate
        loadedModelPath = modelFile.absolutePath
        val displayName = modelManager.getSelectedModelDisplayName()
        val msg = "Ready: $displayName ($backendLabel)"
        _uiState.value = LocalEngineUiState(
            isLoaded = true,
            isLoading = false,
            loadedModelName = displayName,
            activeBackendLabel = backendLabel,
            statusMessage = msg
        )
        AppLogger.info("LiteRT-LM", "Initialized $displayName on $backendLabel backend.")
        return candidate
    }

    private fun closeEngineLocked() {
        val current = engine
        engine = null
        loadedModelPath = null
        loadedBackendPref = null
        if (current != null) {
            runCatching { current.close() }
        }
    }

    fun shutdown() {
        engineDispatcher.executor.execute {
            closeEngineLocked()
        }
    }
}
