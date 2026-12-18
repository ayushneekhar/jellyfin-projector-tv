package com.neekhar.jellyfinprojectortv.data.syncplay

import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * App-scoped Jellyfin SyncPlay manager coordinating WebSocket events, NTP clock sync,
 * open group discovery, PlayQueue auto-launch, Ready/Buffering handshake, and drift correction
 * across Home, Detail, and Player screens.
 */
class SyncPlayManager(
    private val scope: CoroutineScope,
    private val jellyfinApi: JellyfinApiClient,
    private val client: SyncPlayClient,
    private val monoClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val timeSync: SyncPlayTimeSyncEstimator = SyncPlayTimeSyncEstimator(monoClockMs = monoClockMs),
    private val driftController: SyncPlayDriftController = SyncPlayDriftController(),
) {
    private val _state = MutableStateFlow(SyncPlayUiState())
    val state: StateFlow<SyncPlayUiState> = _state.asStateFlow()

    private val _commands = MutableSharedFlow<SyncPlayPlayerCommand>(extraBufferCapacity = 32)
    val commands: SharedFlow<SyncPlayPlayerCommand> = _commands.asSharedFlow()

    private val _navigationEvents = MutableSharedFlow<SyncPlayNavigationEvent>(extraBufferCapacity = 8)
    val navigationEvents: SharedFlow<SyncPlayNavigationEvent> = _navigationEvents.asSharedFlow()

    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    private val _volumeCommands = MutableSharedFlow<RemoteVolumeCommand>(extraBufferCapacity = 16)
    val volumeCommands: SharedFlow<RemoteVolumeCommand> = _volumeCommands.asSharedFlow()

    private val _deviceAudioChanges = MutableSharedFlow<DeviceAudioState>(extraBufferCapacity = 16)
    val deviceAudioChanges: SharedFlow<DeviceAudioState> = _deviceAudioChanges.asSharedFlow()

    private val _remoteActivitySignals = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val remoteActivitySignals: SharedFlow<Unit> = _remoteActivitySignals.asSharedFlow()

    private val _wsReconnected = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val wsReconnected: SharedFlow<Unit> = _wsReconnected.asSharedFlow()

    private var wsCollectJob: Job? = null
    private var periodicSyncJob: Job? = null
    private var groupPollJob: Job? = null
    private var bufferingDebounceJob: Job? = null
    private var readySettleJob: Job? = null
    private var rejoinJob: Job? = null

    @Volatile
    internal var intentionalLeave: Boolean = false
        private set

    @Volatile
    internal var activeDesiredGroupId: String? = null
        private set

    @Volatile
    private var rejoinInProgress: Boolean = false

    @Volatile
    private var pendingForceRejoin: Boolean = false

    @Volatile
    private var silentRejoinGraceUntilMonoMs: Long = 0L

    @Volatile
    private var activeAnchor: SyncPlayAnchor? = null

    @Volatile
    private var currentLoadedItemId: String = ""

    @Volatile
    private var playerActive: Boolean = false

    @Volatile
    private var lastExoPositionMs: Long = 0L

    @Volatile
    private var lastExoReady: Boolean = false

    @Volatile
    private var lastExoPlaying: Boolean = false

    private var awaitingReadyAfterQueue: Boolean = false
    private var awaitingReadyAfterSeek: Boolean = false
    private var reportedBuffering: Boolean = false
    private var readySentForEpoch: Int = -1
    private var syncEpoch: Int = 0

    init {
        wsCollectJob = scope.launch {
            client.wsEvents.collect { ev ->
                handleWsEvent(ev)
            }
        }
    }

    /**
     * Call after sign-in or session restore to open the persistent SyncPlay WebSocket
     * and begin polling open groups.
     */
    fun startSession() {
        val sess = jellyfinApi.currentSession
        if (!sess.isSignedIn) return
        _state.update {
            it.copy(
                selfUserName = sess.username.ifBlank { it.selfUserName },
                connectionStatus = if (client.isWebSocketConnected) {
                    SyncPlayConnectionStatus.CONNECTED
                } else {
                    SyncPlayConnectionStatus.CONNECTING
                },
            )
        }
        scope.launch {
            if (client.ensureWebSocketConnected()) {
                runInitialTimeSyncBurst()
            }
            refreshOpenGroupsInternal()
            startOpenGroupPolling()
        }
    }

    fun stopSession() {
        groupPollJob?.cancel()
        groupPollJob = null
        leaveGroup(disconnectSocket = true, showLeaveToast = false)
        timeSync.reset()
        _state.value = SyncPlayUiState()
    }

    fun setPlayerActive(active: Boolean, loadedItemId: String = "") {
        playerActive = active
        if (active && loadedItemId.isNotBlank()) {
            currentLoadedItemId = loadedItemId.trim()
        } else if (!active) {
            currentLoadedItemId = ""
            lastExoReady = false
            lastExoPlaying = false
        }
    }

    fun updateLoadedItem(jellyfinItemId: String) {
        currentLoadedItemId = jellyfinItemId.trim()
    }

    fun notifyDeviceAudioStateChanged(volumeLevel: Int, isMuted: Boolean) {
        _deviceAudioChanges.tryEmit(
            DeviceAudioState(
                volumeLevel = volumeLevel.coerceIn(0, 100),
                isMuted = isMuted,
            ),
        )
    }

    fun refreshOpenGroups() {
        scope.launch { refreshOpenGroupsInternal() }
    }

    private suspend fun refreshOpenGroupsInternal() {
        if (!jellyfinApi.currentSession.isSignedIn) return
        _state.update { it.copy(loadingGroups = true) }
        when (val res = client.listGroups()) {
            is SyncPlayHttpResult.Ok -> {
                val sessions = runCatching { jellyfinApi.getSessionsBestEffort() }.getOrDefault(emptyList())
                val sessionByUser = sessions
                    .filter { !it.userName.isNullOrBlank() && it.nowPlayingItem != null }
                    .associateBy { it.userName!!.trim().lowercase(Locale.US) }

                val enriched = res.data.map { dto ->
                    val base = dto.toOpenGroup()
                    val matchedSession = base.participants
                        .firstNotNullOfOrNull { p -> sessionByUser[p.trim().lowercase(Locale.US)] }
                    val np = matchedSession?.nowPlayingItem
                    if (np != null) {
                        val isEp = np.type.equals("Episode", ignoreCase = true)
                        val title = if (isEp && !np.seriesName.isNullOrBlank()) np.seriesName else np.name
                        val epLabel = if (isEp) {
                            val code = Formatters.formatEpisodeCode(np.parentIndexNumber, np.indexNumber)
                            listOf(code, np.name).filter { it.isNotBlank() }.joinToString(" · ")
                        } else {
                            null
                        }
                        base.copy(
                            nowPlayingItemId = np.id,
                            nowPlayingSeriesId = np.seriesId,
                            nowPlayingTitle = title,
                            nowPlayingEpisodeLabel = epLabel,
                        )
                    } else {
                        base
                    }
                }
                val sessionUsername = jellyfinApi.currentSession.username
                _state.update { cur ->
                    reduceOpenGroupsRefreshed(
                        cur = cur,
                        openGroups = enriched,
                        sessionUsername = sessionUsername,
                    )
                }
                reconcileDesiredGroupAfterPoll(enriched, sessionUsername)
            }
            is SyncPlayHttpResult.Err -> {
                _state.update {
                    it.copy(
                        loadingGroups = false,
                        error = if (it.openGroups.isEmpty()) res.message else null,
                    )
                }
            }
        }
    }

    private fun startOpenGroupPolling() {
        groupPollJob?.cancel()
        groupPollJob = scope.launch {
            while (isActive && jellyfinApi.currentSession.isSignedIn) {
                delay(GROUP_POLL_INTERVAL_MS)
                if (!jellyfinApi.currentSession.isSignedIn) break
                refreshOpenGroupsInternal()
            }
        }
    }

    /**
     * Creates a new SyncPlay group. If [initialItemId] is provided, immediately queues it
     * at [positionMs] so all future joiners sync to that item.
     */
    fun createGroup(
        initialItemId: String? = null,
        positionMs: Long = 0L,
        customGroupName: String? = null,
    ) {
        intentionalLeave = false
        pendingForceRejoin = false
        rejoinJob?.cancel()
        rejoinJob = null
        rejoinInProgress = false
        scope.launch {
            _state.update {
                it.copy(
                    busy = true,
                    error = null,
                    connectionStatus = if (client.isWebSocketConnected) {
                        SyncPlayConnectionStatus.CONNECTED
                    } else {
                        SyncPlayConnectionStatus.CONNECTING
                    },
                )
            }
            if (!client.ensureWebSocketConnected()) {
                _state.update {
                    it.copy(
                        busy = false,
                        connectionStatus = SyncPlayConnectionStatus.DISCONNECTED,
                        error = "Could not connect to Jellyfin WebSocket.",
                    )
                }
                return@launch
            }
            if (!timeSync.hasSync) runInitialTimeSyncBurst()
            val selfName = jellyfinApi.currentSession.username.ifBlank { "Projector" }
            val groupName = customGroupName?.trim()?.takeIf { it.isNotEmpty() }
                ?: "${SyncPlayHelpers.formatDisplayName(selfName)}'s group"

            when (val created = client.newGroup(groupName)) {
                is SyncPlayHttpResult.Err -> {
                    _state.update { it.copy(busy = false, error = created.message) }
                }
                is SyncPlayHttpResult.Ok -> {
                    val info = created.data
                    activeDesiredGroupId = info.groupId.trim().takeIf { it.isNotEmpty() }
                    val cleanItem = initialItemId?.trim().orEmpty()
                    if (cleanItem.isNotEmpty()) {
                        beginSyncEpoch(afterQueue = true)
                    }
                    _state.update { cur ->
                        reduceGroupCreated(
                            cur = cur,
                            info = info,
                            fallbackGroupName = groupName,
                            selfName = selfName,
                        )
                    }
                    startPeriodicTimeSync()
                    if (timeSync.hasSync) {
                        runCatching { client.ping(timeSync.pingMs) }
                    }
                    if (cleanItem.isNotEmpty()) {
                        val startTicks = Formatters.msToTicks(positionMs.coerceAtLeast(0L))
                        client.setNewQueue(
                            itemIds = listOf(cleanItem),
                            playingItemPosition = 0,
                            startPositionTicks = startTicks,
                        )
                    }
                    emitToast("SyncPlay group started")
                    refreshOpenGroupsInternal()
                }
            }
        }
    }

    fun joinGroup(groupId: String) {
        val cleanGroupId = groupId.trim()
        if (cleanGroupId.isEmpty()) return
        intentionalLeave = false
        pendingForceRejoin = false
        rejoinJob?.cancel()
        rejoinJob = null
        rejoinInProgress = false
        scope.launch {
            _state.update {
                it.copy(
                    busy = true,
                    error = null,
                    connectionStatus = if (client.isWebSocketConnected) {
                        SyncPlayConnectionStatus.CONNECTED
                    } else {
                        SyncPlayConnectionStatus.CONNECTING
                    },
                )
            }
            if (!client.ensureWebSocketConnected()) {
                _state.update {
                    it.copy(
                        busy = false,
                        connectionStatus = SyncPlayConnectionStatus.DISCONNECTED,
                        error = "Could not connect to Jellyfin WebSocket.",
                    )
                }
                return@launch
            }
            if (!timeSync.hasSync) runInitialTimeSyncBurst()
            if (_state.value.joined && _state.value.groupId != cleanGroupId) {
                runCatching { client.leaveGroup() }
            }
            beginSyncEpoch(afterQueue = true)
            when (val joined = client.joinGroup(cleanGroupId)) {
                is SyncPlayHttpResult.Err -> {
                    _state.update { it.copy(busy = false, error = joined.message) }
                }
                is SyncPlayHttpResult.Ok -> {
                    activeDesiredGroupId = cleanGroupId
                    val selfName = jellyfinApi.currentSession.username.ifBlank { "Projector" }
                    val known = _state.value.openGroups.firstOrNull { it.groupId == cleanGroupId }
                    _state.update { cur ->
                        reduceJoinGroupSuccess(
                            cur = cur,
                            groupId = cleanGroupId,
                            known = known,
                            selfName = selfName,
                        )
                    }
                    startPeriodicTimeSync()
                    if (timeSync.hasSync) {
                        runCatching { client.ping(timeSync.pingMs) }
                    }
                    emitToast("Joined SyncPlay group")
                    refreshOpenGroupsInternal()
                }
            }
        }
    }

    fun queueItemInGroup(itemId: String, positionMs: Long = 0L) {
        val cleanId = itemId.trim()
        if (!_state.value.joined || cleanId.isEmpty()) return
        scope.launch {
            beginSyncEpoch(afterQueue = true)
            val startTicks = Formatters.msToTicks(positionMs.coerceAtLeast(0L))
            client.setNewQueue(
                itemIds = listOf(cleanId),
                playingItemPosition = 0,
                startPositionTicks = startTicks,
            )
        }
    }

    // ------------------------------------------------------------------ Local playback actions routed via SyncPlay

    fun requestTogglePlayPause() {
        val st = _state.value
        if (!st.joined) return
        scope.launch {
            when {
                st.groupState == SyncPlayGroupState.IDLE && currentLoadedItemId.isNotBlank() -> {
                    queueItemInGroup(currentLoadedItemId, lastExoPositionMs)
                }
                st.groupState == SyncPlayGroupState.PLAYING || lastExoPlaying -> {
                    client.pause()
                }
                else -> {
                    client.unpause()
                }
            }
        }
    }

    fun requestPause() {
        if (!_state.value.joined) return
        scope.launch { client.pause() }
    }

    fun requestUnpause() {
        if (!_state.value.joined) return
        scope.launch { client.unpause() }
    }

    fun requestSeek(positionMs: Long) {
        if (!_state.value.joined) return
        val ticks = Formatters.msToTicks(positionMs.coerceAtLeast(0L))
        scope.launch {
            beginSyncEpoch(afterSeek = true)
            client.seek(ticks)
        }
    }

    // ------------------------------------------------------------------ ExoPlayer feedback callbacks

    fun onExoStateChanged(
        isReady: Boolean,
        isBuffering: Boolean,
        isPlaying: Boolean,
        positionMs: Long,
    ) {
        lastExoReady = isReady
        lastExoPlaying = isPlaying
        lastExoPositionMs = positionMs.coerceAtLeast(0L)

        val st = _state.value
        if (!st.joined) return

        val plId = st.currentPlaylistItemId
        if (isBuffering) {
            readySettleJob?.cancel()
            val canReportBufferingNow = shouldReportLocalBuffering(
                joined = st.joined,
                groupState = st.groupState,
                connectionStatus = st.connectionStatus,
                awaitingReadyAfterQueue = awaitingReadyAfterQueue,
                awaitingReadyAfterSeek = awaitingReadyAfterSeek,
                reportedBuffering = reportedBuffering,
                hasPlaylistItemId = !plId.isNullOrBlank(),
                isSilentRejoining = isSilentRejoinActive(),
            )
            if (canReportBufferingNow) {
                _state.update { it.copy(isLocalBuffering = true) }
                bufferingDebounceJob?.cancel()
                bufferingDebounceJob = scope.launch {
                    delay(BUFFERING_REPORT_DEBOUNCE_MS)
                    val cur = _state.value
                    val curPl = cur.currentPlaylistItemId
                    val stillSafeToReport = !lastExoReady && shouldReportLocalBuffering(
                        joined = cur.joined,
                        groupState = cur.groupState,
                        connectionStatus = cur.connectionStatus,
                        awaitingReadyAfterQueue = awaitingReadyAfterQueue,
                        awaitingReadyAfterSeek = awaitingReadyAfterSeek,
                        reportedBuffering = reportedBuffering,
                        hasPlaylistItemId = !curPl.isNullOrBlank(),
                        isSilentRejoining = isSilentRejoinActive(),
                    )
                    if (stillSafeToReport && !curPl.isNullOrBlank()) {
                        reportedBuffering = true
                        activeAnchor = null
                        driftController.reset()
                        beginSyncEpoch(keepReportedBuffering = true)
                        client.reportBuffering(
                            whenUtc = timeSync.nowServerIso(),
                            positionTicks = Formatters.msToTicks(lastExoPositionMs),
                            isPlaying = true,
                            playlistItemId = curPl,
                        )
                    }
                }
            }
        } else if (isReady) {
            bufferingDebounceJob?.cancel()
            if (st.isLocalBuffering) {
                _state.update { it.copy(isLocalBuffering = false) }
            }
            maybeSendReady(positionMs = lastExoPositionMs, isPlaying = isPlaying)
        }
    }

    fun onProgrammaticSeekApplied(isReady: Boolean, positionMs: Long) {
        lastExoReady = isReady
        lastExoPositionMs = positionMs.coerceAtLeast(0L)
        if (!_state.value.joined) return
        if (isReady) {
            scheduleReadyIfSettled(positionMs)
        }
    }

    fun onPositionTick(
        positionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        isBuffering: Boolean,
        isScrubbing: Boolean,
    ) {
        lastExoPositionMs = positionMs.coerceAtLeast(0L)
        lastExoPlaying = isPlaying
        val st = _state.value
        if (!st.joined) return
        if (st.groupState != SyncPlayGroupState.PLAYING || !isPlaying || isBuffering || isScrubbing) {
            if (st.driftSpeed != 1.0f) {
                _state.update { it.copy(driftSpeed = 1.0f) }
                _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
            }
            return
        }

        val action = driftController.evaluate(
            anchor = activeAnchor,
            nowServerEpochMs = timeSync.nowServerEpochMs(),
            actualPositionMs = positionMs,
            nowMonoMs = monoClockMs(),
            durationMs = durationMs,
        )
        when (action) {
            is SyncPlayDriftAction.InSync -> {
                if (st.driftSpeed != 1.0f) {
                    _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
                }
                _state.update { it.copy(driftMs = action.driftMs, driftSpeed = 1.0f) }
            }
            is SyncPlayDriftAction.AdjustSpeed -> {
                if (kotlin.math.abs(st.driftSpeed - action.speed) >= 0.005f) {
                    _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(action.speed))
                }
                _state.update { it.copy(driftMs = action.driftMs, driftSpeed = action.speed) }
            }
            is SyncPlayDriftAction.HardSeek -> {
                if (st.driftSpeed != 1.0f) {
                    _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
                }
                _state.update { it.copy(driftMs = action.driftMs, driftSpeed = 1.0f) }
                _commands.tryEmit(SyncPlayPlayerCommand.LocalCatchUpSeek(action.targetPositionMs))
            }
        }
    }

    // ------------------------------------------------------------------ Leave & cleanup

    fun leaveGroup(disconnectSocket: Boolean = false, showLeaveToast: Boolean = true) {
        val wasJoined = _state.value.joined || activeDesiredGroupId != null
        intentionalLeave = true
        activeDesiredGroupId = null
        pendingForceRejoin = false
        silentRejoinGraceUntilMonoMs = 0L
        rejoinInProgress = false
        rejoinJob?.cancel()
        rejoinJob = null
        resetLocalGroupState()
        if (showLeaveToast && wasJoined) {
            emitToast("Left SyncPlay group")
        }
        cleanupScope.launch {
            withContext(NonCancellable) {
                if (wasJoined) {
                    runCatching { client.leaveGroup() }
                }
                if (disconnectSocket) {
                    client.disconnectWebSocket()
                } else if (wasJoined) {
                    runCatching { refreshOpenGroupsInternal() }
                }
            }
        }
    }

    // ------------------------------------------------------------------ WebSocket handling

    internal suspend fun handleWsEvent(event: SyncPlayWsEvent) {
        when (event) {
            is SyncPlayWsEvent.Connected -> {
                _state.update { it.copy(connectionStatus = SyncPlayConnectionStatus.CONNECTED, error = null) }
                _wsReconnected.tryEmit(Unit)
                val desired = activeDesiredGroupId
                val shouldRecover = shouldAutoRejoinOnDisconnect(
                    intentionalLeave = intentionalLeave,
                    desiredGroupId = desired,
                    isSignedIn = jellyfinApi.currentSession.isSignedIn,
                )
                if (shouldRecover && desired != null && (event.isReconnect || rejoinInProgress || pendingForceRejoin || !_state.value.joined)) {
                    startSilentRejoin(
                        targetGroupId = desired,
                        forceJoin = pendingForceRejoin || !_state.value.joined,
                    )
                }
            }
            is SyncPlayWsEvent.Reconnecting -> {
                bufferingDebounceJob?.cancel()
                val shouldKeepAlive = shouldAutoRejoinOnDisconnect(
                    intentionalLeave = intentionalLeave,
                    desiredGroupId = activeDesiredGroupId,
                    isSignedIn = jellyfinApi.currentSession.isSignedIn,
                )
                if (_state.value.joined || shouldKeepAlive) {
                    _state.update {
                        it.copy(
                            connectionStatus = SyncPlayConnectionStatus.RECONNECTING,
                            isLocalBuffering = false,
                        )
                    }
                }
            }
            is SyncPlayWsEvent.Disconnected -> {
                bufferingDebounceJob?.cancel()
                val desired = activeDesiredGroupId
                if (shouldAutoRejoinOnDisconnect(
                        intentionalLeave = intentionalLeave,
                        desiredGroupId = desired,
                        isSignedIn = jellyfinApi.currentSession.isSignedIn,
                    ) && desired != null
                ) {
                    _state.update {
                        it.copy(
                            connectionStatus = SyncPlayConnectionStatus.RECONNECTING,
                            isLocalBuffering = false,
                        )
                    }
                    startSilentRejoin(targetGroupId = desired, forceJoin = false)
                } else {
                    _state.update { it.copy(connectionStatus = SyncPlayConnectionStatus.DISCONNECTED) }
                }
            }
            is SyncPlayWsEvent.Message -> handleWsMessage(event.message)
        }
    }

    private fun isSilentRejoinActive(): Boolean =
        rejoinInProgress || monoClockMs() <= silentRejoinGraceUntilMonoMs

    private fun reconcileDesiredGroupAfterPoll(
        openGroups: List<SyncPlayOpenGroup>,
        sessionUsername: String,
    ) {
        val desired = activeDesiredGroupId ?: return
        if (!shouldAutoRejoinOnDisconnect(
                intentionalLeave = intentionalLeave,
                desiredGroupId = desired,
                isSignedIn = jellyfinApi.currentSession.isSignedIn,
            )
        ) {
            return
        }
        if (rejoinInProgress) return

        val activeGroup = openGroups.firstOrNull { it.groupId == desired }
        if (activeGroup == null) {
            if (_state.value.connectionStatus == SyncPlayConnectionStatus.CONNECTED && client.isWebSocketConnected) {
                activeDesiredGroupId = null
                silentRejoinGraceUntilMonoMs = 0L
                resetLocalGroupState()
                emitToast("SyncPlay group ended")
            }
            return
        }

        val resolvedSelf = _state.value.selfUserName.ifBlank { sessionUsername.trim() }
        val stillListed = resolvedSelf.isNotBlank() &&
            activeGroup.participants.any { it.equals(resolvedSelf, ignoreCase = true) }
        if (!stillListed) {
            startSilentRejoin(targetGroupId = desired, forceJoin = true)
        }
    }

    private fun startSilentRejoin(targetGroupId: String, forceJoin: Boolean) {
        if (!shouldAutoRejoinOnDisconnect(
                intentionalLeave = intentionalLeave,
                desiredGroupId = targetGroupId,
                isSignedIn = jellyfinApi.currentSession.isSignedIn,
            )
        ) {
            return
        }
        if (forceJoin) {
            pendingForceRejoin = true
        }
        rejoinJob?.cancel()
        rejoinInProgress = true
        rejoinJob = scope.launch {
            try {
                var attempt = 0
                var mustJoin = forceJoin || pendingForceRejoin
                while (isActive &&
                    activeDesiredGroupId == targetGroupId &&
                    shouldAutoRejoinOnDisconnect(
                        intentionalLeave = intentionalLeave,
                        desiredGroupId = activeDesiredGroupId,
                        isSignedIn = jellyfinApi.currentSession.isSignedIn,
                    )
                ) {
                    _state.update {
                        it.copy(
                            connectionStatus = SyncPlayConnectionStatus.RECONNECTING,
                            isLocalBuffering = false,
                        )
                    }

                    if (!client.isWebSocketConnected) {
                        val connected = client.ensureWebSocketConnected(timeoutMs = 8_000L)
                        if (!connected) {
                            delay(rejoinBackoffDelayMs(attempt++))
                            continue
                        }
                    }

                    when (val list = client.listGroups()) {
                        is SyncPlayHttpResult.Err -> {
                            delay(rejoinBackoffDelayMs(attempt++))
                            continue
                        }
                        is SyncPlayHttpResult.Ok -> {
                            val match = list.data.firstOrNull { it.groupId == targetGroupId }
                            if (match == null) {
                                activeDesiredGroupId = null
                                pendingForceRejoin = false
                                silentRejoinGraceUntilMonoMs = 0L
                                resetLocalGroupState()
                                emitToast("SyncPlay group ended")
                                return@launch
                            }

                            runInitialTimeSyncBurst()
                            val rawParticipants = match.cleanParticipants()
                            val resolvedSelf = _state.value.selfUserName
                                .ifBlank { jellyfinApi.currentSession.username.trim() }
                            val stillIn = resolvedSelf.isNotBlank() &&
                                rawParticipants.any { it.equals(resolvedSelf, ignoreCase = true) }

                            if (!mustJoin && stillIn) {
                                val pingRes = client.ping(timeSync.pingMs)
                                when (pingRes) {
                                    is SyncPlayHttpResult.Ok -> {
                                        pendingForceRejoin = false
                                        _state.update {
                                            it.copy(
                                                joined = true,
                                                busy = false,
                                                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                                                groupId = targetGroupId,
                                                groupName = match.groupName.ifBlank { it.groupName },
                                                groupState = SyncPlayGroupState.fromWire(match.state),
                                                participants = SyncPlayHelpers.ensureParticipantIncluded(
                                                    rawParticipants,
                                                    resolvedSelf,
                                                ),
                                                selfUserName = resolvedSelf,
                                                error = null,
                                            )
                                        }
                                        startPeriodicTimeSync()
                                        return@launch
                                    }
                                    is SyncPlayHttpResult.Err -> {
                                        if (pingRes.statusCode in 400..499) {
                                            mustJoin = true
                                        } else {
                                            delay(rejoinBackoffDelayMs(attempt++))
                                            continue
                                        }
                                    }
                                }
                            }

                            // Silently re-join with a grace window so the server's PlayQueue echo does not
                            // pause or trigger a Buffering cycle for the other watcher.
                            silentRejoinGraceUntilMonoMs = monoClockMs() + SILENT_REJOIN_GRACE_MS
                            when (val joined = client.joinGroup(targetGroupId)) {
                                is SyncPlayHttpResult.Ok -> {
                                    pendingForceRejoin = false
                                    _state.update {
                                        it.copy(
                                            joined = true,
                                            busy = false,
                                            connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                                            groupId = targetGroupId,
                                            groupName = match.groupName.ifBlank { it.groupName ?: "SyncPlay group" },
                                            groupState = SyncPlayGroupState.fromWire(match.state),
                                            participants = SyncPlayHelpers.ensureParticipantIncluded(
                                                rawParticipants,
                                                resolvedSelf,
                                            ),
                                            selfUserName = resolvedSelf,
                                            error = null,
                                        )
                                    }
                                    startPeriodicTimeSync()
                                    if (timeSync.hasSync) {
                                        runCatching { client.ping(timeSync.pingMs) }
                                    }
                                    return@launch
                                }
                                is SyncPlayHttpResult.Err -> {
                                    if (joined.statusCode == 404) {
                                        activeDesiredGroupId = null
                                        pendingForceRejoin = false
                                        silentRejoinGraceUntilMonoMs = 0L
                                        resetLocalGroupState()
                                        emitToast("SyncPlay group ended")
                                        return@launch
                                    }
                                    delay(rejoinBackoffDelayMs(attempt++))
                                }
                            }
                        }
                    }
                }
            } finally {
                rejoinInProgress = false
            }
        }
    }

    internal fun handleWsMessage(msg: SyncPlayWsMessage) {
        when (msg) {
            is SyncPlayWsMessage.GroupJoined -> {
                intentionalLeave = false
                val resolvedId = msg.groupId.ifBlank { msg.group.groupId }.trim()
                if (resolvedId.isNotEmpty()) {
                    activeDesiredGroupId = resolvedId
                }
                val sessionUsername = jellyfinApi.currentSession.username
                _state.update { cur ->
                    reduceWsGroupJoined(
                        cur = cur,
                        msg = msg,
                        sessionUsername = sessionUsername,
                    )
                }
            }
            is SyncPlayWsMessage.GroupLeft,
            is SyncPlayWsMessage.NotInGroup,
            -> {
                val desired = activeDesiredGroupId
                if (shouldAutoRejoinOnDisconnect(
                        intentionalLeave = intentionalLeave,
                        desiredGroupId = desired,
                        isSignedIn = jellyfinApi.currentSession.isSignedIn,
                    ) && desired != null
                ) {
                    // Unexpected eviction / WS timeout — silently re-join with backoff without disrupting playback.
                    bufferingDebounceJob?.cancel()
                    _state.update {
                        it.copy(
                            connectionStatus = SyncPlayConnectionStatus.RECONNECTING,
                            isLocalBuffering = false,
                        )
                    }
                    startSilentRejoin(targetGroupId = desired, forceJoin = true)
                } else if (_state.value.joined) {
                    resetLocalGroupState()
                }
            }
            is SyncPlayWsMessage.GroupDoesNotExist -> {
                activeDesiredGroupId = null
                pendingForceRejoin = false
                silentRejoinGraceUntilMonoMs = 0L
                rejoinInProgress = false
                rejoinJob?.cancel()
                rejoinJob = null
                resetLocalGroupState()
                _state.update { it.copy(error = "That SyncPlay group no longer exists.") }
            }
            is SyncPlayWsMessage.LibraryAccessDenied -> {
                _state.update { it.copy(error = "Library access denied for this SyncPlay group.") }
            }
            is SyncPlayWsMessage.UserJoined -> {
                _state.update { cur ->
                    cur.copy(
                        participants = SyncPlayHelpers.addParticipant(cur.participants, msg.username),
                        lastEventMessage = "${SyncPlayHelpers.formatDisplayName(msg.username)} joined",
                    )
                }
                if (!msg.username.equals(_state.value.selfUserName, ignoreCase = true)) {
                    emitToast("${SyncPlayHelpers.formatDisplayName(msg.username)} joined SyncPlay")
                }
            }
            is SyncPlayWsMessage.UserLeft -> {
                _state.update { cur ->
                    cur.copy(
                        participants = SyncPlayHelpers.removeParticipant(cur.participants, msg.username),
                        lastEventMessage = "${SyncPlayHelpers.formatDisplayName(msg.username)} left",
                    )
                }
                if (!msg.username.equals(_state.value.selfUserName, ignoreCase = true)) {
                    emitToast("${SyncPlayHelpers.formatDisplayName(msg.username)} left SyncPlay")
                }
            }
            is SyncPlayWsMessage.StateUpdate -> {
                _state.update { cur ->
                    cur.copy(
                        groupState = msg.state,
                        stateReason = msg.reason,
                    )
                }
                if (msg.state != SyncPlayGroupState.PLAYING) {
                    driftController.reset()
                    if (_state.value.driftSpeed != 1.0f) {
                        _state.update { it.copy(driftSpeed = 1.0f) }
                        _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
                    }
                }
            }
            is SyncPlayWsMessage.PlayQueue -> handlePlayQueue(msg.queue)
            is SyncPlayWsMessage.Command -> handleSyncPlayCommand(msg.command)
            is SyncPlayWsMessage.RemotePlay -> handleRemotePlay(msg.request)
            is SyncPlayWsMessage.RemotePlaystate -> handleRemotePlaystate(msg.request)
            is SyncPlayWsMessage.RemoteGeneralCommand -> handleRemoteGeneralCommand(msg.command)
            is SyncPlayWsMessage.KeepAlive,
            is SyncPlayWsMessage.ForceKeepAlive,
            -> Unit
        }
    }

    // ------------------------------------------------------------------ Jellyfin Remote-Control Receiver

    private fun handleRemotePlay(req: JfRemotePlayRequest) {
        val itemId = req.targetItemId ?: return
        _remoteActivitySignals.tryEmit(Unit)
        val startMs = Formatters.ticksToMs(req.startPositionTicks)

        val explicitGroupId = req.syncPlayGroupId?.trim()?.takeIf { it.isNotEmpty() }
        if (explicitGroupId != null) {
            joinGroup(explicitGroupId)
            return
        }
        if (req.startSyncPlay == true) {
            if (_state.value.joined) {
                queueItemInGroup(itemId, startMs)
            } else {
                createGroup(initialItemId = itemId, positionMs = startMs)
            }
            if (!playerActive) {
                _navigationEvents.tryEmit(
                    SyncPlayNavigationEvent.OpenPlayer(
                        itemId = itemId,
                        startPositionMs = startMs,
                        autoPlay = false,
                        mediaSourceId = req.mediaSourceId,
                        audioStreamIndex = req.audioStreamIndex,
                        subtitleStreamIndex = req.subtitleStreamIndex,
                    ),
                )
            }
            return
        }

        if (_state.value.joined) {
            // Keep SyncPlay participants synchronized when a remote Play arrives mid-session
            queueItemInGroup(itemId, startMs)
            if (!playerActive) {
                _navigationEvents.tryEmit(
                    SyncPlayNavigationEvent.OpenPlayer(
                        itemId = itemId,
                        startPositionMs = startMs,
                        autoPlay = false,
                        mediaSourceId = req.mediaSourceId,
                        audioStreamIndex = req.audioStreamIndex,
                        subtitleStreamIndex = req.subtitleStreamIndex,
                    ),
                )
            }
            return
        }

        if (playerActive) {
            _commands.tryEmit(
                SyncPlayPlayerCommand.SwitchItem(
                    jellyfinItemId = itemId,
                    startPositionMs = startMs,
                    autoPlay = true,
                    mediaSourceId = req.mediaSourceId,
                    audioStreamIndex = req.audioStreamIndex,
                    subtitleStreamIndex = req.subtitleStreamIndex,
                ),
            )
        } else {
            _navigationEvents.tryEmit(
                SyncPlayNavigationEvent.OpenPlayer(
                    itemId = itemId,
                    startPositionMs = startMs,
                    autoPlay = true,
                    mediaSourceId = req.mediaSourceId,
                    audioStreamIndex = req.audioStreamIndex,
                    subtitleStreamIndex = req.subtitleStreamIndex,
                ),
            )
        }
    }

    private fun handleRemotePlaystate(req: JfRemotePlaystateRequest) {
        val action = RemotePlaystateAction.fromWire(req.command) ?: return
        _remoteActivitySignals.tryEmit(Unit)
        val seekMs = req.seekPositionTicks?.let { Formatters.ticksToMs(it) }

        if (_state.value.joined) {
            when (action) {
                RemotePlaystateAction.PAUSE -> {
                    requestPause()
                    return
                }
                RemotePlaystateAction.UNPAUSE -> {
                    requestUnpause()
                    return
                }
                RemotePlaystateAction.PLAY_PAUSE -> {
                    requestTogglePlayPause()
                    return
                }
                RemotePlaystateAction.SEEK -> {
                    if (seekMs != null) {
                        requestSeek(seekMs)
                        return
                    }
                }
                else -> Unit
            }
        }

        _commands.tryEmit(
            SyncPlayPlayerCommand.RemotePlaystate(
                action = action,
                seekPositionMs = seekMs,
            ),
        )
    }

    private fun handleRemoteGeneralCommand(cmd: JfRemoteGeneralCommand) {
        _remoteActivitySignals.tryEmit(Unit)
        when (cmd.name.trim().lowercase(Locale.US)) {
            "setaudiostreamindex" -> {
                val idx = cmd.arg("Index", "AudioStreamIndex")?.toIntOrNull() ?: return
                _commands.tryEmit(SyncPlayPlayerCommand.RemoteSetAudioStream(idx))
            }
            "setsubtitlestreamindex" -> {
                parseRemoteSubtitleStreamCommand(cmd)?.let { _commands.tryEmit(it) }
            }
            "setplaybackrate" -> {
                val rate = cmd.arg("PlaybackRate", "Rate")?.toFloatOrNull() ?: return
                _commands.tryEmit(SyncPlayPlayerCommand.RemoteSetPlaybackRate(rate.coerceIn(0.25f, 4.0f)))
            }
            "volumeup" -> _volumeCommands.tryEmit(RemoteVolumeCommand(RemoteVolumeAction.UP))
            "volumedown" -> _volumeCommands.tryEmit(RemoteVolumeCommand(RemoteVolumeAction.DOWN))
            "togglemute" -> _volumeCommands.tryEmit(RemoteVolumeCommand(RemoteVolumeAction.TOGGLE_MUTE))
            "mute" -> _volumeCommands.tryEmit(RemoteVolumeCommand(RemoteVolumeAction.MUTE))
            "unmute" -> _volumeCommands.tryEmit(RemoteVolumeCommand(RemoteVolumeAction.UNMUTE))
            "setvolume" -> {
                val lvl = cmd.arg("Volume", "VolumeLevel")?.toFloatOrNull()?.toInt()?.coerceIn(0, 100) ?: return
                _volumeCommands.tryEmit(RemoteVolumeCommand(RemoteVolumeAction.SET, lvl))
            }
            "displaycontent" -> {
                val itemId = cmd.arg("ItemId")?.trim()?.takeIf { it.isNotEmpty() } ?: return
                _navigationEvents.tryEmit(SyncPlayNavigationEvent.OpenDetail(itemId))
            }
            "sendstring" -> {
                if (!handleSyncPlayHandoffArgs(cmd)) {
                    val str = cmd.arg("String")?.trim().orEmpty()
                    if (str.isNotEmpty()) {
                        emitToast(str)
                    }
                }
            }
            "displaymessage" -> {
                if (!handleSyncPlayHandoffArgs(cmd)) {
                    val header = cmd.arg("Header")?.trim().orEmpty()
                    val text = cmd.arg("Text")?.trim().orEmpty()
                    val formatted = when {
                        header.isNotBlank() && text.isNotBlank() -> "$header · $text"
                        text.isNotBlank() -> text
                        else -> header
                    }
                    if (formatted.isNotBlank()) {
                        emitToast(formatted)
                    }
                }
            }
            "syncplayjoin", "syncplayjoingroup", "joinsyncplay" -> {
                val gid = cmd.arg("SyncPlayGroupId", "GroupId")?.trim().orEmpty()
                if (gid.isNotEmpty()) joinGroup(gid)
            }
            "syncplaycreate", "createsyncplay" -> {
                val itemId = cmd.arg("ItemId")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: currentLoadedItemId.takeIf { it.isNotBlank() }
                val posMs = cmd.arg("StartPositionTicks")?.toLongOrNull()?.let { Formatters.ticksToMs(it) }
                    ?: lastExoPositionMs
                val groupName = cmd.arg("SyncPlayGroupName", "GroupName")
                createGroup(initialItemId = itemId, positionMs = posMs, customGroupName = groupName)
            }
        }
    }

    /**
     * Handles PC Control's Cast + SyncPlay handoff sent over Jellyfin's `SendString`
     * (or `DisplayMessage`) `GeneralCommand`:
     * - `Arguments["String"]` starting with `"syncplay:join:<groupId>"`, `"syncplay:create"`, or `"syncplay:leave"`
     * - or explicit `Arguments["SyncPlayAction"]` = `"join"` / `"create"` / `"leave"`.
     */
    private fun handleSyncPlayHandoffArgs(cmd: JfRemoteGeneralCommand): Boolean {
        val rawStr = cmd.arg("String", "Text")?.trim().orEmpty()
        val header = cmd.arg("Header")?.trim().orEmpty()
        val explicitAction = cmd.arg("SyncPlayAction")?.trim()?.lowercase(Locale.US).orEmpty()

        val action: String
        var groupId = cmd.arg("SyncPlayGroupId", "GroupId")?.trim().orEmpty()

        when {
            explicitAction in setOf("join", "create", "leave") -> {
                action = explicitAction
            }
            rawStr.startsWith("syncplay:join:", ignoreCase = true) -> {
                action = "join"
                if (groupId.isEmpty()) {
                    groupId = rawStr.substring("syncplay:join:".length).trim()
                }
            }
            rawStr.equals("syncplay:create", ignoreCase = true) ||
                rawStr.startsWith("syncplay:create:", ignoreCase = true) -> {
                action = "create"
            }
            rawStr.equals("syncplay:leave", ignoreCase = true) -> {
                action = "leave"
            }
            header.equals("SyncPlay:Join", ignoreCase = true) -> {
                action = "join"
                if (groupId.isEmpty()) groupId = rawStr
            }
            header.equals("SyncPlay:Create", ignoreCase = true) -> {
                action = "create"
            }
            header.equals("SyncPlay:Leave", ignoreCase = true) -> {
                action = "leave"
            }
            else -> return false
        }

        when (action) {
            "join" -> {
                if (groupId.isNotEmpty()) {
                    joinGroup(groupId)
                }
            }
            "create" -> {
                val itemId = cmd.arg("ItemId")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: currentLoadedItemId.takeIf { it.isNotBlank() }
                val startMs = cmd.arg("StartPositionTicks")?.toLongOrNull()?.let { Formatters.ticksToMs(it) }
                    ?: lastExoPositionMs
                val groupName = cmd.arg("SyncPlayGroupName", "GroupName")
                if (_state.value.joined) {
                    if (!itemId.isNullOrBlank()) {
                        queueItemInGroup(itemId, startMs)
                    }
                } else {
                    createGroup(
                        initialItemId = itemId,
                        positionMs = startMs,
                        customGroupName = groupName,
                    )
                }
            }
            "leave" -> {
                leaveGroup(disconnectSocket = false, showLeaveToast = true)
            }
        }
        return true
    }

    private fun handlePlayQueue(queue: JfPlayQueueUpdate) {
        val item = queue.currentItem
        if (item == null || item.itemId.isBlank()) {
            _state.update {
                it.copy(
                    currentPlaylistItemId = null,
                    currentQueueItemId = null,
                )
            }
            return
        }

        val startPosMs = Formatters.ticksToMs(queue.startPositionTicks)
        val normQueueItem = SyncPlayHelpers.normalizeItemId(item.itemId)
        val normCurrentItem = SyncPlayHelpers.normalizeItemId(currentLoadedItemId)

        // During silent rejoin of the same actively-playing item, avoid pausing or buffering the
        // other watcher — update playlistItemId and send Ready immediately if ExoPlayer is ready.
        if (shouldSuppressPlayQueuePauseOnSilentRejoin(
                isSilentRejoinGraceActive = isSilentRejoinActive(),
                playerActive = playerActive,
                isSameItem = normQueueItem == normCurrentItem,
                queueIsPlaying = queue.isPlaying,
            )
        ) {
            val plId = item.playlistItemId.takeIf { id -> id.isNotBlank() }
            _state.update {
                it.copy(
                    currentPlaylistItemId = plId ?: it.currentPlaylistItemId,
                    currentQueueItemId = item.itemId,
                )
            }
            if (lastExoReady && !plId.isNullOrBlank()) {
                scope.launch {
                    client.reportReady(
                        whenUtc = timeSync.nowServerIso(),
                        positionTicks = Formatters.msToTicks(lastExoPositionMs),
                        isPlaying = lastExoPlaying,
                        playlistItemId = plId,
                    )
                }
            }
            return
        }

        beginSyncEpoch(afterQueue = true)
        activeAnchor = null
        driftController.reset()
        _state.update {
            it.copy(
                currentPlaylistItemId = item.playlistItemId.takeIf { id -> id.isNotBlank() },
                currentQueueItemId = item.itemId,
                driftSpeed = 1.0f,
            )
        }
        _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))

        if (!playerActive) {
            // Player is not open yet — open Player screen automatically for this SyncPlay item!
            lastExoReady = false
            _navigationEvents.tryEmit(
                SyncPlayNavigationEvent.OpenPlayer(
                    itemId = item.itemId,
                    startPositionMs = startPosMs,
                ),
            )
            return
        }

        if (normQueueItem != normCurrentItem) {
            lastExoReady = false
            _commands.tryEmit(
                SyncPlayPlayerCommand.SwitchItem(
                    jellyfinItemId = item.itemId,
                    startPositionMs = startPosMs,
                    autoPlay = false,
                ),
            )
        } else {
            _commands.tryEmit(SyncPlayPlayerCommand.SeekAndPause(startPosMs))
            if (lastExoReady) {
                scheduleReadyIfSettled(startPosMs)
            }
        }
    }

    private fun handleSyncPlayCommand(cmd: JfSendCommand) {
        val posMs = cmd.positionTicks?.let { Formatters.ticksToMs(it) }
        if (cmd.playlistItemId.isNotBlank() && !cmd.playlistItemId.all { it == '0' || it == '-' }) {
            _state.update { it.copy(currentPlaylistItemId = cmd.playlistItemId) }
        }

        when (cmd.command.trim()) {
            "Unpause" -> {
                val basePosMs = posMs ?: lastExoPositionMs
                val whenServerMs = SyncPlayTimeSyncEstimator.parseServerIsoToEpochMs(cmd.whenUtc)
                    ?: timeSync.nowServerEpochMs()
                val delayMs = timeSync.delayUntilServerMs(whenServerMs)

                awaitingReadyAfterQueue = false
                awaitingReadyAfterSeek = false
                reportedBuffering = false
                readySettleJob?.cancel()
                bufferingDebounceJob?.cancel()

                activeAnchor = SyncPlayAnchor(
                    serverEpochMs = whenServerMs,
                    positionMs = basePosMs,
                    isPlaying = true,
                )
                driftController.reset()
                _state.update {
                    it.copy(
                        groupState = SyncPlayGroupState.PLAYING,
                        isLocalBuffering = false,
                        driftMs = 0L,
                        driftSpeed = 1.0f,
                    )
                }
                _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))

                if (delayMs > SCHEDULE_THRESHOLD_MS) {
                    _commands.tryEmit(
                        SyncPlayPlayerCommand.ScheduleUnpause(
                            positionMs = basePosMs,
                            delayMs = delayMs,
                        ),
                    )
                } else {
                    val elapsedMs = (-delayMs).coerceAtLeast(0L)
                    _commands.tryEmit(
                        SyncPlayPlayerCommand.ScheduleUnpause(
                            positionMs = basePosMs + elapsedMs,
                            delayMs = 0L,
                        ),
                    )
                }
            }

            "Pause" -> {
                activeAnchor = SyncPlayAnchor(
                    serverEpochMs = timeSync.nowServerEpochMs(),
                    positionMs = posMs ?: lastExoPositionMs,
                    isPlaying = false,
                )
                driftController.reset()
                _state.update { it.copy(groupState = SyncPlayGroupState.PAUSED, driftSpeed = 1.0f) }
                _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
                _commands.tryEmit(SyncPlayPlayerCommand.PauseAt(posMs))
            }

            "Seek" -> {
                val targetMs = posMs ?: 0L
                activeAnchor = null
                driftController.reset()
                beginSyncEpoch(afterSeek = true)
                _state.update {
                    it.copy(
                        groupState = SyncPlayGroupState.WAITING,
                        driftSpeed = 1.0f,
                    )
                }
                _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
                _commands.tryEmit(SyncPlayPlayerCommand.SeekAndPause(targetMs))
                if (lastExoReady) {
                    scheduleReadyIfSettled(targetMs)
                }
            }

            "Stop" -> {
                activeAnchor = null
                driftController.reset()
                _state.update { it.copy(groupState = SyncPlayGroupState.IDLE, driftSpeed = 1.0f) }
                _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
                _commands.tryEmit(SyncPlayPlayerCommand.PauseAt(null))
            }
        }
    }

    // ------------------------------------------------------------------ Ready handshake & time sync

    private fun beginSyncEpoch(
        afterQueue: Boolean = false,
        afterSeek: Boolean = false,
        keepReportedBuffering: Boolean = false,
    ) {
        syncEpoch += 1
        if (afterQueue) awaitingReadyAfterQueue = true
        if (afterSeek) awaitingReadyAfterSeek = true
        if (!keepReportedBuffering) reportedBuffering = false
    }

    private fun scheduleReadyIfSettled(positionMs: Long) {
        val targetEpoch = syncEpoch
        readySettleJob?.cancel()
        readySettleJob = scope.launch {
            delay(120L)
            if (targetEpoch == syncEpoch && lastExoReady) {
                maybeSendReady(positionMs = positionMs, isPlaying = false)
            }
        }
    }

    private fun maybeSendReady(positionMs: Long, isPlaying: Boolean) {
        val st = _state.value
        val plId = st.currentPlaylistItemId
        if (!st.joined || plId.isNullOrBlank()) return
        val needsReady = awaitingReadyAfterQueue || awaitingReadyAfterSeek || reportedBuffering
        if (!needsReady || readySentForEpoch == syncEpoch) return

        readySentForEpoch = syncEpoch
        val wasWaitingOrPaused = awaitingReadyAfterQueue || awaitingReadyAfterSeek ||
            reportedBuffering || st.groupState == SyncPlayGroupState.WAITING
        awaitingReadyAfterQueue = false
        awaitingReadyAfterSeek = false
        reportedBuffering = false

        scope.launch {
            client.reportReady(
                whenUtc = timeSync.nowServerIso(),
                positionTicks = Formatters.msToTicks(positionMs.coerceAtLeast(0L)),
                isPlaying = if (wasWaitingOrPaused) false else isPlaying,
                playlistItemId = plId,
            )
        }
    }

    private suspend fun runInitialTimeSyncBurst() {
        repeat(INITIAL_TIME_SYNC_SAMPLES) { idx ->
            when (val res = client.measureUtcTime()) {
                is SyncPlayHttpResult.Ok -> {
                    timeSync.recordSample(res.data)
                    _state.update {
                        it.copy(
                            pingMs = timeSync.pingMs,
                            timeOffsetMs = timeSync.offsetMs,
                        )
                    }
                }
                is SyncPlayHttpResult.Err -> {
                    if (idx == 0) return
                }
            }
            if (idx + 1 < INITIAL_TIME_SYNC_SAMPLES) {
                delay(40L)
            }
        }
        if (timeSync.hasSync && _state.value.joined) {
            runCatching { client.ping(timeSync.pingMs) }
        }
    }

    private fun startPeriodicTimeSync() {
        periodicSyncJob?.cancel()
        periodicSyncJob = scope.launch {
            while (isActive && _state.value.joined) {
                delay(PERIODIC_TIME_SYNC_MS)
                if (!_state.value.joined) break
                val sampleRes = client.measureUtcTime()
                if (sampleRes is SyncPlayHttpResult.Ok) {
                    timeSync.recordSample(sampleRes.data)
                    _state.update {
                        it.copy(
                            pingMs = timeSync.pingMs,
                            timeOffsetMs = timeSync.offsetMs,
                        )
                    }
                    runCatching { client.ping(timeSync.pingMs) }
                }
            }
        }
    }

    private fun emitToast(message: String) {
        _toasts.tryEmit(message)
    }

    private fun resetLocalGroupState() {
        periodicSyncJob?.cancel()
        bufferingDebounceJob?.cancel()
        readySettleJob?.cancel()
        activeAnchor = null
        awaitingReadyAfterQueue = false
        awaitingReadyAfterSeek = false
        reportedBuffering = false
        driftController.reset()
        _commands.tryEmit(SyncPlayPlayerCommand.SetDriftSpeed(1.0f))
        _state.update { cur ->
            cur.copy(
                joined = false,
                busy = false,
                groupId = null,
                groupName = null,
                groupState = SyncPlayGroupState.IDLE,
                stateReason = null,
                participants = emptyList(),
                currentPlaylistItemId = null,
                currentQueueItemId = null,
                driftMs = 0L,
                driftSpeed = 1.0f,
                isLocalBuffering = false,
            )
        }
    }

    companion object {
        private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val INITIAL_TIME_SYNC_SAMPLES = 5
        private const val PERIODIC_TIME_SYNC_MS = 30_000L
        private const val GROUP_POLL_INTERVAL_MS = 12_000L
        private const val SCHEDULE_THRESHOLD_MS = 20L
        private const val BUFFERING_REPORT_DEBOUNCE_MS = 1_500L
        private const val SILENT_REJOIN_GRACE_MS = 6_000L
        private val REJOIN_BACKOFF_DELAYS_MS = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)

        internal fun shouldAutoRejoinOnDisconnect(
            intentionalLeave: Boolean,
            desiredGroupId: String?,
            isSignedIn: Boolean,
        ): Boolean = !intentionalLeave && !desiredGroupId.isNullOrBlank() && isSignedIn

        internal fun rejoinBackoffDelayMs(attempt: Int): Long {
            val idx = attempt.coerceAtLeast(0).coerceAtMost(REJOIN_BACKOFF_DELAYS_MS.lastIndex)
            return REJOIN_BACKOFF_DELAYS_MS[idx]
        }

        internal fun shouldReportLocalBuffering(
            joined: Boolean,
            groupState: SyncPlayGroupState,
            connectionStatus: SyncPlayConnectionStatus,
            awaitingReadyAfterQueue: Boolean,
            awaitingReadyAfterSeek: Boolean,
            reportedBuffering: Boolean,
            hasPlaylistItemId: Boolean,
            isSilentRejoining: Boolean,
        ): Boolean = joined &&
            groupState == SyncPlayGroupState.PLAYING &&
            connectionStatus == SyncPlayConnectionStatus.CONNECTED &&
            !awaitingReadyAfterQueue &&
            !awaitingReadyAfterSeek &&
            !reportedBuffering &&
            hasPlaylistItemId &&
            !isSilentRejoining

        internal fun shouldSuppressPlayQueuePauseOnSilentRejoin(
            isSilentRejoinGraceActive: Boolean,
            playerActive: Boolean,
            isSameItem: Boolean,
            queueIsPlaying: Boolean,
        ): Boolean = isSilentRejoinGraceActive && playerActive && isSameItem && queueIsPlaying

        internal fun parseRemoteSubtitleStreamCommand(
            cmd: JfRemoteGeneralCommand,
        ): SyncPlayPlayerCommand.RemoteSetSubtitleStream? {
            val idx = cmd.arg("Index", "SubtitleStreamIndex")?.toIntOrNull() ?: return null
            val reloadRaw = cmd.arg("Reload", "ForceReload")?.trim()?.lowercase(Locale.US)
            val reload = reloadRaw == "true" || reloadRaw == "1" || reloadRaw == "yes"
            val version = cmd.arg("Version", "SubtitleVersion")?.trim()?.takeIf { it.isNotEmpty() }
            return SyncPlayPlayerCommand.RemoteSetSubtitleStream(
                streamIndex = idx,
                reload = reload,
                version = version,
            )
        }

        internal fun reduceOpenGroupsRefreshed(
            cur: SyncPlayUiState,
            openGroups: List<SyncPlayOpenGroup>,
            sessionUsername: String,
        ): SyncPlayUiState {
            val activeGroup = if (cur.joined && !cur.groupId.isNullOrBlank()) {
                openGroups.firstOrNull { it.groupId == cur.groupId }
            } else {
                null
            }
            val selfName = cur.selfUserName.ifBlank { sessionUsername.trim() }
            val updatedParticipants = if (activeGroup != null) {
                SyncPlayHelpers.ensureParticipantIncluded(
                    participants = activeGroup.participants.ifEmpty { cur.participants },
                    selfUserName = selfName,
                )
            } else {
                cur.participants
            }
            return cur.copy(
                openGroups = openGroups,
                participants = updatedParticipants,
                groupName = activeGroup?.groupName?.takeIf { it.isNotBlank() } ?: cur.groupName,
                selfUserName = selfName,
                loadingGroups = false,
                error = null,
            )
        }

        internal fun reduceGroupCreated(
            cur: SyncPlayUiState,
            info: JfGroupInfoDto,
            fallbackGroupName: String,
            selfName: String,
        ): SyncPlayUiState {
            val resolvedName = info.groupName.ifBlank { fallbackGroupName }
            return cur.copy(
                joined = true,
                busy = false,
                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                groupId = info.groupId,
                groupName = resolvedName,
                groupState = SyncPlayGroupState.fromWire(info.state),
                participants = SyncPlayHelpers.ensureParticipantIncluded(
                    participants = info.cleanParticipants(),
                    selfUserName = selfName,
                ),
                selfUserName = selfName,
                error = null,
                lastEventMessage = "Created $resolvedName",
            )
        }

        internal fun reduceJoinGroupSuccess(
            cur: SyncPlayUiState,
            groupId: String,
            known: SyncPlayOpenGroup?,
            selfName: String,
        ): SyncPlayUiState {
            val baseParticipants = known?.participants?.takeIf { it.isNotEmpty() }
                ?: if (cur.groupId == groupId) cur.participants else emptyList()
            return cur.copy(
                joined = true,
                busy = false,
                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                groupId = groupId,
                groupName = known?.groupName ?: cur.groupName ?: "SyncPlay group",
                groupState = known?.parsedState ?: cur.groupState,
                participants = SyncPlayHelpers.ensureParticipantIncluded(
                    participants = baseParticipants,
                    selfUserName = selfName,
                ),
                selfUserName = selfName,
                error = null,
                lastEventMessage = "Joined ${known?.groupName ?: "SyncPlay"}",
            )
        }

        internal fun reduceWsGroupJoined(
            cur: SyncPlayUiState,
            msg: SyncPlayWsMessage.GroupJoined,
            sessionUsername: String,
        ): SyncPlayUiState {
            val info = msg.group
            val resolvedGroupId = msg.groupId.ifBlank { info.groupId }
            val selfName = cur.selfUserName.ifBlank { sessionUsername.trim() }
            val baseParticipants = info.cleanParticipants().ifEmpty {
                if (cur.groupId == resolvedGroupId) cur.participants else emptyList()
            }
            return cur.copy(
                joined = true,
                busy = false,
                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                groupId = resolvedGroupId,
                groupName = info.groupName.ifBlank { cur.groupName ?: "SyncPlay group" },
                groupState = SyncPlayGroupState.fromWire(info.state),
                participants = SyncPlayHelpers.ensureParticipantIncluded(
                    participants = baseParticipants,
                    selfUserName = selfName,
                ),
                selfUserName = selfName,
                error = null,
            )
        }
    }
}
