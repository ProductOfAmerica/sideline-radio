package app.sideline.radio.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.sideline.radio.data.api.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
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

private const val SC_OLD = "oas-1513"
private const val SC = "oas-2245"
private const val TENNESSEE = "oas-1320"

private val SAME_SCHOOL = stringSetPreferencesKey("same_school")

private val JSON = Json { ignoreUnknownKeys = true }

/**
 * The stored teams of the build before schools listed twice became one, read and written as they are now,
 * and the copy of which entries are one school kept beside them.
 */
class FavoritesTest {

    @get:Rule
    val folder = TemporaryFolder()

    // As in SameSchoolTest: Tennessee, South Carolina's two entries and four others, from the list of 2026-12-05.
    private val sources: List<Source> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/sources-same-school.json")).readText())

    @Test
    fun `a file the build before wrote reads as it was, and stars the whole school once a school list is at hand`() = runTest {
        val file = oldFile(setOf(SC_OLD, TENNESSEE))
        val written = file.readBytes()
        val schoolList = MutableStateFlow<List<Source>?>(null)

        val favorites = Favorites(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()), schoolList)

        // No school list on this device yet: as the build before read it.
        assertEquals(setOf(SC_OLD, TENNESSEE), favorites.teams.first())
        schoolList.value = sources
        assertEquals(setOf(SC_OLD, SC, TENNESSEE), favorites.teams.first())
        // Reading never writes.
        assertArrayEquals(written, file.readBytes())
    }

    @Test
    fun `a star writes both entries of the school to the stored set, and an unstar from the other row removes both`() = runTest {
        val file = oldFile(setOf(TENNESSEE))
        val store = testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable())
        val favorites = Favorites(store, MutableStateFlow(sources))
        suspend fun stored() = store.data.first()[stringSetPreferencesKey("teams")]

        favorites.toggle(SC)
        assertEquals(setOf(TENNESSEE, SC_OLD, SC), stored())
        favorites.toggle(SC_OLD)
        assertEquals(setOf(TENNESSEE), stored())
    }

    @Test
    fun `starred by this build, then the HTTP cache cleared and no network, is still one school and an unstar removes both entries`() = runTest {
        val stars = oldFile(setOf(TENNESSEE))

        // The app open, the school list read: its groups are kept, and South Carolina starred.
        val open = Job()
        val openScope = CoroutineScope(Dispatchers.IO + open)
        val starsBefore = testPreferencesStore(stars, scope = openScope, corruptionHandler = emptiedWhenUnreadable())
        val before = Favorites(starsBefore, MutableStateFlow(sources))
        val keeping = launch { before.keepSameSchool() }
        starsBefore.data.first { SAME_SCHOOL in it }
        before.toggle(SC)
        keeping.cancelAndJoin()
        open.cancelAndJoin()

        // A new process with no school list: the cache folder emptied, and offline.
        val starsAfter = testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable())
        val after = Favorites(starsAfter, MutableStateFlow(null))

        assertEquals(setOf(SC_OLD, SC), after.sameSchool.first().of(SC))
        assertEquals(setOf(TENNESSEE, SC_OLD, SC), after.teams.first())
        after.toggle(SC_OLD)
        assertEquals(setOf(TENNESSEE), after.teams.first())
        assertEquals(setOf(TENNESSEE), starsAfter.data.first()[stringSetPreferencesKey("teams")])
    }

    @Test
    fun `with no copy kept and no school list, each entry is a school of its own and the stars read as stored`() = runTest {
        val stars = oldFile(setOf(SC_OLD, TENNESSEE))
        val written = stars.readBytes()

        val favorites = Favorites(testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()), MutableStateFlow(null))

        assertEquals(SameSchool.Unknown, favorites.sameSchool.first())
        assertEquals(setOf(SC_OLD, TENNESSEE), favorites.teams.first())
        assertArrayEquals(written, stars.readBytes())
    }

    @Test
    fun `with a copy kept the stars come without the school list, and a list keepSameSchool reads regroups them`() = runTest {
        // A run before kept South Carolina's two entries as one school; the list now lists it once.
        val stars = starsWithCopy(setOf(SC_OLD), sameSchool(sources))
        val lists = MutableStateFlow<List<Source>?>(sources.filter { it.sourceUid != SC_OLD })
        var read = false
        val favorites = Favorites(
            testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()),
            flow {
                read = true
                emitAll(lists)
            },
        )

        // At launch, as Live's first rows and their logos are made.
        val seen = Channel<Set<String>>(Channel.UNLIMITED)
        val shown = launch { favorites.teams.collect { seen.send(it) } }
        assertEquals(setOf(SC_OLD, SC), seen.receive())
        assertFalse(read)

        // After the launch: the rows already shown follow the list.
        val keeping = launch { favorites.keepSameSchool() }
        assertEquals(setOf(SC_OLD), seen.receive())
        assertTrue(read)
        keeping.cancelAndJoin()
        shown.cancelAndJoin()
    }

    @Test
    fun `a copy kept with no school listed twice is still a copy, so the school list is not read`() = runTest {
        val stars = starsWithCopy(setOf(SC_OLD), SameSchool.Unknown)
        var read = false
        val favorites = Favorites(
            testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()),
            flow {
                read = true
                emit(sources)
            },
        )

        assertEquals(setOf(SC_OLD), favorites.teams.first())
        assertFalse(read)
    }

    /** The favorites file as the build before this one left it: its one key, "teams", written by its own toggle. */
    private suspend fun oldFile(teams: Set<String>): File {
        val file = File(folder.root, "favorites.preferences_pb")
        val opened = Job()
        testPreferencesStore(file, scope = CoroutineScope(Dispatchers.IO + opened)).edit { it[stringSetPreferencesKey("teams")] = teams }
        // One store per file at a time: closed before the one under test opens it.
        opened.cancelAndJoin()
        return file
    }

    /** The favorites file as [Favorites.keepSameSchool] leaves it: [teams], and [same] kept beside them. */
    private suspend fun starsWithCopy(teams: Set<String>, same: SameSchool): File = written("favorites.preferences_pb") {
        it[stringSetPreferencesKey("teams")] = teams
        it[SAME_SCHOOL] = same.kept()
    }

    private suspend fun written(name: String, write: suspend (MutablePreferences) -> Unit): File {
        val file = File(folder.root, name)
        val opened = Job()
        testPreferencesStore(file, scope = CoroutineScope(Dispatchers.IO + opened)).edit(write)
        opened.cancelAndJoin()
        return file
    }
}
