package com.assistant.gemini.apps

import android.content.Context
import android.content.Intent
import com.assistant.gemini.data.AppInteractionConfig
import com.assistant.gemini.data.AppInteractionMode
import com.assistant.gemini.data.AppPreferences

data class InstalledAppEntry(
    val packageName: String,
    val displayName: String,
    val isBuiltInIntegration: Boolean,
    val builtInTag: String?,
    val config: AppInteractionConfig
)

/**
 * Loads installed launchable Android apps and merges them with the user's saved per-app selection
 * checkboxes and direct interaction settings.
 */
class InstalledAppsRepository(
    private val context: Context,
    private val preferences: AppPreferences
) {
    fun loadInstalledApps(): List<InstalledAppEntry> {
        val pm = context.packageManager
        val saved = preferences.getAppConfigs()
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(mainIntent, 0)

        val seenPackages = HashSet<String>()
        val entries = mutableListOf<InstalledAppEntry>()

        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seenPackages.add(pkg)) continue

            val label = runCatching { info.loadLabel(pm).toString().trim() }
                .getOrDefault(pkg)
                .ifBlank { pkg }

            val builtInTag = builtInTagFor(pkg)
            val existing = saved[pkg]
            val effectiveRequireConfirm = !preferences.isAutoRunAllowedForPackage(pkg)
            val config = existing?.copy(
                displayName = label,
                requireConfirmation = if (builtInTag != null) effectiveRequireConfirm else existing.requireConfirmation
            ) ?: AppInteractionConfig(
                packageName = pkg,
                displayName = label,
                enabled = builtInTag != null,
                interactionMode = if (builtInTag != null) {
                    AppInteractionMode.DIRECT_INTEGRATION
                } else {
                    AppInteractionMode.AUTO
                },
                requireConfirmation = effectiveRequireConfirm
            )

            entries += InstalledAppEntry(
                packageName = pkg,
                displayName = label,
                isBuiltInIntegration = builtInTag != null,
                builtInTag = builtInTag,
                config = config
            )
        }

        return entries.sortedWith(
            compareByDescending<InstalledAppEntry> { it.config.enabled }
                .thenByDescending { it.isBuiltInIntegration }
                .thenBy { it.displayName.lowercase() }
        )
    }

    /**
     * Resolves a human-spoken app name or user-configured alias to an installed package.
     */
    fun resolvePackageForQuery(query: String): Pair<String, String>? {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return null

        val apps = loadInstalledApps()

        // 1. Exact alias match among enabled apps
        apps.firstOrNull { entry ->
            entry.config.enabled && splitAliases(entry.config.aliases).any { it == needle }
        }?.let { return it.packageName to it.displayName }

        // 2. Exact display name match (prefer enabled apps)
        apps.firstOrNull { it.config.enabled && it.displayName.lowercase() == needle }
            ?.let { return it.packageName to it.displayName }
        apps.firstOrNull { it.displayName.lowercase() == needle }
            ?.let { return it.packageName to it.displayName }

        // 3. Partial alias or name match
        apps.firstOrNull { entry ->
            splitAliases(entry.config.aliases).any { it.contains(needle) || needle.contains(it) }
        }?.let { return it.packageName to it.displayName }

        apps.firstOrNull { it.config.enabled && it.displayName.lowercase().contains(needle) }
            ?.let { return it.packageName to it.displayName }
        apps.firstOrNull { it.displayName.lowercase().contains(needle) }
            ?.let { return it.packageName to it.displayName }

        return null
    }

    companion object {
        fun builtInTagFor(packageName: String): String? = when (packageName) {
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thunderdog.challegram" -> "Telegram"

            "net.osmand.plus",
            "net.osmand",
            "net.osmand.dev" -> "OsmAnd"

            "net.dinglisch.android.taskerm",
            "net.dinglisch.android.tasker" -> "Tasker"

            "eu.darken.porter",
            "moe.shizuku.privileged.api" -> "Porter / Shizuku"

            else -> null
        }

        fun splitAliases(raw: String): List<String> =
            raw.split(",", ";", "\n")
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
    }
}
