package com.neekhar.jellyfinprojectortv.core.storage

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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

data class PlayerPreferences(
    val subtitleSizeScale: Float = 1.0f,
    val subtitleBgStyle: SubtitleBgStyle = SubtitleBgStyle.SEMI,
    val subtitleBottomMarginPct: Int = 8,
    val audioBoostMode: AudioBoostMode = AudioBoostMode.OFF,
    val audioDelayMs: Long = 0L,
)

class SessionStore(private val context: Context) {

    val sessionFlow: Flow<StoredSession> = context.sessionDataStore.data.map { prefs ->
        StoredSession(
            serverUrl = prefs[KEY_SERVER_URL]?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER_URL,
            accessToken = prefs[KEY_ACCESS_TOKEN].orEmpty(),
            userId = prefs[KEY_USER_ID].orEmpty(),
            username = prefs[KEY_USERNAME].orEmpty(),
            serverName = prefs[KEY_SERVER_NAME].orEmpty(),
            deviceId = prefs[KEY_DEVICE_ID].orEmpty(),
        )
    }

    val playerPrefsFlow: Flow<PlayerPreferences> = context.sessionDataStore.data.map { prefs ->
        PlayerPreferences(
            subtitleSizeScale = (prefs[KEY_SUB_SIZE_SCALE] ?: 1.0f).coerceIn(0.65f, 1.6f),
            subtitleBgStyle = SubtitleBgStyle.fromName(prefs[KEY_SUB_BG_STYLE]),
            subtitleBottomMarginPct = (prefs[KEY_SUB_MARGIN_PCT] ?: 8).coerceIn(2, 24),
            audioBoostMode = AudioBoostMode.fromName(prefs[KEY_AUDIO_BOOST_MODE]),
            audioDelayMs = (prefs[KEY_AUDIO_DELAY_MS] ?: 0L).coerceIn(-500L, 500L),
        )
    }

    suspend fun loadPlayerPrefs(): PlayerPreferences = playerPrefsFlow.first()

    suspend fun savePlayerPrefs(prefs: PlayerPreferences) {
        context.sessionDataStore.edit { store ->
            store[KEY_SUB_SIZE_SCALE] = prefs.subtitleSizeScale.coerceIn(0.65f, 1.6f)
            store[KEY_SUB_BG_STYLE] = prefs.subtitleBgStyle.name
            store[KEY_SUB_MARGIN_PCT] = prefs.subtitleBottomMarginPct.coerceIn(2, 24)
            store[KEY_AUDIO_BOOST_MODE] = prefs.audioBoostMode.name
            store[KEY_AUDIO_DELAY_MS] = prefs.audioDelayMs.coerceIn(-500L, 500L)
        }
    }

    suspend fun getOrCreateDeviceId(): String {
        val existing = context.sessionDataStore.data.first()[KEY_DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = "jptv-${UUID.randomUUID()}"
        context.sessionDataStore.edit { prefs ->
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
        context.sessionDataStore.edit { prefs ->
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
        context.sessionDataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = cleanUrl
        }
    }

    suspend fun clearAuth() {
        context.sessionDataStore.edit { prefs ->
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
        private val KEY_AUDIO_BOOST_MODE = stringPreferencesKey("player_audio_boost_mode")
        private val KEY_AUDIO_DELAY_MS = longPreferencesKey("player_audio_delay_ms")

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
