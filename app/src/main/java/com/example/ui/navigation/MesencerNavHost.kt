package com.example.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.auth.signOut
import com.example.data.model.ModerationStatus
import com.example.data.model.UiState
import com.example.data.remote.MessengerRepository
import com.example.ui.screens.ChatThreadScreen
import com.example.ui.screens.ChatsListScreen
import com.example.ui.screens.DeveloperScreen
import com.example.ui.screens.PeopleScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.viewmodel.ChatThreadViewModel
import com.example.ui.viewmodel.MainViewModel
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_CHATS = "chats"
const val ROUTE_PEOPLE = "people"
const val ROUTE_PROFILE = "profile"
const val ROUTE_CHAT_THREAD = "chat/{chatId}"

private data class TopTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TOP_TABS = listOf(
    TopTab(ROUTE_CHATS, R.string.nav_chats, Icons.Rounded.Forum, Icons.Outlined.Forum),
    TopTab(ROUTE_PEOPLE, R.string.nav_people, Icons.Rounded.Group, Icons.Outlined.Group),
    TopTab(ROUTE_PROFILE, R.string.nav_profile, Icons.Rounded.Person, Icons.Outlined.Person)
)

@Composable
fun MesencerAuthenticatedApp(
    currentUserId: String,
    developerAccessCode: String? = null,
    onSignedOut: () -> Unit
) {
    val mainViewModel: MainViewModel = viewModel(
        key = "${currentUserId}_${developerAccessCode.orEmpty()}",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                MainViewModel(
                    repository = MessengerRepository(db),
                    currentUserId = currentUserId,
                    developerAccessCode = developerAccessCode
                )
            }
        }
    )

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showTopChrome = currentRoute in setOf(ROUTE_CHATS, ROUTE_PEOPLE, ROUTE_PROFILE)

    val profileState by mainViewModel.myProfile.collectAsStateWithLifecycle()
    val directoryState by mainViewModel.directory.collectAsStateWithLifecycle()
    val chatsState by mainViewModel.chats.collectAsStateWithLifecycle()
    val chatStatesMap by mainViewModel.chatStates.collectAsStateWithLifecycle()
    val statusBanner by mainViewModel.statusBanner.collectAsStateWithLifecycle()
    val myModerationEntry by mainViewModel.myModerationEntry.collectAsStateWithLifecycle()
    val isDeveloperClaimed by mainViewModel.isDeveloperClaimed.collectAsStateWithLifecycle()
    val showDeveloperPanel by mainViewModel.showDeveloperPanel.collectAsStateWithLifecycle()
    val developerUsers by mainViewModel.developerUsers.collectAsStateWithLifecycle()
    val developerReports by mainViewModel.developerReports.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            mainViewModel.clearStatusBanner()
        }
    }

    if (showDeveloperPanel) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            DeveloperScreen(
                usersState = developerUsers,
                reportsState = developerReports,
                onApplyModeration = { targetUserId, status, note, reportId ->
                    mainViewModel.applyModeration(targetUserId, status, note, reportId)
                },
                onDismissReport = { reportId, note ->
                    mainViewModel.dismissReport(reportId, note)
                },
                onOpenChats = { mainViewModel.closeDeveloperPanel() },
                onExitDeveloperSignOut = { doSignOut ->
                    mainViewModel.clearDeveloperClaimOnSignOut {
                        doSignOut()
                        onSignedOut()
                    }
                },
                modifier = Modifier.padding(innerPadding)
            )
        }
        return
    }

    if (myModerationEntry?.resolvedModeration == ModerationStatus.BANNED && !isDeveloperClaimed) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Block,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Аккаунт заблокирован",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = myModerationEntry?.moderationNote?.takeIf { it.isNotBlank() }
                        ?: "Доступ к сообщениям ограничен модератором.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = {
                        signOut(
                            credentialManager = credentialManager,
                            scope = scope,
                            onSignOutComplete = onSignedOut
                        )
                    }
                ) {
                    Text("Выйти из аккаунта")
                }
            }
        }
        return
    }

    val openChatRoute: (String) -> Unit = { chatId ->
        navController.navigate("chat/$chatId") {
            launchSingleTop = true
        }
    }

    val navigateTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showTopChrome && !useRail) {
                    NavigationBar {
                        TOP_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val label = stringResource(tab.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopChrome && useRail) {
                    NavigationRail {
                        TOP_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val label = stringResource(tab.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_tab_${tab.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_CHATS
                    ) {
                        composable(ROUTE_CHATS) {
                            ChatsListScreen(
                                currentUserId = currentUserId,
                                profileState = profileState,
                                chatsState = chatsState,
                                chatStatesMap = chatStatesMap,
                                directoryState = directoryState,
                                onOpenChat = openChatRoute,
                                onNavigateToPeople = { navigateTab(ROUTE_PEOPLE) },
                                onOpenSavedMessages = {
                                    mainViewModel.openSavedMessages(openChatRoute)
                                },
                                onOpenDverChat = {
                                    mainViewModel.openDverChat(openChatRoute)
                                },
                                onCreateGroup = { title, peers ->
                                    mainViewModel.createGroupChat(title, peers, openChatRoute)
                                },
                                onTogglePin = mainViewModel::togglePin,
                                onToggleMute = mainViewModel::toggleMute
                            )
                        }

                        composable(ROUTE_PEOPLE) {
                            PeopleScreen(
                                currentUserId = currentUserId,
                                directoryState = directoryState,
                                onMessagePerson = { peer ->
                                    mainViewModel.openDirectChat(peer, openChatRoute)
                                },
                                onOpenDverChat = {
                                    mainViewModel.openDverChat(openChatRoute)
                                },
                                onOpenSavedMessages = {
                                    mainViewModel.openSavedMessages(openChatRoute)
                                },
                                onCreateGroup = { title, peers ->
                                    mainViewModel.createGroupChat(title, peers, openChatRoute)
                                },
                                onReportPerson = { person, reason ->
                                    mainViewModel.submitReport(person, reason)
                                }
                            )
                        }

                        composable(ROUTE_PROFILE) {
                            ProfileScreen(
                                currentUserId = currentUserId,
                                profileState = profileState,
                                directoryState = directoryState,
                                isDeveloperClaimed = isDeveloperClaimed,
                                onOpenDeveloperPanel = { mainViewModel.openDeveloperPanel() },
                                onBeforeSignOut = { ready ->
                                    mainViewModel.clearDeveloperClaimOnSignOut(ready)
                                },
                                onSaveProfile = { name, handle, bio, discoverable, onDone ->
                                    mainViewModel.updateProfile(name, handle, bio, discoverable, onDone)
                                },
                                onSignedOut = onSignedOut
                            )
                        }

                        composable(
                            route = ROUTE_CHAT_THREAD,
                            arguments = listOf(navArgument("chatId") { type = NavType.StringType })
                        ) { entry ->
                            val chatId = entry.arguments?.getString("chatId").orEmpty()
                            val threadViewModel: ChatThreadViewModel = viewModel(
                                key = "${currentUserId}_$chatId",
                                factory = viewModelFactory {
                                    initializer {
                                        val app = checkNotNull(this[APPLICATION_KEY]) {
                                            "APPLICATION_KEY missing from CreationExtras"
                                        }
                                        val db = FirebaseFirestore.getInstance(
                                            app.getString(R.string.firestore_database_id)
                                        )
                                        ChatThreadViewModel(
                                            MessengerRepository(db),
                                            chatId = chatId,
                                            currentUserId = currentUserId
                                        )
                                    }
                                }
                            )
                            val otherPeople = remember(directoryState, currentUserId) {
                                ((directoryState as? UiState.Success)?.data ?: emptyList())
                                    .filter { it.userId != currentUserId }
                            }
                            ChatThreadScreen(
                                viewModel = threadViewModel,
                                currentUserEntry = mainViewModel.currentUserAsDirectoryEntry(),
                                directoryPeople = otherPeople,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
