package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.Chat
import com.example.data.model.ChatMessage
import com.example.data.model.ChatType
import com.example.data.model.DirectoryEntry
import com.example.data.model.ModerationStatus
import com.example.data.model.UiState
import com.example.data.remote.DverAiService
import com.example.ui.components.MessageBubble
import com.example.ui.components.QUICK_REACTIONS
import com.example.ui.components.ReportUserDialog
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatDaySeparator
import com.example.ui.viewmodel.ChatThreadViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadScreen(
    viewModel: ChatThreadViewModel,
    currentUserEntry: DirectoryEntry,
    directoryPeople: List<DirectoryEntry>,
    onBack: () -> Unit
) {
    val chatState by viewModel.chat.collectAsStateWithLifecycle()
    val messagesState by viewModel.messages.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val replyingTo by viewModel.replyingTo.collectAsStateWithLifecycle()
    val editingMessage by viewModel.editingMessage.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()
    val isDverTyping by viewModel.isDverTyping.collectAsStateWithLifecycle()
    val streamingDverReply by viewModel.streamingDverReply.collectAsStateWithLifecycle()
    val threadError by viewModel.threadError.collectAsStateWithLifecycle()
    val myModerationEntry by viewModel.myModerationEntry.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current

    var selectedMessageForActions by remember { mutableStateOf<ChatMessage?>(null) }
    var showGroupSettingsDialog by remember { mutableStateOf(false) }
    var showDeleteSavedDialog by remember { mutableStateOf(false) }
    var reportingTargetUser by remember { mutableStateOf<DirectoryEntry?>(null) }
    var reportSuccessNotice by remember { mutableStateOf<String?>(null) }

    val currentChat = (chatState as? UiState.Success)?.data
    val messages = (messagesState as? UiState.Success)?.data ?: emptyList()

    LaunchedEffect(messages.size, isDverTyping, streamingDverReply) {
        if (messages.isNotEmpty() || isDverTyping) {
            val target = if (isDverTyping) messages.size else (messages.lastIndex).coerceAtLeast(0)
            listState.animateScrollToItem(target)
            if (messages.isNotEmpty()) {
                viewModel.markRead()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("chat_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                title = {
                    if (currentChat != null) {
                        val title = currentChat.displayTitle(viewModel.currentUserId)
                        val type = currentChat.resolvedType
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            UserAvatar(
                                name = title,
                                photoUrl = currentChat.peerPhotoUrl(viewModel.currentUserId),
                                size = 38.dp,
                                isGroup = type == ChatType.GROUP,
                                isSavedMessages = type == ChatType.SELF,
                                isDverBot = type == ChatType.AI_BOT
                            )
                            Column {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when (type) {
                                        ChatType.SELF -> "Personal cloud notes"
                                        ChatType.AI_BOT -> if (isDverTyping) "Дверь печатает…" else "Добрый друг 6+ · безопасно"
                                        ChatType.GROUP -> "${currentChat.memberUids.size} members"
                                        ChatType.DIRECT -> "Direct message"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (type == ChatType.AI_BOT && isDverTyping) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    } else {
                        Text("Conversation", style = MaterialTheme.typography.titleMedium)
                    }
                },
                actions = {
                    if (currentChat?.resolvedType == ChatType.GROUP) {
                        IconButton(
                            onClick = { showGroupSettingsDialog = true },
                            modifier = Modifier.testTag("group_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Group,
                                contentDescription = "Group settings"
                            )
                        }
                    } else if (currentChat?.resolvedType == ChatType.DIRECT) {
                        val peerId = currentChat.memberUids.firstOrNull { it != viewModel.currentUserId }
                        if (peerId != null) {
                            IconButton(
                                onClick = {
                                    val found = directoryPeople.firstOrNull { it.userId == peerId }
                                        ?: DirectoryEntry(
                                            userId = peerId,
                                            displayName = currentChat.participantNames[peerId].orEmpty().ifBlank { "Пользователь" },
                                            handle = ""
                                        )
                                    reportingTargetUser = found
                                },
                                modifier = Modifier.testTag("chat_report_user_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Flag,
                                    contentDescription = "Пожаловаться на пользователя"
                                )
                            }
                        }
                    } else if (currentChat?.resolvedType == ChatType.SELF || currentChat?.resolvedType == ChatType.AI_BOT) {
                        IconButton(
                            onClick = { showDeleteSavedDialog = true },
                            modifier = Modifier.testTag("delete_saved_chat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Clear conversation"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .imePadding()
                .navigationBarsPadding()
        ) {
            val myModeration = myModerationEntry?.resolvedModeration ?: ModerationStatus.ACTIVE
            AnimatedVisibility(visible = myModeration == ModerationStatus.WARNED || myModeration == ModerationStatus.MUTED) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (myModeration == ModerationStatus.MUTED) {
                            "Отправка сообщений ограничена модератором" +
                                (myModerationEntry?.moderationNote?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
                        } else {
                            "Предупреждение от модератора" +
                                (myModerationEntry?.moderationNote?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            AnimatedVisibility(visible = reportSuccessNotice != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = reportSuccessNotice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { reportSuccessNotice = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                        }
                    }
                }
            }

            AnimatedVisibility(visible = threadError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = threadError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearError() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss error")
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (messagesState) {
                    is UiState.Loading -> {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator()
                        }
                    }
                    is UiState.Error -> {
                        val err = (messagesState as UiState.Error).message
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp)
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    is UiState.Success -> {
                        if (messages.isEmpty()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(22.dp),
                                    tonalElevation = 1.dp
                                ) {
                                    Text(
                                        text = "Say hello! Messages sync in real time.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 760.dp)
                                    .align(Alignment.TopCenter)
                            ) {
                                itemsIndexed(messages, key = { _, msg -> msg.id }) { index, message ->
                                    val prevDay = if (index > 0) formatDaySeparator(messages[index - 1].createdAt) else null
                                    val currentDay = formatDaySeparator(message.createdAt)
                                    if (index == 0 || prevDay != currentDay) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp)
                                        ) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Text(
                                                    text = currentDay,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }

                                    MessageBubble(
                                        message = message,
                                        isMine = message.senderId == viewModel.currentUserId,
                                        isGroupChat = currentChat?.resolvedType == ChatType.GROUP,
                                        currentUserId = viewModel.currentUserId,
                                        onLongPress = {
                                            if (!message.deleted) {
                                                selectedMessageForActions = message
                                            }
                                        },
                                        onReactionClick = { emoji ->
                                            viewModel.toggleReaction(message, emoji)
                                        }
                                    )
                                }

                                if (isDverTyping) {
                                    item(key = "dver_streaming_typing") {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface,
                                            shape = RoundedCornerShape(
                                                topStart = 20.dp,
                                                topEnd = 20.dp,
                                                bottomStart = 6.dp,
                                                bottomEnd = 20.dp
                                            ),
                                            tonalElevation = 1.dp,
                                            modifier = Modifier.widthIn(min = 96.dp, max = 300.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                            ) {
                                                Text(
                                                    text = streamingDverReply?.takeIf { it.isNotBlank() }
                                                        ?: "Дверь приоткрывает ответ…",
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Reply / Edit context bar
            AnimatedVisibility(visible = replyingTo != null || editingMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (editingMessage != null) Icons.Rounded.Edit else Icons.AutoMirrored.Rounded.Reply,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (editingMessage != null) {
                                    "Editing message"
                                } else {
                                    "Replying to ${replyingTo?.senderName.orEmpty()}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = (editingMessage?.text ?: replyingTo?.text).orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewModel.cancelReplyOrEdit() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cancel reply or edit")
                        }
                    }
                }
            }

            // Message Composer Bar
            val myModerationStatus = myModerationEntry?.resolvedModeration ?: ModerationStatus.ACTIVE
            val isMessagingRestricted = myModerationStatus == ModerationStatus.MUTED || myModerationStatus == ModerationStatus.BANNED
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    OutlinedTextField(
                        value = composerText,
                        onValueChange = { viewModel.updateComposerText(it) },
                        enabled = !isMessagingRestricted,
                        placeholder = {
                            Text(
                                if (isMessagingRestricted) "Чат ограничен модератором"
                                else stringResource(R.string.message_placeholder)
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("message_composer_input")
                    )

                    val canSend = !isMessagingRestricted && composerText.trim().isNotEmpty() && currentChat != null && !isSending
                    Surface(
                        color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(50.dp)
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable(enabled = canSend) {
                                currentChat?.let { viewModel.submitComposer(it, currentUserEntry) }
                            }
                            .testTag("send_message_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isSending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = stringResource(R.string.action_send),
                                    tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Message Action Bottom Sheet (Reactions, Reply, Copy, Edit, Delete)
    val actionMsg = selectedMessageForActions
    if (actionMsg != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedMessageForActions = null }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                // Quick reaction bar
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    QUICK_REACTIONS.forEach { emoji ->
                        val active = actionMsg.reactions[viewModel.currentUserId] == emoji
                        Surface(
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    viewModel.toggleReaction(actionMsg, emoji)
                                    selectedMessageForActions = null
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = emoji, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                ListItem(
                    leadingContent = { Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null) },
                    headlineContent = { Text("Reply") },
                    modifier = Modifier.clickable {
                        viewModel.startReply(actionMsg)
                        selectedMessageForActions = null
                    }
                )
                ListItem(
                    leadingContent = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                    headlineContent = { Text("Copy text") },
                    modifier = Modifier.clickable {
                        clipboard.setText(AnnotatedString(actionMsg.text))
                        selectedMessageForActions = null
                    }
                )
                if (actionMsg.senderId == viewModel.currentUserId) {
                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        headlineContent = { Text("Edit message") },
                        modifier = Modifier.clickable {
                            viewModel.startEdit(actionMsg)
                            selectedMessageForActions = null
                        }
                    )
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        headlineContent = {
                            Text("Delete message", color = MaterialTheme.colorScheme.error)
                        },
                        modifier = Modifier.clickable {
                            viewModel.softDeleteMessage(actionMsg)
                            selectedMessageForActions = null
                        }
                    )
                } else if (actionMsg.senderId != DverAiService.BOT_DVER_UID) {
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Rounded.Flag,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        headlineContent = {
                            Text("Пожаловаться на пользователя", color = MaterialTheme.colorScheme.error)
                        },
                        modifier = Modifier.clickable {
                            val senderEntry = directoryPeople.firstOrNull { it.userId == actionMsg.senderId }
                                ?: DirectoryEntry(
                                    userId = actionMsg.senderId,
                                    displayName = actionMsg.senderName.ifBlank { "Пользователь" },
                                    handle = ""
                                )
                            reportingTargetUser = senderEntry
                            selectedMessageForActions = null
                        }
                    )
                }
            }
        }
    }

    if (showGroupSettingsDialog && currentChat != null) {
        GroupSettingsDialog(
            chat = currentChat,
            directoryPeople = directoryPeople,
            onDismiss = { showGroupSettingsDialog = false },
            onSave = { newTitle, addedPeers ->
                viewModel.updateGroup(currentChat, newTitle, addedPeers) {
                    showGroupSettingsDialog = false
                }
            }
        )
    }

    if (showDeleteSavedDialog) {
        val isBot = currentChat?.resolvedType == ChatType.AI_BOT
        AlertDialog(
            onDismissRequest = { showDeleteSavedDialog = false },
            title = { Text(if (isBot) "Очистить чат с Дверью?" else "Delete Saved Messages?") },
            text = {
                Text(
                    if (isBot) "Переписка с Дверью будет удалена. Вы всегда сможете начать диалог заново во вкладке People."
                    else "This removes your Saved Messages thread from your inbox."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteSavedDialog = false
                        viewModel.deleteSavedChat(onDeleted = onBack)
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSavedDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val reportTarget = reportingTargetUser
    if (reportTarget != null) {
        ReportUserDialog(
            reportedUserName = reportTarget.displayName,
            reportedUserHandle = reportTarget.handle,
            onDismiss = { reportingTargetUser = null },
            onSubmit = { reason ->
                reportingTargetUser = null
                viewModel.submitReportFromThread(
                    reporter = currentUserEntry,
                    reportedUser = reportTarget,
                    reason = reason,
                    messagesHint = messages,
                    onSubmitted = {
                        reportSuccessNotice = "Жалоба и 3 последних сообщения отправлены разработчику"
                    }
                )
            }
        )
    }
}

@Composable
private fun GroupSettingsDialog(
    chat: Chat,
    directoryPeople: List<DirectoryEntry>,
    onDismiss: () -> Unit,
    onSave: (newTitle: String, addedPeers: List<DirectoryEntry>) -> Unit
) {
    var title by remember(chat.title) { mutableStateOf(chat.title) }
    val availableToAdd = remember(chat.memberUids, directoryPeople) {
        directoryPeople.filter { it.userId !in chat.memberUids }
    }
    val addedIds = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Group details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Group name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Members (${chat.memberUids.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = chat.memberUids.joinToString(", ") { uid ->
                        chat.participantNames[uid] ?: uid.take(6)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (availableToAdd.isNotEmpty()) {
                    Text(
                        text = "Add people",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 160.dp)) {
                        itemsIndexed(availableToAdd, key = { _, p -> p.userId }) { _, person ->
                            val selected = person.userId in addedIds
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (selected) addedIds.remove(person.userId)
                                        else if (chat.memberUids.size + addedIds.size < 25) addedIds.add(person.userId)
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = { checked ->
                                        if (checked && chat.memberUids.size + addedIds.size < 25 && person.userId !in addedIds) {
                                            addedIds.add(person.userId)
                                        } else if (!checked) {
                                            addedIds.remove(person.userId)
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${person.displayName} (@${person.handle})",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val added = availableToAdd.filter { it.userId in addedIds }
                    onSave(title.trim(), added)
                },
                enabled = title.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
