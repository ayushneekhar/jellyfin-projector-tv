package com.neekhar.jellyfinprojectortv.core.storage

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Locale
import java.util.UUID

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jellyfin_projector_tv_session",
)

data class StoredSession(
    val serverUrl: String = SessionStore.DEFAULT_SERVER_URL,
    val accessToken: String = "",
    val userId: String = "",
    val username: String = "",
    val serverName: String = "",
    val deviceId: String = "",
) {
    val isSignedIn: Boolean
        get() = serverUrl.isNotBlank() && accessToken.isNotBlank() && userId.isNotBlank()
}

enum class SubtitleBgStyle(val label: String) {
    SEMI("Translucent"),
    SOLID("Solid Black"),
    OUTLINE("Outline Only"),
    NONE("None"),
    ;

    companion object {
        fun fromName(raw: String?): SubtitleBgStyle =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SEMI
    }
}

enum class SubtitleEdgeStyle(val label: String) {
    OUTLINE("Outline"),
    DROP_SHADOW("Shadow"),
    NONE("None"),
    ;

    companion object {
        fun fromName(raw: String?): SubtitleEdgeStyle =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: OUTLINE
    }
}

enum class SubtitleTextColor(val label: String) {
    WHITE("White"),
    YELLOW("Yellow"),
    ;

    companion object {
        fun fromName(raw: String?): SubtitleTextColor =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: WHITE
    }
}

enum class AudioBoostMode(val label: String, val gainMb: Int) {
    OFF("Off", 0),
    DIALOGUE("Dialogue Boost", 600),
    NIGHT("Night Mode", 1000),
    ;

    companion object {
        fun fromName(raw: String?): AudioBoostMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: OFF
    }
}

enum class SubtitlePreferenceMode {
    DEFAULT,
    ON,
    OFF,
    ;

    companion object {
        fun fromName(raw: String?): SubtitlePreferenceMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

data class PlayerPreferences(
    val subtitleSizeScale: Float = 1.0f,
    val subtitleBgStyle: SubtitleBgStyle = SubtitleBgStyle.SEMI,
    val subtitleBottomMarginPct: Int = 8,
    val subtitlePreferenceMode: SubtitlePreferenceMode = SubtitlePreferenceMode.DEFAULT,
    val preferredSubtitleLanguage: String = "",
    val preferredSubtitleForced: Boolean = false,
    val audioBoostMode: AudioBoostMode = AudioBoostMode.OFF,
    val audioDelayMs: Long = 0L,
    val subtitleEdgeStyle: SubtitleEdgeStyle = SubtitleEdgeStyle.OUTLINE,
    val subtitleTextColor: SubtitleTextColor = SubtitleTextColor.WHITE,
)

data class PcApiConfig(
    val baseUrl: String = "",
    val apiToken: String = "",
    val cfClientId: String = "",
    val cfClientSecret: String = "",
) {
    val isConfigured: Boolean
        get() = baseUrl.trim().isNotEmpty()
}

class SessionStore internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.applicationContext.sessionDataStore)

    @Volatile
    var cachedPlayerPrefs: PlayerPreferences = PlayerPreferences()
        private set

    @Volatile
    var cachedPcApiConfig: PcApiConfig = PcApiConfig()
        private set

    val sessionFlow: Flow<StoredSession> = dataStore.data.map { prefs ->
        StoredSession(
            serverUrl = prefs[KEY_SERVER_URL]?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER_URL,
            accessToken = prefs[KEY_ACCESS_TOKEN].orEmpty(),
            userId = prefs[KEY_USER_ID].orEmpty(),
            username = prefs[KEY_USERNAME].orEmpty(),
            serverName = prefs[KEY_SERVER_NAME].orEmpty(),
            deviceId = prefs[KEY_DEVICE_ID].orEmpty(),
        )
    }

    val playerPrefsFlow: Flow<PlayerPreferences> = dataStore.data.map { prefs ->
        readPlayerPreferences(prefs).also { cachedPlayerPrefs = it }
    }

    val pcApiConfigFlow: Flow<PcApiConfig> = dataStore.data.map { prefs ->
        readPcApiConfig(prefs).also { cachedPcApiConfig = it }
    }

    suspend fun loadPcApiConfig(): PcApiConfig =
        pcApiConfigFlow.first().also { cachedPcApiConfig = it }

    suspend fun savePcApiConfig(config: PcApiConfig): PcApiConfig {
        val clean = sanitizePcApiConfig(config)
        dataStore.edit { store ->
            if (clean.baseUrl.isBlank()) {
                store.remove(KEY_PCAPI_URL)
            } else {
                store[KEY_PCAPI_URL] = clean.baseUrl
            }
            if (clean.apiToken.isBlank()) {
                store.remove(KEY_PCAPI_TOKEN)
            } else {
                store[KEY_PCAPI_TOKEN] = clean.apiToken
            }
            if (clean.cfClientId.isBlank()) {
                store.remove(KEY_PCAPI_CF_ID)
            } else {
                store[KEY_PCAPI_CF_ID] = clean.cfClientId
            }
            if (clean.cfClientSecret.isBlank()) {
                store.remove(KEY_PCAPI_CF_SECRET)
            } else {
                store[KEY_PCAPI_CF_SECRET] = clean.cfClientSecret
            }
        }
        cachedPcApiConfig = clean
        return clean
    }

    suspend fun loadPlayerPrefs(): PlayerPreferences =
        playerPrefsFlow.first().also { cachedPlayerPrefs = it }

    suspend fun savePlayerPrefs(prefs: PlayerPreferences): PlayerPreferences {
        val sanitized = sanitizePlayerPreferences(prefs)
        dataStore.edit { store ->
            writePlayerPreferences(store, sanitized)
        }
        cachedPlayerPrefs = sanitized
        return sanitized
    }

    suspend fun updatePlayerPrefs(
        transform: (PlayerPreferences) -> PlayerPreferences,
    ): PlayerPreferences {
        var updated = cachedPlayerPrefs
        dataStore.edit { store ->
            val current = readPlayerPreferences(store)
            updated = sanitizePlayerPreferences(transform(current))
            writePlayerPreferences(store, updated)
        }
        cachedPlayerPrefs = updated
        return updated
    }

    suspend fun getOrCreateDeviceId(): String {
        val existing = dataStore.data.first()[KEY_DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = "jptv-${UUID.randomUUID()}"
        dataStore.edit { prefs ->
            prefs[KEY_DEVICE_ID] = generated
        }
        return generated
    }

    suspend fun loadSession(): StoredSession {
        val deviceId = getOrCreateDeviceId()
        val current = sessionFlow.first()
        return current.copy(deviceId = deviceId)
    }

    suspend fun saveSession(
        serverUrl: String,
        accessToken: String,
        userId: String,
        username: String,
        serverName: String,
    ): StoredSession {
        val cleanUrl = normalizeServerUrl(serverUrl)
        val deviceId = getOrCreateDeviceId()
        dataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = cleanUrl
            prefs[KEY_ACCESS_TOKEN] = accessToken.trim()
            prefs[KEY_USER_ID] = userId.trim()
            prefs[KEY_USERNAME] = username.trim()
            prefs[KEY_SERVER_NAME] = serverName.trim()
            prefs[KEY_DEVICE_ID] = deviceId
        }
        return StoredSession(
            serverUrl = cleanUrl,
            accessToken = accessToken.trim(),
            userId = userId.trim(),
            username = username.trim(),
            serverName = serverName.trim(),
            deviceId = deviceId,
        )
    }

    suspend fun saveServerUrlOnly(serverUrl: String) {
        val cleanUrl = normalizeServerUrl(serverUrl)
        dataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = cleanUrl
        }
    }

    suspend fun clearAuth() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_ACCESS_TOKEN)
            prefs.remove(KEY_USER_ID)
            prefs.remove(KEY_USERNAME)
            prefs.remove(KEY_SERVER_NAME)
        }
    }

    companion object {
        const val DEFAULT_SERVER_URL = "http://192.168.0.7:8096"

        private val KEY_SERVER_URL = stringPreferencesKey("server_url")
        private val KEY_ACCESS_TOKEN = stringPreferencesKey("access_token")
        private val KEY_USER_ID = stringPreferencesKey("user_id")
        private val KEY_USERNAME = stringPreferencesKey("username")
        private val KEY_SERVER_NAME = stringPreferencesKey("server_name")
        private val KEY_DEVICE_ID = stringPreferencesKey("device_id")

        private val KEY_SUB_SIZE_SCALE = floatPreferencesKey("player_sub_size_scale")
        private val KEY_SUB_BG_STYLE = stringPreferencesKey("player_sub_bg_style")
        private val KEY_SUB_MARGIN_PCT = intPreferencesKey("player_sub_margin_pct")
        private val KEY_SUB_PREF_MODE = stringPreferencesKey("player_sub_pref_mode")
        private val KEY_SUB_PREF_LANG = stringPreferencesKey("player_sub_pref_lang")
        private val KEY_SUB_PREF_FORCED = booleanPreferencesKey("player_sub_pref_forced")
        private val KEY_AUDIO_BOOST_MODE = stringPreferencesKey("player_audio_boost_mode")
        private val KEY_AUDIO_DELAY_MS = longPreferencesKey("player_audio_delay_ms")
        private val KEY_SUB_EDGE_STYLE = stringPreferencesKey("player_sub_edge_style")
        private val KEY_SUB_TEXT_COLOR = stringPreferencesKey("player_sub_text_color")

        private val KEY_PCAPI_URL = stringPreferencesKey("pc_api_url")
        private val KEY_PCAPI_TOKEN = stringPreferencesKey("pc_api_token")
        private val KEY_PCAPI_CF_ID = stringPreferencesKey("pc_api_cf_client_id")
        private val KEY_PCAPI_CF_SECRET = stringPreferencesKey("pc_api_cf_client_secret")

        internal fun sanitizePcApiConfig(config: PcApiConfig): PcApiConfig = PcApiConfig(
            baseUrl = config.baseUrl.trim().trimEnd('/'),
            apiToken = config.apiToken.trim(),
            cfClientId = config.cfClientId.trim(),
            cfClientSecret = config.cfClientSecret.trim(),
        )

        internal fun readPcApiConfig(prefs: Preferences): PcApiConfig = sanitizePcApiConfig(
            PcApiConfig(
                baseUrl = prefs[KEY_PCAPI_URL].orEmpty(),
                apiToken = prefs[KEY_PCAPI_TOKEN].orEmpty(),
                cfClientId = prefs[KEY_PCAPI_CF_ID].orEmpty(),
                cfClientSecret = prefs[KEY_PCAPI_CF_SECRET].orEmpty(),
            ),
        )

        internal fun sanitizePlayerPreferences(prefs: PlayerPreferences): PlayerPreferences =
            prefs.copy(
                subtitleSizeScale = prefs.subtitleSizeScale.coerceIn(0.65f, 1.6f),
                subtitleBottomMarginPct = prefs.subtitleBottomMarginPct.coerceIn(2, 24),
                preferredSubtitleLanguage = prefs.preferredSubtitleLanguage.trim().lowercase(Locale.US),
                audioDelayMs = prefs.audioDelayMs.coerceIn(-500L, 500L),
            )

        internal fun readPlayerPreferences(prefs: Preferences): PlayerPreferences =
            sanitizePlayerPreferences(
                PlayerPreferences(
                    subtitleSizeScale = prefs[KEY_SUB_SIZE_SCALE] ?: 1.0f,
                    subtitleBgStyle = SubtitleBgStyle.fromName(prefs[KEY_SUB_BG_STYLE]),
                    subtitleBottomMarginPct = prefs[KEY_SUB_MARGIN_PCT] ?: 8,
                    subtitlePreferenceMode = SubtitlePreferenceMode.fromName(prefs[KEY_SUB_PREF_MODE]),
                    preferredSubtitleLanguage = prefs[KEY_SUB_PREF_LANG].orEmpty(),
                    preferredSubtitleForced = prefs[KEY_SUB_PREF_FORCED] ?: false,
                    audioBoostMode = AudioBoostMode.fromName(prefs[KEY_AUDIO_BOOST_MODE]),
                    audioDelayMs = prefs[KEY_AUDIO_DELAY_MS] ?: 0L,
                    subtitleEdgeStyle = SubtitleEdgeStyle.fromName(prefs[KEY_SUB_EDGE_STYLE]),
                    subtitleTextColor = SubtitleTextColor.fromName(prefs[KEY_SUB_TEXT_COLOR]),
                ),
            )

        internal fun writePlayerPreferences(store: MutablePreferences, prefs: PlayerPreferences) {
            val sanitized = sanitizePlayerPreferences(prefs)
            store[KEY_SUB_SIZE_SCALE] = sanitized.subtitleSizeScale
            store[KEY_SUB_BG_STYLE] = sanitized.subtitleBgStyle.name
            store[KEY_SUB_MARGIN_PCT] = sanitized.subtitleBottomMarginPct
            store[KEY_SUB_PREF_MODE] = sanitized.subtitlePreferenceMode.name
            store[KEY_SUB_PREF_LANG] = sanitized.preferredSubtitleLanguage
            store[KEY_SUB_PREF_FORCED] = sanitized.preferredSubtitleForced
            store[KEY_AUDIO_BOOST_MODE] = sanitized.audioBoostMode.name
            store[KEY_AUDIO_DELAY_MS] = sanitized.audioDelayMs
            store[KEY_SUB_EDGE_STYLE] = sanitized.subtitleEdgeStyle.name
            store[KEY_SUB_TEXT_COLOR] = sanitized.subtitleTextColor.name
        }

        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return DEFAULT_SERVER_URL
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "http://$trimmed"
            }
        }

        fun deviceName(): String {
            val model = runCatching { Build.MODEL?.trim() }.getOrNull().orEmpty()
            return if (model.isNotBlank()) model else "Lumio Arc 7"
        }
    }
}
