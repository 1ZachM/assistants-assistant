package com.assistant.gemini.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.ai.AiProvider
import com.assistant.gemini.data.AppPreferences
import kotlinx.coroutines.launch

/**
 * Shared provider configuration UI supporting ALL 11 AI providers:
 * Gemini, ChatGPT (OpenAI), Grok (xAI), Claude (Anthropic), OpenRouter, DeepSeek,
 * Perplexity, Mistral, Custom / Ollama, Gemini Nano (Device), and Offline Models (Gemma 4 / Qwen3).
 */
@Composable
fun AiProviderConfigBody(
    app: AssistantApp,
    provider: AiProvider,
    onConfigChanged: () -> Unit = {}
) {
    val context = LocalContext.current

    when (provider) {
        AiProvider.GEMINI -> {
            var key by remember { mutableStateOf(app.preferences.geminiApiKey) }
            var model by remember { mutableStateOf(app.preferences.geminiModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.geminiApiKey = it
                    onConfigChanged()
                },
                keyLabel = "Google AI Studio API Key",
                keyUrl = "https://aistudio.google.com/apikey",
                keyButtonLabel = "Get Gemini API Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.geminiModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.GEMINI_MODELS,
                modelLabel = "Custom Gemini Model ID",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.OPENAI -> {
            var key by remember { mutableStateOf(app.preferences.openAiApiKey) }
            var model by remember { mutableStateOf(app.preferences.openAiModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.openAiApiKey = it
                    onConfigChanged()
                },
                keyLabel = "OpenAI API Key (sk-...)",
                keyUrl = "https://platform.openai.com/api-keys",
                keyButtonLabel = "Get OpenAI / ChatGPT Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.openAiModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.OPENAI_MODELS,
                modelLabel = "Custom OpenAI / ChatGPT Model ID",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.XAI -> {
            var key by remember { mutableStateOf(app.preferences.xaiApiKey) }
            var model by remember { mutableStateOf(app.preferences.xaiModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.xaiApiKey = it
                    onConfigChanged()
                },
                keyLabel = "xAI Grok API Key (xai-...)",
                keyUrl = "https://console.x.ai/",
                keyButtonLabel = "Get Grok (xAI) API Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.xaiModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.XAI_MODELS,
                modelLabel = "Custom Grok Model ID",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.ANTHROPIC -> {
            var key by remember { mutableStateOf(app.preferences.anthropicApiKey) }
            var model by remember { mutableStateOf(app.preferences.anthropicModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.anthropicApiKey = it
                    onConfigChanged()
                },
                keyLabel = "Anthropic Claude API Key (sk-ant-...)",
                keyUrl = "https://console.anthropic.com/settings/keys",
                keyButtonLabel = "Get Claude API Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.anthropicModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.ANTHROPIC_MODELS,
                modelLabel = "Custom Claude Model ID",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.OPENROUTER -> {
            var key by remember { mutableStateOf(app.preferences.openRouterApiKey) }
            var model by remember { mutableStateOf(app.preferences.openRouterModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.openRouterApiKey = it
                    onConfigChanged()
                },
                keyLabel = "OpenRouter API Key (sk-or-...)",
                keyUrl = "https://openrouter.ai/keys",
                keyButtonLabel = "Get OpenRouter API Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.openRouterModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.OPENROUTER_PRESET_MODELS,
                modelLabel = "Custom OpenRouter Model Slug",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.DEEPSEEK -> {
            var key by remember { mutableStateOf(app.preferences.deepSeekApiKey) }
            var model by remember { mutableStateOf(app.preferences.deepSeekModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.deepSeekApiKey = it
                    onConfigChanged()
                },
                keyLabel = "DeepSeek API Key (sk-...)",
                keyUrl = "https://platform.deepseek.com/api_keys",
                keyButtonLabel = "Get DeepSeek API Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.deepSeekModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.DEEPSEEK_MODELS,
                modelLabel = "Custom DeepSeek Model ID",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.PERPLEXITY -> {
            var key by remember { mutableStateOf(app.preferences.perplexityApiKey) }
            var model by remember { mutableStateOf(app.preferences.perplexityModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.perplexityApiKey = it
                    onConfigChanged()
                },
                keyLabel = "Perplexity API Key (pplx-...)",
                keyUrl = "https://www.perplexity.ai/settings/api",
                keyButtonLabel = "Get Perplexity API Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.perplexityModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.PERPLEXITY_MODELS,
                modelLabel = "Custom Perplexity Model ID",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.MISTRAL -> {
            var key by remember { mutableStateOf(app.preferences.mistralApiKey) }
            var model by remember { mutableStateOf(app.preferences.mistralModel) }
            StandardCloudProviderFields(
                apiKey = key,
                onApiKeyChange = {
                    key = it
                    app.preferences.mistralApiKey = it
                    onConfigChanged()
                },
                keyLabel = "Mistral AI API Key",
                keyUrl = "https://console.mistral.ai/api-keys/",
                keyButtonLabel = "Get Mistral API Key",
                model = model,
                onModelChange = {
                    model = it
                    app.preferences.mistralModel = it
                    onConfigChanged()
                },
                presets = AppPreferences.MISTRAL_MODELS,
                modelLabel = "Custom Mistral Model ID",
                onOpenUrl = { openUrl(context, it) }
            )
        }

        AiProvider.CUSTOM_OPENAI -> {
            var baseUrl by remember { mutableStateOf(app.preferences.customOpenAiBaseUrl) }
            var key by remember { mutableStateOf(app.preferences.customOpenAiApiKey) }
            var model by remember { mutableStateOf(app.preferences.customOpenAiModel) }
            var detectStatus by remember { mutableStateOf<String?>(null) }
            var isDetecting by remember { mutableStateOf(false) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quick Local Server Presets (PocketPal AI, Ollama, LM Studio)", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = baseUrl.contains("127.0.0.1:8080"),
                        onClick = {
                            baseUrl = "http://127.0.0.1:8080/v1"
                            model = "pocketpal"
                            app.preferences.customOpenAiBaseUrl = baseUrl
                            app.preferences.customOpenAiModel = model
                            onConfigChanged()
                            detectStatus = "Preset set for PocketPal AI! Enable Local API Server in PocketPal AI, load any GGUF model, then tap Auto-Detect Model."
                        },
                        label = { Text("PocketPal AI (Local)") }
                    )
                    FilterChip(
                        selected = baseUrl.contains(":11434"),
                        onClick = {
                            baseUrl = "http://127.0.0.1:11434/v1"
                            app.preferences.customOpenAiBaseUrl = baseUrl
                            onConfigChanged()
                            detectStatus = "Preset set for local Ollama (port 11434)."
                        },
                        label = { Text("Ollama (Local)") }
                    )
                    FilterChip(
                        selected = baseUrl.contains(":1234"),
                        onClick = {
                            baseUrl = "http://192.168.1.50:1234/v1"
                            app.preferences.customOpenAiBaseUrl = baseUrl
                            onConfigChanged()
                            detectStatus = "Preset set for LM Studio (update IP to your PC's LAN IP)."
                        },
                        label = { Text("LM Studio (LAN)") }
                    )
                }

                Text(
                    text = "Tip for PocketPal AI: Turn on Local API Server in PocketPal AI (free in PocketPal GitHub APK v1.23+ or PocketPal Plus). Assistant's Assistant automatically handles PocketPal's no-tools API format so your phone tools still work with any GGUF model!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = {
                        baseUrl = it
                        app.preferences.customOpenAiBaseUrl = it
                        onConfigChanged()
                    },
                    label = { Text("Base URL (PocketPal AI, Ollama, LM Studio, vLLM)") },
                    placeholder = { Text("http://127.0.0.1:8080/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SecretTextField(
                    value = key,
                    onValueChange = {
                        key = it
                        app.preferences.customOpenAiApiKey = it
                        onConfigChanged()
                    },
                    label = "Optional Bearer API Key (blank if server has no key)",
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = {
                        model = it
                        app.preferences.customOpenAiModel = it
                        onConfigChanged()
                    },
                    label = { Text("Model Name (auto-detected or e.g. llama3.2, qwen3)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    enabled = !isDetecting && baseUrl.isNotBlank(),
                    onClick = {
                        scope.launch {
                            isDetecting = true
                            detectStatus = "Checking $baseUrl/models..."
                            val res = app.openRouterClient.fetchAvailableModels(baseUrl, key)
                            res.onSuccess { ids ->
                                if (ids.isNotEmpty()) {
                                    model = ids.first()
                                    app.preferences.customOpenAiModel = model
                                    onConfigChanged()
                                    detectStatus = "Connected ✓ Detected model: ${ids.first()}" +
                                        if (ids.size > 1) " (+${ids.size - 1} more)" else ""
                                } else {
                                    detectStatus = "Server reachable ✓, but no model is currently loaded. Load a model in PocketPal / Ollama first."
                                }
                            }.onFailure { err ->
                                detectStatus = "Could not connect: ${err.message}"
                            }
                            isDetecting = false
                        }
                    }
                ) {
                    Text(if (isDetecting) "Checking..." else "Auto-Detect Loaded Model")
                }

                if (!detectStatus.isNullOrBlank()) {
                    Text(
                        text = detectStatus!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        AiProvider.GEMINI_NANO -> {
            GeminiNanoSettingsSection(app = app)
        }

        AiProvider.LOCAL_OFFLINE -> {
            OfflineModelSettingsSection(app = app)
        }
    }
}

@Composable
private fun StandardCloudProviderFields(
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    keyLabel: String,
    keyUrl: String,
    keyButtonLabel: String,
    model: String,
    onModelChange: (String) -> Unit,
    presets: List<String>,
    modelLabel: String,
    onOpenUrl: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SecretTextField(
            value = apiKey,
            onValueChange = onApiKeyChange,
            label = keyLabel,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(onClick = { onOpenUrl(keyUrl) }) {
            Text(keyButtonLabel)
        }
        Text("Model Presets", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { preset ->
                FilterChip(
                    selected = model == preset,
                    onClick = { onModelChange(preset) },
                    label = { Text(preset) }
                )
            }
        }
        OutlinedTextField(
            value = model,
            onValueChange = onModelChange,
            label = { Text(modelLabel) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
