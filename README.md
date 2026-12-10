# Assistant's Assistant (Android)

An Android Kotlin + Jetpack Compose voice assistant powered by **Android Speech-to-Text → Gemini or OpenRouter Function Calling → Android Text-to-Speech**, with dual Telegram support (**TDLib** + **AccessibilityService**), **OsmAnd** turn-by-turn navigation, an **in-app First-Run Prerequisite Setup Wizard**, and **in-app GitHub Release update checking**.

## Features

1. **First-Run Prerequisite Setup Wizard (Built Into the App)**
   - Automatically launches on first run (and can be re-opened anytime via **Guide** or **Settings → Open Guided Setup Wizard**).
   - Walks through all 5 prerequisites with live status checks and direct Android settings shortcuts:
     1. Microphone permission (+ optional GPS bias for OsmAnd)
     2. AI Provider & API Key (**Gemini** or **OpenRouter**)
     3. Telegram (**TDLib** login + **Android 13+ Restricted Settings / Accessibility** one-tap buttons)
     4. OsmAnd detection, routing profile, and launch test
     5. Live readiness checklist & voice command examples

2. **Flexible AI Backend (Gemini OR OpenRouter)**
   - **Gemini (Google AI Studio):** Direct REST calls (`gemini-2.5-flash`, `gemini-2.5-pro`, `gemini-2.0-flash`).
   - **OpenRouter:** Unified API token (`sk-or-...`) using OpenRouter's OpenAI-compatible tool-calling endpoint (`google/gemini-2.5-flash`, `anthropic/claude-sonnet-4`, `openai/gpt-4o-mini`, `meta-llama/llama-3.3-70b-instruct`, or any custom OpenRouter model slug).

3. **Confirmation Policy**
   - Telegram messages **always ask for confirmation by default** (spoken *"Yes"* / *"No"* with auto-reopened mic, or **Confirm & Send / Cancel** buttons).
   - Saying **"send immediately"**, **"without asking"**, or **"skip confirmation"** bypasses confirmation and sends right away.

4. **Dual Telegram Engines**
   - **Option A — TDLib (`io.github.tdlib-android`):** Direct Telegram Client API (instant delivery, works even when locked).
   - **Option B — Android `AccessibilityService`:** Automates the installed Telegram app on screen + general cross-app UI actions (`read_screen`, `click`, `type`, `scroll`, `back`, `home`).
   - **Auto Mode (Default):** Uses TDLib when signed in, with automatic fallback to Accessibility.

5. **OsmAnd Navigation**
   - Uses OsmAnd's official `osmand.api://navigate_search` (works offline with OsmAnd maps) and `osmand.api://navigate` (explicit coordinates), with `geo:` fallback targeted to `net.osmand.plus` / `net.osmand`.
   - Supports travel profiles (`car`, `pedestrian`, `bicycle`, `hiking`, `motorcycle`, `truck`, `boat`) and navigation controls (`stop`, `pause`, `resume`, `mute`, `unmute`).

6. **Compact `arm64-v8a` APK & Easy Updates**
   - Packages only `arm64-v8a` native TDLib binaries (~33 MB debug APK, even smaller signed release APK).
   - **GitHub Actions CI (`.github/workflows/android-build.yml`)** automatically runs unit tests, builds an APK artifact on every push, and publishes a **GitHub Release** with the APK attached whenever a `v*` tag (e.g. `v1.0.1`, `v1.1.0`) is pushed.
   - **In-app Updater:** Go to **Settings → App Updates (GitHub) → Check for Updates** to download newer releases straight on your phone (also compatible with **Obtainium**).

## Seamless In-Place Upgrades (Optional Release Keystore)

Android allows upgrading an installed APK **in place (keeping your API keys & TDLib session)** only when the new APK is signed with the same key and has a higher `versionCode`.

To enable consistent signed CI releases on GitHub Actions:
1. Generate a keystore once locally:
   ```bash
   keytool -genkey -v -keystore release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias assistant
   ```
2. Add these 4 GitHub Repository Secrets (**Settings → Secrets and variables → Actions**):
   - `SIGNING_KEYSTORE_BASE64`: output of `base64 -w0 release.jks`
   - `SIGNING_KEYSTORE_PASSWORD`: your keystore password
   - `SIGNING_KEY_ALIAS`: `assistant`
   - `SIGNING_KEY_PASSWORD`: your key password

Once added, every tagged release (`v1.0.1`, `v1.1.0`, ...) automatically builds a minified, signed `arm64-v8a` release APK that upgrades seamlessly over the previous version.

## Local Build & Tests

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
