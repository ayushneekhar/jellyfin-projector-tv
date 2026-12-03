package com.neekhar.jellyfinprojectortv.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class LoginTab {
    QUICK_CONNECT,
    PASSWORD,
}

data class LoginUiState(
    val serverUrl: String = SessionStore.DEFAULT_SERVER_URL,
    val serverName: String? = null,
    val serverVersion: String? = null,
    val serverChecked: Boolean = false,
    val checkingServer: Boolean = false,
    val activeTab: LoginTab = LoginTab.QUICK_CONNECT,
    val quickConnectCode: String? = null,
    val quickConnectSecret: String? = null,
    val quickConnectBusy: Boolean = false,
    val quickConnectStatus: String? = null,
    val username: String = "",
    val password: String = "",
    val signingIn: Boolean = false,
    val error: String? = null,
)

class LoginViewModel(
    private val sessionStore: SessionStore,
    private val jellyfinApi: JellyfinApiClient,
    private val onSignedIn: (StoredSession) -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var qcPollJob: Job? = null
    private var deviceId: String = ""

    init {
        viewModelScope.launch {
            val saved = sessionStore.loadSession()
            deviceId = saved.deviceId
            _uiState.update { it.copy(serverUrl = saved.serverUrl) }
            connectToServer(autoStartQuickConnect = true)
        }
    }

    fun onServerUrlChange(value: String) {
        _uiState.update { it.copy(serverUrl = value, error = null) }
    }

    fun onUsernameChange(value: String) {
        _uiState.update { it.copy(username = value, error = null) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, error = null) }
    }

    fun selectTab(tab: LoginTab) {
        _uiState.update { it.copy(activeTab = tab, error = null) }
        if (tab == LoginTab.QUICK_CONNECT && _uiState.value.quickConnectCode.isNullOrBlank()) {
            startQuickConnect()
        }
    }

    fun connectToServer(autoStartQuickConnect: Boolean = true) {
        qcPollJob?.cancel()
        val url = SessionStore.normalizeServerUrl(_uiState.value.serverUrl)
        viewModelScope.launch {
            if (deviceId.isBlank()) deviceId = sessionStore.getOrCreateDeviceId()
            _uiState.update {
                it.copy(
                    serverUrl = url,
                    checkingServer = true,
                    error = null,
                    quickConnectCode = null,
                    quickConnectSecret = null,
                )
            }
            sessionStore.saveServerUrlOnly(url)
            when (val res = jellyfinApi.getPublicInfo(url, deviceId)) {
                is JfResult.Ok -> {
                    _uiState.update {
                        it.copy(
                            checkingServer = false,
                            serverChecked = true,
                            serverName = res.data.serverName.ifBlank { "Jellyfin" },
                            serverVersion = res.data.version,
                            error = null,
                        )
                    }
                    if (autoStartQuickConnect && _uiState.value.activeTab == LoginTab.QUICK_CONNECT) {
                        startQuickConnect()
                    }
                }
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(
                            checkingServer = false,
                            serverChecked = false,
                            serverName = null,
                            serverVersion = null,
                            error = "Cannot reach $url (${res.message})",
                        )
                    }
                }
            }
        }
    }

    fun startQuickConnect() {
        qcPollJob?.cancel()
        val url = SessionStore.normalizeServerUrl(_uiState.value.serverUrl)
        viewModelScope.launch {
            if (deviceId.isBlank()) deviceId = sessionStore.getOrCreateDeviceId()
            _uiState.update {
                it.copy(
                    quickConnectBusy = true,
                    quickConnectCode = null,
                    quickConnectSecret = null,
                    quickConnectStatus = "Requesting Quick Connect code…",
                    error = null,
                )
            }
            when (val init = jellyfinApi.initiateQuickConnect(url, deviceId)) {
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(
                            quickConnectBusy = false,
                            quickConnectStatus = null,
                            error = "Quick Connect unavailable (${init.message}). You can sign in with username & password.",
                        )
                    }
                }
                is JfResult.Ok -> {
                    val code = init.data.code.trim()
                    val secret = init.data.secret.trim()
                    if (code.isEmpty() || secret.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                quickConnectBusy = false,
                                error = "Quick Connect returned an empty code.",
                            )
                        }
                        return@launch
                    }
                    _uiState.update {
                        it.copy(
                            quickConnectBusy = false,
                            quickConnectCode = code,
                            quickConnectSecret = secret,
                            quickConnectStatus = "Waiting for approval…",
                            error = null,
                        )
                    }
                    pollQuickConnectLoop(url, secret)
                }
            }
        }
    }

    private fun pollQuickConnectLoop(url: String, secret: String) {
        qcPollJob?.cancel()
        qcPollJob = viewModelScope.launch {
            while (isActive) {
                delay(2_500L)
                when (val poll = jellyfinApi.pollQuickConnect(url, deviceId, secret)) {
                    is JfResult.Ok -> {
                        if (poll.data.authenticated) {
                            _uiState.update { it.copy(quickConnectStatus = "Approved! Signing in…") }
                            completeQuickConnect(url, secret)
                            return@launch
                        }
                    }
                    is JfResult.Err -> {
                        if (poll.statusCode == 404 || poll.statusCode == 400) {
                            _uiState.update {
                                it.copy(
                                    quickConnectCode = null,
                                    quickConnectSecret = null,
                                    quickConnectStatus = "Code expired. Request a new code.",
                                )
                            }
                            return@launch
                        }
                    }
                }
            }
        }
    }

    private suspend fun completeQuickConnect(url: String, secret: String) {
        when (val auth = jellyfinApi.authenticateWithQuickConnect(url, deviceId, secret)) {
            is JfResult.Err -> {
                _uiState.update {
                    it.copy(
                        quickConnectStatus = null,
                        error = "Quick Connect sign-in failed: ${auth.message}",
                    )
                }
            }
            is JfResult.Ok -> {
                val saved = sessionStore.saveSession(
                    serverUrl = url,
                    accessToken = auth.data.accessToken,
                    userId = auth.data.user.id,
                    username = auth.data.user.name,
                    serverName = _uiState.value.serverName ?: "Jellyfin",
                )
                jellyfinApi.updateSession(saved)
                onSignedIn(saved)
            }
        }
    }

    fun signInWithPassword() {
        val st = _uiState.value
        val url = SessionStore.normalizeServerUrl(st.serverUrl)
        val user = st.username.trim()
        if (user.isEmpty()) {
            _uiState.update { it.copy(error = "Enter your Jellyfin username.") }
            return
        }
        qcPollJob?.cancel()
        viewModelScope.launch {
            if (deviceId.isBlank()) deviceId = sessionStore.getOrCreateDeviceId()
            _uiState.update { it.copy(signingIn = true, error = null) }
            val info = jellyfinApi.getPublicInfo(url, deviceId)
            val srvName = (info as? JfResult.Ok)?.data?.serverName?.ifBlank { "Jellyfin" }
                ?: st.serverName
                ?: "Jellyfin"

            when (val res = jellyfinApi.authenticateByName(url, deviceId, user, st.password)) {
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(
                            signingIn = false,
                            error = if (res.statusCode == 401) {
                                "Invalid username or password."
                            } else {
                                res.message
                            },
                        )
                    }
                }
                is JfResult.Ok -> {
                    val saved = sessionStore.saveSession(
                        serverUrl = url,
                        accessToken = res.data.accessToken,
                        userId = res.data.user.id,
                        username = res.data.user.name,
                        serverName = srvName,
                    )
                    jellyfinApi.updateSession(saved)
                    _uiState.update { it.copy(signingIn = false) }
                    onSignedIn(saved)
                }
            }
        }
    }

    override fun onCleared() {
        qcPollJob?.cancel()
        super.onCleared()
    }
}
