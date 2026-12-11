package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ChatType {
    DIRECT,
    GROUP,
    SELF,
    AI_BOT;

    companion object {
        fun fromRaw(raw: String): ChatType =
            entries.firstOrNull { it.name == raw } ?: DIRECT
    }
}

enum class MessageType {
    TEXT;

    companion object {
        fun fromRaw(raw: String): MessageType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class ModerationStatus(val labelRu: String) {
    ACTIVE("Активен"),
    WARNED("Предупреждение"),
    MUTED("Мут"),
    BANNED("Забанен");

    companion object {
        fun fromRaw(raw: String): ModerationStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class ReportStatus(val labelRu: String) {
    OPEN("Открыта"),
    RESOLVED("Меры приняты"),
    DISMISSED("Отклонена");

    companion object {
        fun fromRaw(raw: String): ReportStatus =
            entries.firstOrNull { it.name == raw } ?: OPEN
    }
}

enum class ModerationAction(val labelRu: String) {
    NONE("Без действий"),
    WARNED("Предупреждение"),
    MUTED("Ограничен чат (Мут)"),
    BANNED("Заблокирован"),
    DISMISSED("Отклонено");

    companion object {
        fun fromRaw(raw: String): ModerationAction =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val handle: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    val bio: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DirectoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val handle: String = "",
    val photoUrl: String? = null,
    val bio: String? = null,
    val discoverable: Boolean = true,
    val moderationStatus: String = ModerationStatus.ACTIVE.name,
    val moderationNote: String? = null,
    @ServerTimestamp val moderatedAt: Timestamp? = null,
    val moderatedBy: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedModeration: ModerationStatus
        get() = ModerationStatus.fromRaw(moderationStatus)
}

@Keep
@IgnoreExtraProperties
data class UserReport(
    @DocumentId val id: String = "",
    val reporterUid: String = "",
    val reporterName: String = "",
    val reportedUserId: String = "",
    val reportedUserName: String = "",
    val reportedUserHandle: String = "",
    val chatId: String? = null,
    val reason: String = "",
    val recentMessages: List<String> = emptyList(),
    val status: String = ReportStatus.OPEN.name,
    val actionTaken: String = ModerationAction.NONE.name,
    val developerNote: String? = null,
    val reviewedBy: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedStatus: ReportStatus
        get() = ReportStatus.fromRaw(status)
    val resolvedAction: ModerationAction
        get() = ModerationAction.fromRaw(actionTaken)
}

@Keep
@IgnoreExtraProperties
data class ChatState(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val pinned: Boolean = false,
    val muted: Boolean = false,
    val lastReadAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Chat(
    @DocumentId val id: String = "",
    val chatType: String = ChatType.DIRECT.name,
    val title: String = "",
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val participantNames: Map<String, String> = emptyMap(),
    val participantPhotos: Map<String, String> = emptyMap(),
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedType: ChatType
        get() = ChatType.fromRaw(chatType)

    fun displayTitle(currentUserId: String): String = when (resolvedType) {
        ChatType.SELF -> title.ifBlank { "Saved Messages" }
        ChatType.AI_BOT -> title.ifBlank { "Дверь" }
        ChatType.GROUP -> title.ifBlank { "Group Chat" }
        ChatType.DIRECT -> {
            val peerId = memberUids.firstOrNull { it != currentUserId }
            if (peerId != null) participantNames[peerId].orEmpty().ifBlank { "Direct Message" }
            else "Direct Message"
        }
    }

    fun peerPhotoUrl(currentUserId: String): String? {
        if (resolvedType != ChatType.DIRECT) return null
        val peerId = memberUids.firstOrNull { it != currentUserId } ?: return null
        return participantPhotos[peerId]?.takeIf { it.isNotBlank() }
    }
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderPhotoUrl: String? = null,
    val text: String = "",
    val messageType: String = MessageType.TEXT.name,
    val replyToMessageId: String? = null,
    val replyToPreview: String? = null,
    val replyToSenderName: String? = null,
    val reactions: Map<String, String> = emptyMap(),
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
