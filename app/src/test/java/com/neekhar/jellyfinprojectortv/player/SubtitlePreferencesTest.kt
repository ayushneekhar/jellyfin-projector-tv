package com.neekhar.jellyfinprojectortv.player

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.neekhar.jellyfinprojectortv.core.storage.AudioBoostMode
import com.neekhar.jellyfinprojectortv.core.storage.PlayerPreferences
import com.neekhar.jellyfinprojectortv.core.storage.SessionStore
import com.neekhar.jellyfinprojectortv.core.storage.SubtitleBgStyle
import com.neekhar.jellyfinprojectortv.core.storage.SubtitlePreferenceMode
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaSourceInfo
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaStreamInfo
import com.neekhar.jellyfinprojectortv.ui.player.PlayerSubtitleTrack
import com.neekhar.jellyfinprojectortv.ui.player.computeCompensatedSubtitleTextSizeFraction
import com.neekhar.jellyfinprojectortv.ui.player.computeEffectiveSubtitleBottomPaddingPx
import com.neekhar.jellyfinprojectortv.ui.player.computeSubtitleBottomPaddingPx
import com.neekhar.jellyfinprojectortv.ui.player.detectNewlyAddedSubtitleTrack
import com.neekhar.jellyfinprojectortv.ui.player.normalizeSubtitleLanguage
import com.neekhar.jellyfinprojectortv.ui.player.preferredRemoteSubSearchLang
import com.neekhar.jellyfinprojectortv.ui.player.resolveDownloadedSubtitleTrack
import com.neekhar.jellyfinprojectortv.ui.player.resolveInitialSubtitleTrackId
import com.neekhar.jellyfinprojectortv.ui.player.subtitleLanguagesMatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SubtitlePreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun track(
        index: Int,
        lang: String,
        label: String = lang,
        isDefault: Boolean = false,
        isForced: Boolean = false,
        isExternal: Boolean = false,
        isText: Boolean = true,
    ) = PlayerSubtitleTrack(
        id = "sub:$index",
        streamIndex = index,
        label = label,
        language = lang,
        codec = if (isText) "subrip" else "pgssub",
        deliveryUri = if (isText) "http://jf/sub/$index.vtt" else "",
        isExternal = isExternal,
        isDefault = isDefault,
        isForced = isForced,
        isTextSubtitle = isText,
        isBitmapSubtitle = !isText,
    )

    @Test
    fun `SessionStore persists all subtitle and player preferences atomically without clobbering`() = runBlocking {
        val dsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val prefsFile = File(tempFolder.newFolder(), "jptv_prefs.preferences_pb")
            val store = SessionStore(
                PreferenceDataStoreFactory.create(
                    scope = dsScope,
                    produceFile = { prefsFile },
                ),
            )

            // Fresh store returns clean defaults
            assertEquals(PlayerPreferences(), store.loadPlayerPrefs())

            // Save initial subtitle styling & track preference
            val saved = store.savePlayerPrefs(
                PlayerPreferences(
                    subtitleSizeScale = 1.5f,
                    subtitleBgStyle = SubtitleBgStyle.OUTLINE,
                    subtitleBottomMarginPct = 16,
                    subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                    preferredSubtitleLanguage = "  ENG  ",
                    preferredSubtitleForced = false,
                    audioBoostMode = AudioBoostMode.DIALOGUE,
                    audioDelayMs = -75L,
                ),
            )
            assertEquals("eng", saved.preferredSubtitleLanguage)
            assertEquals(saved, store.cachedPlayerPrefs)
            assertEquals(saved, store.loadPlayerPrefs())

            // Atomic partial update keeps all other persisted fields intact
            val afterMarginChange = store.updatePlayerPrefs { it.copy(subtitleBottomMarginPct = 12) }
            assertEquals(1.5f, afterMarginChange.subtitleSizeScale, 0.001f)
            assertEquals(SubtitleBgStyle.OUTLINE, afterMarginChange.subtitleBgStyle)
            assertEquals(12, afterMarginChange.subtitleBottomMarginPct)
            assertEquals(SubtitlePreferenceMode.ON, afterMarginChange.subtitlePreferenceMode)
            assertEquals("eng", afterMarginChange.preferredSubtitleLanguage)
            assertEquals(AudioBoostMode.DIALOGUE, afterMarginChange.audioBoostMode)
            assertEquals(-75L, afterMarginChange.audioDelayMs)

            // Turning subtitles OFF keeps preferredSubtitleLanguage & visual style intact
            val afterOff = store.updatePlayerPrefs { it.copy(subtitlePreferenceMode = SubtitlePreferenceMode.OFF) }
            assertEquals(SubtitlePreferenceMode.OFF, afterOff.subtitlePreferenceMode)
            assertEquals("eng", afterOff.preferredSubtitleLanguage)
            assertEquals(1.5f, afterOff.subtitleSizeScale, 0.001f)
            assertEquals(SubtitleBgStyle.OUTLINE, afterOff.subtitleBgStyle)

            // Signing out (clearAuth) must never reset subtitle settings
            store.saveSession(
                serverUrl = "http://192.168.0.7:8096",
                accessToken = "tok",
                userId = "u1",
                username = "alice",
                serverName = "Home",
            )
            store.clearAuth()
            assertEquals(afterOff, store.loadPlayerPrefs())

            // Out-of-range values are clamped cleanly
            val clamped = store.savePlayerPrefs(
                PlayerPreferences(
                    subtitleSizeScale = 9.0f,
                    subtitleBottomMarginPct = 99,
                    audioDelayMs = -2_000L,
                ),
            )
            assertEquals(1.6f, clamped.subtitleSizeScale, 0.001f)
            assertEquals(24, clamped.subtitleBottomMarginPct)
            assertEquals(-500L, clamped.audioDelayMs)
        } finally {
            dsScope.cancel()
        }
    }

    @Test
    fun `readPlayerPreferences and writePlayerPreferences round-trip and upgrade legacy keys cleanly`() {
        val original = PlayerPreferences(
            subtitleSizeScale = 1.25f,
            subtitleBgStyle = SubtitleBgStyle.SOLID,
            subtitleBottomMarginPct = 12,
            subtitlePreferenceMode = SubtitlePreferenceMode.ON,
            preferredSubtitleLanguage = "jpn",
            preferredSubtitleForced = true,
            audioBoostMode = AudioBoostMode.NIGHT,
            audioDelayMs = 50L,
        )
        val rawStore = mutablePreferencesOf()
        SessionStore.writePlayerPreferences(rawStore, original)
        val restored = SessionStore.readPlayerPreferences(rawStore)
        assertEquals(original, restored)

        // Legacy DataStore from v1.2.4 (style keys only, no track pref keys yet)
        val legacy = mutablePreferencesOf(
            floatPreferencesKey("player_sub_size_scale") to 1.25f,
            stringPreferencesKey("player_sub_bg_style") to "NONE",
            intPreferencesKey("player_sub_margin_pct") to 4,
        )
        val upgraded = SessionStore.readPlayerPreferences(legacy)
        assertEquals(1.25f, upgraded.subtitleSizeScale, 0.001f)
        assertEquals(SubtitleBgStyle.NONE, upgraded.subtitleBgStyle)
        assertEquals(4, upgraded.subtitleBottomMarginPct)
        assertEquals(SubtitlePreferenceMode.DEFAULT, upgraded.subtitlePreferenceMode)
        assertEquals("", upgraded.preferredSubtitleLanguage)
        assertFalse(upgraded.preferredSubtitleForced)
    }

    @Test
    fun `subtitle language normalization matches ISO-639-1, ISO-639-2 B-T, and BCP-47 variants`() {
        assertEquals("eng", normalizeSubtitleLanguage("en"))
        assertEquals("eng", normalizeSubtitleLanguage("en-US"))
        assertEquals("eng", normalizeSubtitleLanguage("ENG"))
        assertEquals("fre", normalizeSubtitleLanguage("fra"))
        assertEquals("fre", normalizeSubtitleLanguage("fr-CA"))
        assertEquals("deu", normalizeSubtitleLanguage("ger"))
        assertEquals("hin", normalizeSubtitleLanguage("hi"))
        assertEquals("", normalizeSubtitleLanguage("und"))
        assertEquals("", normalizeSubtitleLanguage("   "))

        assertTrue(subtitleLanguagesMatch("en-GB", "eng"))
        assertTrue(subtitleLanguagesMatch("fra", "fre"))
        assertTrue(subtitleLanguagesMatch("de", "ger"))
        assertFalse(subtitleLanguagesMatch("eng", "spa"))
        assertFalse(subtitleLanguagesMatch("und", "und"))

        assertEquals("eng", preferredRemoteSubSearchLang("en-US"))
        assertEquals("hin", preferredRemoteSubSearchLang("hi"))
        assertEquals("fre", preferredRemoteSubSearchLang("fra"))
        assertEquals("eng", preferredRemoteSubSearchLang("", fallback = "eng"))
        assertEquals("jpn", preferredRemoteSubSearchLang("unknown", fallback = "jpn"))
    }

    @Test
    fun `resolveInitialSubtitleTrackId remembers ON language preference, OFF preference, and remote overrides`() {
        val tracks = listOf(
            track(index = 2, lang = "spa", label = "Spanish", isDefault = true),
            track(index = 3, lang = "eng", label = "English (Forced)", isForced = true),
            track(index = 4, lang = "en-US", label = "English · PGS", isText = false),
            track(index = 5, lang = "en", label = "English", isText = true),
        )

        // DEFAULT mode follows Jellyfin's isDefault stream
        assertEquals(
            "sub:2",
            resolveInitialSubtitleTrackId(tracks, PlayerPreferences(subtitlePreferenceMode = SubtitlePreferenceMode.DEFAULT)),
        )

        // OFF mode stays OFF even when Jellyfin flags a default subtitle
        assertNull(
            resolveInitialSubtitleTrackId(tracks, PlayerPreferences(subtitlePreferenceMode = SubtitlePreferenceMode.OFF)),
        )

        // ON mode with English (non-forced) picks full text English over Forced, PGS, and Spanish default
        assertEquals(
            "sub:5",
            resolveInitialSubtitleTrackId(
                tracks,
                PlayerPreferences(
                    subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                    preferredSubtitleLanguage = "eng",
                    preferredSubtitleForced = false,
                ),
            ),
        )

        // ON mode with English (forced preferred) picks English Forced
        assertEquals(
            "sub:3",
            resolveInitialSubtitleTrackId(
                tracks,
                PlayerPreferences(
                    subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                    preferredSubtitleLanguage = "eng",
                    preferredSubtitleForced = true,
                ),
            ),
        )

        // Explicit remote stream override beats both ON and OFF preferences
        assertEquals(
            "sub:4",
            resolveInitialSubtitleTrackId(
                tracks,
                PlayerPreferences(subtitlePreferenceMode = SubtitlePreferenceMode.OFF),
                preferredSubtitleStreamIndex = 4,
            ),
        )
        assertNull(
            resolveInitialSubtitleTrackId(
                tracks,
                PlayerPreferences(
                    subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                    preferredSubtitleLanguage = "eng",
                ),
                preferredSubtitleStreamIndex = -1,
            ),
        )

        // Untagged external SRT is chosen as fallback when user wants English and no tagged English track exists
        val externalOnly = listOf(
            track(index = 6, lang = "und", label = "External SRT", isExternal = true),
        )
        assertEquals(
            "sub:6",
            resolveInitialSubtitleTrackId(
                externalOnly,
                PlayerPreferences(
                    subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                    preferredSubtitleLanguage = "eng",
                ),
            ),
        )

        // Unrelated non-default foreign tracks are NOT forced when preferred language isn't present
        val foreignOnly = listOf(
            track(index = 7, lang = "ger", label = "German", isDefault = false),
            track(index = 8, lang = "fre", label = "French", isDefault = false),
        )
        assertNull(
            resolveInitialSubtitleTrackId(
                foreignOnly,
                PlayerPreferences(
                    subtitlePreferenceMode = SubtitlePreferenceMode.ON,
                    preferredSubtitleLanguage = "eng",
                ),
            ),
        )
    }

    @Test
    fun `computeSubtitleBottomPaddingPx scales linearly with container height and clamps safely`() {
        assertEquals(0, computeSubtitleBottomPaddingPx(containerHeightPx = 0, subtitleBottomMarginPct = 8))
        assertEquals(0, computeSubtitleBottomPaddingPx(containerHeightPx = -100, subtitleBottomMarginPct = 8))
        assertEquals(22, computeSubtitleBottomPaddingPx(containerHeightPx = 1080, subtitleBottomMarginPct = 2))
        assertEquals(86, computeSubtitleBottomPaddingPx(containerHeightPx = 1080, subtitleBottomMarginPct = 8))
        assertEquals(259, computeSubtitleBottomPaddingPx(containerHeightPx = 1080, subtitleBottomMarginPct = 24))
        assertEquals(0, computeSubtitleBottomPaddingPx(containerHeightPx = 1080, subtitleBottomMarginPct = -5))
        assertEquals(432, computeSubtitleBottomPaddingPx(containerHeightPx = 1080, subtitleBottomMarginPct = 90))
    }

    @Test
    fun `computeCompensatedSubtitleTextSizeFraction keeps rendered font size constant across bottom margins`() {
        val height = 1080
        val scale = 1.25f
        val expectedPx = height * 0.054f * scale

        for (pct in listOf(2, 4, 8, 12, 16, 20, 24)) {
            val bottomPx = computeSubtitleBottomPaddingPx(height, pct)
            val fraction = computeCompensatedSubtitleTextSizeFraction(scale, height, bottomPx)
            val renderedPx = fraction * (height - bottomPx)
            assertEquals(expectedPx, renderedPx, 0.25f)
        }

        // Before layout (height == 0), falls back to uncompensated base fraction
        assertEquals(
            0.054f * scale,
            computeCompensatedSubtitleTextSizeFraction(scale, containerHeightPx = 0, bottomPaddingPx = 0),
            0.0001f,
        )
    }

    @Test
    fun `computeEffectiveSubtitleBottomPaddingPx reacts cleanly to HUD open, closed, animation, fallback, and clamping`() {
        val height = 1080

        // Unmeasured container returns 0
        assertEquals(
            0,
            computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = 0,
                subtitleBottomMarginPct = 8,
                hudLiftProgress = 1f,
                hudClearancePx = 240,
            ),
        )

        // HUD closed (or SubtitleStyleDrawer open): uses user's exact bottom margin
        assertEquals(
            86,
            computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = height,
                subtitleBottomMarginPct = 8,
                hudLiftProgress = 0f,
                hudClearancePx = 240,
            ),
        )

        // HUD open with measured clearance > user margin: lifts above seek bar
        assertEquals(
            240,
            computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = height,
                subtitleBottomMarginPct = 8,
                hudLiftProgress = 1f,
                hudClearancePx = 240,
            ),
        )

        // Mid-animation (50%): interpolates smoothly between 86 and 240 -> 86 + round(154 * 0.5) = 163
        assertEquals(
            163,
            computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = height,
                subtitleBottomMarginPct = 8,
                hudLiftProgress = 0.5f,
                hudClearancePx = 240,
            ),
        )

        // User margin already above HUD clearance (24% = 259px > 220px): stays at user margin
        assertEquals(
            259,
            computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = height,
                subtitleBottomMarginPct = 24,
                hudLiftProgress = 1f,
                hudClearancePx = 220,
            ),
        )

        // HUD open before first measurement (hudClearancePx == 0): uses 22% fallback (238px on 1080p)
        assertEquals(
            238,
            computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = height,
                subtitleBottomMarginPct = 8,
                hudLiftProgress = 1f,
                hudClearancePx = 0,
            ),
        )

        // Excessive HUD clearance is clamped to 45% (486px on 1080p) so subtitles never get squished off-screen
        assertEquals(
            486,
            computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = height,
                subtitleBottomMarginPct = 8,
                hudLiftProgress = 1f,
                hudClearancePx = 900,
            ),
        )
    }

    @Test
    fun `subtitle font size stays constant as HUD slides open and closed`() {
        val height = 1080
        val scale = 1.25f
        val expectedPx = height * 0.054f * scale

        for (progress in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val effectiveBottomPx = computeEffectiveSubtitleBottomPaddingPx(
                containerHeightPx = height,
                subtitleBottomMarginPct = 8,
                hudLiftProgress = progress,
                hudClearancePx = 240,
            )
            val fraction = computeCompensatedSubtitleTextSizeFraction(
                subtitleSizeScale = scale,
                containerHeightPx = height,
                bottomPaddingPx = effectiveBottomPx,
            )
            val renderedPx = fraction * (height - effectiveBottomPx)
            assertEquals(expectedPx, renderedPx, 0.25f)
        }
    }

    @Test
    fun `detectNewlyAddedSubtitleTrack identifies freshly indexed PlaybackInfo subtitle stream`() {
        val before = listOf(
            track(index = 2, lang = "eng", label = "English (Embedded)", isExternal = false),
            track(index = 3, lang = "spa", label = "Spanish (Embedded)", isExternal = false),
        )

        // Poll attempt before Jellyfin finishes indexing returns null so polling continues
        assertNull(
            detectNewlyAddedSubtitleTrack(
                previousTracks = before,
                updatedTracks = before,
                preferredLanguage = "eng",
            ),
        )

        // Once PlaybackInfo returns the new external subtitle stream (index 4), it is detected immediately
        val after = before + track(
            index = 4,
            lang = "eng",
            label = "English - External - SRT",
            isExternal = true,
        )
        val detected = detectNewlyAddedSubtitleTrack(
            previousTracks = before,
            updatedTracks = after,
            preferredLanguage = "eng",
        )
        assertEquals("sub:4", detected?.id)
        assertEquals(4, detected?.streamIndex)

        // When multiple new tracks appear, prefers external text subtitle matching requested language
        val multipleAdded = before + listOf(
            track(index = 4, lang = "fre", label = "French - External", isExternal = true),
            track(index = 5, lang = "en", label = "English - External", isExternal = true),
        )
        val preferred = detectNewlyAddedSubtitleTrack(
            previousTracks = before,
            updatedTracks = multipleAdded,
            preferredLanguage = "eng",
        )
        assertEquals("sub:5", preferred?.id)
    }

    @Test
    fun `detectNewlyAddedSubtitleTrack detects replaced sidecar and resolveDownloadedSubtitleTrack falls back cleanly`() {
        val before = listOf(
            track(index = 2, lang = "eng", label = "English (Embedded)", isExternal = false),
            track(index = 3, lang = "fre", label = "French - External", isExternal = true),
        )

        // Same stream index 3 replaced with a new English external subtitle
        val replaced = listOf(
            track(index = 2, lang = "eng", label = "English (Embedded)", isExternal = false),
            track(index = 3, lang = "eng", label = "English - External - SRT", isExternal = true),
        )
        val detectedReplacement = detectNewlyAddedSubtitleTrack(
            previousTracks = before,
            updatedTracks = replaced,
            preferredLanguage = "eng",
        )
        assertEquals("sub:3", detectedReplacement?.id)

        // If Jellyfin overwrote the exact same external file with identical metadata, fallback still picks it
        val identicalExternal = listOf(
            track(index = 2, lang = "eng", label = "English (Embedded)", isExternal = false),
            track(index = 3, lang = "eng", label = "English - External - SRT", isExternal = true),
        )
        assertNull(detectNewlyAddedSubtitleTrack(identicalExternal, identicalExternal, "eng"))
        val resolved = resolveDownloadedSubtitleTrack(
            previousTracks = identicalExternal,
            updatedTracks = identicalExternal,
            preferredLanguage = "eng",
        )
        assertEquals("sub:3", resolved?.id)
    }

    @Test
    fun `MediaItem withRefreshedMediaSources merges live PlaybackInfo subtitle streams without losing metadata`() {
        val original = MediaItem(
            id = "m1",
            name = "Dune",
            type = "Movie",
            overview = "A mythic journey",
            productionYear = 2021,
            communityRating = 8.0,
            officialRating = "PG-13",
            runtimeTicks = 90_000_000_000L,
            playbackPositionTicks = 10_000_000_000L,
            played = false,
            seriesId = null,
            seriesName = null,
            seasonId = null,
            seasonName = null,
            parentIndexNumber = null,
            indexNumber = null,
            posterUrl = "http://jf/poster",
            backdropUrl = "http://jf/backdrop",
            thumbUrl = "http://jf/thumb",
            logoUrl = "http://jf/logo",
            mediaSourceId = "ms1",
            container = "mkv",
            videoCodec = "hevc",
            audioCodec = "truehd",
            width = 3840,
            height = 2160,
            genres = listOf("Sci-Fi"),
            streams = listOf(
                MediaStreamInfo(
                    index = 2,
                    type = "Subtitle",
                    codec = "subrip",
                    language = "spa",
                    displayTitle = "Spanish",
                    isDefault = false,
                    isForced = false,
                    isExternal = false,
                    isTextSubtitle = true,
                    deliveryUrl = null,
                ),
            ),
        )

        val freshSources = listOf(
            MediaSourceInfo(
                id = "ms1",
                name = "4K Remux",
                container = "mkv",
                sizeBytes = 25_000_000_000L,
                runtimeTicks = 90_000_000_000L,
                bitrate = 25_000_000L,
                videoCodec = "hevc",
                audioCodec = "truehd",
                width = 3840,
                height = 2160,
                streams = listOf(
                    MediaStreamInfo(
                        index = 2,
                        type = "Subtitle",
                        codec = "subrip",
                        language = "spa",
                        displayTitle = "Spanish",
                        isDefault = false,
                        isForced = false,
                        isExternal = false,
                        isTextSubtitle = true,
                        deliveryUrl = null,
                    ),
                    MediaStreamInfo(
                        index = 3,
                        type = "Subtitle",
                        codec = "srt",
                        language = "eng",
                        displayTitle = "English - External",
                        isDefault = false,
                        isForced = false,
                        isExternal = true,
                        isTextSubtitle = true,
                        deliveryUrl = "/Videos/m1/ms1/Subtitles/3/0/Stream.srt",
                    ),
                ),
            ),
        )

        val merged = original.withRefreshedMediaSources(freshSources, preferredSourceId = "ms1")
        assertEquals(2, merged.subtitleStreams.size)
        assertEquals(3, merged.subtitleStreams.last().index)
        assertTrue(merged.subtitleStreams.last().isExternal)
        assertEquals("http://jf/logo", merged.logoUrl)
        assertEquals("A mythic journey", merged.overview)
    }
}
