package com.assistant.gemini.ai

/**
 * Curated catalog of ungated, Apache-2.0 open-weight `.litertlm` models hosted by
 * Google's `litert-community` on Hugging Face. All models include generic CPU + GPU graphs
 * so they work on any modern arm64 Android phone (including Pixel, Samsung, OnePlus, etc.).
 */
data class OfflineModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val approxSizeLabel: String,
    val approxSizeBytes: Long,
    val minRamHint: String,
    val description: String,
    val isImported: Boolean = false
)

enum class OfflineBackendMode(val prefValue: String, val label: String) {
    AUTO("auto", "Auto (GPU → CPU)"),
    GPU("gpu", "GPU (OpenCL)"),
    CPU("cpu", "CPU (Universal)");

    companion object {
        fun fromPref(value: String?): OfflineBackendMode =
            entries.firstOrNull { it.prefValue == value } ?: AUTO
    }
}

object OfflineModelCatalog {
    val PRESETS: List<OfflineModelSpec> = listOf(
        OfflineModelSpec(
            id = "qwen3_0_6b_int4",
            displayName = "Qwen3 0.6B Fast (INT4)",
            fileName = "qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B-int4/resolve/main/qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm",
            approxSizeLabel = "~332 MB",
            approxSizeBytes = 348_000_000L,
            minRamHint = "4 GB+ RAM · Fastest",
            description = "Ultra-lightweight INT4 offline model. Quick download and fast responses on any Android phone."
        ),
        OfflineModelSpec(
            id = "qwen3_0_6b",
            displayName = "Qwen3 0.6B Standard",
            fileName = "Qwen3-0.6B.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            approxSizeLabel = "~614 MB",
            approxSizeBytes = 644_000_000L,
            minRamHint = "6 GB+ RAM · Balanced",
            description = "Full-featured Qwen3 0.6B LiteRT-LM build with larger context window and CPU+GPU support."
        ),
        OfflineModelSpec(
            id = "gemma_4_e2b_it",
            displayName = "Gemma 4 E2B Instruct",
            fileName = "gemma-4-E2B-it.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            approxSizeLabel = "~2.58 GB",
            approxSizeBytes = 2_588_147_712L,
            minRamHint = "8 GB+ RAM · High Quality",
            description = "Google's open-weight Gemma 4 E2B on-device model. Strong offline reasoning and tool commands on 8 GB+ phones."
        ),
        OfflineModelSpec(
            id = "gemma_4_e4b_it",
            displayName = "Gemma 4 E4B Instruct (Flagship)",
            fileName = "gemma-4-E4B-it.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
            approxSizeLabel = "~3.66 GB",
            approxSizeBytes = 3_659_530_240L,
            minRamHint = "12 GB+ RAM · Best Quality (Pixel 9 Pro XL)",
            description = "Google's flagship Gemma 4 E4B LiteRT-LM model. Best offline instruction following, native tool calling, and memory extraction."
        )
    )

    fun findPresetById(id: String): OfflineModelSpec? = PRESETS.firstOrNull { it.id == id }
}
