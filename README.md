# Assistant's Assistant (Android)

An Android Kotlin + Jetpack Compose voice assistant powered by **Android Speech-to-Text → Gemini (3.5+/4) or OpenRouter Function Calling → Android Text-to-Speech**, with **hardware button & customizable voice wake triggers**, an **Apps & Controls tab** for per-app interaction settings, **Tasker** automation tools, **Porter / Shizuku** ADB privileged control, dual **Telegram** support (**TDLib** + **AccessibilityService**), **OsmAnd** turn-by-turn navigation, an **in-app Setup Wizard**, and **in-app GitHub Release update checking**.

## Features

1. **Hardware Button, Voice Wake & Conversational Follow-Up Timing**
   - **Hardware button trigger** (works system-wide via AccessibilityService, plus in-app fallback): Double-tap Volume Up, Double-tap Volume Down, Long-press Volume Up, Long-press Volume Down, or Volume Up + Down chord.
   - **Hands-free voice wake phrase** (foreground microphone listener): Customize any wake name or comma-separated phrases (e.g. `"okay friday, hey friday"`, `"hey jarvis"`, `"computer"`). Automatically releases its `SpeechRecognizer` whenever you tap the mic button or trigger active capture so it never conflicts with `ERROR_RECOGNIZER_BUSY`.
   - **Conversational Follow-Up Timing:** Inline timing selector right above the input/speech bar (`Off`, `5s`, `8s`, `12s`, `15s`, `20s`, `30s`) automatically reopens the mic after replies for natural multi-turn conversations (say `"thanks"` or `"that's all"` to end).
   - **TTS Voice Controls:** Adjust **TTS Speed**, **TTS Pitch**, and pick any installed Android **TTS Voice** (local or network) in **Settings → Voice, TTS & Conversation Timing**.
   - **External / Tasker Broadcast Triggers:** Trigger voice listening (`com.assistant.gemini.ACTION_TRIGGER_VOICE`) or run a text command (`com.assistant.gemini.ACTION_RUN_COMMAND` with extra `command`).

2. **Apps Tab (Checkbox Selection & Direct Per-App Settings)**
   - Bottom tabs: **Assistant**, **Apps**, **Settings** (Telegram configuration lives in **Settings → Telegram & Accessibility**).
   - Select any installed Android app with checkboxes and expand it to configure its **Interaction Mode** (`Auto`, `Direct Integration`, `Accessibility UI`, `Porter (ADB/Shell)`, `Launch Only`), **Voice Aliases**, **Custom AI Instructions**, confirmation toggle, and quick actions (`Open App`, `App Info`, `Force Stop (Porter)`).

3. **Flexible AI Backend (Gemini 3.5+/4 OR OpenRouter)**
   - **Gemini (Google AI Studio):** Updated presets (`gemini-3.5-flash-lite`, `gemini-3.5-flash`, `gemini-3.6-flash`, `gemini-4-hydrogen`, `gemini-2.5-flash-lite`) plus a **Custom Gemini Model ID** field, with native `thoughtSignature` preservation for Gemini 3.5+/4 multi-turn tool calling.
   - **OpenRouter:** Unified API token (`sk-or-...`) using OpenRouter's OpenAI-compatible tool-calling endpoint (`google/gemini-3.5-flash-lite`, `google/gemini-3.6-flash`, `anthropic/claude-sonnet-4`, `openai/gpt-4o-mini`, `meta-llama/llama-3.3-70b-instruct`, or any custom slug).

4. **Tasker Integration**
   - AI tools `list_tasker_tasks` and `run_tasker_task` (with `%par1`, `%par2`, and custom local variables).
   - Enable **Allow External Access** in **Tasker → Preferences → Misc** to let the AI discover and trigger your tasks.
   - Also supports triggering Assistant's Assistant *from* Tasker via broadcast intents.

5. **Porter & Shizuku Compatibility (Privileged ADB/Root Control)**
   - Built with native **Porter SDK (`0.9.1`)** + **Shizuku compatibility** (`shizuku-compat`).
   - AI tool `porter_device_action` supports Wi-Fi/Bluetooth toggles, Android `settings get/put`, force-stopping/launching apps, `input tap/swipe/text/keyevent`, package listing, and shell commands (with configurable Yes/No confirmation for mutating/shell actions).
   - Includes a one-tap **Enable Accessibility via Porter** helper in Settings.

6. **Built-In Error Log & Bug Reporting System**
   - Persistent ring-buffer error/activity log + uncaught crash capture in **Settings → Error Log & Bug Report** (with live `Errors: N` shortcut pill on the main screen).
   - Automatically redacts API keys, Bearer tokens, and secrets before saving or exporting.
   - Filter logs (`Errors`, `Warn+`, `All`), copy or share a Markdown diagnostic report, or open a pre-filled **GitHub Bug Report** with one tap.

7. **Confirmation Policy, Dual Telegram Engines & OsmAnd Navigation**
   - Telegram messages (and mutating Porter commands when enabled) **ask for confirmation by default**; saying **"send immediately"**, **"run immediately"**, or **"without asking"** bypasses confirmation.
   - **Telegram** (in **Settings → Telegram & Accessibility**): TDLib direct API + Android `AccessibilityService` UI fallback.
   - **OsmAnd:** Official `osmand.api://navigate_search` & `osmand.api://navigate` with `geo:` fallback and voice navigation controls (`stop`, `pause`, `resume`, `mute`, `unmute`).

8. **Theme Picker, Pure OLED Black & Custom Color Picker**
   - Switch live between **System**, **Dark**, **OLED Black** (`#000000`), and **Light** themes in **Settings → Appearance, Theme & Colors**, plus a dedicated **Pure OLED Black** toggle.
   - Choose from 10 accent color presets or dial in any custom accent with the **HSV + Hex color picker** (with automatic WCAG text contrast).

9. **Compact `arm64-v8a` Signed Release APK & GitHub Updates**
   - Packages only `arm64-v8a` native binaries into a consistently signed release APK (`assistants-assistant-vX.Y.Z-arm64.apk`) for seamless in-place upgrades.
   - **GitHub Actions CI (`.github/workflows/android-build.yml`)** runs unit tests, builds an APK artifact on every push, and publishes a **GitHub Release** with the APK attached whenever a `v*` tag is pushed.
   - **In-app Updater:** **Settings → App Updates (GitHub) → Check for Updates** downloads newer releases directly on your phone.

## Local Build & Tests

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License

Copyright (C) 2026 1ZachM

This program is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0** as published by the Free Software Foundation. See the [LICENSE](LICENSE) file for the full license text.

