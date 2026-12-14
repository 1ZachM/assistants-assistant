package com.assistant.gemini.backup

import android.content.SharedPreferences
import com.assistant.gemini.ai.AiProvider
import com.assistant.gemini.data.AppInteractionConfig
import com.assistant.gemini.data.AppInteractionMode
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.data.ButtonTriggerType
import com.assistant.gemini.data.TelegramDeliveryMode
import com.assistant.gemini.gesture.CameraGestureAction
import com.assistant.gemini.gesture.GesturePowerMode
import com.assistant.gemini.ui.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupManagerTest {

    @Test
    fun fullBackupRoundTripsTelegramOsmAndBubblesGesturesWebDavAndAllSettings() {
        val sourceRaw = InMemorySharedPreferences()
        val sourcePrefs = AppPreferences(sourceRaw)

        // Default for includeSecrets should be true so Telegram credentials & API keys are backed up
        assertTrue(sourcePrefs.settingsBackupIncludeSecrets)

        // Telegram settings
        sourcePrefs.telegramMode = TelegramDeliveryMode.TDLIB_ONLY
        sourcePrefs.telegramAutoRunWithoutConfirmation = true
        sourcePrefs.telegramApiId = 24681357
        sourcePrefs.telegramApiHash = "0123456789abcdef0123456789abcdef"

        // OsmAnd settings + synced favorites + curated quick favorites
        sourcePrefs.osmandDefaultProfile = "motorcycle"
        sourcePrefs.osmandAutoRunWithoutConfirmation = false
        sourcePrefs.osmandFavoritesJson = """[{"name":"Home","latitude":44.1234,"longitude":-123.5678,"category":"Personal"}]"""
        sourcePrefs.osmandQuickFavoritesJson = """["Home","Cabin"]"""

        // AI & Keys
        sourcePrefs.aiProvider = AiProvider.CUSTOM_OPENAI
        sourcePrefs.customOpenAiBaseUrl = "http://127.0.0.1:8080/v1"
        sourcePrefs.customOpenAiModel = "qwen3.5-4b-gguf"
        sourcePrefs.geminiApiKey = "AIzaTestKey123"
        sourcePrefs.openAiApiKey = "sk-test-openai"
        sourcePrefs.huggingFaceToken = "hf_test_token"

        // Finger gestures, cutout pill, floating bubbles (size, color, alpha, position)
        sourcePrefs.gesturePowerMode = GesturePowerMode.SLOW_OR_FAST_CHARGING
        sourcePrefs.noseTouchAction = CameraGestureAction.START_VOICE_MIC
        sourcePrefs.setFingerGestureAction(1, CameraGestureAction.TOGGLE_FLASHLIGHT)
        sourcePrefs.setFingerGestureAction(3, CameraGestureAction.ANSWER_YES)
        sourcePrefs.cutoutPillWidthDp = 312
        sourcePrefs.cutoutPillHeightDp = 54
        sourcePrefs.cutoutPillTopOffsetDp = 42
        sourcePrefs.cutoutPillCenterGapDp = 40
        sourcePrefs.floatingBubblesEnabled = true
        sourcePrefs.saveBubbleSizeDp("QUICK_MIC", 72)
        sourcePrefs.saveBubbleColorArgb("QUICK_MIC", 0xFF10B981.toInt())
        sourcePrefs.saveBubbleAlphaPercent("QUICK_MIC", 85)
        sourcePrefs.saveBubblePosition("QUICK_MIC", 120, 480)

        // WebDAV & Drive & Theme & Triggers & Apps
        sourcePrefs.webDavUrl = "https://cloud.example.com/remote.php/dav/files/zach"
        sourcePrefs.webDavUsername = "zach"
        sourcePrefs.webDavPassword = "app-password-secret"
        sourcePrefs.webDavFolderPath = "Backups/Assistant"
        sourcePrefs.driveAccountEmail = "zach@example.com"
        sourcePrefs.themeMode = AppThemeMode.DARK
        sourcePrefs.oledBlackEnabled = true
        sourcePrefs.accentColorArgb = 0xFF22C55EL
        sourcePrefs.buttonTriggerType = ButtonTriggerType.LONG_PRESS_VOLUME_UP
        sourcePrefs.wakePhrasesRaw = "hey jarvis, computer"
        sourcePrefs.onboardingCompleted = true
        sourcePrefs.saveAppConfig(
            AppInteractionConfig(
                packageName = "net.osmand.plus",
                displayName = "OsmAnd+",
                enabled = true,
                interactionMode = AppInteractionMode.DIRECT_INTEGRATION,
                aliases = "maps, nav",
                requireConfirmation = true
            )
        )
        // Device-local SAF URI should NOT overwrite target device's own SAF URI
        sourcePrefs.settingsBackupSafTreeUri = "content://source-device/tree/123"
        // Arbitrary future preference key should survive via rawPreferences catch-all
        sourceRaw.edit().putString("future_setting_v99", "preserved_value").apply()

        val sourceMgr = SettingsBackupManager(context = null, preferences = sourcePrefs)
        val serialized = sourceMgr.serializeBackup(includeSecrets = true)

        // Restore onto a completely fresh target device that has its own local SAF tree URI
        val targetRaw = InMemorySharedPreferences()
        val targetPrefs = AppPreferences(targetRaw)
        targetPrefs.settingsBackupSafTreeUri = "content://target-device/tree/999"

        var restoredCallbackCount = 0
        val targetMgr = SettingsBackupManager(
            context = null,
            preferences = targetPrefs,
            onSettingsRestored = { restoredCallbackCount++ }
        )

        val result = targetMgr.deserializeAndApply(serialized)
        assertTrue(result.isSuccess)
        assertEquals(1, restoredCallbackCount)

        // Verify ALL Telegram settings restored
        assertEquals(TelegramDeliveryMode.TDLIB_ONLY, targetPrefs.telegramMode)
        assertTrue(targetPrefs.telegramAutoRunWithoutConfirmation)
        assertEquals(24681357, targetPrefs.telegramApiId)
        assertEquals("0123456789abcdef0123456789abcdef", targetPrefs.telegramApiHash)

        // Verify ALL OsmAnd settings restored
        assertEquals("motorcycle", targetPrefs.osmandDefaultProfile)
        assertFalse(targetPrefs.osmandAutoRunWithoutConfirmation)
        assertEquals(sourcePrefs.osmandFavoritesJson, targetPrefs.osmandFavoritesJson)
        assertEquals(sourcePrefs.osmandQuickFavoritesJson, targetPrefs.osmandQuickFavoritesJson)

        // Verify AI, gestures, bubbles, cutout pill, WebDAV, theme, triggers, apps, catch-all
        assertEquals(AiProvider.CUSTOM_OPENAI, targetPrefs.aiProvider)
        assertEquals("http://127.0.0.1:8080/v1", targetPrefs.customOpenAiBaseUrl)
        assertEquals("qwen3.5-4b-gguf", targetPrefs.customOpenAiModel)
        assertEquals("AIzaTestKey123", targetPrefs.geminiApiKey)
        assertEquals("sk-test-openai", targetPrefs.openAiApiKey)
        assertEquals("hf_test_token", targetPrefs.huggingFaceToken)

        assertEquals(GesturePowerMode.SLOW_OR_FAST_CHARGING, targetPrefs.gesturePowerMode)
        assertEquals(CameraGestureAction.START_VOICE_MIC, targetPrefs.noseTouchAction)
        assertEquals(CameraGestureAction.TOGGLE_FLASHLIGHT, targetPrefs.getFingerGestureAction(1))
        assertEquals(CameraGestureAction.ANSWER_YES, targetPrefs.getFingerGestureAction(3))

        assertEquals(312, targetPrefs.cutoutPillWidthDp)
        assertEquals(54, targetPrefs.cutoutPillHeightDp)
        assertEquals(42, targetPrefs.cutoutPillTopOffsetDp)
        assertEquals(40, targetPrefs.cutoutPillCenterGapDp)
        assertTrue(targetPrefs.floatingBubblesEnabled)
        assertEquals(72, targetPrefs.getBubbleSizeDp("QUICK_MIC"))
        assertEquals(0xFF10B981.toInt(), targetPrefs.getBubbleColorArgb("QUICK_MIC"))
        assertEquals(85, targetPrefs.getBubbleAlphaPercent("QUICK_MIC"))
        assertEquals(120 to 480, targetPrefs.getBubblePosition("QUICK_MIC", 0, 0))

        assertEquals("https://cloud.example.com/remote.php/dav/files/zach", targetPrefs.webDavUrl)
        assertEquals("zach", targetPrefs.webDavUsername)
        assertEquals("app-password-secret", targetPrefs.webDavPassword)
        assertEquals("Backups/Assistant", targetPrefs.webDavFolderPath)
        assertEquals("zach@example.com", targetPrefs.driveAccountEmail)
        assertTrue(targetPrefs.oledBlackEnabled)
        assertEquals(0xFF22C55EL, targetPrefs.accentColorArgb)
        assertEquals(ButtonTriggerType.LONG_PRESS_VOLUME_UP, targetPrefs.buttonTriggerType)
        assertEquals("hey jarvis, computer", targetPrefs.wakePhrasesRaw)
        assertTrue(targetPrefs.onboardingCompleted)
        assertEquals("maps, nav", targetPrefs.getAppConfig("net.osmand.plus")?.aliases)
        assertEquals("preserved_value", targetRaw.getString("future_setting_v99", null))

        // Device-local SAF URI on target device MUST remain untouched
        assertEquals("content://target-device/tree/999", targetPrefs.settingsBackupSafTreeUri)
    }

    @Test
    fun redactedBackupExcludesSecretsWhileKeepingTelegramModeAndOsmAndSettings() {
        val sourcePrefs = AppPreferences(InMemorySharedPreferences())
        sourcePrefs.telegramMode = TelegramDeliveryMode.ACCESSIBILITY_ONLY
        sourcePrefs.telegramAutoRunWithoutConfirmation = true
        sourcePrefs.telegramApiId = 999999
        sourcePrefs.telegramApiHash = "top-secret-hash"
        sourcePrefs.geminiApiKey = "secret-gemini-key"
        sourcePrefs.webDavPassword = "secret-webdav-password"
        sourcePrefs.osmandDefaultProfile = "hiking"
        sourcePrefs.osmandAutoRunWithoutConfirmation = false
        sourcePrefs.osmandFavoritesJson = """[{"name":"Trailhead","latitude":45.0,"longitude":-122.0}]"""

        val serialized = SettingsBackupManager(null, sourcePrefs).serializeBackup(includeSecrets = false)
        assertFalse(serialized.contains("top-secret-hash"))
        assertFalse(serialized.contains("999999"))
        assertFalse(serialized.contains("secret-gemini-key"))
        assertFalse(serialized.contains("secret-webdav-password"))

        // Target already has its own secrets; restoring redacted backup preserves them while updating Telegram mode + OsmAnd
        val targetPrefs = AppPreferences(InMemorySharedPreferences())
        targetPrefs.telegramApiId = 111111
        targetPrefs.telegramApiHash = "existing-device-hash"
        targetPrefs.geminiApiKey = "existing-gemini-key"

        val res = SettingsBackupManager(null, targetPrefs).deserializeAndApply(serialized)
        assertTrue(res.isSuccess)
        assertEquals(TelegramDeliveryMode.ACCESSIBILITY_ONLY, targetPrefs.telegramMode)
        assertTrue(targetPrefs.telegramAutoRunWithoutConfirmation)
        assertEquals("hiking", targetPrefs.osmandDefaultProfile)
        assertFalse(targetPrefs.osmandAutoRunWithoutConfirmation)
        assertEquals(sourcePrefs.osmandFavoritesJson, targetPrefs.osmandFavoritesJson)

        // Existing target secrets untouched
        assertEquals(111111, targetPrefs.telegramApiId)
        assertEquals("existing-device-hash", targetPrefs.telegramApiHash)
        assertEquals("existing-gemini-key", targetPrefs.geminiApiKey)
    }

    @Test
    fun encryptedBackupRoundTripsAndRejectsWrongPassphrase() {
        val sourcePrefs = AppPreferences(InMemorySharedPreferences())
        sourcePrefs.telegramApiId = 54321
        sourcePrefs.telegramApiHash = "encrypted-hash-value"
        sourcePrefs.osmandDefaultProfile = "bicycle"

        val encrypted = SettingsBackupManager(null, sourcePrefs)
            .serializeBackup(includeSecrets = true, passphrase = "correct-horse-battery")
        assertTrue(SettingsBackupCrypto.isEncryptedPayload(encrypted))
        assertFalse(encrypted.contains("encrypted-hash-value"))

        val targetPrefs = AppPreferences(InMemorySharedPreferences())
        val targetMgr = SettingsBackupManager(null, targetPrefs)
        assertTrue(targetMgr.deserializeAndApply(encrypted, passphrase = "wrong-password").isFailure)

        val ok = targetMgr.deserializeAndApply(encrypted, passphrase = "correct-horse-battery")
        assertTrue(ok.isSuccess)
        assertEquals(54321, targetPrefs.telegramApiId)
        assertEquals("encrypted-hash-value", targetPrefs.telegramApiHash)
        assertEquals("bicycle", targetPrefs.osmandDefaultProfile)
    }

    @Test
    fun multiDeviceRestoreKeepsTargetDeviceIdentitySubfolderAndOptionalScreenLayout() {
        val phonePrefs = AppPreferences(InMemorySharedPreferences())
        phonePrefs.deviceSyncName = "Pixel 9 Pro XL"
        phonePrefs.driveMemorySubfolder = "Pixel_9_Pro_XL"
        phonePrefs.telegramApiId = 777777
        phonePrefs.telegramApiHash = "phone-tg-hash"
        phonePrefs.osmandDefaultProfile = "motorcycle"
        phonePrefs.cutoutPillWidthDp = 320
        phonePrefs.cutoutPillHeightDp = 56
        phonePrefs.cutoutPillTopOffsetDp = 44
        phonePrefs.cutoutPillCenterGapDp = 48
        phonePrefs.saveBubbleSizeDp("QUICK_MIC", 80)
        phonePrefs.saveBubblePosition("QUICK_MIC", 900, 1400)
        phonePrefs.saveBubbleColorArgb("QUICK_MIC", 0xFF3B82F6.toInt())

        val phoneFile = SettingsBackupManager.defaultBackupFileName(
            encrypted = false,
            deviceName = phonePrefs.effectiveDeviceSyncName()
        )
        assertTrue(phoneFile.startsWith("assistants_assistant_settings_Pixel_9_Pro_XL_"))
        assertTrue(phoneFile.endsWith(".aabackup.json"))

        val serialized = SettingsBackupManager(null, phonePrefs).serializeBackup(includeSecrets = true)

        // Target is a tablet with its own identity, memory subfolder, and screen layout
        val tabletPrefs = AppPreferences(InMemorySharedPreferences())
        tabletPrefs.deviceSyncName = "Pixel Tablet"
        tabletPrefs.driveMemorySubfolder = "Pixel_Tablet"
        tabletPrefs.cutoutPillWidthDp = 240
        tabletPrefs.cutoutPillHeightDp = 42
        tabletPrefs.cutoutPillTopOffsetDp = 18
        tabletPrefs.cutoutPillCenterGapDp = 12
        tabletPrefs.saveBubbleSizeDp("QUICK_MIC", 52)
        tabletPrefs.saveBubblePosition("QUICK_MIC", 120, 220)

        val tabletFile = SettingsBackupManager.defaultBackupFileName(
            encrypted = false,
            deviceName = tabletPrefs.effectiveDeviceSyncName()
        )
        assertTrue(tabletFile.startsWith("assistants_assistant_settings_Pixel_Tablet_"))
        assertFalse(phoneFile == tabletFile)

        val res = SettingsBackupManager(null, tabletPrefs).deserializeAndApply(
            rawContent = serialized,
            preserveScreenLayout = true
        )
        assertTrue(res.isSuccess)
        assertTrue(res.getOrThrow().contains("Pixel_9_Pro_XL"))

        // Tablet receives all shared Telegram, OsmAnd, and bubble color settings
        assertEquals(777777, tabletPrefs.telegramApiId)
        assertEquals("phone-tg-hash", tabletPrefs.telegramApiHash)
        assertEquals("motorcycle", tabletPrefs.osmandDefaultProfile)
        assertEquals(0xFF3B82F6.toInt(), tabletPrefs.getBubbleColorArgb("QUICK_MIC"))

        // Tablet KEEPS its own device identity, memory subfolder, and screen layout
        assertEquals("Pixel_Tablet", tabletPrefs.deviceSyncName)
        assertEquals("Pixel_Tablet", tabletPrefs.driveMemorySubfolder)
        assertEquals(240, tabletPrefs.cutoutPillWidthDp)
        assertEquals(42, tabletPrefs.cutoutPillHeightDp)
        assertEquals(18, tabletPrefs.cutoutPillTopOffsetDp)
        assertEquals(12, tabletPrefs.cutoutPillCenterGapDp)
        assertEquals(52, tabletPrefs.getBubbleSizeDp("QUICK_MIC"))
        assertEquals(120 to 220, tabletPrefs.getBubblePosition("QUICK_MIC", 0, 0))
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = linkedMapOf<String, Any?>().apply { putAll(map) }
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals += key }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach { map.remove(it) }
                pending.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
            }
        }
    }
}
