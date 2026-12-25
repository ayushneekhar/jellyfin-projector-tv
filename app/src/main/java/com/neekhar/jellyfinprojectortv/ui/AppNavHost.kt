package com.neekhar.jellyfinprojectortv.ui

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neekhar.jellyfinprojectortv.AppContainer
import com.neekhar.jellyfinprojectortv.BuildConfig
import com.neekhar.jellyfinprojectortv.core.storage.PcApiConfig
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.data.subsync.PcApiSubsyncClient
import com.neekhar.jellyfinprojectortv.data.subsync.SubsyncResult
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.AmbientScreensaverOverlay
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.core.ui.IdleStage
import com.neekhar.jellyfinprojectortv.core.ui.RequestInitialFocus
import com.neekhar.jellyfinprojectortv.core.ui.SyncPlayStatusBadge
import com.neekhar.jellyfinprojectortv.core.ui.TvButton
import com.neekhar.jellyfinprojectortv.core.ui.TvButtonVariant
import com.neekhar.jellyfinprojectortv.core.ui.TvNavPill
import com.neekhar.jellyfinprojectortv.core.ui.computeTopBarVisualMetrics
import com.neekhar.jellyfinprojectortv.core.ui.topBarGradientScrim
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.neekhar.jellyfinprojectortv.core.update.ApkRelease
import com.neekhar.jellyfinprojectortv.core.update.ApkUpdateState
import com.neekhar.jellyfinprojectortv.core.update.InstallLaunchResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.syncplay.DeviceAudioState
import com.neekhar.jellyfinprojectortv.data.syncplay.RemoteVolumeAction
import com.neekhar.jellyfinprojectortv.data.syncplay.RemoteVolumeCommand
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayNavigationEvent
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import com.neekhar.jellyfinprojectortv.ui.person.PersonScreen
import com.neekhar.jellyfinprojectortv.ui.person.PersonViewModel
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
import com.neekhar.jellyfinprojectortv.ui.player.readDeviceAudioState
import com.neekhar.jellyfinprojectortv.ui.search.SearchScreen
import com.neekhar.jellyfinprojectortv.ui.search.SearchViewModel
import com.neekhar.jellyfinprojectortv.ui.syncplay.SyncPlaySidePanel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class MainTab {
    HOME,
    LIBRARY,
    SEARCH,
    ACCOUNT,
}

private sealed interface AppRoute {
    data object Main : AppRoute
    data class Person(val personId: String, val personName: String, val personImageUrl: String?) : AppRoute
    data class Detail(val itemId: String) : AppRoute
    data class Player(
        val itemId: String,
        val startPositionMs: Long,
        val autoPlay: Boolean,
        val mediaSourceId: String? = null,
        val audioStreamIndex: Int? = null,
        val subtitleStreamIndex: Int? = null,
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
        runCatching { container.sessionStore.loadPlayerPrefs() }
        runCatching { container.sessionStore.loadPcApiConfig() }
            .getOrNull()
            ?.let { container.pcApiSubsyncClient.updateConfig(it) }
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val syncPlayState by container.syncPlayManager.state.collectAsStateWithLifecycle()
    val updateState by container.apkUpdater.state.collectAsStateWithLifecycle()
    val idleStage by container.idleTracker.stage.collectAsStateWithLifecycle()

    val backStack = remember { mutableStateListOf<AppRoute>(AppRoute.Main) }
    var activeTab by remember { mutableStateOf(MainTab.HOME) }
    var isHomeScrolled by remember { mutableStateOf(false) }
    var showSyncPlayPanel by remember { mutableStateOf(false) }
    var wasSyncPlayPanelOpen by remember { mutableStateOf(false) }
    var focusRestoreNonce by remember { mutableIntStateOf(0) }
    var globalToast by remember { mutableStateOf<String?>(null) }
    var dismissedUpdateTag by remember { mutableStateOf<String?>(null) }
    val topBarHomeFocusRequester = remember { FocusRequester() }
    val homePrimaryFocusRequester = remember { FocusRequester() }
    val homeTopEntryFocusRequester = remember { FocusRequester() }
    var isHomeTopEntryAttached by remember { mutableStateOf(false) }

    LaunchedEffect(activeTab) {
        if (activeTab != MainTab.HOME) {
            isHomeScrolled = false
        }
    }

    LaunchedEffect(showSyncPlayPanel) {
        if (wasSyncPlayPanelOpen && !showSyncPlayPanel) {
            focusRestoreNonce++
        }
        wasSyncPlayPanelOpen = showSyncPlayPanel
    }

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

    val showToast: (String) -> Unit = { msg ->
        scope.launch {
            globalToast = msg
            delay(2_600L)
            if (globalToast == msg) globalToast = null
        }
    }

    // Silent GitHub Releases self-update check shortly after launch
    LaunchedEffect(container.apkUpdater) {
        delay(2_500L)
        container.apkUpdater.checkForUpdate(silent = true)
    }

    // Periodic idle screensaver & 30m auto-sleep evaluator
    LaunchedEffect(container.idleTracker) {
        while (true) {
            delay(5_000L)
            container.idleTracker.evaluateNow()
        }
    }

    // Wake ambient screensaver whenever a remote-control WebSocket command arrives
    LaunchedEffect(container.syncPlayManager) {
        container.syncPlayManager.remoteActivitySignals.collect {
            container.idleTracker.recordUserActivity()
        }
    }

    // Handle remote Volume commands across Home, Detail, and Player
    LaunchedEffect(container.syncPlayManager, context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        container.syncPlayManager.volumeCommands.collect { cmd ->
            if (audioManager != null) {
                val applied = applyRemoteVolumeCommand(audioManager, cmd)
                if (applied != null) {
                    container.syncPlayManager.notifyDeviceAudioStateChanged(
                        volumeLevel = applied.audioState.volumeLevel,
                        isMuted = applied.audioState.isMuted,
                    )
                    showToast(applied.toastMessage)
                }
            }
        }
    }

    // Listen for SyncPlay PlayQueue auto-launch & Jellyfin remote Play / DisplayContent navigation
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
                                autoPlay = ev.autoPlay,
                                mediaSourceId = ev.mediaSourceId,
                                audioStreamIndex = ev.audioStreamIndex,
                                subtitleStreamIndex = ev.subtitleStreamIndex,
                            ),
                        )
                    }
                }
                is SyncPlayNavigationEvent.OpenDetail -> {
                    showSyncPlayPanel = false
                    val top = backStack.lastOrNull()
                    if (top is AppRoute.Player) {
                        backStack.removeAt(backStack.lastIndex)
                    }
                    val currentTop = backStack.lastOrNull()
                    if (currentTop !is AppRoute.Detail || currentTop.itemId != ev.itemId) {
                        backStack.add(AppRoute.Detail(ev.itemId))
                    }
                }
            }
        }
    }

    // Show brief SyncPlay / DisplayMessage toasts on Home/Detail screens
    LaunchedEffect(container.syncPlayManager) {
        container.syncPlayManager.toasts.collect { msg ->
            if (backStack.lastOrNull() !is AppRoute.Player) {
                showToast(msg)
            }
        }
    }

    val startUpdateDownloadAndInstall: (ApkRelease) -> Unit = { release ->
        scope.launch {
            val res = container.apkUpdater.downloadAndPrepare(release)
            res.onSuccess { apkFile ->
                when (val launched = container.apkUpdater.launchInstall(apkFile)) {
                    is InstallLaunchResult.Launched -> Unit
                    is InstallLaunchResult.PermissionRequired -> {
                        showToast("Enable \"Install unknown apps\" for Jellyfin TV, then tap Install")
                        runCatching { context.startActivity(launched.settingsIntent) }
                    }
                    is InstallLaunchResult.Failed -> showToast(launched.message)
                }
            }.onFailure { err ->
                showToast(err.message ?: "Update download failed")
            }
        }
    }

    val launchReadyInstall: () -> Unit = {
        val ready = container.apkUpdater.state.value as? ApkUpdateState.ReadyToInstall
        if (ready != null) {
            when (val launched = container.apkUpdater.launchInstall(ready.apkFile)) {
                is InstallLaunchResult.Launched -> Unit
                is InstallLaunchResult.PermissionRequired -> {
                    showToast("Enable \"Install unknown apps\" for Jellyfin TV")
                    runCatching { context.startActivity(launched.settingsIntent) }
                }
                is InstallLaunchResult.Failed -> showToast(launched.message)
            }
        }
    }

    val openPlayer: (item: MediaItem, startPositionMs: Long, mediaSourceId: String?) -> Unit =
        { item, startMs, mediaSourceId ->
            showSyncPlayPanel = false
            if (syncPlayState.joined) {
                container.syncPlayManager.queueItemInGroup(item.id, startMs)
                backStack.add(
                    AppRoute.Player(
                        itemId = item.id,
                        startPositionMs = startMs,
                        autoPlay = false,
                        mediaSourceId = mediaSourceId,
                    ),
                )
            } else {
                backStack.add(
                    AppRoute.Player(
                        itemId = item.id,
                        startPositionMs = startMs,
                        autoPlay = true,
                        mediaSourceId = mediaSourceId,
                    ),
                )
            }
        }

    val startSyncPlayForItem: (item: MediaItem, startPositionMs: Long, mediaSourceId: String?) -> Unit =
        { item, startMs, mediaSourceId ->
            showSyncPlayPanel = false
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
                    mediaSourceId = mediaSourceId,
                ),
            )
        }

    val currentRoute = backStack.lastOrNull() ?: AppRoute.Main

    val ambientBackdrops = remember(homeState.feed) {
        (homeState.feed.continueWatching + homeState.feed.nextUp + homeState.feed.recentlyAdded)
            .mapNotNull { it.backdropUrl ?: it.posterUrl }
            .distinct()
            .take(16)
    }

    val hasPendingUpdate = updateState is ApkUpdateState.UpdateAvailable ||
        updateState is ApkUpdateState.ReadyToInstall

    val canHandleShellBack = showSyncPlayPanel || backStack.size > 1 || activeTab != MainTab.HOME
    val handleShellBack: () -> Unit = {
        when {
            showSyncPlayPanel -> showSyncPlayPanel = false
            backStack.size > 1 -> {
                val popped = backStack.removeAt(backStack.lastIndex)
                if (popped is AppRoute.Player && !container.jellyfinApi.hasPendingPlaybackSync()) {
                    homeVm.refreshQuietly()
                }
            }
            activeTab != MainTab.HOME -> activeTab = MainTab.HOME
        }
    }

    BackHandler(enabled = canHandleShellBack, onBack = handleShellBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.bg)
            .onPreviewKeyEvent { keyEvent ->
                if (currentRoute !is AppRoute.Player &&
                    canHandleShellBack &&
                    keyEvent.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE
                ) {
                    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0) {
                        handleShellBack()
                    }
                    true
                } else {
                    false
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties {
                    onEnter = {
                        if (showSyncPlayPanel && currentRoute !is AppRoute.Player) {
                            cancelFocusChange()
                        }
                    }
                }
                .focusGroup(),
        ) {
        when (currentRoute) {
            is AppRoute.Main -> {
                val availUpdate = updateState as? ApkUpdateState.UpdateAvailable
                val showUpdateBanner = availUpdate != null &&
                    dismissedUpdateTag != availUpdate.release.tagName &&
                    activeTab != MainTab.ACCOUNT
                val hasHomeContent = homeState.heroSlides.isNotEmpty() ||
                    homeState.feed.continueWatching.isNotEmpty() ||
                    homeState.feed.nextUp.isNotEmpty() ||
                    homeState.feed.recentlyAdded.isNotEmpty() ||
                    homeState.feed.libraries.isNotEmpty() ||
                    syncPlayState.joined ||
                    syncPlayState.openGroups.isNotEmpty()

                if (activeTab == MainTab.HOME) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        HomeScreen(
                            viewModel = homeVm,
                            jellyfinApi = container.jellyfinApi,
                            trailerResolver = container.trailerResolver,
                            okHttpClient = container.okHttpClient,
                            syncPlayState = syncPlayState,
                            onOpenItem = { item ->
                                backStack.add(AppRoute.Detail(item.id))
                            },
                            onPlayItemDirect = { item ->
                                if (item.isPlayable) {
                                    val startMs = if (item.played) 0L else Formatters.ticksToMs(item.playbackPositionTicks)
                                    openPlayer(item, startMs, item.mediaSources.firstOrNull()?.id)
                                } else if (item.isSeries) {
                                    scope.launch {
                                        val eps = (container.jellyfinApi.getEpisodes(item.id) as? JfResult.Ok)?.data.orEmpty()
                                        val target = eps.firstOrNull { ep -> ep.playbackPositionTicks > 0L && !ep.played }
                                            ?: eps.firstOrNull { ep -> !ep.played }
                                            ?: eps.firstOrNull()
                                        if (target != null) {
                                            val startMs = if (target.played) 0L else Formatters.ticksToMs(target.playbackPositionTicks)
                                            openPlayer(target, startMs, target.mediaSources.firstOrNull()?.id)
                                        } else {
                                            backStack.add(AppRoute.Detail(item.id))
                                        }
                                    }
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
                            trailersEnabled = !showSyncPlayPanel && idleStage == IdleStage.ACTIVE,
                            primaryFocusRequester = homePrimaryFocusRequester,
                            topEntryFocusRequester = homeTopEntryFocusRequester,
                            topBarFocusRequester = topBarHomeFocusRequester,
                            onTopEntryAttachedChanged = { isHomeTopEntryAttached = it },
                            onScrollStateChanged = { isHomeScrolled = it },
                            focusRestoreKey = focusRestoreNonce,
                        )

                        Column(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth(),
                        ) {
                            TopNavigationBar(
                                activeTab = activeTab,
                                syncPlayState = syncPlayState,
                                username = session.username,
                                hasUpdateBadge = hasPendingUpdate,
                                overlayOverHero = homeState.heroSlides.isNotEmpty() || hasHomeContent,
                                isScrolled = isHomeScrolled,
                                homeTabFocusRequester = topBarHomeFocusRequester,
                                onMoveDownFromTopBar = if (!showUpdateBanner && hasHomeContent) {
                                    {
                                        if (isHomeTopEntryAttached) {
                                            runCatching {
                                                homeTopEntryFocusRequester.requestFocus()
                                                true
                                            }.getOrDefault(false)
                                        } else {
                                            // Top item scrolled out of LazyColumn — let Compose's 2D focus search
                                            // land safely on the top visible shelf card with zero crash!
                                            false
                                        }
                                    }
                                } else {
                                    null
                                },
                                onSelectTab = { tab ->
                                    if (tab == activeTab) {
                                        focusRestoreNonce++
                                    } else {
                                        activeTab = tab
                                    }
                                },
                                onOpenSyncPlay = { showSyncPlayPanel = true },
                            )

                            if (showUpdateBanner && availUpdate != null) {
                                UpdatePromptBanner(
                                    release = availUpdate.release,
                                    onInstallNow = {
                                        activeTab = MainTab.ACCOUNT
                                        startUpdateDownloadAndInstall(availUpdate.release)
                                    },
                                    onDismiss = {
                                        dismissedUpdateTag = availUpdate.release.tagName
                                        focusRestoreNonce++
                                    },
                                )
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        TopNavigationBar(
                            activeTab = activeTab,
                            syncPlayState = syncPlayState,
                            username = session.username,
                            hasUpdateBadge = hasPendingUpdate,
                            overlayOverHero = false,
                            isScrolled = false,
                            homeTabFocusRequester = topBarHomeFocusRequester,
                            onSelectTab = { tab ->
                                if (tab == activeTab) {
                                    focusRestoreNonce++
                                } else {
                                    activeTab = tab
                                }
                            },
                            onOpenSyncPlay = { showSyncPlayPanel = true },
                        )

                        if (showUpdateBanner && availUpdate != null) {
                            UpdatePromptBanner(
                                release = availUpdate.release,
                                onInstallNow = {
                                    activeTab = MainTab.ACCOUNT
                                    startUpdateDownloadAndInstall(availUpdate.release)
                                },
                                onDismiss = {
                                    dismissedUpdateTag = availUpdate.release.tagName
                                    focusRestoreNonce++
                                },
                            )
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            when (activeTab) {
                                MainTab.HOME -> Unit
                                MainTab.LIBRARY -> {
                                    LibraryScreen(
                                        viewModel = libraryVm,
                                        onOpenItem = { item -> backStack.add(AppRoute.Detail(item.id)) },
                                        focusRestoreKey = focusRestoreNonce,
                                    )
                                }
                                MainTab.SEARCH -> {
                                    SearchScreen(
                                        viewModel = searchVm,
                                        onOpenItem = { item -> backStack.add(AppRoute.Detail(item.id)) },
                                        focusRestoreKey = focusRestoreNonce,
                                    )
                                }
                                MainTab.ACCOUNT -> {
                                    val pcApiConfig by container.sessionStore.pcApiConfigFlow.collectAsStateWithLifecycle(
                                        initialValue = container.sessionStore.cachedPcApiConfig,
                                    )
                                    AccountSettingsView(
                                        session = session,
                                        pcApiConfig = pcApiConfig,
                                        pcApiClient = container.pcApiSubsyncClient,
                                        syncPlayState = syncPlayState,
                                        updateState = updateState,
                                        onSavePcApiConfig = { cfg ->
                                            scope.launch {
                                                val saved = container.sessionStore.savePcApiConfig(cfg)
                                                container.pcApiSubsyncClient.updateConfig(saved)
                                                showToast(
                                                    if (saved.isConfigured) {
                                                        "Subtitle sync server saved"
                                                    } else {
                                                        "Subtitle sync server cleared"
                                                    },
                                                )
                                            }
                                        },
                                        onCheckUpdate = {
                                            scope.launch { container.apkUpdater.checkForUpdate(silent = false) }
                                        },
                                        onDownloadAndInstall = startUpdateDownloadAndInstall,
                                        onInstallReady = launchReadyInstall,
                                        onRefreshHome = { homeVm.refresh() },
                                        onOpenSyncPlay = { showSyncPlayPanel = true },
                                        onSignOut = onSignOut,
                                        focusRestoreKey = focusRestoreNonce,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            is AppRoute.Person -> {
                val personVm: PersonViewModel = viewModel(
                    key = "person_${currentRoute.personId}",
                    factory = simpleVmFactory { PersonViewModel(container.jellyfinApi, currentRoute.personId) },
                )
                PersonScreen(
                    viewModel = personVm,
                    personName = currentRoute.personName,
                    personImageUrl = currentRoute.personImageUrl,
                    onBack = handleShellBack,
                    onOpenItem = { backStack.add(AppRoute.Detail(it.id)) },
                )
            }

            is AppRoute.Detail -> {
                val detailVm: DetailViewModel = viewModel(
                    key = "detail_${currentRoute.itemId}",
                    factory = simpleVmFactory {
                        DetailViewModel(
                            jellyfinApi = container.jellyfinApi,
                            itemId = currentRoute.itemId,
                            onWatchedChanged = { homeVm.refreshQuietly() },
                        )
                    },
                )
                DetailScreen(
                    viewModel = detailVm,
                    syncPlayState = syncPlayState,
                    onBack = {
                        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                    },
                    onPlay = { playable, startMs, msId -> openPlayer(playable, startMs, msId) },
                    onStartSyncPlayWithItem = { playable, startMs, msId ->
                        startSyncPlayForItem(playable, startMs, msId)
                    },
                    onJoinSyncPlayGroup = { gid -> container.syncPlayManager.joinGroup(gid) },
                    onOpenSyncPlayPanel = { showSyncPlayPanel = true },
                    onOpenPerson = { person ->
                        backStack.add(AppRoute.Person(person.id, person.name, person.imageUrl))
                    },
                    onOpenItem = { similar -> backStack.add(AppRoute.Detail(similar.id)) },
                    focusRestoreKey = focusRestoreNonce,
                )
            }

            is AppRoute.Player -> {
                val playerVm: PlayerViewModel = viewModel(
                    key = "player_${currentRoute.launchNonce}",
                    factory = simpleVmFactory {
                        PlayerViewModel(
                            jellyfinApi = container.jellyfinApi,
                            syncPlayManager = container.syncPlayManager,
                            sessionStore = container.sessionStore,
                            cacheDir = container.cacheDir,
                            initialItemId = currentRoute.itemId,
                            initialStartPositionMs = currentRoute.startPositionMs,
                            initialAutoPlay = currentRoute.autoPlay,
                            initialMediaSourceId = currentRoute.mediaSourceId,
                            initialAudioStreamIndex = currentRoute.audioStreamIndex,
                            initialSubtitleStreamIndex = currentRoute.subtitleStreamIndex,
                            pcApiSubsyncClient = container.pcApiSubsyncClient,
                            onEvictIdleConnections = { container.evictIdleConnections() },
                        )
                    },
                )
                PlayerScreen(
                    viewModel = playerVm,
                    jellyfinApi = container.jellyfinApi,
                    okHttpClient = container.okHttpClient,
                    mediaStreamingClient = container.mediaStreamingClient,
                    idleTracker = container.idleTracker,
                    idleStage = idleStage,
                    onExit = {
                        if (backStack.size > 1) {
                            backStack.removeAt(backStack.lastIndex)
                            if (!container.jellyfinApi.hasPendingPlaybackSync()) {
                                homeVm.refreshQuietly()
                            }
                        }
                    },
                    onAutoExitToDetails = { completedItemId, completedSeriesId ->
                        if (backStack.lastOrNull() is AppRoute.Player) {
                            backStack.removeAt(backStack.lastIndex)
                        }
                        val beneath = backStack.lastOrNull()
                        val alreadyOnTargetDetail = beneath is AppRoute.Detail && (
                            beneath.itemId.equals(completedItemId, ignoreCase = true) ||
                                (!completedSeriesId.isNullOrBlank() && beneath.itemId.equals(completedSeriesId, ignoreCase = true))
                            )
                        if (!alreadyOnTargetDetail) {
                            backStack.add(AppRoute.Detail(completedItemId))
                        }
                        if (!container.jellyfinApi.hasPendingPlaybackSync()) {
                            homeVm.refreshQuietly()
                        }
                    },
                )
            }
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

        // Idle Ambient Screensaver (5m) & Auto-Sleep (30m) overlay
        AmbientScreensaverOverlay(
            stage = idleStage,
            backdropUrls = ambientBackdrops,
            pausedTitle = if (currentRoute is AppRoute.Player) "Playback paused" else null,
        )
    }
}

private data class AppliedRemoteVolume(
    val toastMessage: String,
    val audioState: DeviceAudioState,
)

private fun applyRemoteVolumeCommand(
    audioManager: AudioManager,
    cmd: RemoteVolumeCommand,
): AppliedRemoteVolume? {
    val stream = AudioManager.STREAM_MUSIC
    val maxVol = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
    val toast = when (cmd.action) {
        RemoteVolumeAction.UP -> {
            audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            val pct = ((audioManager.getStreamVolume(stream) * 100f) / maxVol).roundToInt().coerceIn(0, 100)
            "Volume $pct%"
        }
        RemoteVolumeAction.DOWN -> {
            audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
            val pct = ((audioManager.getStreamVolume(stream) * 100f) / maxVol).roundToInt().coerceIn(0, 100)
            "Volume $pct%"
        }
        RemoteVolumeAction.TOGGLE_MUTE -> {
            val wasMuted = audioManager.isStreamMute(stream)
            audioManager.adjustStreamVolume(
                stream,
                if (wasMuted) AudioManager.ADJUST_UNMUTE else AudioManager.ADJUST_MUTE,
                0,
            )
            if (wasMuted) "Unmuted" else "Muted"
        }
        RemoteVolumeAction.MUTE -> {
            audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
            "Muted"
        }
        RemoteVolumeAction.UNMUTE -> {
            audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            "Unmuted"
        }
        RemoteVolumeAction.SET -> {
            val pct = (cmd.level ?: return null).coerceIn(0, 100)
            val targetIdx = ((pct / 100f) * maxVol).roundToInt().coerceIn(0, maxVol)
            audioManager.setStreamVolume(stream, targetIdx, 0)
            "Volume $pct%"
        }
    }
    return AppliedRemoteVolume(
        toastMessage = toast,
        audioState = readDeviceAudioState(audioManager),
    )
}

@Composable
private fun UpdatePromptBanner(
    release: ApkRelease,
    onInstallNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.surface)
            .border(1.dp, TvColors.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = TvColors.accent,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Update available · v${release.versionName}",
                    color = TvColors.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                val sizeTag = Formatters.formatFileSize(release.sizeBytes)
                Text(
                    text = if (sizeTag.isNotEmpty()) {
                        "Download and install directly on this projector ($sizeTag)"
                    } else {
                        "Download and install directly on this projector"
                    },
                    color = TvColors.textDim,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton(
                label = "Update Now",
                onClick = onInstallNow,
                variant = TvButtonVariant.Primary,
                icon = Icons.Rounded.Download,
                compact = true,
            )
            TvButton(
                label = "Later",
                onClick = onDismiss,
                variant = TvButtonVariant.Ghost,
                compact = true,
            )
        }
    }
}

@Composable
private fun TopNavigationBar(
    activeTab: MainTab,
    syncPlayState: SyncPlayUiState,
    username: String,
    hasUpdateBadge: Boolean,
    overlayOverHero: Boolean,
    isScrolled: Boolean,
    homeTabFocusRequester: FocusRequester? = null,
    onMoveDownFromTopBar: (() -> Boolean)? = null,
    onSelectTab: (MainTab) -> Unit,
    onOpenSyncPlay: () -> Unit,
) {
    var topBarHasFocus by remember { mutableStateOf(false) }

    // Pure GPU alpha + scale emphasis (constant pill layout dimensions -> zero relayout thrash)
    val metrics = remember(topBarHasFocus) { computeTopBarVisualMetrics(hasFocus = topBarHasFocus) }
    val barAlpha by animateFloatAsState(
        targetValue = metrics.barAlpha,
        animationSpec = tween(durationMillis = 130, easing = FastOutSlowInEasing),
        label = "topBarAlpha",
    )
    val barScale by animateFloatAsState(
        targetValue = metrics.barScale,
        animationSpec = tween(durationMillis = 130, easing = FastOutSlowInEasing),
        label = "topBarScale",
    )

    val pillHeight = metrics.pillHeightDp.dp
    val iconSize = metrics.iconSizeDp.dp
    val fontSize = metrics.fontSizeSp.sp
    val pillHorizPadding = metrics.horizontalPaddingDp.dp
    val iconSpacing = 6.dp
    val pillGap = 4.dp

    // Subtle live clock displayed top-right (non-focusable)
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(30_000L)
        }
    }

    val barBackgroundModifier = if (overlayOverHero) {
        Modifier.topBarGradientScrim(elevated = isScrolled || topBarHasFocus)
    } else {
        Modifier.background(TvColors.bg)
    }

    // Safely redirect Down from Top Bar without ever binding an unattached LazyColumn FocusRequester
    val safeDownKeyModifier = if (onMoveDownFromTopBar != null) {
        Modifier.onPreviewKeyEvent { keyEvent ->
            if (keyEvent.key == Key.DirectionDown) {
                if (keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0) {
                    onMoveDownFromTopBar()
                } else {
                    false
                }
            } else {
                false
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(barBackgroundModifier)
            .padding(horizontal = 36.dp, vertical = 8.dp),
    ) {
        // Horizontally centered Netflix-style pill strip (GPU-only scale/alpha)
        val stripShape = RoundedCornerShape(999.dp)
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    alpha = barAlpha
                    scaleX = barScale
                    scaleY = barScale
                }
                .clip(stripShape)
                .background(Color(0xFF0A0A0A).copy(alpha = if (topBarHasFocus) 0.92f else 0.68f))
                .border(
                    width = 1.dp,
                    color = if (topBarHasFocus) {
                        TvColors.hairline.copy(alpha = 0.95f)
                    } else {
                        TvColors.hairline.copy(alpha = 0.45f)
                    },
                    shape = stripShape,
                )
                .focusGroup()
                .onFocusChanged { topBarHasFocus = it.hasFocus }
                .then(safeDownKeyModifier)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(pillGap),
        ) {
            TvNavPill(
                label = "Home",
                selected = activeTab == MainTab.HOME,
                icon = Icons.Rounded.Home,
                height = pillHeight,
                horizontalPadding = pillHorizPadding,
                iconSize = iconSize,
                fontSize = fontSize,
                iconSpacing = iconSpacing,
                onClick = { onSelectTab(MainTab.HOME) },
                modifier = Modifier
                    .then(
                        if (homeTabFocusRequester != null) {
                            Modifier.focusRequester(homeTabFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                    .focusProperties { left = FocusRequester.Cancel },
            )
            TvNavPill(
                label = "Library",
                selected = activeTab == MainTab.LIBRARY,
                icon = Icons.Rounded.VideoLibrary,
                height = pillHeight,
                horizontalPadding = pillHorizPadding,
                iconSize = iconSize,
                fontSize = fontSize,
                iconSpacing = iconSpacing,
                onClick = { onSelectTab(MainTab.LIBRARY) },
            )
            TvNavPill(
                label = "Search",
                selected = activeTab == MainTab.SEARCH,
                icon = Icons.Rounded.Search,
                height = pillHeight,
                horizontalPadding = pillHorizPadding,
                iconSize = iconSize,
                fontSize = fontSize,
                iconSpacing = iconSpacing,
                onClick = { onSelectTab(MainTab.SEARCH) },
            )
            TvNavPill(
                label = if (syncPlayState.joined) "SyncPlay" else "Watch Together",
                selected = false,
                icon = Icons.Rounded.Group,
                badgeCount = if (!syncPlayState.joined) syncPlayState.openGroups.size else 0,
                highlightAccent = syncPlayState.joined || syncPlayState.openGroups.isNotEmpty(),
                height = pillHeight,
                horizontalPadding = pillHorizPadding,
                iconSize = iconSize,
                fontSize = fontSize,
                iconSpacing = iconSpacing,
                onClick = onOpenSyncPlay,
            )
            TvNavPill(
                label = username.ifBlank { "Account" },
                selected = activeTab == MainTab.ACCOUNT,
                icon = Icons.Rounded.Person,
                badgeCount = if (hasUpdateBadge) 1 else 0,
                highlightAccent = hasUpdateBadge && activeTab != MainTab.ACCOUNT,
                height = pillHeight,
                horizontalPadding = pillHorizPadding,
                iconSize = iconSize,
                fontSize = fontSize,
                iconSpacing = iconSpacing,
                maxLabelWidth = 96.dp,
                onClick = { onSelectTab(MainTab.ACCOUNT) },
                modifier = Modifier.focusProperties { right = FocusRequester.Cancel },
            )
        }

        // Subtle top-right SyncPlay status badge & ambient clock (non-focusable)
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .graphicsLayer { alpha = if (topBarHasFocus) 0.90f else 0.65f },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            syncPlayState.statusChip?.let { chip ->
                SyncPlayStatusBadge(chip = chip)
            }
            if (clockText.isNotEmpty() && syncPlayState.statusChip == null) {
                Text(
                    text = clockText,
                    color = TvColors.textDim,
                    style = TabularNumStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                )
            }
        }
    }
}

@Composable
private fun AccountSettingsView(
    session: StoredSession,
    pcApiConfig: PcApiConfig,
    pcApiClient: PcApiSubsyncClient,
    syncPlayState: SyncPlayUiState,
    updateState: ApkUpdateState,
    onSavePcApiConfig: (PcApiConfig) -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadAndInstall: (ApkRelease) -> Unit,
    onInstallReady: () -> Unit,
    onRefreshHome: () -> Unit,
    onOpenSyncPlay: () -> Unit,
    onSignOut: () -> Unit,
    focusRestoreKey: Int = 0,
) {
    val refreshFocus = remember { FocusRequester() }
    val updateCtaFocus = remember { FocusRequester() }
    var accountHasFocus by remember { mutableStateOf(false) }
    var showPcApiDialog by remember { mutableStateOf(false) }
    val hasUpdateCta = updateState is ApkUpdateState.UpdateAvailable ||
        updateState is ApkUpdateState.ReadyToInstall

    RequestInitialFocus(
        focusRequester = if (hasUpdateCta) updateCtaFocus else refreshFocus,
        enabled = !showPcApiDialog,
        key1 = focusRestoreKey,
        key2 = hasUpdateCta,
        key3 = updateState is ApkUpdateState.ReadyToInstall,
        isTargetFocused = { accountHasFocus },
    )

    Row(
        modifier = Modifier
            .fillMaxSize()
            .onFocusChanged { accountHasFocus = it.hasFocus }
            .padding(horizontal = 40.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, RoundedCornerShape(16.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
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
            InfoRow(
                "Subtitle Sync (pc-api)",
                if (pcApiConfig.isConfigured) pcApiConfig.baseUrl else "Not configured",
            )
            InfoRow("App Version", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            InfoRow("Idle Protection", "Ambient at 5m · Auto-sleep at 30m")

            Spacer(Modifier.height(4.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(
                    label = "Refresh Library",
                    onClick = onRefreshHome,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Refresh,
                    compact = true,
                    modifier = Modifier.focusRequester(refreshFocus),
                )
                TvButton(
                    label = "SyncPlay",
                    onClick = onOpenSyncPlay,
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.Group,
                    compact = true,
                )
                TvButton(
                    label = "Subtitle Sync",
                    onClick = { showPcApiDialog = true },
                    variant = TvButtonVariant.Secondary,
                    icon = Icons.Rounded.GraphicEq,
                    compact = true,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(
                    label = "Sign Out",
                    onClick = onSignOut,
                    variant = TvButtonVariant.Danger,
                    icon = Icons.AutoMirrored.Rounded.Logout,
                    compact = true,
                )
            }
        }

        // Self-Updater Card (GitHub Releases: ayushneekhar/jellyfin-projector-tv)
        Column(
            modifier = Modifier
                .width(400.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, RoundedCornerShape(16.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = TvColors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "App Updates",
                    color = TvColors.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            when (updateState) {
                is ApkUpdateState.Idle -> {
                    Text(
                        text = "Checks GitHub Releases (ayushneekhar/jellyfin-projector-tv) for new projector APKs.",
                        color = TvColors.textDim,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    )
                    TvButton(
                        label = "Check for Updates",
                        onClick = onCheckUpdate,
                        variant = TvButtonVariant.Secondary,
                        icon = Icons.Rounded.Refresh,
                    )
                }
                is ApkUpdateState.Checking -> {
                    TvButton(
                        label = "Checking…",
                        onClick = {},
                        variant = TvButtonVariant.Secondary,
                        busy = true,
                    )
                }
                is ApkUpdateState.UpToDate -> {
                    Text(
                        text = "Up to date (v${updateState.currentVersion}).",
                        color = TvColors.ok,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    TvButton(
                        label = "Check Again",
                        onClick = onCheckUpdate,
                        variant = TvButtonVariant.Secondary,
                        icon = Icons.Rounded.Refresh,
                    )
                }
                is ApkUpdateState.UpdateAvailable -> {
                    val rel = updateState.release
                    Text(
                        text = "Version ${rel.versionName} is ready",
                        color = TvColors.accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val sizeLabel = Formatters.formatFileSize(rel.sizeBytes)
                    if (sizeLabel.isNotEmpty()) {
                        Text(
                            text = "${rel.assetName} · $sizeLabel",
                            color = TvColors.textDim,
                            style = TabularNumStyle.copy(fontSize = 12.5.sp),
                        )
                    }
                    TvButton(
                        label = "Download & Install v${rel.versionName}",
                        onClick = { onDownloadAndInstall(rel) },
                        variant = TvButtonVariant.Primary,
                        icon = Icons.Rounded.Download,
                        modifier = Modifier.focusRequester(updateCtaFocus),
                    )
                }
                is ApkUpdateState.Downloading -> {
                    val dlStr = Formatters.formatFileSize(updateState.bytesDownloaded)
                    val totStr = Formatters.formatFileSize(updateState.totalBytes)
                    val pct = (updateState.progress * 100f).roundToInt().coerceIn(0, 100)
                    Text(
                        text = "Downloading v${updateState.release.versionName} · $pct%",
                        color = TvColors.text,
                        style = TabularNumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(TvColors.meterTrack),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(updateState.progress.coerceIn(0.02f, 1f))
                                .fillMaxHeight()
                                .background(TvColors.accent),
                        )
                    }
                    if (totStr.isNotEmpty()) {
                        Text(
                            text = "$dlStr / $totStr",
                            color = TvColors.textDim,
                            style = TabularNumStyle.copy(fontSize = 12.5.sp),
                        )
                    }
                }
                is ApkUpdateState.Verifying -> {
                    TvButton(
                        label = "Verifying SHA-256…",
                        onClick = {},
                        variant = TvButtonVariant.Secondary,
                        busy = true,
                    )
                }
                is ApkUpdateState.ReadyToInstall -> {
                    Text(
                        text = "v${updateState.release.versionName} downloaded and verified.",
                        color = TvColors.ok,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    TvButton(
                        label = "Install v${updateState.release.versionName}",
                        onClick = onInstallReady,
                        variant = TvButtonVariant.Primary,
                        icon = Icons.Rounded.SystemUpdate,
                        modifier = Modifier.focusRequester(updateCtaFocus),
                    )
                }
                is ApkUpdateState.Error -> {
                    Text(
                        text = updateState.message,
                        color = TvColors.bad,
                        fontSize = 13.5.sp,
                    )
                    TvButton(
                        label = "Retry Check",
                        onClick = onCheckUpdate,
                        variant = TvButtonVariant.Secondary,
                        icon = Icons.Rounded.Refresh,
                    )
                }
            }
        }
    }

    if (showPcApiDialog) {
        PcApiConfigDialog(
            initialConfig = pcApiConfig,
            pcApiClient = pcApiClient,
            onSave = { updated ->
                onSavePcApiConfig(updated)
                showPcApiDialog = false
            },
            onDismiss = { showPcApiDialog = false },
        )
    }
}

@Composable
private fun PcApiConfigDialog(
    initialConfig: PcApiConfig,
    pcApiClient: PcApiSubsyncClient,
    onSave: (PcApiConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var baseUrl by remember(initialConfig) { mutableStateOf(initialConfig.baseUrl) }
    var apiToken by remember(initialConfig) { mutableStateOf(initialConfig.apiToken) }
    var cfClientId by remember(initialConfig) { mutableStateOf(initialConfig.cfClientId) }
    var cfClientSecret by remember(initialConfig) { mutableStateOf(initialConfig.cfClientSecret) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testSuccess by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TvColors.text,
        unfocusedTextColor = TvColors.text,
        cursorColor = TvColors.accent,
        focusedBorderColor = TvColors.accent,
        unfocusedBorderColor = TvColors.hairline,
        focusedContainerColor = TvColors.bg,
        unfocusedContainerColor = TvColors.bg,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(TvColors.surface)
                .border(1.dp, TvColors.hairline, RoundedCornerShape(16.dp))
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Subtitle Sync Server (pc-api)",
                color = TvColors.text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Optional: connect pc-api to enable Auto-Sync (ffsubsync), Save to .srt, and Undo (.orig) directly on the projector.",
                color = TvColors.textDim,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
            )

            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                singleLine = true,
                label = { Text("Server URL", color = TvColors.textDim) },
                placeholder = { Text("https://api.neekhar.dev", color = TvColors.textFaint) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = fieldColors,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = apiToken,
                onValueChange = { apiToken = it },
                singleLine = true,
                label = { Text("API Token (optional on Tailscale)", color = TvColors.textDim) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = fieldColors,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = cfClientId,
                onValueChange = { cfClientId = it },
                singleLine = true,
                label = { Text("Cloudflare Access Client ID (optional)", color = TvColors.textDim) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                colors = fieldColors,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = cfClientSecret,
                onValueChange = { cfClientSecret = it },
                singleLine = true,
                label = { Text("Cloudflare Access Client Secret (optional)", color = TvColors.textDim) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                colors = fieldColors,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (!testStatus.isNullOrBlank()) {
                Text(
                    text = testStatus!!,
                    color = if (testSuccess) TvColors.ok else TvColors.bad,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TvButton(
                    label = if (testing) "Testing…" else "Test",
                    onClick = {
                        if (testing) return@TvButton
                        val draft = PcApiConfig(
                            baseUrl = baseUrl,
                            apiToken = apiToken,
                            cfClientId = cfClientId,
                            cfClientSecret = cfClientSecret,
                        )
                        testing = true
                        testStatus = null
                        scope.launch {
                            when (val res = pcApiClient.testConnection(draft)) {
                                is SubsyncResult.Ok -> {
                                    testSuccess = true
                                    testStatus = res.data
                                }
                                is SubsyncResult.Err -> {
                                    testSuccess = false
                                    testStatus = res.message
                                }
                            }
                            testing = false
                        }
                    },
                    variant = TvButtonVariant.Secondary,
                    busy = testing,
                    compact = true,
                )
                Spacer(Modifier.weight(1f))
                TvButton(
                    label = "Cancel",
                    onClick = onDismiss,
                    variant = TvButtonVariant.Ghost,
                    compact = true,
                )
                TvButton(
                    label = "Save",
                    onClick = {
                        onSave(
                            PcApiConfig(
                                baseUrl = baseUrl,
                                apiToken = apiToken,
                                cfClientId = cfClientId,
                                cfClientSecret = cfClientSecret,
                            ),
                        )
                    },
                    variant = TvButtonVariant.Primary,
                    compact = true,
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Suppress("UNCHECKED_CAST")
private fun <T : ViewModel> simpleVmFactory(creator: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        override fun <V : ViewModel> create(modelClass: Class<V>): V = creator() as V
    }
