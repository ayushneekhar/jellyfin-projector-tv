package com.neekhar.jellyfinprojectortv.core.storage

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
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
