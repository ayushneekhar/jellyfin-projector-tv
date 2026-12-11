package com.neekhar.jellyfinprojectortv.syncplay

import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.syncplay.JfGroupInfoDto
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayClient
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayManager
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayOpenGroup
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayWsMessage
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlayParticipantsTest {

    @Test
    fun `ensureParticipantIncluded appends self and deduplicates case-insensitively`() {
        assertEquals(
            listOf("amrita", "ayush"),
            SyncPlayHelpers.ensureParticipantIncluded(listOf("amrita"), "ayush"),
        )
        assertEquals(
            listOf("amrita", "Ayush"),
            SyncPlayHelpers.ensureParticipantIncluded(listOf("amrita", "Ayush"), "ayush"),
        )
        assertEquals(
            listOf("amrita", "ayush"),
            SyncPlayHelpers.ensureParticipantIncluded(listOf(" amrita ", "AMRITA", "", "  "), " ayush "),
        )
        assertEquals(
            listOf("ayush"),
            SyncPlayHelpers.ensureParticipantIncluded(emptyList(), "ayush"),
        )
        assertEquals(
            listOf("amrita"),
            SyncPlayHelpers.ensureParticipantIncluded(listOf("amrita"), "   "),
        )
    }

    @Test
    fun `joining another user's group includes self when openGroup and GroupJoined omit selfName`() = runTest {
        val okHttp = OkHttpClient()
        val api = JellyfinApiClient(okHttp)
        api.updateSession(
            StoredSession(
                serverUrl = "http://localhost:8096",
                accessToken = "tok123",
                userId = "user-ayush",
                username = "ayush",
                deviceId = "dev-tv",
            ),
        )
        val client = SyncPlayClient(api, okHttp, backgroundScope)
        val manager = SyncPlayManager(backgroundScope, api, client)

        // 1. Optimistic join state from openGroups (captured before ayush joined)
        val known = SyncPlayOpenGroup(
            groupId = "grp1",
            groupName = "Amrita's group",
            state = "Playing",
            participants = listOf("amrita"),
        )
        val afterHttpJoin = SyncPlayManager.reduceJoinGroupSuccess(
            cur = SyncPlayUiState(openGroups = listOf(known), selfUserName = "ayush"),
            groupId = "grp1",
            known = known,
            selfName = "ayush",
        )
        assertTrue(afterHttpJoin.joined)
        assertEquals(listOf("amrita", "ayush"), afterHttpJoin.participants)
        assertEquals(listOf("amrita"), afterHttpJoin.otherParticipants)

        // 2. WebSocket GroupJoined payload from Jellyfin omitting selfName
        manager.handleWsMessage(
            SyncPlayWsMessage.GroupJoined(
                groupId = "grp1",
                group = JfGroupInfoDto(
                    groupId = "grp1",
                    groupName = "Amrita's group",
                    state = "Playing",
                    participants = listOf("amrita"),
                ),
            ),
        )
        val wsState = manager.state.value
        assertTrue(wsState.joined)
        assertEquals("ayush", wsState.selfUserName)
        assertEquals(listOf("amrita", "ayush"), wsState.participants)
        assertEquals(listOf("amrita"), wsState.otherParticipants)
        assertEquals(SyncPlayGroupState.PLAYING, wsState.groupState)
    }

    @Test
    fun `creating a group always includes self without duplicates`() {
        val withEmptyServerList = SyncPlayManager.reduceGroupCreated(
            cur = SyncPlayUiState(),
            info = JfGroupInfoDto(
                groupId = "grp2",
                groupName = "Ayush's group",
                state = "Idle",
                participants = emptyList(),
            ),
            fallbackGroupName = "Ayush's group",
            selfName = "ayush",
        )
        assertTrue(withEmptyServerList.joined)
        assertEquals(listOf("ayush"), withEmptyServerList.participants)
        assertEquals("ayush", withEmptyServerList.selfUserName)

        val withDifferentCasing = SyncPlayManager.reduceGroupCreated(
            cur = SyncPlayUiState(),
            info = JfGroupInfoDto(
                groupId = "grp2",
                groupName = "Ayush's group",
                state = "Idle",
                participants = listOf("Ayush"),
            ),
            fallbackGroupName = "Ayush's group",
            selfName = "ayush",
        )
        assertEquals(listOf("Ayush"), withDifferentCasing.participants)
    }

    @Test
    fun `UserJoined and UserLeft deduplicate and remove participants case-insensitively`() = runTest {
        val okHttp = OkHttpClient()
        val api = JellyfinApiClient(okHttp)
        api.updateSession(
            StoredSession(
                serverUrl = "http://localhost:8096",
                accessToken = "tok123",
                userId = "user-ayush",
                username = "ayush",
                deviceId = "dev-tv",
            ),
        )
        val client = SyncPlayClient(api, okHttp, backgroundScope)
        val manager = SyncPlayManager(backgroundScope, api, client)

        manager.handleWsMessage(
            SyncPlayWsMessage.GroupJoined(
                groupId = "grp1",
                group = JfGroupInfoDto(
                    groupId = "grp1",
                    groupName = "Amrita's group",
                    state = "Waiting",
                    participants = listOf("amrita"),
                ),
            ),
        )
        assertEquals(listOf("amrita", "ayush"), manager.state.value.participants)

        // Duplicate joins with different casing are ignored
        manager.handleWsMessage(SyncPlayWsMessage.UserJoined("grp1", "Amrita"))
        manager.handleWsMessage(SyncPlayWsMessage.UserJoined("grp1", "AYUSH"))
        assertEquals(listOf("amrita", "ayush"), manager.state.value.participants)

        // New participant is added
        manager.handleWsMessage(SyncPlayWsMessage.UserJoined("grp1", "rahul"))
        assertEquals(listOf("amrita", "ayush", "rahul"), manager.state.value.participants)

        // Leaving removes case-insensitively
        manager.handleWsMessage(SyncPlayWsMessage.UserLeft("grp1", "AMRITA"))
        assertEquals(listOf("ayush", "rahul"), manager.state.value.participants)

        // Unknown user leaving does not disturb list
        manager.handleWsMessage(SyncPlayWsMessage.UserLeft("grp1", "nobody"))
        assertEquals(listOf("ayush", "rahul"), manager.state.value.participants)
    }

    @Test
    fun `refreshOpenGroups reconciles active group participants while keeping self included`() {
        val joinedState = SyncPlayUiState(
            joined = true,
            groupId = "grp1",
            groupName = "Amrita's group",
            participants = listOf("amrita", "ayush"),
            selfUserName = "ayush",
        )

        val refreshed = SyncPlayManager.reduceOpenGroupsRefreshed(
            cur = joinedState,
            openGroups = listOf(
                SyncPlayOpenGroup(
                    groupId = "grp1",
                    groupName = "Amrita's group",
                    state = "Playing",
                    participants = listOf("amrita", "rahul"),
                ),
            ),
            sessionUsername = "ayush",
        )
        assertEquals(listOf("amrita", "rahul", "ayush"), refreshed.participants)

        val notJoinedRefreshed = SyncPlayManager.reduceOpenGroupsRefreshed(
            cur = SyncPlayUiState(joined = false, selfUserName = "ayush"),
            openGroups = listOf(
                SyncPlayOpenGroup(
                    groupId = "grp1",
                    groupName = "Amrita's group",
                    state = "Playing",
                    participants = listOf("amrita"),
                ),
            ),
            sessionUsername = "ayush",
        )
        assertTrue(notJoinedRefreshed.participants.isEmpty())
    }
}
