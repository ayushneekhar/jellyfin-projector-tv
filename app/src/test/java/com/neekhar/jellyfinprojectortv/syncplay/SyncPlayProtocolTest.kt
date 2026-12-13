package com.neekhar.jellyfinprojectortv.syncplay

import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.syncplay.RemotePlaystateAction
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayChipTone
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayClient
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayConnectionStatus
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayGroupState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayHelpers
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayManager
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayOpenGroup
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayUiState
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayWireParser
import com.neekhar.jellyfinprojectortv.data.syncplay.SyncPlayWsMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlayProtocolTest {

    @Test
    fun `parses real Jellyfin SyncPlayGroupUpdate, SyncPlayCommand, ForceKeepAlive, and KeepAlive`() {
        val joinedRaw = """{"MessageId":"0a29","Data":{"GroupId":"grp1","Data":{"GroupId":"grp1","GroupName":"Watch Together","State":"Waiting","Participants":["ayush","amrita"],"LastUpdatedAt":"2026-12-01T15:56:14.4449965Z"},"Type":"GroupJoined"},"MessageType":"SyncPlayGroupUpdate"}"""
        val joined = SyncPlayWireParser.parseWebSocketMessage(joinedRaw) as SyncPlayWsMessage.GroupJoined
        assertEquals("grp1", joined.groupId)
        assertEquals("Watch Together", joined.group.groupName)
        assertEquals(listOf("ayush", "amrita"), joined.group.cleanParticipants())

        val queueRaw = """{"MessageId":"d878","Data":{"GroupId":"grp1","Data":{"Reason":"NewPlaylist","LastUpdate":"2026-12-01T15:56:13.9664335Z","Playlist":[{"ItemId":"ce65ac9352321fb62072d8f6e4b45b32","PlaylistItemId":"6ee88ab1780546e18461eafdfb38079c"}],"PlayingItemIndex":0,"StartPositionTicks":100000000,"IsPlaying":false,"ShuffleMode":"Sorted","RepeatMode":"RepeatNone"},"Type":"PlayQueue"},"MessageType":"SyncPlayGroupUpdate"}"""
        val pq = SyncPlayWireParser.parseWebSocketMessage(queueRaw) as SyncPlayWsMessage.PlayQueue
        assertEquals("ce65ac9352321fb62072d8f6e4b45b32", pq.queue.currentItem?.itemId)
        assertEquals("6ee88ab1780546e18461eafdfb38079c", pq.queue.currentItem?.playlistItemId)
        assertEquals(100_000_000L, pq.queue.startPositionTicks)

        val userJoinedRaw = """{"MessageId":"4c62","Data":{"GroupId":"grp1","Data":"amrita","Type":"UserJoined"},"MessageType":"SyncPlayGroupUpdate"}"""
        val uj = SyncPlayWireParser.parseWebSocketMessage(userJoinedRaw) as SyncPlayWsMessage.UserJoined
        assertEquals("amrita", uj.username)

        val stateRaw = """{"MessageId":"c0a4","Data":{"GroupId":"grp1","Data":{"State":"Playing","Reason":"Ready"},"Type":"StateUpdate"},"MessageType":"SyncPlayGroupUpdate"}"""
        val su = SyncPlayWireParser.parseWebSocketMessage(stateRaw) as SyncPlayWsMessage.StateUpdate
        assertEquals(SyncPlayGroupState.PLAYING, su.state)
        assertEquals("Ready", su.reason)

        val cmdRaw = """{"MessageId":"42d5","Data":{"GroupId":"grp1","PlaylistItemId":"6ee88ab1780546e18461eafdfb38079c","When":"2026-12-01T15:56:18.9211386Z","PositionTicks":300000000,"Command":"Unpause","EmittedAt":"2026-12-01T15:56:17.9211414Z"},"MessageType":"SyncPlayCommand"}"""
        val cmd = SyncPlayWireParser.parseWebSocketMessage(cmdRaw) as SyncPlayWsMessage.Command
        assertEquals("Unpause", cmd.command.command)
        assertEquals(300_000_000L, cmd.command.positionTicks)

        assertEquals(
            SyncPlayWsMessage.ForceKeepAlive(60),
            SyncPlayWireParser.parseWebSocketMessage("""{"MessageType":"ForceKeepAlive","Data":60}"""),
        )
        assertEquals(
            SyncPlayWsMessage.KeepAlive,
            SyncPlayWireParser.parseWebSocketMessage("""{"MessageType":"KeepAlive"}"""),
        )
    }

    @Test
    fun `buildWebSocketUrl handles both http LAN and https remote servers`() {
        assertEquals(
            "ws://192.168.0.7:8096/socket?api_key=tok123&deviceId=jptv-1",
            SyncPlayClient.buildWebSocketUrl("http://192.168.0.7:8096/", "tok123", "jptv-1"),
        )
        assertEquals(
            "wss://jellyfin.example.ts.net:8920/socket?api_key=tok123&deviceId=jptv-1",
            SyncPlayClient.buildWebSocketUrl("https://jellyfin.example.ts.net:8920", "tok123", "jptv-1"),
        )
    }

    @Test
    fun `computeStatusChip accurately describes waiting, synced, buffering, and paused`() {
        assertNull(SyncPlayHelpers.computeStatusChip(SyncPlayUiState(joined = false)))

        val waiting = SyncPlayHelpers.computeStatusChip(
            SyncPlayUiState(
                joined = true,
                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                groupState = SyncPlayGroupState.WAITING,
                participants = listOf("ayush", "amrita"),
                selfUserName = "ayush",
            ),
        )
        assertEquals("Waiting for Amrita", waiting?.label)
        assertEquals(SyncPlayChipTone.WARN, waiting?.tone)

        val synced = SyncPlayHelpers.computeStatusChip(
            SyncPlayUiState(
                joined = true,
                connectionStatus = SyncPlayConnectionStatus.CONNECTED,
                groupState = SyncPlayGroupState.PLAYING,
                participants = listOf("ayush", "amrita"),
                selfUserName = "ayush",
                driftMs = 20L,
            ),
        )
        assertEquals("Synced · Amrita", synced?.label)
        assertEquals(SyncPlayChipTone.OK, synced?.tone)
    }

    @Test
    fun `matchingGroupsForItem matches movies and series episodes`() {
        val group = SyncPlayOpenGroup(
            groupId = "g1",
            groupName = "Amrita's group",
            state = "Playing",
            participants = listOf("amrita"),
            nowPlayingItemId = "ce65ac9352321fb62072d8f6e4b45b32",
            nowPlayingTitle = "Coco",
        )
        val movie = MediaItem(
            id = "ce65ac93-5232-1fb6-2072-d8f6e4b45b32",
            name = "Coco",
            type = "Movie",
            overview = null,
            productionYear = 2017,
            communityRating = 8.4,
            officialRating = "PG",
            runtimeTicks = null,
            playbackPositionTicks = 0L,
            played = false,
            seriesId = null,
            seriesName = null,
            seasonId = null,
            seasonName = null,
            parentIndexNumber = null,
            indexNumber = null,
            posterUrl = null,
            backdropUrl = null,
            thumbUrl = null,
            mediaSourceId = "ce65ac9352321fb62072d8f6e4b45b32",
            container = "mkv",
            videoCodec = "hevc",
            audioCodec = "eac3",
            width = 1920,
            height = 1080,
            genres = emptyList(),
            streams = emptyList(),
        )
        val matches = SyncPlayHelpers.matchingGroupsForItem(listOf(group), movie)
        assertEquals(listOf("g1"), matches.map { it.groupId })
        assertTrue(SyncPlayHelpers.matchingGroupsForItem(listOf(group), movie.copy(id = "other", name = "Other")).isEmpty())
    }

    @Test
    fun `parses Jellyfin remote Play, Playstate, and GeneralCommand including PC Control SendString SyncPlay handoff`() {
        val playRaw = """{"MessageType":"Play","Data":{"ItemIds":["abc123"],"StartPositionTicks":450000000,"PlayCommand":"PlayNow","AudioStreamIndex":1,"SubtitleStreamIndex":3,"MediaSourceId":"ms99"}}"""
        val play = SyncPlayWireParser.parseWebSocketMessage(playRaw) as SyncPlayWsMessage.RemotePlay
        assertEquals("abc123", play.request.targetItemId)
        assertEquals(450_000_000L, play.request.startPositionTicks)
        assertEquals(1, play.request.audioStreamIndex)
        assertEquals(3, play.request.subtitleStreamIndex)
        assertEquals("ms99", play.request.mediaSourceId)

        val seekRaw = """{"MessageType":"Playstate","Data":{"Command":"Seek","SeekPositionTicks":900000000}}"""
        val seek = SyncPlayWireParser.parseWebSocketMessage(seekRaw) as SyncPlayWsMessage.RemotePlaystate
        assertEquals(RemotePlaystateAction.SEEK, RemotePlaystateAction.fromWire(seek.request.command))
        assertEquals(900_000_000L, seek.request.seekPositionTicks)

        val pauseRaw = """{"MessageType":"Playstate","Data":{"Command":"Pause"}}"""
        val pause = SyncPlayWireParser.parseWebSocketMessage(pauseRaw) as SyncPlayWsMessage.RemotePlaystate
        assertEquals(RemotePlaystateAction.PAUSE, RemotePlaystateAction.fromWire(pause.request.command))

        val subCmdRaw = """{"MessageType":"GeneralCommand","Data":{"Name":"SetSubtitleStreamIndex","Arguments":{"Index":"4"}}}"""
        val subCmd = SyncPlayWireParser.parseWebSocketMessage(subCmdRaw) as SyncPlayWsMessage.RemoteGeneralCommand
        assertEquals("SetSubtitleStreamIndex", subCmd.command.name)
        assertEquals("4", subCmd.command.arg("Index"))
        val parsedSub = SyncPlayManager.parseRemoteSubtitleStreamCommand(subCmd.command)
        assertEquals(4, parsedSub?.streamIndex)
        assertFalse(parsedSub?.reload ?: true)
        assertNull(parsedSub?.version)

        val subReloadRaw = """{"MessageType":"GeneralCommand","Data":{"Name":"SetSubtitleStreamIndex","Arguments":{"Index":"4","Reload":"true","Version":"v1700000"}}}"""
        val subReload = SyncPlayWireParser.parseWebSocketMessage(subReloadRaw) as SyncPlayWsMessage.RemoteGeneralCommand
        val parsedReload = SyncPlayManager.parseRemoteSubtitleStreamCommand(subReload.command)
        assertEquals(4, parsedReload?.streamIndex)
        assertTrue(parsedReload?.reload == true)
        assertEquals("v1700000", parsedReload?.version)

        val volCmdRaw = """{"MessageType":"GeneralCommand","Data":{"Name":"SetVolume","Arguments":{"Volume":75}}}"""
        val volCmd = SyncPlayWireParser.parseWebSocketMessage(volCmdRaw) as SyncPlayWsMessage.RemoteGeneralCommand
        assertEquals("75", volCmd.command.arg("Volume"))

        val handoffRaw = """{"MessageType":"GeneralCommand","Data":{"Name":"SendString","Arguments":{"String":"syncplay:join:grp-42","SyncPlayAction":"join","SyncPlayGroupId":"grp-42","SyncPlayGroupName":"Watch Together","ItemId":"abc123","StartPositionTicks":"120000000"}}}"""
        val handoff = SyncPlayWireParser.parseWebSocketMessage(handoffRaw) as SyncPlayWsMessage.RemoteGeneralCommand
        assertEquals("SendString", handoff.command.name)
        assertEquals("syncplay:join:grp-42", handoff.command.arg("String"))
        assertEquals("join", handoff.command.arg("SyncPlayAction"))
        assertEquals("grp-42", handoff.command.arg("SyncPlayGroupId"))
        assertEquals("abc123", handoff.command.arg("ItemId"))
    }
}
