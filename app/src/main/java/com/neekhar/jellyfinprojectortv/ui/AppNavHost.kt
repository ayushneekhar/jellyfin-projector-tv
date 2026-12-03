package com.neekhar.jellyfinprojectortv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neekhar.jellyfinprojectortv.AppContainer
import com.neekhar.jellyfinprojectortv.BuildConfig
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.SyncPlayStatusBadge
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvNavPill
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayNavigationEvent
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import com.neekhar.jellyfinprojectortv.ui.detail.DetailScreen
import com.neekhar.jellyfinprojectortv.ui.detail.DetailViewModel
import com.neekhar.jellyfinprojectortv.ui.home.HomeScreen
import com.neekhar.jellyfinprojectortv.ui.home.HomeViewModel
import com.neekhar.jellyfinprojectortv.ui.library.LibraryScreen
import com.neekhar.jellyfinprojectortv.ui.library.LibraryViewModel
import com.neekhar.jellyfinprojectortv.ui.login.LoginScreen
import com.neekhar.jellyfinprojectortv.ui.login.LoginViewModel
import com.neekhar.jellyfinprojectortv.ui.player.PlayerScreen
import com.neekhar.jellyfinprojectortv.ui.player.PlayerViewModel
import com.neekhar.jellyfinprojectortv.ui.search.SearchScreen
import com.neekhar.jellyfinprojectortv.ui.search.SearchViewModel
import com.neekhar.jellyfinprojectortv.ui.syncplay.SyncPlaySidePanel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class MainTab {
    HOME,
    LIBRARY,
    SEARCH,
    ACCOUNT,
}

private sealed interface AppRoute {
    data object Main : AppRoute
    data class Detail(val itemId: String) : AppRoute
    data class Player(
        val itemId: String,
        val startPositionMs: Long,
        val autoPlay: Boolean,
        val launchNonce: Long = System.nanoTime(),
    ) : AppRoute
}

@Composable
fun JellyfinTvRoot(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var bootstrapping by remember { mutableStateOf(true) }
    var activeSession by remember { mutableStateOf<StoredSession?>(null) }

    LaunchedEffect(Unit) {
        val loaded = container.sessionStore.loadSession()
        if (loaded.isSignedIn) {
            container.jellyfinApi.updateSession(loaded)
            container.syncPlayManager.startSession()
            activeSession = loaded
        } else {
            activeSession = null
        }
        bootstrapping = false
    }

    when {
        bootstrapping -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvColors.bg),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = TvColors.accent,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        activeSession == null -> {
            val loginVm: LoginViewModel = viewModel(
                key = "login",
                factory = simpleVmFactory {
                    LoginViewModel(
                        sessionStore = container.sessionStore,
                        jellyfinApi = container.jellyfinApi,
                        onSignedIn = { saved ->
                            container.jellyfinApi.updateSession(saved)
                            container.syncPlayManager.startSession()
                            activeSession = saved
                        },
                    )
                },
            )
            LoginScreen(viewModel = loginVm)
        }
        else -> {
            SignedInShell(
                container = container,
                session = activeSession!!,
                onSignOut = {
                    scope.launch {
                        container.syncPlayManager.stopSession()
                        container.sessionStore.clearAuth()
                        container.jellyfinApi.updateSession(StoredSession())
                        activeSession = null
                    }
                },
            )
        }
    }
}

@Composable
private fun SignedInShell(
    container: AppContainer,
    session: StoredSession,
    onSignOut: () -> Unit,
) {
    val syncPlayState by container.syncPlayManager.state.collectAsStateWithLifecycle()
    val backStack = remember { mutableStateListOf<AppRoute>(AppRoute.Main) }
    var activeTab by remember { mutableStateOf(MainTab.HOME) }
    var showSyncPlayPanel by remember { mutableStateOf(false) }
    var globalToast by remember { mutableStateOf<String?>(null) }

    val homeVm: HomeViewModel = viewModel(
        key = "home_${session.userId}",
        factory = simpleVmFactory { HomeViewModel(container.jellyfinApi) },
    )
    val libraryVm: LibraryViewModel = viewModel(
        key = "library_${session.userId}",
        factory = simpleVmFactory { LibraryViewModel(container.jellyfinApi) },
    )
    val searchVm: SearchViewModel = viewModel(
        key = "search_${session.userId}",
        factory = simpleVmFactory { SearchViewModel(container.jellyfinApi) },
    )

    val homeState by homeVm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(homeState.feed.libraries) {
        if (homeState.feed.libraries.isNotEmpty()) {
            libraryVm.setLibraries(homeState.feed.libraries)
        }
    }

    // Listen for SyncPlay PlayQueue auto-launch when user is outside Player
    LaunchedEffect(container.syncPlayManager) {
        container.syncPlayManager.navigationEvents.collect { ev ->
            when (ev) {
                is SyncPlayNavigationEvent.OpenPlayer -> {
                    showSyncPlayPanel = false
                    val top = backStack.lastOrNull()
                    if (top !is AppRoute.Player) {
                        backStack.add(
                            AppRoute.Player(
                                itemId = ev.itemId,
                                startPositionMs = ev.startPositionMs,
                                autoPlay = false,
                            ),
                        )
                    }
                }
            }
        }
    }

    // Show brief SyncPlay toasts on Home/Detail screens
    LaunchedEffect(container.syncPlayManager) {
        container.syncPlayManager.toasts.collect { msg ->
            if (backStack.lastOrNull() !is AppRoute.Player) {
                globalToast = msg
                delay(2_600L)
                if (globalToast == msg) globalToast = null
            }
        }
    }

    val openPlayer: (item: MediaItem, startPositionMs: Long) -> Unit = { item, startMs ->
        if (syncPlayState.joined) {
            container.syncPlayManager.queueItemInGroup(item.id, startMs)
            backStack.add(
                AppRoute.Player(
                    itemId = item.id,
                    startPositionMs = startMs,
                    autoPlay = false,
                ),
            )
        } else {
            backStack.add(
                AppRoute.Player(
                    itemId = item.id,
                    startPositionMs = startMs,
                    autoPlay = true,
                ),
            )
        }
    }

    val startSyncPlayForItem: (item: MediaItem, startPositionMs: Long) -> Unit = { item, startMs ->
        if (syncPlayState.joined) {
            container.syncPlayManager.queueItemInGroup(item.id, startMs)
        } else {
            container.syncPlayManager.createGroup(initialItemId = item.id, positionMs = startMs)
        }
        backStack.add(
            AppRoute.Player(
                itemId = item.id,
                startPositionMs = startMs,
                autoPlay = false,
            ),
        )
    }

    val currentRoute = backStack.lastOrNull() ?: AppRoute.Main

    BackHandler(enabled = showSyncPlayPanel || backStack.size > 1 || activeTab != MainTab.HOME) {
        when {
            showSyncPlayPanel -> showSyncPlayPanel = false
            backStack.size > 1 -> {
                val popped = backStack.removeAt(backStack.lastIndex)
                if (popped is AppRoute.Player) {
                    homeVm.refresh()
                }
            }
            activeTab != MainTab.HOME -> activeTab = MainTab.HOME
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.bg),
    ) {
        when (currentRoute) {
            is AppRoute.Main -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    TopNavigationBar(
                        activeTab = activeTab,
                        syncPlayState = syncPlayState,
                        username = session.username,
                        onSelectTab = { tab -> activeTab = tab },
                        onOpenSyncPlay = { showSyncPlayPanel = true },
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        when (activeTab) {
                            MainTab.HOME -> {
                                HomeScreen(
                                    viewModel = homeVm,
                                    syncPlayState = syncPlayState,
                                    onOpenItem = { item ->
                                        backStack.add(AppRoute.Detail(item.id))
                                    },
                                    onPlayItemDirect = { item ->
                                        if (item.isPlayable) {
                                            val startMs = if (item.played) 0L else Formatters.ticksToMs(item.playbackPositionTicks)
                                            openPlayer(item, startMs)
                                        } else {
                                            backStack.add(AppRoute.Detail(item.id))
                                        }
                                    },
                                    onOpenLibrary = { lib ->
                                        libraryVm.setLibraries(homeState.feed.libraries, selectLibraryId = lib.id)
                                        activeTab = MainTab.LIBRARY
                                    },
                                    onOpenSyncPlayPanel = { showSyncPlayPanel = true },
                                    onJoinGroup = { gid -> container.syncPlayManager.joinGroup(gid) },
                                )
                            }
                            MainTab.LIBRARY -> {
                                LibraryScreen(
                                    viewModel = libraryVm,
                                    onOpenItem = { item -> backStack.add(AppRoute.Detail(item.id)) },
                                )
                            }
                            MainTab.SEARCH -> {
                                SearchScreen(
                                    viewModel = searchVm,
                                    onOpenItem = { item -> backStack.add(AppRoute.Detail(item.id)) },
                                )
                            }
                            MainTab.ACCOUNT -> {
                                AccountSettingsView(
                                    session = session,
                                    syncPlayState = syncPlayState,
                                    onRefreshHome = { homeVm.refresh() },
                                    onOpenSyncPlay = { showSyncPlayPanel = true },
                                    onSignOut = onSignOut,
                                )
                            }
                        }
                    }
                }
            }

            is AppRoute.Detail -> {
                val detailVm: DetailViewModel = viewModel(
                    key = "detail_${currentRoute.itemId}",
                    factory = simpleVmFactory {
                        DetailViewModel(
                            jellyfinApi = container.jellyfinApi,
                            itemId = currentRoute.itemId,
                        )
                    },
                )
                DetailScreen(
                    viewModel = detailVm,
                    syncPlayState = syncPlayState,
                    onBack = {
                        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                    },
                    onPlay = { playable, startMs -> openPlayer(playable, startMs) },
                    onStartSyncPlayWithItem = { playable, startMs -> startSyncPlayForItem(playable, startMs) },
                    onJoinSyncPlayGroup = { gid -> container.syncPlayManager.joinGroup(gid) },
                    onOpenSyncPlayPanel = { showSyncPlayPanel = true },
                )
            }

            is AppRoute.Player -> {
                val playerVm: PlayerViewModel = viewModel(
                    key = "player_${currentRoute.launchNonce}",
                    factory = simpleVmFactory {
                        PlayerViewModel(
                            jellyfinApi = container.jellyfinApi,
                            syncPlayManager = container.syncPlayManager,
                            initialItemId = currentRoute.itemId,
                            initialStartPositionMs = currentRoute.startPositionMs,
                            initialAutoPlay = currentRoute.autoPlay,
                        )
                    },
                )
                PlayerScreen(
                    viewModel = playerVm,
                    jellyfinApi = container.jellyfinApi,
                    okHttpClient = container.okHttpClient,
                    onExit = {
                        if (backStack.size > 1) {
                            backStack.removeAt(backStack.lastIndex)
                            homeVm.refresh()
                        }
                    },
                )
            }
        }

        // Global SyncPlay panel overlay (for Home / Library / Search / Detail)
        if (showSyncPlayPanel && currentRoute !is AppRoute.Player) {
            SyncPlaySidePanel(
                syncPlayState = syncPlayState,
                onRefreshGroups = { container.syncPlayManager.refreshOpenGroups() },
                onCreateGroup = { container.syncPlayManager.createGroup() },
                onJoinGroup = { gid ->
                    container.syncPlayManager.joinGroup(gid)
                    showSyncPlayPanel = false
                },
                onLeaveGroup = {
                    container.syncPlayManager.leaveGroup(disconnectSocket = false, showLeaveToast = true)
                },
                onClose = { showSyncPlayPanel = false },
            )
        }

        // Global toast pill
        if (!globalToast.isNullOrBlank() && currentRoute !is AppRoute.Player) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(TvColors.surfaceRaised)
                    .border(1.dp, TvColors.accent.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Text(
                    text = globalToast!!,
                    color = TvColors.text,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun TopNavigationBar(
    activeTab: MainTab,
    syncPlayState: SyncPlayUiState,
    username: String,
    onSelectTab: (MainTab) -> Unit,
    onOpenSyncPlay: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TvColors.bg)
            .padding(horizontal = 40.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(TvColors.accent),
                )
                Text(
                    text = "Jellyfin TV",
                    color = TvColors.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvNavPill(
                    label = "Home",
                    selected = activeTab == MainTab.HOME,
                    icon = Icons.Rounded.Home,
                    onClick = { onSelectTab(MainTab.HOME) },
                )
                TvNavPill(
                    label = "Library",
                    selected = activeTab == MainTab.LIBRARY,
                    icon = Icons.Rounded.VideoLibrary,
                    onClick = { onSelectTab(MainTab.LIBRARY) },
                )
                TvNavPill(
                    label = "Search",
                    selected = activeTab == MainTab.SEARCH,
                    icon = Icons.Rounded.Search,
                    onClick = { onSelectTab(MainTab.SEARCH) },
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            syncPlayState.statusChip?.let { chip ->
                SyncPlayStatusBadge(chip = chip)
            }
            TvNavPill(
                label = if (syncPlayState.joined) "SyncPlay" else "Watch Together",
                selected = false,
                icon = Icons.Rounded.Group,
                badgeCount = if (!syncPlayState.joined) syncPlayState.openGroups.size else 0,
                highlightAccent = syncPlayState.joined || syncPlayState.openGroups.isNotEmpty(),
                onClick = onOpenSyncPlay,
            )
            TvNavPill(
                label = username.ifBlank { "Account" },
                selected = activeTab == MainTab.ACCOUNT,
                icon = Icons.Rounded.Person,
                onClick = { onSelectTab(MainTab.ACCOUNT) },
            )
        }
    }
}

@Composable
private fun AccountSettingsView(
    session: StoredSession,
    syncPlayState: SyncPlayUiState,
    onRefreshHome: () -> Unit,
    onOpenSyncPlay: () -> Unit,
    onSignOut: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp, vertical = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, RoundedCornerShape(16.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Server & Device",
                color = TvColors.text,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )

            InfoRow("Server", "${session.serverName.ifBlank { "Jellyfin" }} (${session.serverUrl})")
            InfoRow("User", session.username)
            InfoRow("Device", "${SessionStore.deviceName()} · ${session.deviceId.take(16)}")
            InfoRow(
                "SyncPlay Socket",
                buildString {
                    append(syncPlayState.connectionStatus.name.lowercase().replaceFirstChar { it.uppercase() })
                    syncPlayState.pingMs?.let { append(" · ${it}ms ping") }
                },
            )
            InfoRow("App Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")

            Spacer(Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(
                    label = "Refresh Library",
                    onClick = onRefreshHome,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Refresh,
                )
                TvButton(
                    label = "SyncPlay",
                    onClick = onOpenSyncPlay,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Group,
                )
                TvButton(
                    label = "Sign Out",
                    onClick = onSignOut,
                    variant = TvButtonVariant.Danger,
                    icon = Icons.AutoMirrored.Rounded.Logout,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = TvColors.textDim, fontSize = 14.sp)
        Spacer(Modifier.width(16.dp))
        Text(
            text = value,
            color = TvColors.text,
            style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Suppress("UNCHECKED_CAST")
private fun <T : ViewModel> simpleVmFactory(creator: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        override fun <V : ViewModel> create(modelClass: Class<V>): V = creator() as V
    }
