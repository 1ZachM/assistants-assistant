package com.assistant.gemini.memory

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

data class KnowledgeDoc(
    val fileName: String,
    val title: String,
    val content: String,
    val enabled: Boolean,
    val lastModifiedMs: Long,
    val sizeBytes: Long
)

/**
 * Manages the user-controlled **AI Knowledge & Capabilities Base** stored as plain editable
 * `.md` / `.txt` files inside a dedicated `Knowledge/` subfolder:
 *
 * 1. Locally in `context.filesDir/knowledge/` (pre-seeded with editable App Capability &
 *    Screen/App Control guides so every cloud & offline model knows what it can do!).
 * 2. Synced bidirectionally with a visible **`Knowledge/`** subfolder inside the user's chosen
 *    Sync Folder (or a dedicated Knowledge Folder picked via SAF) so you can add/edit knowledge
 *    documents from any device or PC.
 * 3. Optional one-tap injection into `assistant_memory.db` (`CAPABILITY_KNOWLEDGE` category)
 *    so your single-file memory database carries your controlled knowledge too.
 */
class KnowledgeBaseManager(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val _docs = MutableStateFlow<List<KnowledgeDoc>>(emptyList())
    val docs: StateFlow<List<KnowledgeDoc>> = _docs.asStateFlow()

    fun knowledgeDir(): File {
        val dir = File(context.filesDir, KNOWLEDGE_SUBFOLDER_NAME.lowercase())
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Ensures default capability & screen-control handbooks exist on first run without
     * overwriting any edits the user made.
     */
    fun ensureDefaultGuidesSeeded(forceResetDefaults: Boolean = false) {
        val dir = knowledgeDir()
        DEFAULT_GUIDES.forEach { (name, body) ->
            val file = File(dir, name)
            if (forceResetDefaults || !file.exists()) {
                runCatching { file.writeText(body.trim() + "\n", Charsets.UTF_8) }
            }
        }
        refreshDocs()
    }

    fun refreshDocs(): List<KnowledgeDoc> {
        val dir = knowledgeDir()
        val disabled = preferences.disabledKnowledgeDocs
        val list = dir.listFiles()
            ?.filter { it.isFile && isSupportedTextFile(it.name) }
            ?.sortedBy { it.name.lowercase() }
            ?.map { file ->
                val text = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                KnowledgeDoc(
                    fileName = file.name,
                    title = extractTitle(file.name, text),
                    content = text,
                    enabled = file.name !in disabled,
                    lastModifiedMs = file.lastModified(),
                    sizeBytes = file.length()
                )
            }
            ?: emptyList()
        _docs.value = list
        return list
    }

    fun saveDoc(rawFileName: String, content: String): KnowledgeDoc {
        val safeName = sanitizeKnowledgeFileName(rawFileName)
        val file = File(knowledgeDir(), safeName)
        file.writeText(content.trimEnd() + "\n", Charsets.UTF_8)
        refreshDocs()
        AppLogger.info("Knowledge", "Saved knowledge doc '$safeName' (${file.length()} bytes).")
        return _docs.value.first { it.fileName == safeName }
    }

    fun setDocEnabled(fileName: String, enabled: Boolean) {
        val current = preferences.disabledKnowledgeDocs.toMutableSet()
        if (enabled) current.remove(fileName) else current.add(fileName)
        preferences.disabledKnowledgeDocs = current
        refreshDocs()
    }

    fun deleteDoc(fileName: String): Boolean {
        val file = File(knowledgeDir(), fileName)
        val ok = runCatching { file.delete() }.getOrDefault(false)
        val disabled = preferences.disabledKnowledgeDocs.toMutableSet()
        disabled.remove(fileName)
        preferences.disabledKnowledgeDocs = disabled
        refreshDocs()
        AppLogger.info("Knowledge", "Deleted knowledge doc '$fileName' (ok=$ok).")
        return ok
    }

    fun formatForSystemPrompt(maxChars: Int = 3400): String {
        if (!preferences.knowledgePromptInjectionEnabled) return ""
        val enabledDocs = (_docs.value.ifEmpty { refreshDocs() }).filter { it.enabled && it.content.isNotBlank() }
        return buildPromptBlock(enabledDocs, maxChars)
    }

    fun searchKnowledge(query: String, maxMatches: Int = 6): List<Pair<String, String>> {
        val allDocs = _docs.value.ifEmpty { refreshDocs() }.filter { it.enabled }
        return searchDocs(allDocs, query, maxMatches)
    }

    /**
     * Resolves the active SAF folder for `Knowledge/` sync:
     * uses dedicated `knowledgeFolderTreeUri` if set, otherwise creates/uses a visible
     * `Knowledge/` subfolder inside `memorySyncTreeUri`.
     */
    fun activeSyncFolderDescription(): String = when {
        preferences.knowledgeFolderTreeUri.isNotBlank() ->
            "Dedicated Knowledge Folder: ${preferences.knowledgeFolderTreeLabel.ifBlank { "Knowledge" }}/"
        preferences.memorySyncTreeUri.isNotBlank() ->
            "Sync Subfolder: ${preferences.memorySyncTreeLabel.ifBlank { "Sync Folder" }}/$KNOWLEDGE_SUBFOLDER_NAME/"
        else -> "Local device only (link a Sync Folder or pick a Knowledge Folder to sync across devices)"
    }

    /**
     * Two-way sync between local `filesDir/knowledge/` and the visible `Knowledge/` SAF subfolder:
     * - Pulls any `.md`/`.txt` file from `Knowledge/` that is newer or missing locally.
     * - Pushes any local `.md`/`.txt` file that is newer or missing in `Knowledge/`.
     */
    suspend fun syncWithSafFolder(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val dedicatedUri = preferences.knowledgeFolderTreeUri
            val parentSyncUri = preferences.memorySyncTreeUri
            require(dedicatedUri.isNotBlank() || parentSyncUri.isNotBlank()) {
                "Pick a Knowledge Folder or link a Sync Folder in AI Memory Sync first."
            }

            val targetDir: DocumentFile = if (dedicatedUri.isNotBlank()) {
                DocumentFile.fromTreeUri(context, Uri.parse(dedicatedUri))
                    ?: throw IllegalStateException("Dedicated Knowledge folder is no longer accessible. Pick it again.")
            } else {
                val root = DocumentFile.fromTreeUri(context, Uri.parse(parentSyncUri))
                    ?: throw IllegalStateException("Linked Sync Folder is no longer accessible. Pick it again.")
                root.findFile(KNOWLEDGE_SUBFOLDER_NAME)?.takeIf { it.isDirectory }
                    ?: root.createDirectory(KNOWLEDGE_SUBFOLDER_NAME)
                    ?: throw IllegalStateException("Could not create '$KNOWLEDGE_SUBFOLDER_NAME/' subfolder inside your Sync Folder.")
            }

            val localDir = knowledgeDir()
            val remoteFilesByName = targetDir.listFiles()
                .filter { it.isFile && isSupportedTextFile(it.name.orEmpty()) }
                .associateBy { it.name.orEmpty() }

            var pulled = 0
            var pushed = 0

            // 1. Pull remote files that are missing or newer locally
            for ((name, remoteDoc) in remoteFilesByName) {
                val safeName = sanitizeKnowledgeFileName(name)
                val localFile = File(localDir, safeName)
                val remoteMod = remoteDoc.lastModified()
                if (!localFile.exists() || remoteMod > localFile.lastModified() + 2000L) {
                    val content = context.contentResolver.openInputStream(remoteDoc.uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }
                    if (!content.isNullOrBlank()) {
                        localFile.writeText(content, Charsets.UTF_8)
                        pulled++
                    }
                }
            }

            // 2. Push local files that are missing or newer than remote
            val localFiles = localDir.listFiles()
                ?.filter { it.isFile && isSupportedTextFile(it.name) }
                ?: emptyList()

            for (localFile in localFiles) {
                val existingRemote = remoteFilesByName[localFile.name]
                val needsPush = existingRemote == null || localFile.lastModified() > existingRemote.lastModified() + 2000L
                if (needsPush) {
                    val destDoc = existingRemote
                        ?: targetDir.createFile("text/markdown", localFile.name)
                        ?: targetDir.createFile("text/plain", localFile.name)
                        ?: continue
                    val out = context.contentResolver.openOutputStream(destDoc.uri, "wt")
                        ?: context.contentResolver.openOutputStream(destDoc.uri, "w")
                    out?.use { stream ->
                        stream.write(localFile.readBytes())
                        stream.flush()
                    }
                    pushed++
                }
            }

            refreshDocs()
            val summary = "Synced Knowledge/ subfolder: pulled $pulled, pushed $pushed (${_docs.value.size} total docs)."
            AppLogger.info("Knowledge", summary)
            summary
        }.onFailure { err ->
            AppLogger.error("Knowledge", "Knowledge/ folder sync failed: ${err.message}", err)
        }
    }

    /**
     * Extracts concise bullet points from enabled `Knowledge/` files and upserts them into
     * `assistant_memory.db` under [MemoryCategory.CAPABILITY_KNOWLEDGE] so syncing the single
     * memory database file also distributes your controlled knowledge!
     */
    suspend fun syncKnowledgeIntoMemoryDb(memoryRepository: MemoryRepository): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val enabledDocs = (_docs.value.ifEmpty { refreshDocs() }).filter { it.enabled }
                val bullets = extractKnowledgeBullets(enabledDocs)
                require(bullets.isNotEmpty()) { "No enabled knowledge bullet lines found to inject." }

                var saved = 0
                bullets.forEach { (sourceFile, line) ->
                    memoryRepository.upsertFact(
                        category = MemoryCategory.CAPABILITY_KNOWLEDGE,
                        factText = line,
                        sourceContext = "knowledge/$sourceFile",
                        confidence = 1.0f,
                        triggerAutoBackup = false
                    )
                    saved++
                }
                val msg = "Injected $saved knowledge rule(s) from Knowledge/ into assistant_memory.db."
                AppLogger.info("Knowledge", msg)
                msg
            }
        }

    companion object {
        const val KNOWLEDGE_SUBFOLDER_NAME = "Knowledge"

        fun isSupportedTextFile(name: String): Boolean {
            val lower = name.lowercase()
            return lower.endsWith(".md") || lower.endsWith(".txt")
        }

        fun sanitizeKnowledgeFileName(raw: String): String {
            val base = raw.trim()
                .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
                .trim('_')
                .ifEmpty { "custom_knowledge" }
            return if (isSupportedTextFile(base)) base else "$base.md"
        }

        fun extractTitle(fileName: String, content: String): String {
            val heading = content.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("#") }
                ?.trimStart('#')
                ?.trim()
            return heading?.takeIf { it.isNotBlank() }
                ?: fileName.substringBeforeLast('.').replace('_', ' ')
        }

        fun buildPromptBlock(enabledDocs: List<KnowledgeDoc>, maxChars: Int): String {
            if (enabledDocs.isEmpty() || maxChars <= 100) return ""
            val sb = StringBuilder()
            sb.appendLine("### Assistant Knowledge Base (User-Controlled `Knowledge/` Folder):")
            for (doc in enabledDocs) {
                val header = "\n[${doc.title} (${doc.fileName})]\n"
                val remaining = maxChars - sb.length - header.length
                if (remaining < 80) break
                val body = doc.content.trim().take(remaining)
                sb.append(header)
                sb.appendLine(body)
            }
            return sb.toString().trim()
        }

        fun searchDocs(
            docs: List<KnowledgeDoc>,
            query: String,
            maxMatches: Int = 6
        ): List<Pair<String, String>> {
            val tokens = query.lowercase()
                .split(Regex("""\W+"""))
                .filter { it.length >= 2 }
                .toSet()
            if (tokens.isEmpty()) {
                return docs.take(maxMatches).map { it.fileName to it.content.take(400) }
            }
            val scored = mutableListOf<Triple<Int, String, String>>()
            docs.forEach { doc ->
                val paragraphs = doc.content.split(Regex("""\n\s*\n"""))
                paragraphs.forEach { para ->
                    val lower = para.lowercase()
                    val hits = tokens.count { lower.contains(it) }
                    if (hits > 0) {
                        scored += Triple(hits, doc.fileName, para.trim().take(450))
                    }
                }
            }
            return scored
                .sortedByDescending { it.first }
                .take(maxMatches)
                .map { it.second to it.third }
        }

        fun extractKnowledgeBullets(docs: List<KnowledgeDoc>): List<Pair<String, String>> {
            val out = mutableListOf<Pair<String, String>>()
            docs.forEach { doc ->
                doc.content.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("- ") || it.startsWith("* ") || it.startsWith("• ") }
                    .map { it.drop(2).trim() }
                    .filter { it.length in 10..240 }
                    .forEach { bullet -> out += doc.fileName to bullet }
            }
            return out.take(40)
        }

        val DEFAULT_GUIDES: Map<String, String> = linkedMapOf(
            "01_app_capabilities.md" to """
                # Assistant's Assistant — Built-In Phone Capabilities
                - You ARE running directly inside the user's Android phone assistant app ("Assistant's Assistant") with real device control tools.
                - NEVER say "I cannot see your screen", "I cannot open apps", or "I cannot control your phone" when the relevant tool is available!
                - Screen Vision & App Control: When Accessibility Service is enabled, call `screen_action(action="read_screen")` to read everything currently visible on ANY app screen, then use `screen_action` (`click`, `type`, `scroll_down`, `scroll_up`, `back`, `home`) to navigate and control that app step-by-step.
                - Opening & Direct App Actions: Use `open_app` to launch any installed app, and `run_custom_app_action` for configured direct integrations (WhatsApp, Spotify, YouTube, etc.).
                - OsmAnd Navigation & Favorites: Use `navigate_osmand` to route to addresses OR synced OsmAnd Favorites (like Home, Work, Cabin), and `list_osmand_favorites` to check saved favorites.
                - Messaging: Use `send_telegram_message` (via TDLib direct API or Accessibility UI fallback) to message contacts on Telegram.
                - Automation & Privileged Control: Use `list_tasker_tasks` / `run_tasker_task` for Tasker routines, `porter_device_action` for Porter/Shizuku ADB shell & system settings (Wi-Fi, Bluetooth, force-stop, taps, keyevents), and `toggle_flashlight` for the torch.
                - Persistent Memory & Knowledge: Use `save_user_preference` / `lookup_user_memory` for personal facts, and `lookup_knowledge` to search the user's Knowledge/ folder.
            """.trimIndent(),
            "02_screen_and_app_control.md" to """
                # How to See and Control Other Apps
                - To check what is currently on screen: call `screen_action(action="read_screen")` immediately.
                - To do something inside another app (such as checking an email, playing media, or tapping a button):
                  1. If that app has a direct action configured, call `run_custom_app_action`.
                  2. Otherwise call `open_app(app_name=...)` to bring the app to the foreground.
                  3. Call `screen_action(action="read_screen")` to inspect visible button labels and input fields.
                  4. Call `screen_action(action="click", target_text=...)` or `screen_action(action="type", target_text=..., input_text=...)` to perform the action.
                - If Accessibility Service is currently DISABLED, tell the user clearly to tap the top 'Accessibility' pill to turn it on so you can see and control apps.
            """.trimIndent()
        )
    }
}
