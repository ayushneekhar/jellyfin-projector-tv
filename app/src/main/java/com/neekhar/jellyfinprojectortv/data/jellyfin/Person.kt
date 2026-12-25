package com.neekhar.jellyfinprojectortv.data.jellyfin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class PersonDto(
    @SerialName("Overview") val overview: String? = null,
    @SerialName("PremiereDate") val premiereDate: String? = null,
    @SerialName("ProductionLocations") val locations: List<String>? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String>? = null,
) {
    fun toDetails(imageUrl: String) = PersonDetails(
        biography = overview?.trim()?.takeIf { it.isNotEmpty() },
        birthDate = premiereDate?.substringBefore('T')?.takeIf {
            it.matches(Regex("""\d{4}-\d{2}-\d{2}""")) && it > "0001-01-01"
        },
        birthplace = locations?.firstOrNull { it.isNotBlank() }?.trim(),
        imageUrl = imageUrl,
    )
}

data class PersonDetails(
    val biography: String?,
    val birthDate: String?,
    val birthplace: String?,
    val imageUrl: String,
)

data class FilmographyRail(val title: String, val items: List<MediaItem>)

internal fun groupFilmography(items: List<JfBaseItemDto>): Map<String, List<JfBaseItemDto>> {
    val titles = items.filter { it.id.isNotBlank() }.distinctBy { it.id }
    return mapOf(
        "Movies" to titles.filter { it.type.equals("Movie", ignoreCase = true) },
        "TV Shows" to titles.filter { it.type.equals("Series", ignoreCase = true) },
    ).filterValues { it.isNotEmpty() }
}
