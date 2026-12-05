package com.neekhar.jellyfinprojectortv.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.neekhar.jellyfinprojectortv.core.ui.Formatters
import com.neekhar.jellyfinprojectortv.data.jellyfin.HomeFeed
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.JfResult
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HeroSlide(
    val id: String,
    val item: MediaItem,
    val badgeLabel: String,
    val backdropUrl: String,
    val logoUrl: String?,
    val title: String,
    val subtitle: String?,
    val overview: String?,
    val productionYear: Int?,
    val runtimeTicks: Long?,
    val officialRating: String?,
    val communityRating: Double?,
    val genres: List<String>,
    val resumeFraction: Float,
    val resumePositionMs: Long,
    val remainingMinutes: Long?,
)

internal const val DEFAULT_HERO_SLIDE_COUNT = 6

/**
 * Curates 5–7 featured Hero Carousel slides from the user's Jellyfin home feed.
 *
 * Strategy:
 * - Deduplicates by content identity (episodes of the same series count once).
 * - Strongly prefers items with true widescreen backdrop artwork (`/Images/Backdrop`).
 * - Balances Continue Watching (up to 2), Next Up (up to 1), and Recently Added / Featured
 *   Movies & Shows before backfilling any remaining slots.
 */
internal fun curateHeroSlides(
    feed: HomeFeed,
    maxSlides: Int = DEFAULT_HERO_SLIDE_COUNT,
): List<HeroSlide> {
    val limit = maxSlides.coerceIn(1, 7)
    val result = ArrayList<HeroSlide>(limit)
    val seenKeys = LinkedHashSet<String>()

    fun identityKey(item: MediaItem): String = when {
        item.isEpisode && !item.seriesId.isNullOrBlank() -> "series:${item.seriesId.trim().lowercase()}"
        item.isSeries -> "series:${item.id.trim().lowercase()}"
        else -> "item:${item.id.trim().lowercase()}"
    }

    fun hasWideBackdrop(item: MediaItem): Boolean =
        item.backdropUrl?.contains("/Images/Backdrop", ignoreCase = true) == true

    fun buildSlide(item: MediaItem, badgeLabel: String): HeroSlide? {
        val art = item.backdropUrl?.takeIf { it.isNotBlank() }
            ?: item.thumbUrl?.takeIf { it.isNotBlank() }
            ?: return null
        val resumeMs = if (item.played) 0L else Formatters.ticksToMs(item.playbackPositionTicks)
        val durMs = Formatters.ticksToMs(item.runtimeTicks)
        val resumeFrac = if (item.played) 0f else Formatters.playedFraction(item.playbackPositionTicks, item.runtimeTicks)
        val remMin = if (resumeMs > 0L && durMs > resumeMs) {
            ((durMs - resumeMs) / 60_000L).coerceAtLeast(1L)
        } else {
            null
        }
        val title = if (item.isEpisode && !item.seriesName.isNullOrBlank()) {
            item.seriesName
        } else {
            item.name
        }
        val subtitle = if (item.isEpisode) {
            val code = Formatters.formatEpisodeCode(item.parentIndexNumber, item.indexNumber)
            listOf(code, item.name).filter { it.isNotBlank() }.joinToString(" · ").takeIf { it.isNotEmpty() }
        } else {
            item.tagline
        }
        return HeroSlide(
            id = item.id,
            item = item,
            badgeLabel = badgeLabel,
            backdropUrl = art,
            logoUrl = item.logoUrl,
            title = title,
            subtitle = subtitle,
            overview = item.overview,
            productionYear = item.productionYear,
            runtimeTicks = item.runtimeTicks,
            officialRating = item.officialRating,
            communityRating = item.communityRating,
            genres = item.genres.take(3),
            resumeFraction = resumeFrac,
            resumePositionMs = resumeMs,
            remainingMinutes = remMin,
        )
    }

    fun tryAdd(item: MediaItem, badgeLabel: String): Boolean {
        if (result.size >= limit) return false
        val key = identityKey(item)
        if (key in seenKeys) return false
        val slide = buildSlide(item, badgeLabel) ?: return false
        seenKeys.add(key)
        result.add(slide)
        return true
    }

    fun addFromPool(
        items: List<MediaItem>,
        badgeProvider: (MediaItem) -> String,
        cap: Int,
        requireWideBackdrop: Boolean,
    ) {
        var added = 0
        for (item in items) {
            if (result.size >= limit || added >= cap) break
            if (requireWideBackdrop && !hasWideBackdrop(item)) continue
            if (tryAdd(item, badgeProvider(item))) {
                added++
            }
        }
    }

    val recentOrdered = feed.recentlyAdded.sortedByDescending { item ->
        var score = 0
        if (hasWideBackdrop(item)) score += 4
        if (!item.logoUrl.isNullOrBlank()) score += 2
        if (!item.overview.isNullOrBlank()) score += 1
        score
    }
    val recentBadge: (MediaItem) -> String = { item ->
        if ((item.communityRating ?: 0.0) >= 7.8) "Featured" else "Recently Added"
    }

    // Pass 1: curated mix strictly requiring true widescreen backdrop art
    addFromPool(feed.continueWatching, { "Continue Watching" }, cap = 2, requireWideBackdrop = true)
    addFromPool(feed.nextUp, { "Next Up" }, cap = 1, requireWideBackdrop = true)
    addFromPool(recentOrdered, recentBadge, cap = limit, requireWideBackdrop = true)
    addFromPool(feed.continueWatching, { "Continue Watching" }, cap = limit, requireWideBackdrop = true)
    addFromPool(feed.nextUp, { "Next Up" }, cap = limit, requireWideBackdrop = true)

    // Pass 2: if library has limited backdrop art, backfill with any backdrop/thumb items
    if (result.size < limit) {
        addFromPool(feed.continueWatching, { "Continue Watching" }, cap = limit, requireWideBackdrop = false)
        addFromPool(recentOrdered, recentBadge, cap = limit, requireWideBackdrop = false)
        addFromPool(feed.nextUp, { "Next Up" }, cap = limit, requireWideBackdrop = false)
    }

    return result
}

data class HomeUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val feed: HomeFeed = HomeFeed(),
    val heroSlides: List<HeroSlide> = emptyList(),
)

class HomeViewModel(
    private val jellyfinApi: JellyfinApiClient,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            when (val res = jellyfinApi.getHomeFeed()) {
                is JfResult.Ok -> {
                    val slides = curateHeroSlides(res.data)
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = null,
                            feed = res.data,
                            heroSlides = slides,
                        )
                    }
                }
                is JfResult.Err -> {
                    _uiState.update {
                        it.copy(
                            loading = false,
                            error = res.message,
                        )
                    }
                }
            }
        }
    }
}
