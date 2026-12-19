package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** Which school's star stands beside a team's name: [schoolOf]. */
class SchoolOfTest {

    // Saved 2026-12-05: Oklahoma's call of its game against Michigan, with Oklahoma's Spanish call and Michigan's call linked.
    private val oklahoma = items("content-live-linked.json")[3].rowAt(Instant.parse("2026-12-05T18:40:00Z"))
    private val michigan = checkNotNull(oklahoma.away)

    @Test
    fun `each team's school is its own broadcast's or a crew's`() {
        assertEquals("Oklahoma", oklahoma.schoolOf(oklahoma.home)?.name)
        assertEquals("Michigan", oklahoma.schoolOf(michigan)?.name)
        // With no crew of Michigan's linked, nothing names Michigan's school.
        assertNull(oklahoma.copy(crews = emptyList()).schoolOf(michigan))
    }

    @Test
    fun `a school is found by its id when the names differ, and by its name when there is no id`() {
        assertEquals("Michigan", oklahoma.schoolOf(michigan.copy(name = "Michigan Wolverines"))?.name)
        assertEquals("Michigan", oklahoma.schoolOf(michigan.copy(schoolId = null))?.name)
        assertNull(oklahoma.schoolOf(michigan.copy(name = "Michigan Wolverines", schoolId = null)))
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
