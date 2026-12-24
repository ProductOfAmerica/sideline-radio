package app.sideline.radio.data

import app.sideline.radio.data.api.Source
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a fan types for a school in Search. Names and websites as the API gave them on 2026-12-24. */
class SchoolNamesTest {

    private val schools = mapOf(
        "University of Mississippi" to "https://olemisssports.com",
        "University of Connecticut" to "https://uconnhuskies.com",
        "University of North Carolina" to "https://goheels.com",
        "Texas Christian University" to "https://gofrogs.com",
        "University of Texas at El Paso" to "https://utepminers.com",
        "Oklahoma State" to "https://okstate.com",
        "Ohio State University" to "https://ohiostatebuckeyes.com",
        "St. John's University" to "https://redstormsports.com",
        "Texas A&M University" to "https://12thman.com",
        "University Of Missouri Streaming" to "https://mizzou.sidearmstreaming.com",
        "Gardner-Webb University" to null,
    ).map { (name, homePage) -> Source(sourceUid = name, name = name, homePage = homePage) }

    @Test
    fun `a school is found by its name, whatever the case and the punctuation`() {
        assertEquals(listOf("Mississippi"), found("mississ"))
        assertEquals(listOf("St. John's"), found("St Johns"))
        assertEquals(listOf("Texas A&M"), found("texas am"))
        assertEquals(listOf("Gardner-Webb"), found("Gardner Webb"))
    }

    @Test
    fun `it is found by its initials, all of them`() {
        assertEquals(listOf("Texas Christian"), found("TCU"))
        assertEquals(listOf("Oklahoma State", "Ohio State"), found("OSU"))
        assertEquals(emptyList<String>(), found("tc"))
    }

    @Test
    fun `it is found by its website's name, and not by what every website's name has`() {
        assertEquals(listOf("Mississippi"), found("Ole Miss"))
        assertEquals(listOf("Connecticut"), found("UConn"))
        assertEquals(listOf("Missouri"), found("Mizzou"))
        assertEquals(emptyList<String>(), found("go"))
        assertEquals(emptyList<String>(), found("sports"))
    }

    @Test
    fun `it is found by its teams' nickname`() {
        assertEquals(listOf("North Carolina"), found("Tar Heels"))
        assertEquals(listOf("Texas Christian"), found("horned frogs"))
        assertEquals(listOf("Oklahoma State"), found("Cowboys"))
    }

    @Test
    fun `nothing but punctuation finds none`() {
        assertEquals(emptyList<String>(), found("&"))
    }

    private fun found(query: String): List<String> = schools.filter { it.goesBy(query) }.map { shortTeamName(it.name) }
}
