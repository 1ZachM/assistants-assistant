package com.assistant.gemini.navigation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import androidx.core.content.ContextCompat

data class OsmAndResult(
    val success: Boolean,
    val message: String,
    val launchedUri: String? = null
)

class OsmAndController(private val context: Context) {

    companion object {
        val OSMAND_PACKAGES = listOf(
            "net.osmand.plus",
            "net.osmand",
            "net.osmand.dev"
        )
    }

    fun findInstalledPackage(): String? {
        val pm = context.packageManager
        for (pkg in OSMAND_PACKAGES) {
            val installed = runCatching {
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    fun isInstalled(): Boolean = findInstalledPackage() != null

    fun navigateTo(
        destination: String,
        profile: String = "car",
        showSearchResults: Boolean = false,
        latitude: Double? = null,
        longitude: Double? = null
    ): OsmAndResult {
        val installedPkg = findInstalledPackage()
            ?: return OsmAndResult(
                success = false,
                message = "OsmAnd is not installed on this phone. Install OsmAnd or OsmAnd+ first."
            )

        val normalizedProfile = OsmAndUriBuilder.normalizeProfile(profile)
        val primaryUriString = if (latitude != null && longitude != null) {
            OsmAndUriBuilder.buildNavigateCoordinatesUri(
                destLat = latitude,
                destLon = longitude,
                destName = destination,
                profile = normalizedProfile,
                force = true
            )
        } else {
            val lastLoc = getLastKnownLocationIfPermitted()
            OsmAndUriBuilder.buildNavigateSearchUri(
                destinationQuery = destination,
                profile = normalizedProfile,
                force = true,
                showSearchResults = showSearchResults,
                searchLat = lastLoc?.latitude,
                searchLon = lastLoc?.longitude
            )
        }

        if (launchIntent(primaryUriString, installedPkg)) {
            return OsmAndResult(
                success = true,
                message = "Starting OsmAnd ($normalizedProfile) navigation to $destination.",
                launchedUri = primaryUriString
            )
        }

        // Fallback to standard geo: URI explicitly targeted to OsmAnd
        val fallbackUriString = OsmAndUriBuilder.buildGeoFallbackUri(destination, latitude, longitude)
        if (launchIntent(fallbackUriString, installedPkg)) {
            return OsmAndResult(
                success = true,
                message = "Opened $destination in OsmAnd.",
                launchedUri = fallbackUriString
            )
        }

        return OsmAndResult(
            success = false,
            message = "Could not launch OsmAnd navigation intent for $destination."
        )
    }

    fun controlNavigation(action: String): OsmAndResult {
        val installedPkg = findInstalledPackage()
            ?: return OsmAndResult(false, "OsmAnd is not installed.")

        val uriString = OsmAndUriBuilder.buildControlUri(action)
            ?: return OsmAndResult(false, "Unsupported OsmAnd action: $action")

        return if (launchIntent(uriString, installedPkg)) {
            OsmAndResult(
                success = true,
                message = "Sent '$action' command to OsmAnd.",
                launchedUri = uriString
            )
        } else {
            OsmAndResult(
                success = false,
                message = "OsmAnd did not handle the '$action' command."
            )
        }
    }

    private fun launchIntent(uriString: String, packageName: String): Boolean {
        val uri = Uri.parse(uriString)
        val targetedIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pm = context.packageManager
        val canResolveTargeted = pm.queryIntentActivities(
            targetedIntent,
            PackageManager.MATCH_DEFAULT_ONLY
        ).isNotEmpty()

        val intentToStart = if (canResolveTargeted) {
            targetedIntent
        } else {
            Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        return runCatching {
            if (pm.queryIntentActivities(intentToStart, PackageManager.MATCH_DEFAULT_ONLY).isEmpty()) {
                return false
            }
            context.startActivity(intentToStart)
            true
        }.getOrDefault(false)
    }

    private fun getLastKnownLocationIfPermitted(): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        return providers.mapNotNull { provider ->
            runCatching {
                @Suppress("MissingPermission")
                lm.getLastKnownLocation(provider)
            }.getOrNull()
        }.maxByOrNull { it.time }
    }
}
