package com.assistant.gemini.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineModelManagerTest {

    @Test
    fun parsesStandardAndStarContentRangeHeaders() {
        assertEquals(500L, OfflineModelManager.parseContentRangeTotalBytes("bytes 100-199/500"))
        assertEquals(3659530240L, OfflineModelManager.parseContentRangeTotalBytes("bytes 1048576-3659530239/3659530240"))
        assertEquals(3659530240L, OfflineModelManager.parseContentRangeTotalBytes("bytes */3659530240"))
        assertEquals(1234567L, OfflineModelManager.parseContentRangeTotalBytes("  BYTES 0-10/1234567  "))
    }

    @Test
    fun rejectsUnknownOrMalformedContentRangeHeaders() {
        assertNull(OfflineModelManager.parseContentRangeTotalBytes(null))
        assertNull(OfflineModelManager.parseContentRangeTotalBytes(""))
        assertNull(OfflineModelManager.parseContentRangeTotalBytes("bytes 0-100/*"))
        assertNull(OfflineModelManager.parseContentRangeTotalBytes("items 0-5/10"))
    }

    @Test
    fun offlineModelCatalogIncludesNewQwenAndGemmaModelsWithUniqueIdsAndUrls() {
        val presets = OfflineModelCatalog.PRESETS
        assertEquals(8, presets.size)
        val ids = presets.map { it.id }.toSet()
        assertEquals(presets.size, ids.size)
        assertEquals(presets.size, presets.map { it.fileName }.toSet().size)

        val expectedNewIds = listOf(
            "qwen3_1_7b_int4",
            "qwen3_5_2b_int8",
            "qwen3_4b_instruct_2507",
            "qwen3_5_4b_int4",
            "gemma_4_e4b_it"
        )
        expectedNewIds.forEach { id ->
            val spec = OfflineModelCatalog.findPresetById(id)
            requireNotNull(spec) { "Missing preset $id" }
            assertEquals(true, spec.downloadUrl.startsWith("https://huggingface.co/litert-community/"))
            assertEquals(true, spec.downloadUrl.endsWith(".litertlm"))
            assertEquals(true, spec.approxSizeBytes > 500_000_000L)
        }
    }
}
