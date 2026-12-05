package com.neekhar.jellyfinprojectortv.detail

import com.neekhar.jellyfinprojectortv.core.storage.StoredSession
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfBaseItemDto
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSourceInfo
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaStreamInfo
import com.neekhar.jellyfinprojectortv.data.jellyfin.PersonCredit
import com.neekhar.jellyfinprojectortv.data.jellyfin.extractMediaTechBadges
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailMetadataAndBadgesTest {

    @Test
    fun `parses full Jellyfin detail JSON including People, Studios, Taglines, CriticRating, and MediaStreams`() {
        val api = JellyfinApiClient(OkHttpClient())
        api.updateSession(
            StoredSession(
                serverUrl = "http://192.168.0.7:8096",
                accessToken = "tok",
                userId = "u1",
                username = "ayush",
                serverName = "Home",
            ),
        )

        val rawJson = """
            {
              "Id": "mov1",
              "Name": "Dune: Part Two",
              "Type": "Movie",
              "Overview": "Paul Atreides unites with Chani and the Fremen.",
              "ProductionYear": 2024,
              "CommunityRating": 8.6,
              "CriticRating": 92.0,
              "OfficialRating": "PG-13",
              "RunTimeTicks": 99600000000,
              "Genres": ["Sci-Fi", "Adventure", "Drama"],
              "Taglines": ["Long live the fighters."],
              "Studios": [{"Id": "st1", "Name": "Legendary Pictures"}, {"Id": "st2", "Name": "Warner Bros."}],
              "ImageTags": {"Primary": "p1", "Logo": "l1"},
              "BackdropImageTags": ["b1"],
              "People": [
                {"Id": "per1", "Name": "Timothee Chalamet", "Role": "Paul Atreides", "Type": "Actor", "PrimaryImageTag": "img1"},
                {"Id": "per2", "Name": "Denis Villeneuve", "Role": "", "Type": "Director", "PrimaryImageTag": "img2"},
                {"Id": "per3", "Name": "Zendaya", "Role": "Chani", "Type": "Actor"},
                {"Id": "per2", "Name": "Denis Villeneuve", "Role": "Screenplay", "Type": "Writer", "PrimaryImageTag": "img2"}
              ],
              "MediaSources": [
                {
                  "Id": "ms1",
                  "Container": "mkv",
                  "Size": 26306674688,
                  "MediaStreams": [
                    {
                      "Index": 0,
                      "Type": "Video",
                      "Codec": "hevc",
                      "Width": 3840,
                      "Height": 2160,
                      "VideoRange": "HDR",
                      "VideoRangeType": "DOVIWithHDR10"
                    },
                    {
                      "Index": 1,
                      "Type": "Audio",
                      "Codec": "truehd",
                      "IsDefault": true,
                      "Channels": 8,
                      "ChannelLayout": "7.1",
                      "Profile": "Dolby TrueHD + Dolby Atmos"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val dto = api.json.decodeFromString(JfBaseItemDto.serializer(), rawJson)
        val item = api.mapItem(dto)

        assertEquals("Dune: Part Two", item.name)
        assertEquals("Long live the fighters.", item.tagline)
        assertEquals(8.6, item.communityRating ?: 0.0, 0.01)
        assertEquals(92.0, item.criticRating ?: 0.0, 0.01)
        assertEquals("PG-13", item.officialRating)
        assertEquals(listOf("Legendary Pictures", "Warner Bros."), item.studios)
        assertEquals(listOf("Sci-Fi", "Adventure", "Drama"), item.genres)

        // Directors & actors parsed cleanly
        assertEquals(listOf("Denis Villeneuve"), item.directors.map { it.name })
        assertEquals(listOf("Timothee Chalamet", "Zendaya"), item.actors.map { it.name })

        // castAndCrew puts billed Actors first, then Directors/Writers deduplicated by ID
        assertEquals(
            listOf("Timothee Chalamet", "Zendaya", "Denis Villeneuve"),
            item.castAndCrew.map { it.name },
        )

        // Actor photo URL uses exact /Items/{personId}/Images/Primary?fillWidth=240&quality=85 format
        assertEquals(
            "http://192.168.0.7:8096/Items/per1/Images/Primary?fillWidth=240&quality=85&tag=img1",
            item.actors[0].imageUrl,
        )
        assertEquals(
            "http://192.168.0.7:8096/Items/per3/Images/Primary?fillWidth=240&quality=85",
            item.actors[1].imageUrl,
        )

        // Quality / codec / HDR / audio / file size badges
        val badges = extractMediaTechBadges(item)
        assertEquals("4K", badges.resolution)
        assertEquals("DV", badges.hdr)
        assertEquals("HEVC", badges.videoCodec)
        assertEquals("TrueHD Atmos", badges.audioCodec)
        assertEquals("7.1", badges.audioChannels)
        assertEquals("24.5 GB", badges.fileSize)
        assertEquals(
            listOf("4K", "DV", "HEVC", "TrueHD Atmos", "7.1", "24.5 GB"),
            badges.toDisplayList(),
        )
    }

    @Test
    fun `extractMediaTechBadges handles 1080p H264 HDR10+ EAC3 5-1 and SDR cleanly`() {
        val hdr10PlusItem = MediaItem(
            id = "m2",
            name = "Show Episode",
            type = "Episode",
            overview = null,
            productionYear = 2023,
            communityRating = null,
            officialRating = "TV-MA",
            runtimeTicks = null,
            playbackPositionTicks = 0L,
            played = false,
            seriesId = "s1",
            seriesName = "Severance",
            seasonId = "sn1",
            seasonName = "Season 1",
            parentIndexNumber = 1,
            indexNumber = 1,
            posterUrl = null,
            backdropUrl = null,
            thumbUrl = null,
            mediaSourceId = "ms2",
            container = "mkv",
            videoCodec = "h264",
            audioCodec = "eac3",
            width = 1920,
            height = 1080,
            genres = emptyList(),
            streams = listOf(
                MediaStreamInfo(
                    index = 0,
                    type = "Video",
                    codec = "h264",
                    language = "",
                    displayTitle = "1080p H264 HDR10+",
                    isDefault = true,
                    isForced = false,
                    isExternal = false,
                    isTextSubtitle = false,
                    deliveryUrl = null,
                    width = 1920,
                    height = 1080,
                    videoRange = "HDR",
                    videoRangeType = "HDR10Plus",
                ),
                MediaStreamInfo(
                    index = 1,
                    type = "Audio",
                    codec = "eac3",
                    language = "eng",
                    displayTitle = "English Dolby Digital+ 5.1",
                    isDefault = true,
                    isForced = false,
                    isExternal = false,
                    isTextSubtitle = false,
                    deliveryUrl = null,
                    channels = 6,
                ),
            ),
            mediaSources = listOf(
                MediaSourceInfo(
                    id = "ms2",
                    name = "1080p",
                    container = "mkv",
                    sizeBytes = 3_221_225_472L,
                    runtimeTicks = null,
                    bitrate = null,
                    videoCodec = "h264",
                    audioCodec = "eac3",
                    width = 1920,
                    height = 1080,
                    streams = emptyList(),
                ),
            ),
        )

        val badges = extractMediaTechBadges(hdr10PlusItem)
        assertEquals("1080p", badges.resolution)
        assertEquals("HDR10+", badges.hdr)
        assertEquals("H.264", badges.videoCodec)
        assertEquals("EAC3", badges.audioCodec)
        assertEquals("5.1", badges.audioChannels)
        assertEquals("3.0 GB", badges.fileSize)

        val sdrItem = hdr10PlusItem.copy(
            streams = listOf(
                MediaStreamInfo(
                    index = 0,
                    type = "Video",
                    codec = "av1",
                    language = "",
                    displayTitle = "720p AV1 SDR",
                    isDefault = true,
                    isForced = false,
                    isExternal = false,
                    isTextSubtitle = false,
                    deliveryUrl = null,
                    width = 1280,
                    height = 720,
                    videoRange = "SDR",
                    videoRangeType = "SDR",
                ),
            ),
            audioCodec = "aac",
            mediaSources = emptyList(),
        )
        val sdrBadges = extractMediaTechBadges(sdrItem)
        assertEquals("720p", sdrBadges.resolution)
        assertNull(sdrBadges.hdr)
        assertEquals("AV1", sdrBadges.videoCodec)
        assertEquals("AAC", sdrBadges.audioCodec)
        assertNull(sdrBadges.fileSize)
    }

    @Test
    fun `PersonCredit computes clean initials and display subtitles`() {
        val actor = PersonCredit(
            id = "p1",
            name = "Timothee Chalamet",
            role = "Paul Atreides",
            type = "Actor",
            imageUrl = null,
        )
        assertEquals("TC", actor.initials)
        assertEquals("Paul Atreides", actor.displaySubtitle)

        val singleName = PersonCredit(
            id = "p2",
            name = "Zendaya",
            role = "",
            type = "Actor",
            imageUrl = null,
        )
        assertEquals("Z", singleName.initials)
        assertNull(singleName.displaySubtitle)

        val director = PersonCredit(
            id = "p3",
            name = "Christopher Nolan",
            role = null,
            type = "Director",
            imageUrl = null,
        )
        assertEquals("CN", director.initials)
        assertEquals("Director", director.displaySubtitle)

        assertTrue(JellyfinApiClient.DETAIL_ITEM_FIELDS.contains("People"))
        assertTrue(JellyfinApiClient.DETAIL_ITEM_FIELDS.contains("Studios"))
        assertTrue(JellyfinApiClient.DETAIL_ITEM_FIELDS.contains("Taglines"))
        assertTrue(JellyfinApiClient.DETAIL_ITEM_FIELDS.contains("CriticRating"))
        assertTrue(JellyfinApiClient.DETAIL_ITEM_FIELDS.contains("MediaStreams"))
        assertTrue(JellyfinApiClient.DETAIL_ITEM_FIELDS.contains("ChildCount"))
        assertTrue(JellyfinApiClient.DETAIL_ITEM_FIELDS.contains("RecursiveItemCount"))
    }
}
