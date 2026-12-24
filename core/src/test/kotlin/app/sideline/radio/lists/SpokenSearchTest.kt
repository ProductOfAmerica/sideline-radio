package app.sideline.radio.lists

import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.api.Source
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the words of a voice request name. */
class SpokenSearchTest {

    private val sources = listOf(
        Source(sourceUid = "iowa", name = "University of Iowa"),
        Source(sourceUid = "iowa-state", name = "Iowa State University"),
        Source(sourceUid = "northern-iowa", name = "University of Northern Iowa"),
    )

    @Test
    fun `a school called exactly what was said is the only one`() {
        assertEquals(listOf("iowa"), spoken("iowa", starred = setOf("iowa-state")))
        assertEquals(listOf("iowa-state"), spoken("Iowa State"))
    }

    @Test
    fun `part of a name gives the schools that have it, the listener's teams first`() {
        assertEquals(listOf("northern-iowa", "iowa", "iowa-state"), spoken("iow", starred = setOf("northern-iowa")))
    }

    @Test
    fun `a nickname many teams share names no school, and punctuation makes no difference`() {
        val stJohns = Source(sourceUid = "st-johns", name = "St. John's University")
        val wildcats = Source(sourceUid = "kentucky", name = "University of Kentucky")

        assertEquals(null, schoolsSpoken(listOf(stJohns, wildcats), "Wildcats", starred = emptySet()))
        assertEquals(listOf("st-johns"), schoolsSpoken(listOf(stJohns, wildcats), "St Johns", starred = emptySet())?.schools?.map { it.id })
    }

    @Test
    fun `a request that says more than a name takes the longest name it starts with`() {
        assertEquals(listOf("iowa-state"), spoken("Iowa State football"))
        assertEquals(listOf("iowa"), spoken("Iowa basketball"))
    }

    @Test
    fun `a name only the games use gives the school they use it for`() {
        val mississippi = sources + Source(sourceUid = "ole-miss", name = "University of Mississippi", globalSchoolId = 176)

        val spoken = checkNotNull(schoolsSpoken(mississippi, "Ole Miss", starred = emptySet(), calledSo = setOf(176)))

        assertEquals(listOf("ole-miss"), spoken.schools.map { it.id })
        assertEquals(SpokenBy.Name, spoken.by)
    }

    @Test
    fun `words that only start with a school's name are told apart from words that name it`() {
        assertEquals(SpokenBy.Name, by("Iowa"))
        assertEquals(SpokenBy.Part, by("iow"))
        assertEquals(SpokenBy.Start, by("Iowa Breakdown"))
    }

    @Test
    fun `words no school is called name none`() {
        assertEquals(emptyList<String>(), spoken("Iowan"))
        assertEquals(emptyList<String>(), spoken(""))
    }

    @Test
    fun `shows are found by their titles, one titled just so first`() {
        val shows = listOf(show(id = "a", title = "The Hawkeye Hour Extra"), show(id = "b", title = "The Hawkeye Hour"), show(id = "c", title = null))

        assertEquals(listOf("b", "a"), showsSpoken(shows, "the hawkeye hour").map { it.id })
        assertEquals(emptyList<PodcastShow>(), showsSpoken(shows, ""))
    }

    private fun spoken(query: String, starred: Set<String> = emptySet()): List<String> = schoolsSpoken(sources, query, starred)?.schools.orEmpty().map { it.id }

    private fun by(query: String): SpokenBy? = schoolsSpoken(sources, query, starred = emptySet())?.by

    private fun show(id: String, title: String?) = PodcastShow(id = id, title = title, school = null, artworkUrl = null, episodeCount = null, appleLink = null, spotifyLink = null)
}
