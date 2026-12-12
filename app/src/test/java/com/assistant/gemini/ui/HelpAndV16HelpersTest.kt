package com.assistant.gemini.ui

import com.assistant.gemini.ai.OfflineModelCatalog
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.sync.DriveMemorySyncManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpAndV16HelpersTest {

    @Test
    fun helpSearchFindsRelevantTopicsByKeywordAndCategory() {
        val dspResults = HelpContent.search("DSP")
        assertTrue(dspResults.any { it.id == HelpContent.TOPIC_DEFAULT_ASSISTANT_DSP })

        val gemmaResults = HelpContent.search("Gemma 4")
        assertTrue(gemmaResults.any { it.id == HelpContent.TOPIC_OFFLINE_MODELS })

        val driveResults = HelpContent.search("truncate")
        assertTrue(driveResults.any { it.id == HelpContent.TOPIC_AI_MEMORY_DRIVE })

        val backupResults = HelpContent.search("Nextcloud")
        assertTrue(backupResults.any { it.id == HelpContent.TOPIC_SETTINGS_BACKUP })

        val batteryResults = HelpContent.search("battery")
        assertTrue(batteryResults.size >= 2)
    }

    @Test
    fun everyReferencedHelpTopicExists() {
        listOf(
            HelpContent.TOPIC_DEFAULT_ASSISTANT_DSP,
            HelpContent.TOPIC_TRIGGERS,
            HelpContent.TOPIC_GESTURES_BUBBLES,
            HelpContent.TOPIC_AI_PROVIDERS,
            HelpContent.TOPIC_OFFLINE_MODELS,
            HelpContent.TOPIC_AI_MEMORY_DRIVE,
            HelpContent.TOPIC_SETTINGS_BACKUP,
            HelpContent.TOPIC_FOLLOW_UP_TIMING,
            HelpContent.TOPIC_PORTER_SHIZUKU,
            HelpContent.TOPIC_TASKER,
            HelpContent.TOPIC_TELEGRAM_ACCESSIBILITY,
            HelpContent.TOPIC_OSMAND,
            HelpContent.TOPIC_LIMITATIONS_DEVICES
        ).forEach { id ->
            assertNotNull("Missing help topic $id", HelpContent.findById(id))
        }
    }

    @Test
    fun formatsFollowUpTimeoutsBeyond30SecondsAndContinuous() {
        assertEquals("Off", AppPreferences.formatFollowUpTimeout(0))
        assertEquals("8s", AppPreferences.formatFollowUpTimeout(8))
        assertEquals("45s", AppPreferences.formatFollowUpTimeout(45))
        assertEquals("1m", AppPreferences.formatFollowUpTimeout(60))
        assertEquals("1m 30s", AppPreferences.formatFollowUpTimeout(90))
        assertEquals("5m", AppPreferences.formatFollowUpTimeout(300))
        assertEquals("Continuous", AppPreferences.formatFollowUpTimeout(AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS))
    }

    @Test
    fun offlineModelCatalogIncludesGemma4E4BAlongsideExistingModels() {
        assertNotNull(OfflineModelCatalog.findPresetById("qwen3_0_6b_int4"))
        assertNotNull(OfflineModelCatalog.findPresetById("qwen3_0_6b"))
        assertNotNull(OfflineModelCatalog.findPresetById("gemma_4_e2b_it"))
        val e4b = OfflineModelCatalog.findPresetById("gemma_4_e4b_it")
        assertNotNull(e4b)
        assertEquals("gemma-4-E4B-it.litertlm", e4b!!.fileName)
        assertTrue(e4b.downloadUrl.contains("gemma-4-E4B-it-litert-lm"))
    }

    @Test
    fun sanitizesDriveSubfolderNamesSafely() {
        assertEquals("Pixel_9_Pro_XL", DriveMemorySyncManager.sanitizeSubfolderName("Pixel 9 Pro XL"))
        assertEquals("SharedMaster", DriveMemorySyncManager.sanitizeSubfolderName("  SharedMaster  "))
        assertEquals("My_Tablet_01", DriveMemorySyncManager.sanitizeSubfolderName("My/Tablet:01"))
        assertEquals("", DriveMemorySyncManager.sanitizeSubfolderName("   "))
    }

    @Test
    fun formatsMemoryDatabaseSizesHumanReadably() {
        assertEquals("0 B", com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(0L))
        assertEquals("512 B", com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(512L))
        assertEquals("24.0 KB", com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(24L * 1024L))
        assertEquals("1.50 MB", com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(1536L * 1024L))
    }
}
