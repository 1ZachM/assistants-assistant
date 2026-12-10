package com.assistant.gemini.telegram

import android.content.Context
import io.github.tdlibandroid.ktx.TdClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Direct Telegram Client API (TDLib) manager using the prebuilt `io.github.tdlib-android` AAR.
 * Enables instant background messaging even when the screen is off/locked.
 */
class TdLibTelegramManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var client: TdClient? = null
    private var updatesJob: Job? = null

    private val _authState = MutableStateFlow<TdAuthUiState>(TdAuthUiState.NotConfigured)
    val authState: StateFlow<TdAuthUiState> = _authState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    val isReady: Boolean
        get() = _authState.value is TdAuthUiState.Ready

    fun start(apiId: Int, apiHash: String) {
        if (apiId <= 0 || apiHash.isBlank()) {
            _authState.value = TdAuthUiState.NotConfigured
            return
        }
        // Avoid restarting if already running and healthy
        if (client != null && _authState.value !is TdAuthUiState.Closed && _authState.value !is TdAuthUiState.Error) {
            return
        }

        stop()
        _lastError.value = null
        _authState.value = TdAuthUiState.Starting

        val tdClient = TdClient(
            filesDir = "${context.filesDir.absolutePath}/tdlib",
            verbosityLevel = 1,
            apiId = apiId,
            apiHash = apiHash.trim()
        )
        client = tdClient
        tdClient.init()

        updatesJob = scope.launch {
            tdClient.updates.collect { update ->
                if (update is TdApi.UpdateAuthorizationState) {
                    handleAuthState(update.authorizationState)
                }
            }
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                _authState.value = TdAuthUiState.Starting
            }

            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                _authState.value = TdAuthUiState.WaitPhoneNumber
            }

            is TdApi.AuthorizationStateWaitCode -> {
                val hint = state.codeInfo?.phoneNumber.orEmpty()
                _authState.value = TdAuthUiState.WaitCode(hint)
            }

            is TdApi.AuthorizationStateWaitPassword -> {
                _authState.value = TdAuthUiState.WaitPassword(state.passwordHint.orEmpty())
            }

            is TdApi.AuthorizationStateReady -> {
                _authState.value = TdAuthUiState.Ready("Connected")
                scope.launch {
                    runCatching {
                        val me = client?.send(TdApi.GetMe()) as? TdApi.User
                        if (me != null) {
                            val name = listOf(me.firstName, me.lastName)
                                .filter { it.isNotBlank() }
                                .joinToString(" ")
                                .ifBlank { "Connected" }
                            _authState.value = TdAuthUiState.Ready(name)
                        }
                        // Warm up main chat list for fast contact lookup
                        client?.send(TdApi.LoadChats(TdApi.ChatListMain(), 100))
                    }
                }
            }

            is TdApi.AuthorizationStateLoggingOut -> {
                _authState.value = TdAuthUiState.LoggingOut
            }

            is TdApi.AuthorizationStateClosing,
            is TdApi.AuthorizationStateClosed -> {
                _authState.value = TdAuthUiState.Closed
            }

            else -> Unit
        }
    }

    suspend fun submitPhoneNumber(phoneNumber: String): Result<Unit> = runCatching {
        val td = client ?: error("TDLib is not started. Save API ID & Hash first.")
        _lastError.value = null
        td.send(TdApi.SetAuthenticationPhoneNumber(phoneNumber.trim(), null))
        Unit
    }.onFailure { _lastError.value = it.message }

    suspend fun submitVerificationCode(code: String): Result<Unit> = runCatching {
        val td = client ?: error("TDLib is not started.")
        _lastError.value = null
        td.send(TdApi.CheckAuthenticationCode(code.trim()))
        Unit
    }.onFailure { _lastError.value = it.message }

    suspend fun submitPassword(password: String): Result<Unit> = runCatching {
        val td = client ?: error("TDLib is not started.")
        _lastError.value = null
        td.send(TdApi.CheckAuthenticationPassword(password))
        Unit
    }.onFailure { _lastError.value = it.message }

    suspend fun logOut(): Result<Unit> = runCatching {
        val td = client ?: return@runCatching
        td.send(TdApi.LogOut())
        Unit
    }.onFailure { _lastError.value = it.message }

    suspend fun sendMessage(recipientQuery: String, text: String): TelegramSendResult {
        val td = client
        if (td == null || !isReady) {
            return TelegramSendResult(
                success = false,
                engine = TelegramEngine.TDLIB,
                message = "TDLib is not signed in. Configure Telegram API credentials in the Telegram tab."
            )
        }

        return try {
            val match = resolveRecipientChat(td, recipientQuery)
                ?: return TelegramSendResult(
                    success = false,
                    engine = TelegramEngine.TDLIB,
                    message = "No Telegram contact or chat found matching '$recipientQuery'."
                )

            val content = TdApi.InputMessageText(
                TdApi.FormattedText(text, emptyArray()),
                null,
                false
            )
            td.send(
                TdApi.SendMessage(
                    match.first,
                    null,
                    null,
                    null,
                    null,
                    content
                )
            )
            TelegramSendResult(
                success = true,
                engine = TelegramEngine.TDLIB,
                message = "Sent via TDLib to ${match.second}.",
                resolvedRecipient = match.second
            )
        } catch (e: Exception) {
            TelegramSendResult(
                success = false,
                engine = TelegramEngine.TDLIB,
                message = "TDLib send failed: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    /**
     * Searches local chats, server chats, and Telegram contacts to resolve a spoken name like "Mander".
     * Returns Pair(chatId, displayTitle) or null.
     */
    private suspend fun resolveRecipientChat(
        td: TdClient,
        query: String
    ): Pair<Long, String>? {
        val candidates = mutableListOf<ContactCandidate>()
        val seenChatIds = mutableSetOf<Long>()

        suspend fun addChatIds(ids: LongArray) {
            for (chatId in ids) {
                if (!seenChatIds.add(chatId)) continue
                val chat = runCatching { td.send(TdApi.GetChat(chatId)) }.getOrNull() ?: continue
                candidates += ContactCandidate(
                    id = chat.id,
                    displayName = chat.title,
                    isChat = true
                )
            }
        }

        // 1. Search local chats
        runCatching { td.send(TdApi.SearchChats(query, null, 20)) }.getOrNull()?.let { chats ->
            addChatIds(chats.chatIds)
        }

        // 2. Search contacts
        val userCandidates = mutableListOf<ContactCandidate>()
        runCatching { td.send(TdApi.SearchContacts(query, 20)) }.getOrNull()?.let { users ->
            for (userId in users.userIds) {
                val user = runCatching { td.send(TdApi.GetUser(userId)) }.getOrNull() ?: continue
                val fullName = listOf(user.firstName, user.lastName)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                val username = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
                userCandidates += ContactCandidate(
                    id = user.id,
                    displayName = fullName,
                    username = username,
                    isChat = false
                )
            }
        }

        // 3. Search chats on server if nothing matched locally
        if (candidates.isEmpty() && userCandidates.isEmpty()) {
            runCatching { td.send(TdApi.SearchChatsOnServer(query, null, 20)) }.getOrNull()?.let { chats ->
                addChatIds(chats.chatIds)
            }
        }

        val best = ContactMatcher.findBestMatch(query, candidates + userCandidates) ?: return null
        return if (best.isChat) {
            best.id to best.displayName
        } else {
            val privateChat = td.send(TdApi.CreatePrivateChat(best.id, false))
            privateChat.id to best.displayName.ifBlank { privateChat.title }
        }
    }

    fun stop() {
        updatesJob?.cancel()
        updatesJob = null
        client?.close()
        client = null
    }
}
