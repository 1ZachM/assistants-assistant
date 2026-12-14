package com.assistant.gemini.navigation

import android.content.Context
import android.net.Uri
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.porter.PorterController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

@Serializable
data class OsmAndFavorite(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val category: String = "",
    val address: String = "",
    val description: String = ""
)

/**
 * Stores, syncs, imports, and fuzzy-matches OsmAnd Favorites so the AI can navigate directly
 * to any saved OsmAnd Favorite (e.g. "Home", "Work", "Cabin", "Mom") using exact GPS coordinates
 * (`osmand.api://navigate?lat=...&lon=...&name=...`) instead of failing map text search!
 *
 * Sync methods:
 * 1. One-tap automatic sync from OsmAnd's app storage via Porter / Shizuku (reads `favorites/` GPX
 *    files and legacy `favourites.gpx`).
 * 2. Import `.gpx` or `.osf` (OsmAnd backup ZIP) from OsmAnd → My Places → Favorites → Share/Export
 *    on any phone without Porter/root.
 * 3. Add/edit individual favorites manually or by voice.
 */
class OsmAndFavoritesRepository(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _favorites = MutableStateFlow(loadPersisted())
    val favorites: StateFlow<List<OsmAndFavorite>> = _favorites.asStateFlow()

    private val _quickFavoriteNames = MutableStateFlow(loadQuickFavoriteNames())
    val quickFavoriteNames: StateFlow<List<String>> = _quickFavoriteNames.asStateFlow()

    /**
     * Reloads in-memory favorites and curated quick-slot ordering from [AppPreferences]
     * (for example immediately after restoring a Settings Backup).
     */
    fun reloadFromPreferences() {
        _favorites.value = loadPersisted()
        _quickFavoriteNames.value = loadQuickFavoriteNames()
    }

    fun getAll(): List<OsmAndFavorite> = _favorites.value

    fun getQuickFavorites(defaultLimit: Int = DEFAULT_QUICK_LIMIT): List<OsmAndFavorite> =
        resolveQuickFavorites(
            allFavorites = _favorites.value,
            curatedNames = _quickFavoriteNames.value,
            defaultLimit = defaultLimit
        )

    fun replaceQuickFavoriteSlot(oldName: String, newName: String) {
        val currentSlots = currentEffectiveQuickNames()
        val updated = replaceQuickSlot(currentSlots, oldName, newName)
        persistQuickFavoriteNames(updated)
    }

    fun pinQuickFavoriteToFront(name: String) {
        val currentSlots = currentEffectiveQuickNames()
        val updated = pinToFront(currentSlots, name)
        persistQuickFavoriteNames(updated)
    }

    fun addQuickFavorite(name: String) {
        val currentSlots = currentEffectiveQuickNames()
        if (currentSlots.any { it.equals(name, ignoreCase = true) }) return
        persistQuickFavoriteNames(currentSlots + name)
    }

    fun removeFromQuickFavorites(name: String) {
        val currentSlots = currentEffectiveQuickNames()
        val updated = removeQuickSlot(currentSlots, name)
        persistQuickFavoriteNames(updated)
    }

    fun resetQuickFavorites() {
        persistQuickFavoriteNames(emptyList())
    }

    private fun currentEffectiveQuickNames(): List<String> =
        _quickFavoriteNames.value.ifEmpty {
            _favorites.value.take(DEFAULT_QUICK_LIMIT).map { it.name }
        }

    fun findBestMatch(query: String): OsmAndFavorite? = findBestMatch(query, _favorites.value)

    fun search(query: String): List<OsmAndFavorite> = searchFavorites(query, _favorites.value)

    fun addOrUpdate(favorite: OsmAndFavorite) {
        val updated = _favorites.value
            .filterNot { it.name.equals(favorite.name, ignoreCase = true) } + favorite
        persist(updated.sortedBy { it.name.lowercase() })
    }

    fun remove(name: String) {
        val updated = _favorites.value.filterNot { it.name.equals(name, ignoreCase = true) }
        persist(updated)
        if (_quickFavoriteNames.value.any { it.equals(name, ignoreCase = true) }) {
            persistQuickFavoriteNames(removeQuickSlot(_quickFavoriteNames.value, name))
        }
    }

    fun replaceAll(newList: List<OsmAndFavorite>) {
        persist(mergeFavorites(emptyList(), newList))
    }

    fun mergeImported(newList: List<OsmAndFavorite>): Int {
        val merged = mergeFavorites(_favorites.value, newList)
        persist(merged)
        return merged.size
    }

    /**
     * Imports OsmAnd favorites from a user-selected `.gpx` file OR `.osf` backup archive (ZIP).
     */
    suspend fun importFromUri(uri: Uri, mergeWithExisting: Boolean = true): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Could not read selected OsmAnd favorites file.")
                val parsed = parseFavoritesPayload(bytes)
                require(parsed.isNotEmpty()) {
                    "No OsmAnd favorite waypoints (<wpt>) found in that file. Export Favorites as GPX or OSF from OsmAnd → My Places → Favorites."
                }
                val total = if (mergeWithExisting) {
                    mergeImported(parsed)
                } else {
                    replaceAll(parsed)
                    parsed.size
                }
                val msg = "Imported ${parsed.size} OsmAnd favorite(s) ($total total available to AI)."
                AppLogger.info("OsmAndFav", msg)
                msg
            }.onFailure { err ->
                AppLogger.error("OsmAndFav", "Import failed: ${err.message}", err)
            }
        }

    /**
     * Uses Porter / Shizuku shell access to automatically read OsmAnd's live favorites GPX files
     * directly from `/sdcard/Android/data/<pkg>/files/favorites/` and `favourites.gpx`!
     */
    suspend fun syncViaPorter(
        porterController: PorterController,
        osmandPackage: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(porterController.uiState.value.isReady) {
                "Porter / Shizuku is not ready. Either grant Porter permission or use 'Import favorites.gpx / .osf'."
            }
            val pkgs = listOfNotNull(osmandPackage)
                .ifEmpty { OsmAndController.OSMAND_PACKAGES }
                .distinct()

            val collected = mutableListOf<OsmAndFavorite>()
            for (pkg in pkgs) {
                val roots = listOf(
                    "/sdcard/Android/data/$pkg/files",
                    "/storage/emulated/0/Android/media/$pkg",
                    "/sdcard/osmand"
                )
                for (root in roots) {
                    // Check OsmAnd 4.x/5.x favorites/*.gpx + legacy favourites.gpx + favourites_bak.gpx
                    val cmd = "for f in \"$root\"/favorites/*.gpx \"$root\"/favourites.gpx \"$root\"/favorites.gpx; do " +
                        "if [ -f \"\$f\" ]; then echo \"===OSMAND_GPX_SPLIT===\"; cat \"\$f\"; fi; done"
                    val res = porterController.execShell(cmd, timeoutMs = 15_000L)
                    if (res.success && res.output.contains("<wpt")) {
                        res.output.split("===OSMAND_GPX_SPLIT===").forEach { chunk ->
                            if (chunk.contains("<wpt")) {
                                collected += parseGpxFavorites(chunk)
                            }
                        }
                    }
                }
                if (collected.isNotEmpty()) break
            }

            require(collected.isNotEmpty()) {
                "No OsmAnd favorites GPX files found in OsmAnd storage yet. Make sure you have saved favorites in OsmAnd, or export them via OsmAnd → My Places → Favorites → Share and tap 'Import GPX / OSF'."
            }

            val total = mergeImported(collected)
            val msg = "Synced ${collected.size} OsmAnd favorite(s) via Porter ($total total)."
            AppLogger.info("OsmAndFav", msg)
            msg
        }.onFailure { err ->
            AppLogger.error("OsmAndFav", "Porter sync failed: ${err.message}", err)
        }
    }

    private fun loadPersisted(): List<OsmAndFavorite> {
        val raw = preferences.osmandFavoritesJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<OsmAndFavorite>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<OsmAndFavorite>) {
        _favorites.value = list
        preferences.osmandFavoritesJson = json.encodeToString(list)
    }

    private fun loadQuickFavoriteNames(): List<String> {
        val raw = preferences.osmandQuickFavoritesJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun persistQuickFavoriteNames(names: List<String>) {
        val deduped = names.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        _quickFavoriteNames.value = deduped
        preferences.osmandQuickFavoritesJson = json.encodeToString(deduped)
    }

    companion object {
        const val DEFAULT_QUICK_LIMIT = 12

        fun resolveQuickFavorites(
            allFavorites: List<OsmAndFavorite>,
            curatedNames: List<String>,
            defaultLimit: Int = DEFAULT_QUICK_LIMIT
        ): List<OsmAndFavorite> {
            if (allFavorites.isEmpty()) return emptyList()
            if (curatedNames.isEmpty()) return allFavorites.take(defaultLimit)
            val byLower = allFavorites.associateBy { it.name.trim().lowercase() }
            val resolved = curatedNames.mapNotNull { name -> byLower[name.trim().lowercase()] }
            return if (resolved.isNotEmpty()) resolved else allFavorites.take(defaultLimit)
        }

        fun replaceQuickSlot(currentSlots: List<String>, oldName: String, newName: String): List<String> {
            val cleanedNew = newName.trim()
            if (cleanedNew.isEmpty()) return currentSlots
            val oldIdx = currentSlots.indexOfFirst { it.equals(oldName, ignoreCase = true) }
            val withoutNew = currentSlots.filterNot { it.equals(cleanedNew, ignoreCase = true) }
            if (oldIdx < 0) return withoutNew + cleanedNew
            val adjustedIdx = oldIdx.coerceAtMost(withoutNew.size)
            val result = mutableListOf<String>()
            var inserted = false
            withoutNew.forEachIndexed { idx, existing ->
                if (existing.equals(oldName, ignoreCase = true)) {
                    result += cleanedNew
                    inserted = true
                } else {
                    if (!inserted && idx == adjustedIdx && withoutNew.none { it.equals(oldName, ignoreCase = true) }) {
                        result += cleanedNew
                        inserted = true
                    }
                    result += existing
                }
            }
            if (!inserted) result += cleanedNew
            return result.distinctBy { it.lowercase() }
        }

        fun pinToFront(currentSlots: List<String>, name: String): List<String> {
            val cleaned = name.trim()
            if (cleaned.isEmpty()) return currentSlots
            return listOf(cleaned) + currentSlots.filterNot { it.equals(cleaned, ignoreCase = true) }
        }

        fun removeQuickSlot(currentSlots: List<String>, name: String): List<String> =
            currentSlots.filterNot { it.equals(name, ignoreCase = true) }

        private val WPT_REGEX = Regex(
            """<wpt\b([^>]+)>(.*?)</wpt>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        private val LAT_REGEX = Regex("""\blat\s*=\s*["']([-+]?\d+(?:\.\d+)?)["']""", RegexOption.IGNORE_CASE)
        private val LON_REGEX = Regex("""\blon\s*=\s*["']([-+]?\d+(?:\.\d+)?)["']""", RegexOption.IGNORE_CASE)

        fun parseFavoritesPayload(bytes: ByteArray): List<OsmAndFavorite> {
            // Detect ZIP (.osf OsmAnd Settings/Favorites backup) via PK magic bytes
            if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                val collected = mutableListOf<OsmAndFavorite>()
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val nameLower = entry.name.lowercase()
                        if (!entry.isDirectory && nameLower.endsWith(".gpx") &&
                            (nameLower.contains("fav") || !nameLower.contains("track"))
                        ) {
                            val xml = zis.readBytes().toString(Charsets.UTF_8)
                            collected += parseGpxFavorites(xml)
                        }
                        zis.closeEntry()
                    }
                }
                return mergeFavorites(emptyList(), collected)
            }
            return parseGpxFavorites(bytes.toString(Charsets.UTF_8))
        }

        /**
         * Pure GPX parser for OsmAnd `favorites.gpx` / `favourites.gpx` waypoint entries.
         */
        fun parseGpxFavorites(xml: String): List<OsmAndFavorite> {
            if (xml.isBlank()) return emptyList()
            val results = mutableListOf<OsmAndFavorite>()
            WPT_REGEX.findAll(xml).forEach { match ->
                val attrs = match.groupValues[1]
                val body = match.groupValues[2]
                val lat = LAT_REGEX.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@forEach
                val lon = LON_REGEX.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@forEach
                val name = extractTag(body, "name")?.takeIf { it.isNotBlank() } ?: return@forEach
                val category = extractTag(body, "type")
                    ?: extractTag(body, "category")
                    ?: ""
                val address = extractTag(body, "osmand:address")
                    ?: extractTag(body, "address")
                    ?: ""
                val desc = extractTag(body, "desc") ?: ""
                results += OsmAndFavorite(
                    name = name,
                    latitude = lat,
                    longitude = lon,
                    category = category,
                    address = address,
                    description = desc
                )
            }
            return mergeFavorites(emptyList(), results)
        }

        private fun extractTag(body: String, tagName: String): String? {
            val escaped = Regex.escape(tagName)
            val regex = Regex(
                """<$escaped\b[^>]*>(.*?)</$escaped>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
            )
            val raw = regex.find(body)?.groupValues?.get(1)?.trim() ?: return null
            val unwrapped = raw.removePrefix("<![CDATA[").removeSuffix("]]>").trim()
            return unescapeXml(unwrapped)
        }

        private fun unescapeXml(value: String): String = value
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")

        fun mergeFavorites(
            existing: List<OsmAndFavorite>,
            incoming: List<OsmAndFavorite>
        ): List<OsmAndFavorite> {
            val byKey = linkedMapOf<String, OsmAndFavorite>()
            existing.forEach { byKey[it.name.trim().lowercase()] = it }
            incoming.forEach { byKey[it.name.trim().lowercase()] = it }
            return byKey.values.sortedBy { it.name.lowercase() }
        }

        fun normalizeQuery(raw: String): String = raw
            .lowercase()
            .replace(Regex("""\b(my|the|osmand|favorite|favourite|favorites|favourites|saved|place|location|spot)\b"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        fun findBestMatch(query: String, favorites: List<OsmAndFavorite>): OsmAndFavorite? {
            if (favorites.isEmpty() || query.isBlank()) return null
            val rawLower = query.trim().lowercase()
            val cleaned = normalizeQuery(query)

            // 1. Exact case-insensitive match
            favorites.firstOrNull { it.name.trim().lowercase() == rawLower }?.let { return it }
            if (cleaned.isNotEmpty()) {
                favorites.firstOrNull { normalizeQuery(it.name) == cleaned }?.let { return it }
            }

            // 2. Strong substring or token overlap match
            val queryTokens = cleaned.split(" ").filter { it.length >= 2 }.toSet()
            var best: OsmAndFavorite? = null
            var bestScore = 0.0

            for (fav in favorites) {
                val favNorm = normalizeQuery(fav.name)
                if (favNorm.isEmpty()) continue
                var score = 0.0
                if (cleaned.isNotEmpty() && (favNorm.contains(cleaned) || cleaned.contains(favNorm))) {
                    val ratio = minOf(favNorm.length, cleaned.length).toDouble() /
                        maxOf(favNorm.length, cleaned.length).toDouble()
                    score = maxOf(score, 0.72 + ratio * 0.25)
                }
                if (queryTokens.isNotEmpty()) {
                    val favTokens = favNorm.split(" ").filter { it.length >= 2 }.toSet()
                    val overlap = queryTokens.intersect(favTokens).size
                    if (overlap > 0) {
                        val jaccard = overlap.toDouble() / (queryTokens.size + favTokens.size - overlap).toDouble()
                        score = maxOf(score, jaccard)
                    }
                }
                if (score > bestScore) {
                    bestScore = score
                    best = fav
                }
            }
            return if (bestScore >= 0.55) best else null
        }

        fun searchFavorites(query: String, favorites: List<OsmAndFavorite>): List<OsmAndFavorite> {
            val cleaned = normalizeQuery(query)
            if (cleaned.isEmpty()) return favorites
            return favorites.filter { fav ->
                normalizeQuery(fav.name).contains(cleaned) ||
                    normalizeQuery(fav.category).contains(cleaned) ||
                    normalizeQuery(fav.address).contains(cleaned) ||
                    normalizeQuery(fav.description).contains(cleaned)
            }
        }
    }
}
