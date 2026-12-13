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
            minRamHint = "6 GB+ RAM · Light",
            description = "Compact Qwen3 0.6B LiteRT-LM build with CPU+GPU support."
        ),
        OfflineModelSpec(
            id = "qwen3_1_7b_int4",
            displayName = "Qwen3 1.7B Fast (INT4)",
            fileName = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            approxSizeLabel = "~932 MB",
            approxSizeBytes = 977_184_032L,
            minRamHint = "6 GB+ RAM · Very Fast",
            description = "Huge intelligence jump over 0.6B while staying under 1 GB (~35–40 tok/s on mobile GPU)."
        ),
        OfflineModelSpec(
            id = "qwen3_5_2b_int8",
            displayName = "Qwen3.5 2B (INT8)",
            fileName = "Qwen3.5-2B_int8.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-2B/resolve/main/Qwen3.5-2B_int8.litertlm",
            approxSizeLabel = "~1.97 GB",
            approxSizeBytes = 2_119_843_840L,
            minRamHint = "8 GB+ RAM · Crisp INT8",
            description = "Newer Qwen 3.5 2B INT8 model with high accuracy, low hallucination, and snappy replies."
        ),
        OfflineModelSpec(
            id = "qwen3_4b_instruct_2507",
            displayName = "Qwen3 4B Instruct (INT4)",
            fileName = "qwen3_4b_instruct_2507_mixed_int4.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-4B-Instruct-2507/resolve/main/qwen3_4b_instruct_2507_mixed_int4.litertlm",
            approxSizeLabel = "~2.48 GB",
            approxSizeBytes = 2_659_057_664L,
            minRamHint = "8–12 GB+ RAM · Strong Instruct",
            description = "Upgraded Qwen3 4B Instruct (2507) with strong multi-step reasoning and reliable command routing."
        ),
        OfflineModelSpec(
            id = "qwen3_5_4b_int4",
            displayName = "Qwen3.5 4B (INT4)",
            fileName = "Qwen3.5-4B_mixed_int4.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4.litertlm",
            approxSizeLabel = "~2.56 GB",
            approxSizeBytes = 2_754_166_784L,
            minRamHint = "12 GB+ RAM · Newest Qwen 3.5",
            description = "Latest Qwen 3.5 4B mixed-INT4 model — excellent offline speed and intelligence on Pixel 9 Pro XL."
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
