package com.example.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.auth.signOut
import com.example.data.model.DirectoryEntry
import com.example.data.model.ModerationStatus
import com.example.data.model.ReportStatus
import com.example.data.model.UiState
import com.example.data.model.UserReport
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatChatTimestamp

private data class ModerationConfirmTarget(
    val userId: String,
    val userName: String,
    val status: ModerationStatus?,
    val reportId: String? = null,
    val isDismissOnly: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperScreen(
    usersState: UiState<List<DirectoryEntry>>,
    reportsState: UiState<List<UserReport>>,
    onApplyModeration: (targetUserId: String, status: ModerationStatus, note: String, reportId: String?) -> Unit,
    onDismissReport: (reportId: String, note: String) -> Unit,
    onOpenChats: () -> Unit,
    onExitDeveloperSignOut: (onComplete: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var userSearch by remember { mutableStateOf("") }
    var pendingConfirm by remember { mutableStateOf<ModerationConfirmTarget?>(null) }
    var moderatorNote by remember { mutableStateOf("") }

    val users = (usersState as? UiState.Success)?.data ?: emptyList()
    val reports = (reportsState as? UiState.Success)?.data ?: emptyList()
    val openReportCount = remember(reports) { reports.count { it.resolvedStatus == ReportStatus.OPEN } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = "Режим разработчика",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Пользователи: ${users.size} · Открытых жалоб: $openReportCount",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    TextButton(
                        onClick = onOpenChats,
                        modifier = Modifier.testTag("dev_open_chats_button")
                    ) {
                        Icon(Icons.Rounded.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Чаты")
                    }
                    IconButton(
                        onClick = {
                            onExitDeveloperSignOut {
                                signOut(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onSignOutComplete = {}
                                )
                            }
                        },
                        modifier = Modifier.testTag("dev_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = "Выйти из аккаунта"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .widthIn(max = 820.dp)
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Жалобы ($openReportCount)") },
                    modifier = Modifier.testTag("dev_tab_reports")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Пользователи (${users.size})") },
                    modifier = Modifier.testTag("dev_tab_users")
                )
            }

            if (selectedTab == 0) {
                ReportsTabContent(
                    reportsState = reportsState,
                    onChooseAction = { target ->
                        moderatorNote = ""
                        pendingConfirm = target
                    }
                )
            } else {
                UsersTabContent(
                    usersState = usersState,
                    reports = reports,
                    searchQuery = userSearch,
                    onSearchChange = { userSearch = it },
                    onChooseAction = { target ->
                        moderatorNote = ""
                        pendingConfirm = target
                    }
                )
            }
        }
    }

    val confirm = pendingConfirm
    if (confirm != null) {
        val actionTitle = when {
            confirm.isDismissOnly -> "Отклонить жалобу?"
            confirm.status == ModerationStatus.WARNED -> "Предупредить ${confirm.userName}"
            confirm.status == ModerationStatus.MUTED -> "Ограничить чат (мут) для ${confirm.userName}"
            confirm.status == ModerationStatus.BANNED -> "Заблокировать ${confirm.userName}"
            else -> "Снять ограничения с ${confirm.userName}"
        }
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text(actionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (confirm.isDismissOnly) {
                            "Жалоба будет помечена как отклонённая без наказания пользователя."
                        } else {
                            "Пользователь сразу получит уведомление и выбранное ограничение."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = moderatorNote,
                        onValueChange = { moderatorNote = it.take(300) },
                        label = { Text("Комментарий модератора (необязательно)") },
                        placeholder = { Text("Причина решения…") },
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dev_moderation_note_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConfirm = null
                        if (confirm.isDismissOnly && confirm.reportId != null) {
                            onDismissReport(confirm.reportId, moderatorNote)
                        } else if (confirm.status != null) {
                            onApplyModeration(confirm.userId, confirm.status, moderatorNote, confirm.reportId)
                        }
                    },
                    modifier = Modifier.testTag("dev_confirm_moderation_button")
                ) {
                    Text("Подтвердить")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun ReportsTabContent(
    reportsState: UiState<List<UserReport>>,
    onChooseAction: (ModerationConfirmTarget) -> Unit
) {
    when (reportsState) {
        is UiState.Loading -> {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CircularProgressIndicator()
            }
        }
        is UiState.Error -> {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Text(reportsState.message, color = MaterialTheme.colorScheme.error)
            }
        }
        is UiState.Success -> {
            val reports = reportsState.data
            if (reports.isEmpty()) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Жалоб пока нет",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Если кто-то отправит жалобу, здесь появятся 3 последних сообщения пользователя.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(reports, key = { it.id }) { report ->
                        ReportCard(report = report, onChooseAction = onChooseAction)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportCard(
    report: UserReport,
    onChooseAction: (ModerationConfirmTarget) -> Unit
) {
    val isOpen = report.resolvedStatus == ReportStatus.OPEN
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = if (isOpen) 2.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dev_report_card_${report.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Report,
                        contentDescription = null,
                        tint = if (isOpen) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "${report.reportedUserName} (@${report.reportedUserHandle})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "От: ${report.reporterName} · ${formatChatTimestamp(report.createdAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    color = when (report.resolvedStatus) {
                        ReportStatus.OPEN -> MaterialTheme.colorScheme.errorContainer
                        ReportStatus.RESOLVED -> MaterialTheme.colorScheme.primaryContainer
                        ReportStatus.DISMISSED -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = report.resolvedStatus.labelRu,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when (report.resolvedStatus) {
                            ReportStatus.OPEN -> MaterialTheme.colorScheme.onErrorContainer
                            ReportStatus.RESOLVED -> MaterialTheme.colorScheme.onPrimaryContainer
                            ReportStatus.DISMISSED -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Причина: ${report.reason}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // 3 recent messages from the reported user
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Text(
                        text = "3 последних сообщения пользователя:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (report.recentMessages.isEmpty()) {
                        Text(
                            text = "В общих чатах сообщений не найдено.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        report.recentMessages.forEachIndexed { idx, msg ->
                            Text(
                                text = "${idx + 1}. $msg",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (isOpen) {
                HorizontalDivider()
                Text(
                    text = "Принять меры:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalButton(
                        onClick = {
                            onChooseAction(
                                ModerationConfirmTarget(
                                    userId = report.reportedUserId,
                                    userName = report.reportedUserName,
                                    status = ModerationStatus.WARNED,
                                    reportId = report.id
                                )
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Предупр.", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = {
                            onChooseAction(
                                ModerationConfirmTarget(
                                    userId = report.reportedUserId,
                                    userName = report.reportedUserName,
                                    status = ModerationStatus.MUTED,
                                    reportId = report.id
                                )
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Мут", maxLines = 1)
                    }
                    Button(
                        onClick = {
                            onChooseAction(
                                ModerationConfirmTarget(
                                    userId = report.reportedUserId,
                                    userName = report.reportedUserName,
                                    status = ModerationStatus.BANNED,
                                    reportId = report.id
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Бан", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = {
                        onChooseAction(
                            ModerationConfirmTarget(
                                userId = report.reportedUserId,
                                userName = report.reportedUserName,
                                status = null,
                                reportId = report.id,
                                isDismissOnly = true
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Отклонить жалобу")
                }
            } else {
                Text(
                    text = "Решение: ${report.resolvedAction.labelRu}" +
                        if (!report.developerNote.isNullOrBlank()) " · ${report.developerNote}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun UsersTabContent(
    usersState: UiState<List<DirectoryEntry>>,
    reports: List<UserReport>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onChooseAction: (ModerationConfirmTarget) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Поиск пользователя по имени или @handle…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("dev_users_search_input")
        )

        when (usersState) {
            is UiState.Loading -> {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
                    Text(usersState.message, color = MaterialTheme.colorScheme.error)
                }
            }
            is UiState.Success -> {
                val q = searchQuery.trim().lowercase().removePrefix("@")
                val filtered = remember(usersState.data, q) {
                    if (q.isEmpty()) usersState.data
                    else usersState.data.filter {
                        it.displayName.lowercase().contains(q) || it.handle.lowercase().contains(q)
                    }
                }
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.userId }) { user ->
                        val openReportsForUser = reports.count {
                            it.reportedUserId == user.userId && it.resolvedStatus == ReportStatus.OPEN
                        }
                        val status = user.resolvedModeration
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    UserAvatar(
                                        name = user.displayName,
                                        photoUrl = user.photoUrl,
                                        size = 44.dp
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = user.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "@${user.handle}" + if (!user.discoverable) " · скрыт" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        color = when (status) {
                                            ModerationStatus.ACTIVE -> MaterialTheme.colorScheme.secondaryContainer
                                            ModerationStatus.WARNED -> MaterialTheme.colorScheme.tertiaryContainer
                                            ModerationStatus.MUTED -> MaterialTheme.colorScheme.tertiaryContainer
                                            ModerationStatus.BANNED -> MaterialTheme.colorScheme.errorContainer
                                        },
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = status.labelRu,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (openReportsForUser > 0) {
                                    Text(
                                        text = "Открытых жалоб: $openReportsForUser",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (!user.moderationNote.isNullOrBlank() && status != ModerationStatus.ACTIVE) {
                                    Text(
                                        text = "Заметка: ${user.moderationNote}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (status != ModerationStatus.ACTIVE) {
                                        FilledTonalButton(
                                            onClick = {
                                                onChooseAction(
                                                    ModerationConfirmTarget(
                                                        userId = user.userId,
                                                        userName = user.displayName,
                                                        status = ModerationStatus.ACTIVE
                                                    )
                                                )
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Снять")
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            onChooseAction(
                                                ModerationConfirmTarget(
                                                    userId = user.userId,
                                                    userName = user.displayName,
                                                    status = ModerationStatus.WARNED
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Предупр.", maxLines = 1)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            onChooseAction(
                                                ModerationConfirmTarget(
                                                    userId = user.userId,
                                                    userName = user.displayName,
                                                    status = ModerationStatus.MUTED
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Мут", maxLines = 1)
                                    }
                                    if (status != ModerationStatus.BANNED) {
                                        Button(
                                            onClick = {
                                                onChooseAction(
                                                    ModerationConfirmTarget(
                                                        userId = user.userId,
                                                        userName = user.displayName,
                                                        status = ModerationStatus.BANNED
                                                    )
                                                )
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.error,
                                                contentColor = MaterialTheme.colorScheme.onError
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Бан", maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
