package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.Chat
import com.example.data.model.ChatMessage
import com.example.data.model.ChatState
import com.example.data.model.DirectoryEntry
import com.example.data.model.ModerationStatus
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.UserReport
import com.example.data.remote.DverAiService
import com.example.data.remote.MessengerRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private fun <T> Flow<T>.toUiStateFlow(
    tag: String,
    scope: kotlinx.coroutines.CoroutineScope,
    fallbackMessage: String
): StateFlow<UiState<T>> = this
    .map<T, UiState<T>> { UiState.Success(it) }
    .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(tag, fallbackMessage, rootError)
        emit(UiState.Error(rootError.localizedMessage ?: fallbackMessage))
    }
    .stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = UiState.Loading
    )

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: MessengerRepository,
    val currentUserId: String,
    developerAccessCode: String? = null
) : ViewModel() {

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isDeveloperClaimed = MutableStateFlow(false)
    val isDeveloperClaimed: StateFlow<Boolean> = _isDeveloperClaimed.asStateFlow()

    private val _showDeveloperPanel = MutableStateFlow(!developerAccessCode.isNullOrBlank())
    val showDeveloperPanel: StateFlow<Boolean> = _showDeveloperPanel.asStateFlow()

    init {
        viewModelScope.launch {
            val user = Firebase.auth.currentUser
            if (user != null && user.uid == currentUserId) {
                repository.ensureUserRegistered(user)
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to sync user profile"
                    }
            }
            if (!developerAccessCode.isNullOrBlank()) {
                repository.activateDeveloperSession(developerAccessCode)
                    .onSuccess {
                        _isDeveloperClaimed.value = true
                        _showDeveloperPanel.value = true
                    }
                    .onFailure { err ->
                        _isDeveloperClaimed.value = false
                        _showDeveloperPanel.value = false
                        _statusBanner.value = err.localizedMessage ?: "Не удалось активировать режим разработчика"
                    }
            }
        }
    }

    val myProfile: StateFlow<UiState<UserProfile?>> =
        repository.observeMyProfile(currentUserId)
            .toUiStateFlow("MainVM", viewModelScope, "Failed to load profile")

    val myModerationEntry: StateFlow<DirectoryEntry?> =
        repository.observeMyModerationState(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(null)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = null
            )

    val directory: StateFlow<UiState<List<DirectoryEntry>>> =
        repository.observeDirectory(currentUserId)
            .toUiStateFlow("MainVM", viewModelScope, "Failed to load people directory")

    val developerUsers: StateFlow<UiState<List<DirectoryEntry>>> =
        isDeveloperClaimed
            .flatMapLatest { active ->
                if (active) repository.observeAllUsersForDeveloper(currentUserId)
                else flowOf(emptyList())
            }
            .toUiStateFlow("MainVM", viewModelScope, "Не удалось загрузить список пользователей")

    val developerReports: StateFlow<UiState<List<UserReport>>> =
        isDeveloperClaimed
            .flatMapLatest { active ->
                if (active) repository.observeAllReportsForDeveloper(currentUserId)
                else flowOf(emptyList())
            }
            .toUiStateFlow("MainVM", viewModelScope, "Не удалось загрузить жалобы")

    val chats: StateFlow<UiState<List<Chat>>> =
        repository.observeChats(currentUserId)
            .toUiStateFlow("MainVM", viewModelScope, "Failed to load conversations")

    val chatStates: StateFlow<Map<String, ChatState>> =
        repository.observeChatStates(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                Log.w("MainVM", "Failed to observe chat states", firestoreError ?: error)
                emit(emptyMap())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyMap()
            )

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun currentUserAsDirectoryEntry(): DirectoryEntry {
        val profile = (myProfile.value as? UiState.Success)?.data
        val firebaseUser = Firebase.auth.currentUser
        val fallbackName = profile?.displayName?.takeIf { it.isNotBlank() }
            ?: firebaseUser?.displayName?.takeIf { it.isNotBlank() }
            ?: firebaseUser?.email?.substringBefore('@')?.takeIf { it.isNotBlank() }
            ?: "Mesencer User"
        val fallbackPhoto = profile?.photoUrl?.takeIf { it.isNotBlank() }
            ?: firebaseUser?.photoUrl?.toString()?.takeIf { it.isNotBlank() }
        return DirectoryEntry(
            userId = currentUserId,
            displayName = fallbackName,
            handle = profile?.handle.orEmpty(),
            photoUrl = fallbackPhoto,
            bio = profile?.bio,
            discoverable = true
        )
    }

    fun openSavedMessages(onChatReady: (String) -> Unit) {
        viewModelScope.launch {
            repository.openOrCreateSavedMessages(currentUserAsDirectoryEntry())
                .onSuccess { chatId -> onChatReady(chatId) }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Could not open Saved Messages" }
        }
    }

    fun openDverChat(onChatReady: (String) -> Unit) {
        viewModelScope.launch {
            repository.openOrCreateDverChat(currentUserAsDirectoryEntry())
                .onSuccess { chatId -> onChatReady(chatId) }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Не удалось открыть чат с Дверью" }
        }
    }

    fun openDirectChat(peer: DirectoryEntry, onChatReady: (String) -> Unit) {
        viewModelScope.launch {
            repository.openOrCreateDirectChat(currentUserAsDirectoryEntry(), peer)
                .onSuccess { chatId -> onChatReady(chatId) }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Could not open conversation" }
        }
    }

    fun createGroupChat(
        title: String,
        peers: List<DirectoryEntry>,
        onChatReady: (String) -> Unit
    ) {
        viewModelScope.launch {
            repository.createGroupChat(currentUserAsDirectoryEntry(), title, peers)
                .onSuccess { chatId -> onChatReady(chatId) }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Could not create group" }
        }
    }

    fun togglePin(chatId: String, currentPinned: Boolean) {
        viewModelScope.launch {
            repository.toggleChatPinned(chatId, currentPinned)
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Failed to update pin state" }
        }
    }

    fun toggleMute(chatId: String, currentMuted: Boolean) {
        viewModelScope.launch {
            repository.toggleChatMuted(chatId, currentMuted)
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Failed to update mute state" }
        }
    }

    fun updateProfile(
        displayName: String,
        handle: String,
        bio: String,
        discoverable: Boolean,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            repository.updateMyProfile(displayName, handle, bio, discoverable)
                .onSuccess {
                    _statusBanner.value = "Profile saved"
                    onSuccess()
                }
                .onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Failed to update profile"
                }
        }
    }

    fun openDeveloperPanel() {
        if (_isDeveloperClaimed.value) {
            _showDeveloperPanel.value = true
        }
    }

    fun closeDeveloperPanel() {
        _showDeveloperPanel.value = false
    }

    fun clearDeveloperClaimOnSignOut(onDone: () -> Unit) {
        viewModelScope.launch {
            repository.clearDeveloperSession()
            _isDeveloperClaimed.value = false
            _showDeveloperPanel.value = false
            onDone()
        }
    }

    fun submitReport(
        reportedUser: DirectoryEntry,
        reason: String,
        chatId: String? = null,
        messagesHint: List<ChatMessage> = emptyList()
    ) {
        viewModelScope.launch {
            repository.submitUserReport(
                reporter = currentUserAsDirectoryEntry(),
                reportedUser = reportedUser,
                reason = reason,
                chatId = chatId,
                chatMessagesHint = messagesHint
            ).onSuccess {
                _statusBanner.value = "Жалоба отправлена разработчику"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Не удалось отправить жалобу"
            }
        }
    }

    fun applyModeration(
        targetUserId: String,
        status: ModerationStatus,
        note: String,
        reportId: String? = null
    ) {
        viewModelScope.launch {
            repository.applyDeveloperModeration(
                targetUserId = targetUserId,
                newStatus = status,
                note = note,
                reportId = reportId
            ).onSuccess {
                _statusBanner.value = "Мера применена: ${status.labelRu}"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Не удалось применить меру"
            }
        }
    }

    fun dismissReport(reportId: String, note: String) {
        viewModelScope.launch {
            repository.dismissReport(reportId, note)
                .onSuccess { _statusBanner.value = "Жалоба отклонена" }
                .onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Не удалось обновить жалобу"
                }
        }
    }
}

class ChatThreadViewModel(
    private val repository: MessengerRepository,
    val chatId: String,
    val currentUserId: String,
    private val dverAiService: DverAiService = DverAiService()
) : ViewModel() {

    val chat: StateFlow<UiState<Chat?>> =
        repository.observeChat(chatId, currentUserId)
            .toUiStateFlow("ThreadVM", viewModelScope, "Failed to load conversation")

    val messages: StateFlow<UiState<List<ChatMessage>>> =
        repository.observeMessages(chatId, currentUserId)
            .toUiStateFlow("ThreadVM", viewModelScope, "Failed to load messages")

    val myModerationEntry: StateFlow<DirectoryEntry?> =
        repository.observeMyModerationState(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(null)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = null
            )

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private val _replyingTo = MutableStateFlow<ChatMessage?>(null)
    val replyingTo: StateFlow<ChatMessage?> = _replyingTo.asStateFlow()

    private val _editingMessage = MutableStateFlow<ChatMessage?>(null)
    val editingMessage: StateFlow<ChatMessage?> = _editingMessage.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _isDverTyping = MutableStateFlow(false)
    val isDverTyping: StateFlow<Boolean> = _isDverTyping.asStateFlow()

    private val _streamingDverReply = MutableStateFlow<String?>(null)
    val streamingDverReply: StateFlow<String?> = _streamingDverReply.asStateFlow()

    private val _threadError = MutableStateFlow<String?>(null)
    val threadError: StateFlow<String?> = _threadError.asStateFlow()

    fun updateComposerText(text: String) {
        _composerText.value = text.take(2000)
    }

    fun startReply(message: ChatMessage) {
        _editingMessage.value = null
        _replyingTo.value = message
    }

    fun startEdit(message: ChatMessage) {
        _replyingTo.value = null
        _editingMessage.value = message
        _composerText.value = message.text
    }

    fun cancelReplyOrEdit() {
        val wasEditing = _editingMessage.value != null
        _replyingTo.value = null
        _editingMessage.value = null
        if (wasEditing) {
            _composerText.value = ""
        }
    }

    fun clearError() {
        _threadError.value = null
    }

    fun markRead() {
        viewModelScope.launch {
            repository.markChatRead(chatId)
        }
    }

    fun submitComposer(currentChat: Chat, sender: DirectoryEntry) {
        val text = _composerText.value.trim()
        if (text.isEmpty() || _isSending.value) return

        val editing = _editingMessage.value
        val replying = _replyingTo.value
        val priorHistory = (messages.value as? UiState.Success)?.data ?: emptyList()
        _isSending.value = true

        viewModelScope.launch {
            val result = if (editing != null) {
                repository.editMessage(chatId, editing.id, text)
            } else {
                repository.sendMessage(currentChat, sender, text, replying)
            }
            _isSending.value = false
            result
                .onSuccess {
                    _composerText.value = ""
                    _replyingTo.value = null
                    _editingMessage.value = null
                    repository.markChatRead(chatId)
                    if (editing == null && currentChat.resolvedType == com.example.data.model.ChatType.AI_BOT) {
                        generateDverReply(currentChat, priorHistory, text)
                    }
                }
                .onFailure { err ->
                    _threadError.value = err.localizedMessage ?: "Failed to send message"
                }
        }
    }

    private fun generateDverReply(
        currentChat: Chat,
        historyBeforeTurn: List<ChatMessage>,
        userPrompt: String
    ) {
        viewModelScope.launch {
            _isDverTyping.value = true
            _streamingDverReply.value = null
            var latestReply = ""
            try {
                dverAiService.streamReply(historyBeforeTurn, userPrompt).collect { partial ->
                    latestReply = partial
                    _streamingDverReply.value = partial
                }
                if (latestReply.isNotBlank()) {
                    repository.saveDverReply(currentChat, latestReply)
                        .onFailure { err ->
                            _threadError.value = err.localizedMessage ?: "Не удалось сохранить ответ Двери"
                        }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e("ThreadVM", "Дверь timed out", e)
                _threadError.value = "Дверь задумалась слишком надолго. Попробуйте написать ещё раз."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ThreadVM", "Дверь AI failed", e)
                _threadError.value = e.localizedMessage ?: "Дверь временно не отвечает."
            } finally {
                _isDverTyping.value = false
                _streamingDverReply.value = null
            }
        }
    }

    fun softDeleteMessage(message: ChatMessage) {
        viewModelScope.launch {
            repository.softDeleteMessage(chatId, message.id)
                .onFailure { err ->
                    _threadError.value = err.localizedMessage ?: "Could not delete message"
                }
        }
    }

    fun toggleReaction(message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            repository.toggleReaction(chatId, message, emoji)
                .onFailure { err ->
                    _threadError.value = err.localizedMessage ?: "Could not update reaction"
                }
        }
    }

    fun updateGroup(
        currentChat: Chat,
        newTitle: String,
        addedPeers: List<DirectoryEntry>,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            repository.updateGroupDetails(currentChat, newTitle, addedPeers)
                .onSuccess { onSuccess() }
                .onFailure { err ->
                    _threadError.value = err.localizedMessage ?: "Failed to update group"
                }
        }
    }

    fun deleteSavedChat(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteSavedMessagesChat(chatId)
                .onSuccess { onDeleted() }
                .onFailure { err ->
                    _threadError.value = err.localizedMessage ?: "Could not delete Saved Messages"
                }
        }
    }

    fun submitReportFromThread(
        reporter: DirectoryEntry,
        reportedUser: DirectoryEntry,
        reason: String,
        messagesHint: List<ChatMessage>,
        onSubmitted: () -> Unit
    ) {
        viewModelScope.launch {
            repository.submitUserReport(
                reporter = reporter,
                reportedUser = reportedUser,
                reason = reason,
                chatId = chatId,
                chatMessagesHint = messagesHint
            ).onSuccess {
                onSubmitted()
            }.onFailure { err ->
                _threadError.value = err.localizedMessage ?: "Не удалось отправить жалобу"
            }
        }
    }
}
