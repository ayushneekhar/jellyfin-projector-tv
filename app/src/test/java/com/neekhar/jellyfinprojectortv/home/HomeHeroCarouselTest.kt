package com.neekhar.jellyfinprojectortv.home

import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.HomeFeed
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.ui.home.curateHeroSlides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHeroCarouselTest {

    private fun sampleItem(
        id: String,
        name: String = "Title $id",
        type: String = "Movie",
        seriesId: String? = null,
        seriesName: String? = null,
        season: Int? = null,
        episode: Int? = null,
        backdropUrl: String? = "http://jf/Items/$id/Images/Backdrop?maxWidth=1280&quality=88",
        logoUrl: String? = "http://jf/Items/$id/Images/Logo?maxWidth=600&quality=90",
        overview: String? = "Overview for $id",
        year: Int? = 2024,
        rating: Double? = 7.4,
        positionMinutes: Long = 0L,
        runtimeMinutes: Long = 120L,
    ) = MediaItem(
        id = id,
        name = name,
        type = type,
        overview = overview,
        productionYear = year,
        communityRating = rating,
        officialRating = "PG-13",
        runtimeTicks = Formatters.msToTicks(runtimeMinutes * 60_000L),
        playbackPositionTicks = Formatters.msToTicks(positionMinutes * 60_000L),
        played = false,
        seriesId = seriesId,
        seriesName = seriesName,
        seasonId = null,
        seasonName = null,
        parentIndexNumber = season,
        indexNumber = episode,
        posterUrl = "http://jf/Items/$id/Images/Primary?maxWidth=420",
        backdropUrl = backdropUrl,
        thumbUrl = backdropUrl,
        logoUrl = logoUrl,
        mediaSourceId = id,
        container = "mkv",
        videoCodec = "hevc",
        audioCodec = "eac3",
        width = 3840,
        height = 2160,
        genres = listOf("Sci-Fi", "Drama", "Thriller", "Action"),
        streams = emptyList(),
    )

    @Test
    fun `curateHeroSlides selects balanced deduplicated 6-slide mix with wide backdrops and resume metadata`() {
        val feed = HomeFeed(
            continueWatching = listOf(
                sampleItem(
                    id = "ep1",
                    name = "Pilot",
                    type = "Episode",
                    seriesId = "serA",
                    seriesName = "Severance",
                    season = 1,
                    episode = 1,
                    positionMinutes = 25L,
                    runtimeMinutes = 55L,
                ),
                sampleItem(
                    id = "ep2",
                    name = "Half Loop",
                    type = "Episode",
                    seriesId = "serA", // duplicate series — should be deduplicated
                    seriesName = "Severance",
                    season = 1,
                    episode = 2,
                    positionMinutes = 10L,
                    runtimeMinutes = 50L,
                ),
                sampleItem(
                    id = "mov_cw",
                    name = "Blade Runner 2049",
                    positionMinutes = 60L,
                    runtimeMinutes = 160L,
                ),
                sampleItem(
                    id = "mov_cw_3",
                    name = "Interstellar",
                    positionMinutes = 30L,
                    runtimeMinutes = 169L,
                ),
            ),
            nextUp = listOf(
                sampleItem(
                    id = "ep_nu1",
                    name = "Episode 3",
                    type = "Episode",
                    seriesId = "serA", // already represented via Continue Watching
                    seriesName = "Severance",
                    season = 1,
                    episode = 3,
                ),
                sampleItem(
                    id = "ep_nu2",
                    name = "The Signal",
                    type = "Episode",
                    seriesId = "serB",
                    seriesName = "Silo",
                    season = 2,
                    episode = 4,
                ),
            ),
            recentlyAdded = listOf(
                sampleItem(id = "rec_no_backdrop", name = "Poster Only", backdropUrl = "http://jf/Items/p/Images/Primary?maxWidth=960"),
                sampleItem(id = "serA", name = "Severance", type = "Series", rating = 8.9), // already in Continue Watching via ep1
                sampleItem(id = "rec1", name = "Dune: Part Two", rating = 8.6),
                sampleItem(id = "rec2", name = "Oppenheimer", rating = 8.3),
                sampleItem(id = "rec3", name = "Arrival", rating = 7.9),
                sampleItem(id = "rec4", name = "The Bear", type = "Series", rating = 8.5),
            ),
        )

        val slides = curateHeroSlides(feed, maxSlides = 6)

        assertEquals(6, slides.size)
        // First 2 from Continue Watching (deduplicated by series), next 1 from Next Up, then 3 from Recently Added with true backdrops
        assertEquals(
            listOf("ep1", "mov_cw", "ep_nu2", "rec1", "rec2", "rec3"),
            slides.map { it.id },
        )

        // Episode slide formats series title, episode code subtitle, and resume progress cleanly
        val epSlide = slides[0]
        assertEquals("Continue Watching", epSlide.badgeLabel)
        assertEquals("Severance", epSlide.title)
        assertEquals("S1 · E1 · Pilot", epSlide.subtitle)
        assertEquals(25 * 60_000L, epSlide.resumePositionMs)
        assertEquals(30L, epSlide.remainingMinutes)
        assertTrue(epSlide.resumeFraction > 0.44f && epSlide.resumeFraction < 0.46f)
        assertEquals(3, epSlide.genres.size)

        // High-rated recent additions get "Featured" badge
        assertEquals("Featured", slides[3].badgeLabel)
    }

    @Test
    fun `curateHeroSlides falls back gracefully when library has few items or no wide backdrops`() {
        assertTrue(curateHeroSlides(HomeFeed()).isEmpty())

        val fallbackFeed = HomeFeed(
            recentlyAdded = listOf(
                sampleItem(id = "only1", backdropUrl = "http://jf/Items/only1/Images/Primary?maxWidth=960"),
                sampleItem(id = "noArt", backdropUrl = null),
            ),
        )
        val slides = curateHeroSlides(fallbackFeed, maxSlides = 6)
        assertEquals(1, slides.size)
        assertEquals("only1", slides[0].id)
    }
}
