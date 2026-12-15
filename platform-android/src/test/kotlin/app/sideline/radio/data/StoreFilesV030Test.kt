package app.sideline.radio.data

import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.sideline.radio.data.api.ContentItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Instant

// As Reminders reads its file of broadcasts.
private val READ = Json { ignoreUnknownKeys = true }

/**
 * The store files release 0.3.0 wrote, in store-v0.3.0 (SOURCE.txt there names the build and how they were made),
 * read by the classes of today. Each test asserts what that capture holds.
 */
class StoreFilesV030Test {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `the stars are read by Favorites`() = runTest {
        val file = copyOf("favorites.preferences_pb")
        val written = file.readBytes()

        val favorites = Favorites(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()), File(folder.root, "same_school.preferences_pb"), MutableStateFlow(null))

        // Gonzaga and Oregon, starred in the capture; the school groups beside them name other schools.
        assertEquals(setOf("oas-1503", "oas-1170"), favorites.teams.first())
        assertEquals(Reset.None, favorites.reset.first())
        assertArrayEquals(written, file.readBytes())
    }

    @Test
    fun `the school groups kept beside the stars are two groups of two entries`() {
        val prefs = read("favorites.preferences_pb")

        assertEquals(setOf("oas-2053 oas-2566", "oas-1513 oas-2245"), prefs[stringSetPreferencesKey("same_school")])
        assertEquals(setOf("oas-1503", "oas-1170"), prefs[stringSetPreferencesKey("teams")])
    }

    // Settings takes a Context, which a JVM test has none of: the file is read as DataStore reads it, by the keys Settings uses.
    @Test
    fun `the settings file holds the one switch the capture turned off`() {
        val prefs = read("settings.preferences_pb")

        assertEquals(false, prefs[booleanPreferencesKey("live_scores")])
        assertEquals(null, prefs[booleanPreferencesKey("tip_off_reminders")])
        assertEquals(1, prefs.asMap().size)
    }

    @Test
    fun `the listening history is read by decodeHistory`() {
        val history = decodeHistory(resource("listening_history.json").readBytes())

        assertEquals(FORMAT, history.format)
        assertEquals(Reset.None, history.reset)
        val entry = history.entries.single()
        assertEquals("washington:allaccess-Archive-3485", entry.id)
        val replay = entry.replay()
        assertEquals(ReplayTeam(name = "Washington", logoUrl = replay.home.logoUrl), replay.home)
        assertEquals("UCLA", replay.away?.name)
        assertEquals("Washington vs. UCLA", replay.title)
        assertEquals("Men's basketball", replay.sport)
        assertEquals(-13434769, replay.color)
        assertEquals(Progress.Unfinished(23175), entry.progress)
        assertEquals(11531153L, entry.lengthMs)
        assertEquals(Instant.parse("2026-12-14T19:30:29.251394Z"), entry.lastPlayed)
    }

    @Test
    fun `the reminders' list holds the broadcasts of the two starred teams, and the DataStore file lists the same ones`() {
        val items: List<ContentItem> = READ.decodeFromString(resource("reminders.json").readText())
        val prefs = read("reminders.preferences_pb")
        val scheduled = prefs[stringSetPreferencesKey("scheduled")]

        assertEquals(12, items.size)
        assertEquals(scheduled, items.mapTo(mutableSetOf()) { it.contentUid })
        assertEquals(setOf("oas-1503", "oas-1170"), items.flatMapTo(mutableSetOf()) { item -> item.sources.map { source -> source.sourceUid } })
        assertTrue(items.all { it.contentUid.startsWith("gonzaga:") || it.contentUid.startsWith("uoregon:") })
    }

    @Test
    fun `the reminders DataStore file records that notifications were asked for`() {
        val prefs = read("reminders.preferences_pb")

        assertTrue(prefs[booleanPreferencesKey("asked_for_notifications")] == true)
        assertFalse(prefs[stringSetPreferencesKey("scheduled")].isNullOrEmpty())
        assertEquals(2, prefs.asMap().size)
    }

    private fun Listened.replay(): ListenedItem.Replay = item as ListenedItem.Replay

    private fun resource(name: String): File = File(checkNotNull(javaClass.getResource("/store-v0.3.0/$name")).toURI())

    private fun copyOf(name: String): File = resource(name).copyTo(File(folder.root, name))

    private fun read(name: String) = runBlocking { resource(name).inputStream().use { PreferencesFileSerializer.readFrom(it) } }
}
