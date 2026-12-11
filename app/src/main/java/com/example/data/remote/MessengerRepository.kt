package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.model.Chat
import com.example.data.model.ChatMessage
import com.example.data.model.ChatState
import com.example.data.model.ChatType
import com.example.data.model.DirectoryEntry
import com.example.data.model.MessageType
import com.example.data.model.ModerationAction
import com.example.data.model.ModerationStatus
import com.example.data.model.ReportStatus
import com.example.data.model.UserProfile
import com.example.data.model.UserReport
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MessengerRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun <T> Flow<T>.logAndRethrowFirestoreErrors(
        uid: String,
        operationType: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    suspend fun ensureUserRegistered(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val userPath = "users/$uid"
        return try {
            require(uid.isNotBlank()) { "Authenticated user UID is blank." }
            val userRef = db.collection("users").document(uid)
            val dirRef = db.collection("directory").document(uid)
            val userSnap = userRef.get().await()
            val dirSnap = dirRef.get().await()

            val rawName = user.displayName?.trim().orEmpty()
                .ifBlank { user.email?.substringBefore('@')?.trim().orEmpty() }
                .ifBlank { "Mesencer User" }
                .take(60)
            val defaultHandle = buildDefaultHandle(rawName, user.email, uid)
            val email = user.email?.trim()?.take(160)?.takeIf { it.isNotBlank() }
            val photoUrl = user.photoUrl?.toString()?.take(500)?.takeIf { it.isNotBlank() }

            val batch = db.batch()
            var hasWrites = false

            if (!userSnap.exists()) {
                val userPayload = mapOf(
                    "userId" to uid,
                    "displayName" to rawName,
                    "handle" to defaultHandle,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                batch.set(userRef, userPayload)
                hasWrites = true
            }

            if (!dirSnap.exists()) {
                val existingName = userSnap.getString("displayName")?.take(60) ?: rawName
                val existingHandle = userSnap.getString("handle")?.take(40) ?: defaultHandle
                val existingBio = userSnap.getString("bio")?.take(140)?.takeIf { it.isNotBlank() }
                val dirPayload = mapOf(
                    "userId" to uid,
                    "displayName" to existingName,
                    "handle" to existingHandle,
                    "photoUrl" to photoUrl,
                    "bio" to existingBio,
                    "discoverable" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                batch.set(dirRef, dirPayload)
                hasWrites = true
            }

            if (hasWrites) {
                batch.commit().await()
            }

            if (!userSnap.exists()) {
                val meEntry = DirectoryEntry(
                    userId = uid,
                    displayName = rawName,
                    handle = defaultHandle,
                    photoUrl = photoUrl,
                    discoverable = true
                )
                openOrCreateDverChat(meEntry)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userPath)
            Result.failure(e)
        }
    }

    fun observeMyProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.GET, path)
        )
    }

    fun observeDirectory(userId: String): Flow<List<DirectoryEntry>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "directory"
        emitAll(
            db.collection("directory")
                .whereEqualTo("discoverable", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.displayName.lowercase() }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeChats(userId: String): Flow<List<Chat>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "chats"
        emitAll(
            db.collection("chats")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(Chat::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { chat ->
                            chat.lastMessageAt ?: chat.createdAt ?: Timestamp(0, 0)
                        }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeChatStates(userId: String): Flow<Map<String, ChatState>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/chatState"
        emitAll(
            db.collection("users").document(uid).collection("chatState")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatState::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .associateBy { it.chatId.ifBlank { it.id } }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeChat(chatId: String, userId: String): Flow<Chat?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "chats/$chatId"
        emitAll(
            db.collection("chats").document(chatId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(Chat::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.GET, path)
        )
    }

    fun observeMessages(chatId: String, userId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "chats/$chatId/messages"
        emitAll(
            db.collection("chats").document(chatId).collection("messages")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp.now() }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun openOrCreateSavedMessages(me: DirectoryEntry): Result<String> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val chatId = "self_$uid"
        val path = "chats/$chatId"
        return try {
            val activeUid = requireUserId()
            val resolvedId = "self_$activeUid"
            val docRef = db.collection("chats").document(resolvedId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val photoMap = me.photoUrl?.takeIf { it.isNotBlank() }?.let { mapOf(activeUid to it) }
                val payload = mapOf(
                    "chatType" to ChatType.SELF.name,
                    "title" to "Saved Messages",
                    "createdBy" to activeUid,
                    "memberUids" to listOf(activeUid),
                    "participantNames" to mapOf(activeUid to me.displayName.ifBlank { "Me" }.take(60)),
                    "participantPhotos" to photoMap,
                    "lastMessageText" to "Private notes & reminders",
                    "lastMessageSenderId" to activeUid,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(resolvedId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun openOrCreateDverChat(me: DirectoryEntry): Result<String> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val chatId = "ai_${uid}_dver"
        val path = "chats/$chatId"
        return try {
            val activeUid = requireUserId()
            val resolvedId = "ai_${activeUid}_dver"
            val docRef = db.collection("chats").document(resolvedId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val welcomeText = "Тук-тук! Привет! Я Дверь — твой добрый и бесплатный друг 6+. Со мной можно болтать, отгадывать загадки, придумывать сказки и узнавать интересное!"
                val photoMap = me.photoUrl?.takeIf { it.isNotBlank() }?.let { mapOf(activeUid to it) }
                val chatPayload = mapOf(
                    "chatType" to ChatType.AI_BOT.name,
                    "title" to DverAiService.BOT_DVER_NAME,
                    "createdBy" to activeUid,
                    "memberUids" to listOf(activeUid),
                    "participantNames" to mapOf(activeUid to me.displayName.ifBlank { "Me" }.take(60)),
                    "participantPhotos" to photoMap,
                    "lastMessageText" to welcomeText,
                    "lastMessageSenderId" to DverAiService.BOT_DVER_UID,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(chatPayload).await()

                val msgRef = docRef.collection("messages").document()
                val welcomePayload = mapOf(
                    "chatId" to resolvedId,
                    "senderId" to DverAiService.BOT_DVER_UID,
                    "senderName" to DverAiService.BOT_DVER_NAME,
                    "text" to welcomeText,
                    "messageType" to MessageType.TEXT.name,
                    "reactions" to emptyMap<String, String>(),
                    "edited" to false,
                    "deleted" to false,
                    "memberUids" to listOf(activeUid),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                msgRef.set(welcomePayload).await()
            }
            Result.success(resolvedId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun openOrCreateDirectChat(me: DirectoryEntry, peer: DirectoryEntry): Result<String> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val sortedIds = listOf(uid, peer.userId).sorted()
        val chatId = "dm_${sortedIds[0]}_${sortedIds[1]}"
        val path = "chats/$chatId"
        return try {
            val activeUid = requireUserId()
            if (peer.userId == activeUid) {
                return openOrCreateSavedMessages(me)
            }
            require(peer.userId.isNotBlank()) { "Peer user ID must not be blank" }
            val ordered = listOf(activeUid, peer.userId).sorted()
            val resolvedId = "dm_${ordered[0]}_${ordered[1]}"
            require(resolvedId.length <= 128) { "Chat ID exceeds maximum length" }

            val docRef = db.collection("chats").document(resolvedId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val names = mapOf(
                    activeUid to me.displayName.ifBlank { "Me" }.take(60),
                    peer.userId to peer.displayName.ifBlank { "User" }.take(60)
                )
                val photos = buildMap {
                    me.photoUrl?.takeIf { it.isNotBlank() }?.let { put(activeUid, it.take(500)) }
                    peer.photoUrl?.takeIf { it.isNotBlank() }?.let { put(peer.userId, it.take(500)) }
                }.takeIf { it.isNotEmpty() }

                val payload = mapOf(
                    "chatType" to ChatType.DIRECT.name,
                    "title" to "",
                    "createdBy" to activeUid,
                    "memberUids" to ordered,
                    "participantNames" to names,
                    "participantPhotos" to photos,
                    "lastMessageText" to "Conversation started",
                    "lastMessageSenderId" to activeUid,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(resolvedId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun createGroupChat(
        me: DirectoryEntry,
        title: String,
        peers: List<DirectoryEntry>
    ): Result<String> {
        var path = "chats"
        return try {
            val activeUid = requireUserId()
            val cleanTitle = title.trim()
            require(cleanTitle.length in 1..80) { "Group name must be 1 to 80 characters." }
            val distinctPeers = peers.filter { it.userId != activeUid && it.userId.isNotBlank() }.distinctBy { it.userId }
            require(distinctPeers.isNotEmpty()) { "Select at least one person for a group chat." }
            require(distinctPeers.size <= 24) { "Groups support up to 25 members." }

            val docRef = db.collection("chats").document()
            path = docRef.path

            val members = listOf(activeUid) + distinctPeers.map { it.userId }
            val names = buildMap {
                put(activeUid, me.displayName.ifBlank { "Me" }.take(60))
                distinctPeers.forEach { put(it.userId, it.displayName.ifBlank { "Member" }.take(60)) }
            }
            val photos = buildMap {
                me.photoUrl?.takeIf { it.isNotBlank() }?.let { put(activeUid, it.take(500)) }
                distinctPeers.forEach { p ->
                    p.photoUrl?.takeIf { it.isNotBlank() }?.let { put(p.userId, it.take(500)) }
                }
            }.takeIf { it.isNotEmpty() }

            val payload = mapOf(
                "chatType" to ChatType.GROUP.name,
                "title" to cleanTitle,
                "createdBy" to activeUid,
                "memberUids" to members,
                "participantNames" to names,
                "participantPhotos" to photos,
                "lastMessageText" to "${me.displayName.ifBlank { "Someone" }} created \"$cleanTitle\"",
                "lastMessageSenderId" to activeUid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        chat: Chat,
        sender: DirectoryEntry,
        text: String,
        replyTo: ChatMessage? = null
    ): Result<Unit> {
        val path = "chats/${chat.id}/messages"
        return try {
            val uid = requireUserId()
            val cleanText = text.trim()
            require(cleanText.length in 1..2000) { "Message must be between 1 and 2000 characters." }
            require(chat.id.isNotBlank()) { "Chat ID missing." }
            require(uid in chat.memberUids) { "You are not a member of this chat." }

            val chatRef = db.collection("chats").document(chat.id)
            val msgRef = chatRef.collection("messages").document()

            val msgPayload = mapOf(
                "chatId" to chat.id,
                "senderId" to uid,
                "senderName" to sender.displayName.ifBlank { "User" }.take(80),
                "senderPhotoUrl" to sender.photoUrl?.take(500)?.takeIf { it.isNotBlank() },
                "text" to cleanText,
                "messageType" to MessageType.TEXT.name,
                "replyToMessageId" to replyTo?.id?.takeIf { it.isNotBlank() },
                "replyToPreview" to replyTo?.text?.take(160)?.takeIf { it.isNotBlank() },
                "replyToSenderName" to replyTo?.senderName?.take(80)?.takeIf { it.isNotBlank() },
                "reactions" to emptyMap<String, String>(),
                "edited" to false,
                "deleted" to false,
                "memberUids" to chat.memberUids,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val chatPreview = cleanText.replace("\n", " ").take(500)
            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(
                chatRef,
                mapOf(
                    "lastMessageText" to chatPreview,
                    "lastMessageSenderId" to uid,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveDverReply(chat: Chat, replyText: String): Result<Unit> {
        val path = "chats/${chat.id}/messages"
        return try {
            val uid = requireUserId()
            val cleanText = replyText.trim().take(2000)
            require(cleanText.isNotEmpty()) { "Bot reply cannot be empty." }
            require(chat.resolvedType == ChatType.AI_BOT) { "Bot replies are only allowed in Дверь chats." }
            require(uid in chat.memberUids) { "User is not a member of this chat." }

            val chatRef = db.collection("chats").document(chat.id)
            val msgRef = chatRef.collection("messages").document()

            val msgPayload = mapOf(
                "chatId" to chat.id,
                "senderId" to DverAiService.BOT_DVER_UID,
                "senderName" to DverAiService.BOT_DVER_NAME,
                "text" to cleanText,
                "messageType" to MessageType.TEXT.name,
                "reactions" to emptyMap<String, String>(),
                "edited" to false,
                "deleted" to false,
                "memberUids" to chat.memberUids,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val chatPreview = cleanText.replace("\n", " ").take(500)
            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(
                chatRef,
                mapOf(
                    "lastMessageText" to chatPreview,
                    "lastMessageSenderId" to DverAiService.BOT_DVER_UID,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun editMessage(chatId: String, messageId: String, newText: String): Result<Unit> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
            val cleanText = newText.trim()
            require(cleanText.length in 1..2000) { "Message must be between 1 and 2000 characters." }
            db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "text" to cleanText,
                        "edited" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun softDeleteMessage(chatId: String, messageId: String): Result<Unit> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "text" to "Message deleted",
                        "deleted" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleReaction(chatId: String, message: ChatMessage, emoji: String): Result<Unit> {
        val path = "chats/$chatId/messages/${message.id}"
        return try {
            val uid = requireUserId()
            require(emoji.length in 1..16) { "Invalid reaction emoji." }
            val updated = message.reactions.toMutableMap()
            if (updated[uid] == emoji) {
                updated.remove(uid)
            } else {
                updated[uid] = emoji
            }
            db.collection("chats").document(chatId)
                .collection("messages").document(message.id)
                .update(
                    mapOf(
                        "reactions" to updated,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateGroupDetails(
        chat: Chat,
        newTitle: String,
        addedPeers: List<DirectoryEntry>
    ): Result<Unit> {
        val path = "chats/${chat.id}"
        return try {
            requireUserId()
            require(chat.resolvedType == ChatType.GROUP) { "Only group chats can be updated." }
            val cleanTitle = newTitle.trim()
            require(cleanTitle.length in 1..80) { "Group name must be 1 to 80 characters." }

            val mergedMembers = (chat.memberUids + addedPeers.map { it.userId }).distinct()
            require(mergedMembers.size <= 25) { "Groups support up to 25 members." }

            val mergedNames = chat.participantNames.toMutableMap().apply {
                addedPeers.forEach { put(it.userId, it.displayName.ifBlank { "Member" }.take(60)) }
            }
            val mergedPhotos = chat.participantPhotos.toMutableMap().apply {
                addedPeers.forEach { p ->
                    p.photoUrl?.takeIf { it.isNotBlank() }?.let { put(p.userId, it.take(500)) }
                }
            }

            val updates = mutableMapOf<String, Any>(
                "title" to cleanTitle,
                "memberUids" to mergedMembers,
                "participantNames" to mergedNames,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (mergedPhotos.isNotEmpty()) {
                updates["participantPhotos"] = mergedPhotos
            }
            db.collection("chats").document(chat.id).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markChatRead(chatId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$uid/chatState/$chatId"
        return try {
            val activeUid = requireUserId()
            val docRef = db.collection("users").document(activeUid)
                .collection("chatState").document(chatId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                docRef.set(
                    mapOf(
                        "chatId" to chatId,
                        "pinned" to false,
                        "muted" to false,
                        "lastReadAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "lastReadAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleChatPinned(chatId: String, currentPinned: Boolean): Result<Unit> =
        updateChatStateFlag(chatId, pinned = !currentPinned, muted = null)

    suspend fun toggleChatMuted(chatId: String, currentMuted: Boolean): Result<Unit> =
        updateChatStateFlag(chatId, pinned = null, muted = !currentMuted)

    private suspend fun updateChatStateFlag(
        chatId: String,
        pinned: Boolean?,
        muted: Boolean?
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$uid/chatState/$chatId"
        return try {
            val activeUid = requireUserId()
            val docRef = db.collection("users").document(activeUid)
                .collection("chatState").document(chatId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                docRef.set(
                    mapOf(
                        "chatId" to chatId,
                        "pinned" to (pinned ?: false),
                        "muted" to (muted ?: false),
                        "lastReadAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
                if (pinned != null) updates["pinned"] = pinned
                if (muted != null) updates["muted"] = muted
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSavedMessagesChat(chatId: String): Result<Unit> {
        val path = "chats/$chatId"
        return try {
            requireUserId()
            db.collection("chats").document(chatId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMyProfile(
        displayName: String,
        handle: String,
        bio: String,
        discoverable: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "users/$uid"
        return try {
            val activeUid = requireUserId()
            val cleanName = displayName.trim()
            require(cleanName.length in 1..60) { "Display name must be 1 to 60 characters." }

            val cleanHandle = handle.trim().lowercase().removePrefix("@")
            require(cleanHandle.length in 2..40 && HANDLE_REGEX.matches(cleanHandle)) {
                "Handle must be 2–40 chars using lowercase letters, digits, _, ., or -."
            }
            val cleanBio = bio.trim().take(140)

            val dirRef = db.collection("directory").document(activeUid)
            val existingDir = dirRef.get().await()
            val isBanned = existingDir.getString("moderationStatus") == ModerationStatus.BANNED.name
            val effectiveDiscoverable = if (isBanned) false else discoverable

            val batch = db.batch()
            batch.update(
                db.collection("users").document(activeUid),
                mapOf(
                    "displayName" to cleanName,
                    "handle" to cleanHandle,
                    "bio" to cleanBio,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                dirRef,
                mapOf(
                    "displayName" to cleanName,
                    "handle" to cleanHandle,
                    "bio" to cleanBio,
                    "discoverable" to effectiveDiscoverable,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeMyModerationState(userId: String): Flow<DirectoryEntry?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "directory/$uid"
        emitAll(
            db.collection("directory").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.GET, path)
        )
    }

    suspend fun activateDeveloperSession(accessCode: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        val path = "developers/$uid"
        return try {
            val activeUid = requireUserId()
            val cleanCode = accessCode.trim()
            require(isValidDeveloperCode(cleanCode)) { "Неверный код разработчика." }
            val devRef = db.collection("developers").document(activeUid)
            devRef.set(
                mapOf(
                    "userId" to activeUid,
                    "accessCode" to cleanCode,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearDeveloperSession(): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val path = "developers/$uid"
        return try {
            db.collection("developers").document(uid).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeAllUsersForDeveloper(userId: String): Flow<List<DirectoryEntry>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "directory"
        emitAll(
            db.collection("directory")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.displayName.lowercase() }
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    fun observeAllReportsForDeveloper(userId: String): Flow<List<UserReport>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "reports"
        emitAll(
            db.collection("reports")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(UserReport::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareBy<UserReport> {
                                when (it.resolvedStatus) {
                                    ReportStatus.OPEN -> 0
                                    ReportStatus.RESOLVED -> 1
                                    ReportStatus.DISMISSED -> 2
                                }
                            }.thenByDescending { it.createdAt?.toDate()?.time ?: 0L }
                        )
                }
                .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
        )
    }

    suspend fun submitUserReport(
        reporter: DirectoryEntry,
        reportedUser: DirectoryEntry,
        reason: String,
        chatId: String? = null,
        chatMessagesHint: List<ChatMessage> = emptyList()
    ): Result<Unit> {
        val path = "reports"
        return try {
            val activeUid = requireUserId()
            require(reportedUser.userId.isNotBlank() && reportedUser.userId != activeUid) {
                "Нельзя отправить жалобу на самого себя."
            }
            require(reportedUser.userId != DverAiService.BOT_DVER_UID) {
                "Нельзя отправить жалобу на Дверь."
            }
            val cleanReason = reason.trim().take(300)
            require(cleanReason.isNotEmpty()) { "Укажите причину жалобы." }

            val timeFormatter = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
            val fromHint = chatMessagesHint
                .filter { it.senderId == reportedUser.userId && !it.deleted && it.text.isNotBlank() }
                .sortedBy { it.createdAt?.toDate()?.time ?: 0L }
                .takeLast(3)

            val sourceMessages: List<ChatMessage> = if (fromHint.isNotEmpty()) {
                fromHint
            } else {
                val chatsSnap = db.collection("chats")
                    .whereArrayContains("memberUids", activeUid)
                    .get()
                    .await()
                val sharedChatIds = chatsSnap.toObjects(Chat::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .filter { reportedUser.userId in it.memberUids }
                    .sortedByDescending { it.lastMessageAt?.toDate()?.time ?: 0L }
                    .take(3)
                    .map { it.id }

                val collected = mutableListOf<ChatMessage>()
                for (cid in sharedChatIds) {
                    val msgSnap = db.collection("chats").document(cid).collection("messages")
                        .whereArrayContains("memberUids", activeUid)
                        .get()
                        .await()
                    collected += msgSnap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.senderId == reportedUser.userId && !it.deleted && it.text.isNotBlank() }
                }
                collected.sortedBy { it.createdAt?.toDate()?.time ?: 0L }.takeLast(3)
            }

            val formattedRecent = sourceMessages.map { msg ->
                val ts = msg.createdAt?.toDate()?.let { timeFormatter.format(it) } ?: ""
                val prefix = if (ts.isNotEmpty()) "[$ts] " else ""
                "$prefix${msg.text.trim()}".take(480)
            }.takeLast(3)

            val docRef = db.collection("reports").document()
            val payload = mapOf(
                "reporterUid" to activeUid,
                "reporterName" to reporter.displayName.ifBlank { "Пользователь" }.take(60),
                "reportedUserId" to reportedUser.userId,
                "reportedUserName" to reportedUser.displayName.ifBlank { "Пользователь" }.take(60),
                "reportedUserHandle" to reportedUser.handle.take(40),
                "chatId" to chatId?.takeIf { it.isNotBlank() },
                "reason" to cleanReason,
                "recentMessages" to formattedRecent,
                "status" to ReportStatus.OPEN.name,
                "actionTaken" to ModerationAction.NONE.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun applyDeveloperModeration(
        targetUserId: String,
        newStatus: ModerationStatus,
        note: String,
        reportId: String? = null
    ): Result<Unit> {
        val path = "directory/$targetUserId"
        return try {
            val activeUid = requireUserId()
            val dirRef = db.collection("directory").document(targetUserId)
            val snap = dirRef.get().await()
            require(snap.exists()) { "Пользователь не найден в базе." }

            val currentDiscoverable = snap.getBoolean("discoverable") ?: true
            val updatedDiscoverable = when (newStatus) {
                ModerationStatus.BANNED -> false
                ModerationStatus.ACTIVE -> true
                else -> currentDiscoverable
            }
            val cleanNote = note.trim().take(300).ifBlank {
                when (newStatus) {
                    ModerationStatus.ACTIVE -> "Ограничения сняты разработчиком"
                    ModerationStatus.WARNED -> "Предупреждение за нарушение правил общения"
                    ModerationStatus.MUTED -> "Отправка сообщений временно ограничена"
                    ModerationStatus.BANNED -> "Аккаунт заблокирован модерацией"
                }
            }

            val batch = db.batch()
            batch.update(
                dirRef,
                mapOf(
                    "discoverable" to updatedDiscoverable,
                    "moderationStatus" to newStatus.name,
                    "moderationNote" to cleanNote,
                    "moderatedAt" to FieldValue.serverTimestamp(),
                    "moderatedBy" to activeUid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (!reportId.isNullOrBlank()) {
                val action = when (newStatus) {
                    ModerationStatus.ACTIVE -> ModerationAction.DISMISSED
                    ModerationStatus.WARNED -> ModerationAction.WARNED
                    ModerationStatus.MUTED -> ModerationAction.MUTED
                    ModerationStatus.BANNED -> ModerationAction.BANNED
                }
                batch.update(
                    db.collection("reports").document(reportId),
                    mapOf(
                        "status" to ReportStatus.RESOLVED.name,
                        "actionTaken" to action.name,
                        "developerNote" to cleanNote,
                        "reviewedBy" to activeUid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun dismissReport(reportId: String, note: String): Result<Unit> {
        val path = "reports/$reportId"
        return try {
            val activeUid = requireUserId()
            val cleanNote = note.trim().take(300).ifBlank { "Нарушений не выявлено" }
            db.collection("reports").document(reportId).update(
                mapOf(
                    "status" to ReportStatus.DISMISSED.name,
                    "actionTaken" to ModerationAction.DISMISSED.name,
                    "developerNote" to cleanNote,
                    "reviewedBy" to activeUid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun buildDefaultHandle(displayName: String, email: String?, uid: String): String {
        val seed = (email?.substringBefore('@') ?: displayName)
            .lowercase()
            .replace(Regex("[^a-z0-9_.-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.', '-')
            .ifBlank { "user" }
            .take(30)
        val suffix = uid.lowercase().replace(Regex("[^a-z0-9]"), "").take(4).ifBlank { "01" }
        return "${seed}_$suffix".take(40)
    }

    companion object {
        private val HANDLE_REGEX = Regex("^[a-z0-9_.-]+$")
        private const val DEV_CODE_SHA256 =
            "e781b2c55b7dd50d14e90f2b616af651c8ec1d8064db6491b7e0daeea4e4efe8"

        fun isValidDeveloperCode(input: String): Boolean {
            val bytes = MessageDigest.getInstance("SHA-256")
                .digest(input.trim().toByteArray(Charsets.UTF_8))
            val hex = bytes.joinToString("") { "%02x".format(it) }
            return hex == DEV_CODE_SHA256
        }
    }
}
