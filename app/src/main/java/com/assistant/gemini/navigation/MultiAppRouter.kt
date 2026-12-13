package com.assistant.gemini.navigation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.assistant.gemini.apps.InstalledAppsRepository
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.telegram.TelegramRouter

data class MultiAppActionResult(
    val success: Boolean,
    val message: String,
    val targetApp: String,
    val launchedUri: String? = null
)

/**
 * Unified router for multi-app navigation (OsmAnd+, Google Maps, Waze, Organic Maps, Magic Earth,
 * or any installed nav app) and multi-service messaging (Telegram, SMS / Google Messages, WhatsApp,
 * Signal, Discord, etc.).
 */
class MultiAppRouter(
    private val context: Context,
    private val osmAndController: OsmAndController,
    private val osmAndFavoritesRepository: OsmAndFavoritesRepository,
    private val telegramRouter: TelegramRouter,
    private val installedAppsRepository: InstalledAppsRepository
) {

    fun detectInstalledNavApps(): List<String> {
        val detected = mutableListOf<String>()
        if (osmAndController.isInstalled()) detected += "OsmAnd+"
        val known = listOf(
            "com.google.android.apps.maps" to "Google Maps",
            "com.waze" to "Waze",
            "app.organicmaps" to "Organic Maps",
            "com.generalmagic.magicearth" to "Magic Earth"
        )
        known.forEach { (pkg, label) ->
            if (isPackageInstalled(pkg)) detected += label
        }
        return detected.ifEmpty { listOf("OsmAnd+", "Google Maps") }
    }

    fun detectInstalledMessagingServices(): List<String> {
        val detected = mutableListOf<String>()
        val known = listOf(
            listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram") to "Telegram",
            listOf("com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging") to "SMS",
            listOf("com.whatsapp") to "WhatsApp",
            listOf("org.thoughtcrime.securesms") to "Signal"
        )
        known.forEach { (pkgs, label) ->
            if (pkgs.any { isPackageInstalled(it) }) detected += label
        }
        if ("SMS" !in detected) detected += "SMS"
        return detected.ifEmpty { listOf("Telegram", "SMS") }
    }

    fun navigateWithApp(
        destination: String,
        appName: String,
        profile: String = "car",
        latitude: Double? = null,
        longitude: Double? = null
    ): MultiAppActionResult {
        val normalizedApp = appName.trim().lowercase()

        // Resolve synced OsmAnd Favorite coordinates so even Google Maps / Waze can route to your saved favorites!
        val matchedFav = if (latitude == null || longitude == null) {
            osmAndFavoritesRepository.findBestMatch(destination)
        } else {
            null
        }
        val effectiveLat = latitude ?: matchedFav?.latitude
        val effectiveLon = longitude ?: matchedFav?.longitude
        val effectiveName = matchedFav?.name ?: destination

        // 1. OsmAnd / OsmAnd+
        if (normalizedApp.contains("osmand") || normalizedApp.contains("osm and")) {
            val res = osmAndController.navigateTo(
                destination = effectiveName,
                profile = profile,
                latitude = effectiveLat,
                longitude = effectiveLon
            )
            return MultiAppActionResult(
                success = res.success,
                message = res.message,
                targetApp = "OsmAnd+",
                launchedUri = res.launchedUri
            )
        }

        // 2. Google Maps
        if (normalizedApp.contains("google") || normalizedApp == "maps" || normalizedApp.contains("gmap")) {
            val mode = when (profile.lowercase()) {
                "pedestrian", "walk", "walking", "hiking" -> "w"
                "bicycle", "bike", "cycling" -> "b"
                "motorcycle" -> "d"
                else -> "d"
            }
            val queryPart = if (effectiveLat != null && effectiveLon != null) {
                "$effectiveLat,$effectiveLon"
            } else {
                Uri.encode(effectiveName)
            }
            val navUri = "google.navigation:q=$queryPart&mode=$mode"
            val launched = launchViewUri(navUri, "com.google.android.apps.maps")
                || launchViewUri(buildGeoUri(effectiveName, effectiveLat, effectiveLon), "com.google.android.apps.maps")
            return if (launched) {
                MultiAppActionResult(
                    success = true,
                    message = "Starting Google Maps navigation to $effectiveName.",
                    targetApp = "Google Maps",
                    launchedUri = navUri
                )
            } else {
                MultiAppActionResult(
                    success = false,
                    message = "Google Maps is not installed or could not open navigation to $effectiveName.",
                    targetApp = "Google Maps"
                )
            }
        }

        // 3. Waze
        if (normalizedApp.contains("waze")) {
            val wazeUri = if (effectiveLat != null && effectiveLon != null) {
                "https://waze.com/ul?ll=$effectiveLat,$effectiveLon&navigate=yes"
            } else {
                "https://waze.com/ul?q=${Uri.encode(effectiveName)}&navigate=yes"
            }
            val launched = launchViewUri(wazeUri, "com.waze")
            return if (launched) {
                MultiAppActionResult(
                    success = true,
                    message = "Starting Waze navigation to $effectiveName.",
                    targetApp = "Waze",
                    launchedUri = wazeUri
                )
            } else {
                MultiAppActionResult(
                    success = false,
                    message = "Waze is not installed on this phone.",
                    targetApp = "Waze"
                )
            }
        }

        // 4. Organic Maps / Magic Earth / any other installed map app via geo: URI
        val resolvedPkg = when {
            normalizedApp.contains("organic") -> "app.organicmaps"
            normalizedApp.contains("magic earth") -> "com.generalmagic.magicearth"
            else -> installedAppsRepository.resolvePackageForQuery(appName)?.first
        }
        val geoUri = buildGeoUri(effectiveName, effectiveLat, effectiveLon)
        val launched = launchViewUri(geoUri, resolvedPkg)
        return if (launched) {
            MultiAppActionResult(
                success = true,
                message = "Opening navigation to $effectiveName in $appName.",
                targetApp = appName,
                launchedUri = geoUri
            )
        } else {
            MultiAppActionResult(
                success = false,
                message = "Could not launch navigation to $effectiveName in $appName.",
                targetApp = appName
            )
        }
    }

    suspend fun sendMessageWithService(
        recipient: String,
        message: String,
        service: String,
        requestedMethod: String? = null
    ): MultiAppActionResult {
        val svcLower = service.trim().lowercase()

        // 1. Telegram
        if (svcLower.contains("telegram") || svcLower == "tg") {
            val res = telegramRouter.sendMessage(
                recipient = recipient,
                message = message,
                requestedMethod = requestedMethod
            )
            return MultiAppActionResult(
                success = res.success,
                message = res.message,
                targetApp = "Telegram"
            )
        }

        // 2. SMS / Google Messages
        if (svcLower == "sms" || svcLower.contains("message") || svcLower.contains("rcs") || svcLower.contains("text")) {
            val digitsOnly = recipient.filter { it.isDigit() || it == '+' }
            val hasPhoneNumber = digitsOnly.count { it.isDigit() } >= 7
            val uri = if (hasPhoneNumber) Uri.parse("smsto:$digitsOnly") else Uri.parse("smsto:")
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                putExtra("sms_body", message)
                if (!hasPhoneNumber) {
                    putExtra("address", recipient)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            return if (opened) {
                val note = if (hasPhoneNumber) {
                    "Opened SMS composer for $recipient with your message ready."
                } else {
                    "Opened Messages with your text ready — select $recipient to send."
                }
                MultiAppActionResult(success = true, message = note, targetApp = "SMS")
            } else {
                MultiAppActionResult(
                    success = false,
                    message = "Could not open an SMS / Messages app on this phone.",
                    targetApp = "SMS"
                )
            }
        }

        // 3. WhatsApp
        if (svcLower.contains("whatsapp") || svcLower.contains("whats app")) {
            val digitsOnly = recipient.filter { it.isDigit() }
            val intent = if (digitsOnly.length >= 10) {
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$digitsOnly&text=${Uri.encode(message)}")
                ).apply {
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage("com.whatsapp")
                    putExtra(Intent.EXTRA_TEXT, message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            val opened = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            return if (opened) {
                MultiAppActionResult(
                    success = true,
                    message = "Opened WhatsApp with your message for $recipient ready to send.",
                    targetApp = "WhatsApp"
                )
            } else {
                MultiAppActionResult(
                    success = false,
                    message = "WhatsApp is not installed or could not be opened.",
                    targetApp = "WhatsApp"
                )
            }
        }

        // 4. Signal / Discord / Slack / any other installed messaging app via ACTION_SEND
        val pkg = when {
            svcLower.contains("signal") -> "org.thoughtcrime.securesms"
            svcLower.contains("discord") -> "com.discord"
            svcLower.contains("slack") -> "com.Slack"
            else -> installedAppsRepository.resolvePackageForQuery(service)?.first
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            if (!pkg.isNullOrBlank()) setPackage(pkg)
            putExtra(Intent.EXTRA_TEXT, message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(sendIntent); true }.getOrDefault(false)
        return if (opened) {
            MultiAppActionResult(
                success = true,
                message = "Opened $service with your message for $recipient ready to send.",
                targetApp = service
            )
        } else {
            AppLogger.warn("MultiAppRouter", "No messaging app found for service='$service'")
            MultiAppActionResult(
                success = false,
                message = "Could not open $service to message $recipient.",
                targetApp = service
            )
        }
    }

    private fun buildGeoUri(name: String, lat: Double?, lon: Double?): String =
        if (lat != null && lon != null) {
            "geo:$lat,$lon?q=$lat,$lon(${Uri.encode(name)})"
        } else {
            "geo:0,0?q=${Uri.encode(name)}"
        }

    private fun launchViewUri(uriString: String, packageName: String?): Boolean {
        val uri = Uri.parse(uriString)
        val pm = context.packageManager
        if (!packageName.isNullOrBlank()) {
            val targeted = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (pm.queryIntentActivities(targeted, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()) {
                return runCatching { context.startActivity(targeted); true }.getOrDefault(false)
            }
        }
        val generic = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            if (pm.queryIntentActivities(generic, PackageManager.MATCH_DEFAULT_ONLY).isEmpty()) return false
            context.startActivity(generic)
            true
        }.getOrDefault(false)
    }

    private fun isPackageInstalled(packageName: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)
}
