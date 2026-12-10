package com.assistant.gemini.porter

/**
 * Builds well-formed ADB shell commands for Porter / Shizuku execution and classifies whether an
 * action mutates device state (for confirmation policy).
 */
object PorterCommandBuilder {

    private val ALLOWED_NAMESPACES = setOf("system", "secure", "global")
    private val SAFE_IDENTIFIER = Regex("^[a-zA-Z0-9._:/-]+$")

    fun isMutatingAction(action: String): Boolean {
        return when (action.trim().lowercase()) {
            "get_setting", "list_packages", "whoami" -> false
            else -> true
        }
    }

    fun buildCommand(
        action: String,
        command: String? = null,
        packageName: String? = null,
        namespace: String? = null,
        settingKey: String? = null,
        settingValue: String? = null,
        x: Int? = null,
        y: Int? = null,
        x2: Int? = null,
        y2: Int? = null,
        durationMs: Int? = null,
        text: String? = null,
        keycode: String? = null,
        enabled: Boolean? = null
    ): Result<String> {
        return when (action.trim().lowercase()) {
            "shell" -> {
                val raw = command?.trim().orEmpty()
                if (raw.isEmpty()) Result.failure(IllegalArgumentException("Missing shell command."))
                else Result.success(raw)
            }

            "whoami" -> Result.success("id")

            "list_packages" -> Result.success("pm list packages -3 | sed 's/^package://' | sort")

            "launch_app" -> {
                val pkg = packageName?.trim().orEmpty()
                if (!isValidIdentifier(pkg)) {
                    Result.failure(IllegalArgumentException("Invalid package_name: $pkg"))
                } else {
                    Result.success("monkey -p $pkg -c android.intent.category.LAUNCHER 1")
                }
            }

            "force_stop_app" -> {
                val pkg = packageName?.trim().orEmpty()
                if (!isValidIdentifier(pkg)) {
                    Result.failure(IllegalArgumentException("Invalid package_name: $pkg"))
                } else {
                    Result.success("am force-stop $pkg")
                }
            }

            "tap" -> {
                if (x == null || y == null) {
                    Result.failure(IllegalArgumentException("tap requires x and y coordinates."))
                } else {
                    Result.success("input tap $x $y")
                }
            }

            "swipe" -> {
                if (x == null || y == null || x2 == null || y2 == null) {
                    Result.failure(IllegalArgumentException("swipe requires x, y, x2, and y2 coordinates."))
                } else {
                    val dur = (durationMs ?: 300).coerceIn(50, 3000)
                    Result.success("input swipe $x $y $x2 $y2 $dur")
                }
            }

            "input_text" -> {
                val raw = text.orEmpty()
                if (raw.isEmpty()) {
                    Result.failure(IllegalArgumentException("input_text requires non-empty text."))
                } else {
                    // Android `input text` interprets %s as space; single-quote escape for shell
                    val formatted = raw.replace(" ", "%s")
                    Result.success("input text ${shellQuote(formatted)}")
                }
            }

            "keyevent" -> {
                val key = keycode?.trim().orEmpty()
                if (!isValidIdentifier(key)) {
                    Result.failure(IllegalArgumentException("Invalid keycode: $key"))
                } else {
                    Result.success("input keyevent $key")
                }
            }

            "get_setting" -> {
                val ns = namespace?.trim()?.lowercase().orEmpty()
                val key = settingKey?.trim().orEmpty()
                if (ns !in ALLOWED_NAMESPACES) {
                    Result.failure(IllegalArgumentException("namespace must be system, secure, or global."))
                } else if (!isValidIdentifier(key)) {
                    Result.failure(IllegalArgumentException("Invalid setting_key: $key"))
                } else {
                    Result.success("settings get $ns $key")
                }
            }

            "put_setting" -> {
                val ns = namespace?.trim()?.lowercase().orEmpty()
                val key = settingKey?.trim().orEmpty()
                val value = settingValue?.trim().orEmpty()
                if (ns !in ALLOWED_NAMESPACES) {
                    Result.failure(IllegalArgumentException("namespace must be system, secure, or global."))
                } else if (!isValidIdentifier(key)) {
                    Result.failure(IllegalArgumentException("Invalid setting_key: $key"))
                } else {
                    Result.success("settings put $ns $key ${shellQuote(value)}")
                }
            }

            "toggle_wifi" -> {
                val state = if (enabled == true) "enable" else "disable"
                Result.success("svc wifi $state")
            }

            "toggle_bluetooth" -> {
                val state = if (enabled == true) "enable" else "disable"
                Result.success("svc bluetooth $state")
            }

            else -> Result.failure(IllegalArgumentException("Unsupported Porter action: $action"))
        }
    }

    /**
     * Generates a safe ADB shell command that appends our AccessibilityService to
     * `enabled_accessibility_services` without wiping other enabled services.
     */
    fun buildEnableAccessibilityCommand(componentName: String): String {
        val quoted = shellQuote(componentName)
        return "CUR=$(settings get secure enabled_accessibility_services); " +
            "if [ -z \"\$CUR\" ] || [ \"\$CUR\" = \"null\" ]; then " +
            "settings put secure enabled_accessibility_services $quoted; " +
            "elif ! echo \"\$CUR\" | grep -Fq $quoted; then " +
            "settings put secure enabled_accessibility_services \"\$CUR:$componentName\"; fi; " +
            "settings put secure accessibility_enabled 1"
    }

    fun shellQuote(raw: String): String = "'" + raw.replace("'", "'\"'\"'") + "'"

    private fun isValidIdentifier(value: String): Boolean =
        value.isNotBlank() && SAFE_IDENTIFIER.matches(value)
}
