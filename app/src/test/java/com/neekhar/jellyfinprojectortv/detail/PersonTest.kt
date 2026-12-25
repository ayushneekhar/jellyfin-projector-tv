package com.neekhar.jellyfinprojectortv.detail

import com.neekhar.jellyfinprojectortv.data.jellyfin.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PersonTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesProfileAndPortrait() {
        val dto = json.decodeFromString(PersonDto.serializer(), """
            {"Name":"A","Overview":" Biography ","PremiereDate":"1984-04-03T00:00:00Z",
             "ProductionLocations":[" ", " London "],"ImageTags":{"Primary":"abc"}}
        """)
        val url = JellyfinApiClient.buildPersonImageUrl("https://tv", "42", dto.imageTags?.get("Primary"))
        val profile = dto.toDetails(url)
        assertEquals("Biography", profile.biography)
        assertEquals("1984-04-03", profile.birthDate)
        assertEquals("London", profile.birthplace)
        assertTrue(profile.imageUrl.endsWith("&tag=abc"))
    }

    @Test
    fun handlesMissingMetadata() {
        val dto = json.decodeFromString(PersonDto.serializer(),
            """{"Overview":" ","PremiereDate":"0001-01-01T00:00:00Z","ProductionLocations":null}""")
        assertEquals(PersonDetails(null, null, null, "portrait"), dto.toDetails("portrait"))
    }

    @Test
    fun groupsInServerOrderAndOmitsEmptyRails() {
        val response = json.decodeFromString(JfItemsResponse.serializer(), """
            {"Items":[{"Id":"s","Type":"Series"},{"Id":"z","Type":"Movie"},
                      {"Id":"a","Type":"Movie"},{"Id":"z","Type":"Movie"},{"Id":"e","Type":"Episode"}]}
        """)
        val rails = groupFilmography(response.items)
        assertEquals(listOf("Movies", "TV Shows"), rails.keys.toList())
        assertEquals(listOf("z", "a"), rails.getValue("Movies").map { it.id })
        assertEquals("s", rails.getValue("TV Shows").single().id)
        assertEquals(setOf("TV Shows"), groupFilmography(response.items.take(1)).keys)
        assertTrue(groupFilmography(emptyList()).isEmpty())
    }
}
