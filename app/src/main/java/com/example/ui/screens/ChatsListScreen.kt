package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.Chat
import com.example.data.model.ChatState
import com.example.data.model.ChatType
import com.example.data.model.DirectoryEntry
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.ui.components.ChatListRow
import com.example.ui.components.CreateGroupDialog
import com.example.ui.components.UserAvatar

private enum class ChatFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    GROUPS("Groups")
}

@Composable
fun ChatsListScreen(
    currentUserId: String,
    profileState: UiState<UserProfile?>,
    chatsState: UiState<List<Chat>>,
    chatStatesMap: Map<String, ChatState>,
    directoryState: UiState<List<DirectoryEntry>>,
    onOpenChat: (String) -> Unit,
    onNavigateToPeople: () -> Unit,
    onOpenSavedMessages: () -> Unit,
    onOpenDverChat: () -> Unit,
    onCreateGroup: (title: String, peers: List<DirectoryEntry>) -> Unit,
    onTogglePin: (chatId: String, currentPinned: Boolean) -> Unit,
    onToggleMute: (chatId: String, currentMuted: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(ChatFilter.ALL) }
    var showFabMenu by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }

    val profile = (profileState as? UiState.Success)?.data
    val directoryPeople = remember(directoryState, currentUserId) {
        ((directoryState as? UiState.Success)?.data ?: emptyList())
            .filter { it.userId != currentUserId }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top editorial header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = profile?.handle?.takeIf { it.isNotBlank() }?.let { "@$it" }
                            ?: "Messages & rooms",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                UserAvatar(
                    name = profile?.displayName ?: "Me",
                    photoUrl = profile?.photoUrl,
                    size = 42.dp
                )
            }

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.chats_search_placeholder)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .testTag("chats_search_input")
            )

            // Filter Chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                ChatFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                    )
                }
            }

            when (chatsState) {
                is UiState.Loading -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(
                                text = chatsState.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                }
                is UiState.Success -> {
                    val filteredChats = remember(
                        chatsState.data,
                        chatStatesMap,
                        searchQuery,
                        selectedFilter,
                        currentUserId
                    ) {
                        val q = searchQuery.trim().lowercase()
                        chatsState.data
                            .filter { chat ->
                                val title = chat.displayTitle(currentUserId).lowercase()
                                val matchesQuery = q.isEmpty() ||
                                    title.contains(q) ||
                                    chat.lastMessageText.lowercase().contains(q)

                                val state = chatStatesMap[chat.id]
                                val lastMsgTime = chat.lastMessageAt ?: chat.createdAt
                                val lastReadTime = state?.lastReadAt
                                val isUnread = lastMsgTime != null &&
                                    chat.lastMessageSenderId.isNotBlank() &&
                                    chat.lastMessageSenderId != currentUserId &&
                                    (lastReadTime == null || lastMsgTime.toDate().after(lastReadTime.toDate()))

                                val matchesFilter = when (selectedFilter) {
                                    ChatFilter.ALL -> true
                                    ChatFilter.UNREAD -> isUnread
                                    ChatFilter.GROUPS -> chat.resolvedType == ChatType.GROUP
                                }
                                matchesQuery && matchesFilter
                            }
                            .sortedWith(
                                compareByDescending<Chat> { chatStatesMap[it.id]?.pinned == true }
                                    .thenByDescending { (it.lastMessageAt ?: it.createdAt)?.toDate()?.time ?: 0L }
                            )
                    }

                    if (filteredChats.isEmpty()) {
                        EmptyChatsView(
                            isFiltered = searchQuery.isNotBlank() || selectedFilter != ChatFilter.ALL,
                            onOpenDverChat = onOpenDverChat,
                            onOpenSavedMessages = onOpenSavedMessages,
                            onNavigateToPeople = onNavigateToPeople
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 4.dp,
                                bottom = 96.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredChats, key = { it.id }) { chat ->
                                val state = chatStatesMap[chat.id]
                                ChatListRow(
                                    chat = chat,
                                    chatState = state,
                                    currentUserId = currentUserId,
                                    onClick = { onOpenChat(chat.id) },
                                    onTogglePin = { onTogglePin(chat.id, state?.pinned == true) },
                                    onToggleMute = { onToggleMute(chat.id, state?.muted == true) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compose / New Chat Floating Action Button with action menu
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = { showFabMenu = true },
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.AddComment,
                        contentDescription = stringResource(R.string.action_new_chat)
                    )
                },
                text = { Text(stringResource(R.string.action_new_chat)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("new_chat_fab")
            )

            DropdownMenu(
                expanded = showFabMenu,
                onDismissRequest = { showFabMenu = false }
            ) {
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(Icons.Outlined.MeetingRoom, contentDescription = null)
                    },
                    text = { Text("Чат с Дверью (6+, бесплатно)") },
                    onClick = {
                        showFabMenu = false
                        onOpenDverChat()
                    }
                )
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(Icons.Outlined.PersonSearch, contentDescription = null)
                    },
                    text = { Text("Direct message") },
                    onClick = {
                        showFabMenu = false
                        onNavigateToPeople()
                    }
                )
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(Icons.Outlined.GroupAdd, contentDescription = null)
                    },
                    text = { Text(stringResource(R.string.action_create_group)) },
                    onClick = {
                        showFabMenu = false
                        showGroupDialog = true
                    }
                )
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(Icons.Outlined.BookmarkBorder, contentDescription = null)
                    },
                    text = { Text(stringResource(R.string.action_saved_messages)) },
                    onClick = {
                        showFabMenu = false
                        onOpenSavedMessages()
                    }
                )
            }
        }
    }

    if (showGroupDialog) {
        CreateGroupDialog(
            people = directoryPeople,
            onDismiss = { showGroupDialog = false },
            onCreate = { title, selected ->
                showGroupDialog = false
                onCreateGroup(title, selected)
            }
        )
    }
}

@Composable
private fun EmptyChatsView(
    isFiltered: Boolean,
    onOpenDverChat: () -> Unit,
    onOpenSavedMessages: () -> Unit,
    onNavigateToPeople: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 24.dp)
    ) {
        if (!isFiltered) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_chats),
                contentDescription = "No conversations yet",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .height(176.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Spacer(modifier = Modifier.height(20.dp))
        }

        Text(
            text = if (isFiltered) "No matching chats" else stringResource(R.string.chats_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (isFiltered) {
                "Try a different search term or switch filters."
            } else {
                stringResource(R.string.chats_empty_subtitle)
            },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!isFiltered) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onOpenDverChat,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("empty_open_dver_button")
            ) {
                Icon(Icons.Rounded.MeetingRoom, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Поговорить с Дверью")
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onNavigateToPeople,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_find_people_button")
                ) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Find people")
                }
                OutlinedButton(
                    onClick = onOpenSavedMessages,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_saved_messages_button")
                ) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Saved Notes")
                }
            }
        }
    }
}
