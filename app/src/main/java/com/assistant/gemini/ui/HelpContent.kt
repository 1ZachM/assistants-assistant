package com.assistant.gemini.ui

data class HelpTopic(
    val id: String,
    val title: String,
    val category: String,
    val summary: String,
    val body: String,
    val keywords: List<String> = emptyList(),
    val batteryWarning: String? = null
)

object HelpContent {
    const val TOPIC_DEFAULT_ASSISTANT_DSP = "default_assistant_dsp"
    const val TOPIC_TRIGGERS = "triggers"
    const val TOPIC_AI_PROVIDERS = "ai_providers"
    const val TOPIC_OFFLINE_MODELS = "offline_models"
    const val TOPIC_AI_MEMORY_DRIVE = "ai_memory_drive"
    const val TOPIC_SETTINGS_BACKUP = "settings_backup"
    const val TOPIC_FOLLOW_UP_TIMING = "follow_up_timing"
    const val TOPIC_PORTER_SHIZUKU = "porter_shizuku"
    const val TOPIC_TASKER = "tasker"
    const val TOPIC_TELEGRAM_ACCESSIBILITY = "telegram_accessibility"
    const val TOPIC_OSMAND = "osmand"
    const val TOPIC_LIMITATIONS_DEVICES = "limitations_devices"

    val ALL_TOPICS: List<HelpTopic> = listOf(
        HelpTopic(
            id = TOPIC_DEFAULT_ASSISTANT_DSP,
            title = "Default Digital Assistant & Google DSP Hotword",
            category = "Triggers",
            summary = "Set Assistant's Assistant as Android's Default Digital Assistant for power-button / corner-swipe / Bluetooth launching, or keep Google/Gemini as default for hardware DSP 'Hey Google'.",
            body = """
                Android allows selecting Assistant's Assistant as your Default Digital Assistant in Settings → Apps → Default apps → Digital assistant app.

                Two Working Setups:
                1. Mode A — Assistant's Assistant as Default Assistant:
                   • Power-button long-press, bottom-corner swipe, and Bluetooth headset assist buttons immediately launch Assistant's Assistant and start listening.
                   • Pair with Hardware Volume Button Trigger and optional Software Wake Phrase as secondary triggers.
                   • Trade-off: Android only permits ONE default digital assistant at a time, so Google's built-in "Hey Google" hardware DSP pauses while another app is Default.

                2. Mode B — Keep Google/Gemini as Default for Low-Power Google DSP:
                   • Android 12–17 restricts hardware DSP hotword APIs (AlwaysOnHotwordDetector / CAPTURE_AUDIO_HOTWORD) strictly to OEM system-signed APKs — even ADB/Shizuku/Porter cannot grant system-signature permissions to user-installed apps.
                   • Keeping Google/Gemini as Default keeps ultra-low-power hardware DSP "Hey Google" active. You can then say "Hey Google, open Assistant's Assistant" (or create a Google Routine), while using our Hardware Volume Button Trigger and optional Software Wake Phrase as secondary triggers.
            """.trimIndent(),
            keywords = listOf("default", "digital assistant", "dsp", "hotword", "hey google", "power button", "gemini", "voice interaction")
        ),
        HelpTopic(
            id = TOPIC_TRIGGERS,
            title = "Hardware Button Triggers & Custom Wake Phrases",
            category = "Triggers",
            summary = "Trigger voice listening with Volume button gestures (works across all apps with Accessibility enabled) or continuous custom wake phrases like 'okay Friday'.",
            body = """
                • Hardware Button Triggers (Recommended for lowest battery use):
                  Choose Double-tap Vol Up/Down, Long-press Vol Up/Down, or Vol Up + Vol Down. Works inside this app automatically, and globally across ANY app once Accessibility Service is enabled.

                • Hands-Free Custom Wake Phrases:
                  Enter any comma-separated phrases (e.g., "okay friday, hey friday" or "hey jarvis"). You can say the phrase alone to open the mic, or chain a full command ("okay Friday turn on the flashlight").
                  Uses Android's On-Device SpeechRecognizer on Android 12+ to minimize cloud usage, and pauses automatically while active speech capture runs so the mic never collides.

                • Tasker / External Broadcast Triggers:
                  Send broadcast action com.assistant.gemini.ACTION_TRIGGER_VOICE to open the mic, or com.assistant.gemini.ACTION_RUN_COMMAND with extra 'command' to run a text command.
            """.trimIndent(),
            keywords = listOf("volume", "button", "wake word", "okay friday", "hey friday", "hotword", "trigger", "battery"),
            batteryWarning = "High battery impact when continuous Hands-Free Wake Phrase is turned on (keeps a foreground mic service active). Hardware volume triggers use virtually zero extra battery."
        ),
        HelpTopic(
            id = TOPIC_AI_PROVIDERS,
            title = "AI Providers (Cloud Gemini, OpenRouter, Gemini Nano & Offline)",
            category = "AI & Models",
            summary = "Switch freely between Cloud Gemini (3.5/3.6/4), OpenRouter (200+ models), built-in Pixel Gemini Nano (AICore), and downloadable offline Gemma 4 / Qwen3 models.",
            body = """
                • Gemini (Cloud): Fastest tool-calling and highest reasoning accuracy using a free or paid Google AI Studio API key.
                • OpenRouter: One API key supporting Gemini, Claude, GPT-4o, Llama, and 200+ models.
                • Gemini Nano (Device / AICore): Runs Google's system-managed on-device model on supported Pixel 9+ devices with a locked bootloader and updated Android AICore.
                • Offline Model (LiteRT-LM): Runs open-weight models (Gemma 4 E4B, Gemma 4 E2B, Qwen3 0.6B, or any sideloaded .litertlm file) 100% locally on ANY modern arm64 Android phone — even with an unlocked bootloader or no internet connection.
            """.trimIndent(),
            keywords = listOf("gemini", "openrouter", "nano", "aicore", "offline", "gemma", "qwen", "api key", "provider")
        ),
        HelpTopic(
            id = TOPIC_OFFLINE_MODELS,
            title = "Offline Local Models (Gemma 4 E4B / E2B & LiteRT-LM)",
            category = "AI & Models",
            summary = "Download Gemma 4 E4B (~3.66 GB), Gemma 4 E2B (~2.58 GB), or Qwen3 0.6B (~332 MB), or import any local .litertlm file with GPU→CPU auto-fallback.",
            body = """
                • Model Sizing Guide:
                  - Gemma 4 E4B Instruct (~3.66 GB): Best offline reasoning, tool calling, and memory extraction. Recommended for 12 GB+ RAM devices (e.g., Pixel 9 Pro XL).
                  - Gemma 4 E2B Instruct (~2.58 GB): Strong quality for 8 GB+ RAM phones.
                  - Qwen3 0.6B INT4 (~332 MB): Ultra-fast lightweight fallback for 4–6 GB RAM devices.

                • GPU vs CPU Accelerator:
                  Auto mode tries OpenCL GPU acceleration first and automatically falls back to CPU if your device's GPU driver lacks OpenCL support.

                • Optional Hugging Face Token:
                  The built-in presets are ungated (no login needed). If you download a gated model or hit Hugging Face rate limits, add an optional HF Bearer token (obfuscated).

                • Sideloading Offline:
                  Tap 'Import .litertlm File' to load any .litertlm bundle copied onto your phone without downloading inside the app.
            """.trimIndent(),
            keywords = listOf("gemma 4", "e4b", "e2b", "qwen", "litert", "litertlm", "download", "huggingface", "gpu", "opencl", "ram", "offline"),
            batteryWarning = "High CPU/GPU power draw while generating responses with large local models (especially Gemma 4 E4B). Tap 'Unload RAM' when finished to free memory."
        ),
        HelpTopic(
            id = TOPIC_AI_MEMORY_DRIVE,
            title = "Onboard AI Learning Memory & Google Drive Sync",
            category = "Memory & Backup",
            summary = "Separate single-file SQLite database (assistant_memory.db) that remembers your aliases, routing preferences, and rules — and syncs to a visible Google Drive folder across your devices.",
            body = """
                This database is COMPLETELY SEPARATE from Settings Backup and stores ONLY what your AI learns (CONTACT_ALIAS, ROUTING_PREF, APP_RULE, GENERAL_FACT).

                • How Learning Works:
                  1. Top learned facts are automatically injected into every prompt (Gemma 4, Gemini Nano, Cloud Gemini, and OpenRouter).
                  2. Say "Remember that..." or correct the assistant naturally — both direct memory tools and lightweight background fact extraction save permanent rules to assistant_memory.db.
                  3. Open 'View / Edit Learned Memories' anytime to inspect, add, edit, or delete entries manually.

                • Single-File SQLite Safety (JournalMode.TRUNCATE):
                  Room uses TRUNCATE journal mode instead of WAL so all data stays inside one atomic assistant_memory.db file with no -wal/-shm sidecar corruption during Drive sync.

                • Visible Google Drive Folder Hierarchy:
                  Uses Drive API v3 (drive.file scope) — NOT hidden appDataFolder — storing backups in:
                  AssistantBackups/MemoryDatabase/ (plus optional SharedMaster/ or per-device subfolders!).
                  Each backup updates assistant_memory_latest.db AND saves a timestamped archive (assistant_memory_YYYYMMDD_HHMM.db).
                  When restoring on another device, enable 'Merge without overwriting local-only rules' to combine knowledge across devices safely.

                • Google Cloud Console OAuth Setup (Required once for Google Sign-In):
                  In Google Cloud Console, enable the Google Drive API and create an Android OAuth 2.0 Client ID using:
                  - Package name: com.assistant.gemini
                  - SHA-1 fingerprint: Copy directly from the 'OAuth Setup Info' section inside the AI Memory Sync card.
                  (If you prefer zero Google Cloud setup, use the Local .db Export / Import buttons via Android's file picker to save directly into the Google Drive app, Nextcloud, MEGA, or local storage!)
            """.trimIndent(),
            keywords = listOf("memory", "learning", "database", "room", "sqlite", "truncate", "google drive", "sync", "subfolder", "sharedmaster", "merge", "oauth", "sha-1", "workmanager")
        ),
        HelpTopic(
            id = TOPIC_SETTINGS_BACKUP,
            title = "Settings & App Config Backup (Local, Drive, Nextcloud, MEGA)",
            category = "Memory & Backup",
            summary = "Export and restore all app settings, themes, wake phrases, TTS settings, and per-app rules — separate from the AI Learning Memory database — with optional AES-256 encryption.",
            body = """
                Settings Backup saves your app preferences, theme/accent colors, triggers, TTS voice/speed/pitch, follow-up timing, and Apps-tab per-app rules (completely separate from the AI Learning Memory DB).

                • Supported Destinations:
                  - Local Storage & Cloud Apps (Android SAF): Pick Local Storage, Google Drive, Nextcloud, MEGA, OneDrive, Proton Drive, or Syncthing via Android's native document picker. You can also save a default backup folder for one-tap backups.
                  - Direct Nextcloud / WebDAV Sync: Enter your Nextcloud WebDAV URL (e.g., https://cloud.example.com/remote.php/dav/files/username), username, and an App Password (obfuscated) for one-tap upload/restore.
                  - Google Drive (AssistantBackups/SettingsBackups/): Available when signed into Google Drive.

                • Protecting Secrets (API Keys & Telegram Hash):
                  By default, secrets are EXCLUDED from settings backups. If you turn on 'Include API keys & Telegram hash', always set an Encryption Passphrase so the file is encrypted with AES-256-GCM + PBKDF2 before saving.
            """.trimIndent(),
            keywords = listOf("backup", "restore", "save", "export", "import", "nextcloud", "webdav", "mega", "google drive", "local", "encrypt", "aes", "passphrase")
        ),
        HelpTopic(
            id = TOPIC_FOLLOW_UP_TIMING,
            title = "Conversation Follow-Up Timing (> 30s & Continuous)",
            category = "Voice & TTS",
            summary = "Keep the mic open automatically after replies for anywhere from 5 seconds up to 5 minutes or Continuous, using a scrollable selector.",
            body = """
                Conversational Follow-Up Mode reopens the microphone automatically after Assistant's Assistant finishes speaking, so you don't need to repeat your wake phrase or press a button between turns.

                • Extended Durations (> 30s & Continuous):
                  Android's SpeechRecognizer normally times out after ~10–15 seconds. For windows longer than 15s (30s, 45s, 60s, 90s, 2m, 3m, 5m, or Continuous), Assistant's Assistant automatically and silently re-arms recognition until you speak, the timer expires, or you tap Stop.

                • Natural Exit Phrases:
                  Say "thanks", "that's all", "stop listening", or "goodbye" at any time to close the follow-up window immediately.
            """.trimIndent(),
            keywords = listOf("follow-up", "conversation", "timing", "timeout", "30 seconds", "continuous", "mic", "scroll", "battery"),
            batteryWarning = "Medium to High battery impact when set above 30 seconds or to Continuous — keeps the microphone and speech recognizer active between turns."
        ),
        HelpTopic(
            id = TOPIC_PORTER_SHIZUKU,
            title = "Porter / Shizuku Privileged Control & Limitations",
            category = "Integrations",
            summary = "Enables ADB-level shell actions (Wi-Fi/BT toggles, Android settings, force-stopping apps, auto-enabling Accessibility). Optional — app works without it.",
            body = """
                • With Porter or Shizuku Connected:
                  The AI can toggle Wi-Fi/Bluetooth, read/write Android system settings, force-stop misbehaving apps, send ADB keyevents/taps, auto-grant Tasker permissions, and enable Accessibility Service with one tap.

                • Without Porter / Shizuku (Standard Non-Privileged Phone):
                  Voice assistant, Cloud/Offline AI, Learning Memory, Flashlight, OsmAnd navigation, Telegram (TDLib & Accessibility), App launching, and standard Tasker integration ALL still work normally! Only ADB shell / force-stop / low-level system setting mutations are unavailable.

                • Auto-Run Toggle:
                  Check 'Auto-run without confirmation' if you want Porter commands to run immediately without a Yes/No prompt.
            """.trimIndent(),
            keywords = listOf("porter", "shizuku", "adb", "shell", "privileged", "root", "limitations", "wifi", "bluetooth")
        ),
        HelpTopic(
            id = TOPIC_TASKER,
            title = "Tasker Automation Integration",
            category = "Integrations",
            summary = "Let the AI discover and trigger your Tasker tasks (passing %par1/%par2), or trigger Assistant's Assistant from Tasker profiles.",
            body = """
                • Setup Requirements:
                  1. Install Tasker and open Tasker → Preferences → Misc → check 'Allow External Access'.
                  2. Grant Assistant's Assistant the Tasker Run Tasks permission (automatically grantable via Porter, or prompted by Android).
                  3. Tap 'Load Tasker Tasks' in Settings to verify your task list appears.

                • Limitations Without Tasker:
                  If Tasker is not installed, all non-Tasker tools continue working normally; only Tasker task listing/execution is disabled.
            """.trimIndent(),
            keywords = listOf("tasker", "automation", "tasks", "par1", "external access", "intent", "broadcast")
        ),
        HelpTopic(
            id = TOPIC_TELEGRAM_ACCESSIBILITY,
            title = "Telegram (TDLib & Accessibility) & Screen Automation",
            category = "Integrations",
            summary = "Send Telegram messages silently via TDLib API or on-screen via Accessibility Service. Accessibility also powers global volume button triggers.",
            body = """
                • Option A — TDLib (Recommended):
                  Uses Telegram's official Client API (free api_id + api_hash from my.telegram.org). Sends messages instantaneously even when the screen is off.

                • Option B — Accessibility Service:
                  Automates the official Telegram app on screen, enables global hardware button triggers from any app, and lets the AI read/tap the screen.
                  Android 13–17 Sideloaded APK Note: If Accessibility is greyed out ("Restricted setting"), tap '1. App Info' → top-right ⋮ menu → 'Allow restricted settings', then enable Accessibility.
            """.trimIndent(),
            keywords = listOf("telegram", "tdlib", "accessibility", "restricted settings", "sideload", "api_hash", "screen")
        ),
        HelpTopic(
            id = TOPIC_OSMAND,
            title = "OsmAnd+ Navigation & GPS Bias",
            category = "Integrations",
            summary = "Start or control turn-by-turn navigation in OsmAnd / OsmAnd+ using car, motorcycle, bicycle, pedestrian, hiking, or truck profiles.",
            body = """
                • Supported Commands:
                  "Navigate to [place] with OsmAnd", "Route to [address] using motorcycle profile", "Pause navigation", "Stop navigation", "Mute voice guidance".

                • GPS Bias:
                  Granting optional Location permission lets Assistant's Assistant pass your current coordinates as search bias so OsmAnd finds nearby POIs accurately.

                • Limitations Without OsmAnd:
                  Install OsmAnd or OsmAnd+ from Play Store or F-Droid for turn-by-turn navigation tools to launch.
            """.trimIndent(),
            keywords = listOf("osmand", "navigation", "gps", "profile", "motorcycle", "car", "route", "directions")
        ),
        HelpTopic(
            id = TOPIC_LIMITATIONS_DEVICES,
            title = "Device Compatibility, Test Baseline & Battery Guide",
            category = "About & Limitations",
            summary = "Developed and tested on Google Pixel 9 Pro XL (Android 17, 16 GB RAM). Read this if running on Samsung, Xiaomi, OnePlus, tablets, or devices with < 12 GB RAM.",
            body = """
                • Test Device Baseline:
                  Primary testing is performed on a Google Pixel 9 Pro XL (16 GB RAM, Tensor G4, Android 17, Porter/Shizuku, Tasker, OsmAnd+, Telegram).

                • Other Devices & OEM Differences:
                  - Memory (RAM): Gemma 4 E4B (~3.66 GB) needs 12 GB+ RAM. On 8 GB phones use Gemma 4 E2B; on 4–6 GB phones use Qwen3 0.6B INT4.
                  - GPU OpenCL Drivers: Some non-Pixel SoCs lack full OpenCL support for LiteRT-LM; keep Accelerator on 'Auto (GPU → CPU)' or switch to 'CPU'.
                  - Battery Optimizers (Samsung / Xiaomi / OnePlus / Oppo): Set Assistant's Assistant to 'Unrestricted' battery in Android App Info if background wake-word or Accessibility stops when the screen sleeps.
                  - Gemini Nano (AICore): Only available on Google-certified AICore devices with a locked bootloader. Use Offline Model (Gemma 4) on any other device or unlocked bootloader!
            """.trimIndent(),
            keywords = listOf("pixel", "samsung", "xiaomi", "oneplus", "tablet", "ram", "battery", "limitations", "aicore", "bootloader", "opencl"),
            batteryWarning = "See the About & Limitations page for a full per-feature battery impact breakdown."
        )
    )

    fun findById(id: String): HelpTopic? = ALL_TOPICS.firstOrNull { it.id == id }

    fun search(query: String, category: String? = null): List<HelpTopic> {
        val q = query.trim().lowercase()
        return ALL_TOPICS.filter { topic ->
            val catOk = category.isNullOrBlank() || category == "All" || topic.category == category
            if (!catOk) return@filter false
            if (q.isEmpty()) return@filter true
            topic.title.lowercase().contains(q) ||
                topic.summary.lowercase().contains(q) ||
                topic.body.lowercase().contains(q) ||
                topic.category.lowercase().contains(q) ||
                topic.keywords.any { it.lowercase().contains(q) }
        }
    }

    fun categories(): List<String> = listOf("All") + ALL_TOPICS.map { it.category }.distinct()
}
