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
    const val TOPIC_GESTURES_BUBBLES = "gestures_bubbles"
    const val TOPIC_WEAR_WATCH = "wear_watch"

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
            id = TOPIC_GESTURES_BUBBLES,
            title = "Front-Camera Gestures (Head, Nose & Fingers) & Floating Bubbles",
            category = "Triggers",
            summary = "Control the assistant with head nods (Yes), head shakes (No), 1-finger nose touch, 1–5 fingers held up, and hand waves — with Fast Charge / Slow+Fast / Battery power modes and movable floating bubbles.",
            body = """
                • Selectable Power Modes (Top 'Gestures' Indicator & Settings):
                  - Tap the top 'Gestures' pill on the main screen to switch anytime between Off, Fast Charging Only (default, safest), Slow + Fast Charging, or No Charging Needed (Battery).

                • Built-in Head & Motion Gestures (works immediately offline):
                  - Nod Head Up & Down → Answer AI "Yes" / Confirm pending action.
                  - Shake Head Side to Side → Answer AI "No" / Cancel.
                  - Wave in front of camera → Start voice listening.
                  - Swipe Up → Bring Assistant's Assistant forward · Swipe Side/Down → Stop/Mute.

                • 1-Finger Nose Touch ("Boop") & 1–5 Fingers Held Up:
                  - Uses MediaPipe Hand Landmarker (~7.8 MB one-time download in Settings).
                  - Touch Nose with 1 Finger defaults to "Shhh! Privacy Mute" (instantly silences TTS and toggles Wake Word silence), and can be reassigned to "Save to AI Memory", Flashlight, Voice Mic, or Bring Forward.
                  - Hold up 1–5 fingers for customizable quick commands OR to answer numbered AI choices (and 1=Yes / 2=No during confirmations).

                • Movable Floating Control Bubbles:
                  - Drag any enabled bubble anywhere on screen while using other apps (positions are saved automatically).
                  - Add or subtract any combination in Settings: Bring App Forward, Quick Voice Mic, Wake Word On/Off, Camera Gestures On/Off, Flashlight Toggle, and Mute Speech.
            """.trimIndent(),
            keywords = listOf("gesture", "hand", "head", "nod", "shake", "yes", "no", "nose", "finger", "fingers", "camera", "fast charger", "slow charging", "battery", "floating", "bubble", "overlay"),
            batteryWarning = "Fast Charging Only and Slow + Fast Charging protect your battery automatically. Choosing 'No Charging Needed (Battery)' keeps the front camera active unplugged and will use noticeably more battery."
        ),
        HelpTopic(
            id = TOPIC_TRIGGERS,
            title = "Hardware Button Triggers & Custom Wake Phrases",
            category = "Triggers",
            summary = "Trigger voice listening with Volume button gestures (works across all apps with Accessibility enabled) or continuous custom wake phrases like 'okay Friday'. Tap the top Wake pill to toggle anytime.",
            body = """
                • Hardware Button Triggers (Recommended for lowest battery use):
                  Choose Double-tap Vol Up/Down, Long-press Vol Up/Down, or Vol Up + Vol Down. Works inside this app automatically, and globally across ANY app once Accessibility Service is enabled.

                • Hands-Free Custom Wake Phrases & Wake-On-Launch:
                  Enter any comma-separated phrases (e.g., "okay friday, hey friday" or "hey jarvis"). By default, Wake starts ON whenever you open the app (configurable via 'Auto-enable Wake on App Launch'). Tap the top 'Wake' status pill or the floating Wake bubble to toggle On/Off anytime.

                • Tasker / External Broadcast Triggers:
                  Send broadcast action com.assistant.gemini.ACTION_TRIGGER_VOICE to open the mic, or com.assistant.gemini.ACTION_RUN_COMMAND with extra 'command' to run a text command.
            """.trimIndent(),
            keywords = listOf("volume", "button", "wake word", "okay friday", "hey friday", "hotword", "trigger", "battery"),
            batteryWarning = "High battery impact when continuous Hands-Free Wake Phrase is turned on (keeps a foreground mic service active). Hardware volume triggers use virtually zero extra battery."
        ),
        HelpTopic(
            id = TOPIC_AI_PROVIDERS,
            title = "AI Providers (Gemini, ChatGPT, Grok, Claude, DeepSeek, Perplexity, Mistral, Ollama & Offline)",
            category = "AI & Models",
            summary = "Switch freely between Google Gemini, OpenAI ChatGPT, xAI Grok, Anthropic Claude, OpenRouter, DeepSeek, Perplexity, Mistral, Custom/Ollama servers, Pixel Gemini Nano, and Offline Gemma 4 / Qwen3.",
            body = """
                • Gemini (Google): Direct Google AI Studio key (3.5/3.6/4 Flash).
                • ChatGPT (OpenAI): Direct OpenAI key (GPT-5, GPT-5-mini, GPT-4.1, GPT-4o, o4-mini).
                • Grok (xAI): Direct xAI key (Grok 4, Grok 3, Grok 3 Mini).
                • Claude (Anthropic): Direct Anthropic key (Claude Sonnet 4.5, Opus 4.1, Haiku 3.5) with native tool calling.
                • OpenRouter: One key for 200+ models across every major lab.
                • DeepSeek, Perplexity & Mistral: Direct API keys for each provider.
                • Custom / Ollama: Point to any OpenAI-compatible server (Ollama, LM Studio, vLLM, Groq, Together).
                • Gemini Nano & Offline Models: 100% on-device offline AI with zero API key needed.
            """.trimIndent(),
            keywords = listOf("gemini", "chatgpt", "openai", "grok", "xai", "claude", "anthropic", "deepseek", "perplexity", "mistral", "ollama", "openrouter", "nano", "offline", "gemma")
        ),
        HelpTopic(
            id = TOPIC_OFFLINE_MODELS,
            title = "Offline Local Models (Gemma 4 E4B / E2B) & Resumable Downloads",
            category = "AI & Models",
            summary = "Download Gemma 4 E4B (~3.66 GB), Gemma 4 E2B (~2.58 GB), or Qwen3 0.6B (~332 MB) with automatic network-drop resume (HTTP Range), or import any local .litertlm file.",
            body = """
                • Resumable Downloads Across Network Changes:
                  Downloads use HTTP byte-range resumption (Range: bytes=...). If Wi-Fi switches to 5G or a connection resets, your partial download is preserved on disk and automatically resumes as soon as connectivity returns — never starting over from 0! You can also Pause & Resume manually anytime.

                • Model Sizing Guide:
                  - Gemma 4 E4B Instruct (~3.66 GB): Best offline quality; recommended for 12 GB+ RAM (Pixel 9 Pro XL).
                  - Gemma 4 E2B Instruct (~2.58 GB): Strong quality for 8 GB+ RAM phones.
                  - Qwen3 0.6B INT4 (~332 MB): Ultra-fast lightweight fallback for 4–6 GB RAM devices.

                • GPU vs CPU Accelerator & Sideloading:
                  Auto mode tries OpenCL GPU first and falls back to CPU automatically. Tap 'Import .litertlm File' to sideload any offline model bundle.
            """.trimIndent(),
            keywords = listOf("gemma 4", "e4b", "e2b", "qwen", "litert", "litertlm", "download", "resume", "connection reset", "huggingface", "gpu", "opencl", "ram", "offline"),
            batteryWarning = "High CPU/GPU power draw while generating responses with large local models (especially Gemma 4 E4B). Tap 'Unload RAM' when finished to free memory."
        ),
        HelpTopic(
            id = TOPIC_AI_MEMORY_DRIVE,
            title = "Onboard AI Learning Memory & Everyday Google Drive Folder Sync",
            category = "Memory & Backup",
            summary = "Separate single-file SQLite database (assistant_memory.db) that syncs straight to your everyday Google Drive (or Nextcloud/MEGA/Local folder) with ZERO OAuth or developer setup.",
            body = """
                This database is COMPLETELY SEPARATE from Settings Backup and stores ONLY what your AI learns (CONTACT_ALIAS, ROUTING_PREF, APP_RULE, GENERAL_FACT).

                • Zero-OAuth Everyday Google Drive Sync:
                  - Tap 'Save / Link to Google Drive' to choose any folder inside your Google Drive (using the Google accounts already signed into your phone — NO Google Cloud Console or developer OAuth needed!).
                  - Once linked, 'Backup Database Now' and 'Auto-Backup When New Memories Learned' (WorkManager) update that exact Google Drive file automatically!
                  - Or tap 'Choose Sync Folder' for Local Storage / SD Card / Nextcloud / Syncthing folders with automatic SharedMaster/ and per-device subfolder support + timestamped archives.

                • Single-File SQLite Safety (JournalMode.TRUNCATE):
                  Room uses TRUNCATE journal mode instead of WAL so all data stays inside one atomic assistant_memory.db file with zero -wal/-shm sidecar corruption across devices.
            """.trimIndent(),
            keywords = listOf("memory", "learning", "database", "room", "sqlite", "truncate", "google drive", "sync", "subfolder", "sharedmaster", "merge", "folder", "workmanager")
        ),
        HelpTopic(
            id = TOPIC_SETTINGS_BACKUP,
            title = "Settings & App Config Backup (Local, Drive, Nextcloud, MEGA)",
            category = "Memory & Backup",
            summary = "Export and restore ALL app settings — Telegram, OsmAnd + favorites, AI providers & keys, themes, triggers, TTS, gestures, bubbles, WebDAV, and per-app rules — with optional AES-256 encryption.",
            body = """
                Settings Backup saves 100% of your app preferences — including Telegram (delivery mode, auto-run, api_id, api_hash), OsmAnd (routing profile, auto-run, synced favorites & curated quick favorites), AI providers & API keys, themes/accent colors, triggers, TTS voice/speed/pitch, follow-up timing, camera gestures & finger actions, cutout pill dimensions, floating bubble sizes/colors/positions, Wear companion, WebDAV settings, and Apps-tab per-app rules (completely separate from the AI Learning Memory DB).

                • Supported Destinations:
                  - Local Storage & Cloud Apps (Android SAF): Pick Local Storage, Google Drive, Nextcloud, MEGA, OneDrive, Proton Drive, or Syncthing via Android's native document picker. You can also save a default backup folder for one-tap backups.
                  - Direct Nextcloud / WebDAV Sync: Enter your Nextcloud WebDAV URL (e.g., https://cloud.example.com/remote.php/dav/files/username), username, and an App Password (obfuscated) for one-tap upload/restore.
                  - Google Drive (AssistantBackups/SettingsBackups/): Available when signed into Google Drive.

                • Protecting Secrets (API Keys & Telegram Credentials):
                  'Include API Keys & Telegram Credentials' is ON by default so restoring onto a fresh install or second phone brings back Telegram api_id/api_hash and all AI API keys automatically. Set an Encryption Passphrase before exporting to cloud folders to protect the file with AES-256-GCM + PBKDF2, or toggle secrets OFF for a redacted shareable backup.
            """.trimIndent(),
            keywords = listOf("backup", "restore", "save", "export", "import", "telegram", "osmand", "favorites", "nextcloud", "webdav", "mega", "google drive", "local", "encrypt", "aes", "passphrase")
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
            summary = "Let the AI discover and trigger your Tasker tasks (passing %par1/%par2), or trigger Assistant's Assistant natively from Tasker as a Plugin action or broadcast.",
            body = """
                • Setup Requirements:
                  1. Install Tasker and open Tasker → Preferences → Misc → check 'Allow External Access'.
                  2. Tap 'Grant Tasker Perm' in Setup or Settings (requests official net.dinglisch.android.tasker.PERMISSION_RUN_TASKS, or grant instantly via Porter).
                  3. Tap 'Load Tasker Tasks' in Settings to verify your task list appears.
                  4. In Tasker, Assistant's Assistant also appears under Plugin → Assistant's Assistant Command.

                • Limitations Without Tasker:
                  If Tasker is not installed, all non-Tasker tools continue working normally; only Tasker task listing/execution is disabled.
            """.trimIndent(),
            keywords = listOf("tasker", "automation", "tasks", "par1", "external access", "permission", "plugin", "intent", "broadcast")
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
            title = "OsmAnd+ Navigation, Favorites & GPS Bias",
            category = "Integrations",
            summary = "Start turn-by-turn navigation in OsmAnd / OsmAnd+ using your synced OsmAnd Favorites (Home, Work, Cabin, etc.), addresses, or coordinates.",
            body = """
                • OsmAnd Favorites as Destinations:
                  In Settings → OsmAnd Navigation, tap 'Sync from OsmAnd (Porter)' to auto-import your live OsmAnd favorites directly, OR tap 'Import favorites.gpx / .osf' (exported from OsmAnd → My Places → Favorites → Share), OR add favorites manually. Once synced, say "Navigate to Home" or "List my OsmAnd favorites" and the AI routes directly to the favorite's exact GPS coordinates!

                • Supported Commands:
                  "Navigate to [favorite or place] with OsmAnd", "Route to [address] using motorcycle profile", "List my OsmAnd favorites", "Pause navigation", "Stop navigation", "Mute voice guidance".

                • GPS Bias:
                  Granting optional Location permission lets Assistant's Assistant pass your current coordinates as search bias so OsmAnd finds nearby POIs accurately.
            """.trimIndent(),
            keywords = listOf("osmand", "favorites", "favourites", "gpx", "osf", "navigation", "gps", "profile", "motorcycle", "car", "route", "directions")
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
        ),
        HelpTopic(
            id = TOPIC_WEAR_WATCH,
            title = "Pixel Watch 3 / Wear OS Integration (No Sideloading)",
            category = "Integrations",
            summary = "Use Assistant's Assistant from your Pixel Watch 3 via Wear OS interactive voice-reply notifications — zero watch sideloading or ADB required.",
            body = """
                • How It Works Without Sideloading:
                  Wear OS automatically mirrors Android notifications that include WearableExtender + RemoteInput voice dictation. When you enable 'Pixel Watch 3 / Wear OS Bridge' in Settings, your phone posts an interactive Assistant card directly to your watch.

                • Setup in 2 Minutes:
                  1. Turn ON 'Pixel Watch 3 / Wear OS Bridge' in Settings (and grant Notification permission).
                  2. On your phone, open the Google Pixel Watch app → Notifications → enable Assistant's Assistant.
                  3. Swipe up on your Pixel Watch 3, open the Assistant's Assistant notification, and tap 'Ask Assistant' to speak using your watch's microphone!
                  4. Your phone processes the command in the background and pushes the reply straight back to your watch with a 'Reply' button for follow-up questions, plus one-tap 'Listen on Phone', 'Flashlight', and 'Stop / Mute' buttons.

                • Want a Watch Tile Later Without Sideloading?
                  Because Wear OS requires a Play Store app (or ADB sideloading) for native watch Tiles/Complications, you can optionally install 'AutoWear' from Google Play on your watch and connect it to Tasker → Plugin → Assistant's Assistant Command for one-tap watch Tiles!
            """.trimIndent(),
            keywords = listOf("pixel watch", "watch", "wear", "wear os", "wrist", "sideload", "tile", "autowear", "reply")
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
