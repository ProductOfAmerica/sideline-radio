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
 * and the copy of which entries are one school that the builds before this one kept in a file of its own.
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

        val favorites = Favorites(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()), noOldCopy(), schoolList)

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
        val favorites = Favorites(store, noOldCopy(), MutableStateFlow(sources))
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
        val before = Favorites(starsBefore, noOldCopy(), MutableStateFlow(sources))
        val keeping = launch { before.keepSameSchool() }
        starsBefore.data.first { SAME_SCHOOL in it }
        before.toggle(SC)
        keeping.cancelAndJoin()
        open.cancelAndJoin()

        // A new process with no school list: the cache folder emptied, and offline.
        val starsAfter = testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable())
        val after = Favorites(starsAfter, noOldCopy(), MutableStateFlow(null))

        assertEquals(setOf(SC_OLD, SC), after.sameSchool.first().of(SC))
        assertEquals(setOf(TENNESSEE, SC_OLD, SC), after.teams.first())
        after.toggle(SC_OLD)
        assertEquals(setOf(TENNESSEE), after.teams.first())
        assertEquals(setOf(TENNESSEE), starsAfter.data.first()[stringSetPreferencesKey("teams")])
    }

    @Test
    fun `with the kept copy absent or unreadable, and no school list, the stars read as stored and nothing throws`() = runTest {
        val stars = oldFile(setOf(SC_OLD, TENNESSEE))
        val written = stars.readBytes()
        val damaged = File(folder.root, "damaged.preferences_pb").apply { writeText("garbage") }

        // None beside the stars, and the file of its own the builds before kept absent or damaged.
        for (oldCopy in listOf(File(folder.root, "absent.preferences_pb"), damaged)) {
            val opened = Job()
            val scope = CoroutineScope(Dispatchers.IO + opened)
            val favorites = Favorites(testPreferencesStore(stars, scope = scope, corruptionHandler = emptiedWhenUnreadable()), oldCopy, MutableStateFlow(null))

            assertEquals(SameSchool.Unknown, favorites.sameSchool.first())
            assertEquals(setOf(SC_OLD, TENNESSEE), favorites.teams.first())
            opened.cancelAndJoin()
        }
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
            noOldCopy(),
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
            noOldCopy(),
            flow {
                read = true
                emit(sources)
            },
        )

        assertEquals(setOf(SC_OLD), favorites.teams.first())
        assertFalse(read)
    }

    @Test
    fun `the copy the build before kept in its own file counts at launch, then moves beside the stars and its file goes`() = runTest {
        val stars = oldFile(setOf(SC_OLD))
        val written = stars.readBytes()
        val oldCopy = oldCopyFile(sameSchool(sources))
        // The cache folder emptied, and offline: no school list in this process.
        var read = false
        val noList = flow<List<Source>?> {
            read = true
            emit(null)
        }
        val opened = Job()
        val store = testPreferencesStore(stars, scope = CoroutineScope(Dispatchers.IO + opened), corruptionHandler = emptiedWhenUnreadable())
        val favorites = Favorites(store, oldCopy, noList)

        // At launch: one school by the old copy, with no list read and nothing written.
        assertEquals(setOf(SC_OLD, SC), favorites.teams.first())
        assertFalse(read)
        assertArrayEquals(written, stars.readBytes())

        // After the launch (returns here as this list ends): the copy is beside the stars, which read as stored.
        favorites.keepSameSchool()
        assertEquals(sameSchool(sources).kept(), store.data.first()[SAME_SCHOOL])
        assertEquals(setOf(SC_OLD), store.data.first()[stringSetPreferencesKey("teams")])
        assertFalse(oldCopy.exists())
        opened.cancelAndJoin()

        // The next launch, still with no list: one school, and an unstar from the other row removes both entries.
        val after = Favorites(testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()), oldCopy, MutableStateFlow(null))
        assertEquals(setOf(SC_OLD, SC), after.teams.first())
        after.toggle(SC)
        assertEquals(emptySet<String>(), after.teams.first())
    }

    @Test
    fun `an old copy that cannot be read is none, so the stars read as stored, a list groups them, and its file goes`() = runTest {
        val stars = oldFile(setOf(SC_OLD))
        val damaged = File(folder.root, "same_school.preferences_pb").apply { writeText("garbage") }
        val lists = MutableStateFlow<List<Source>?>(null)
        val store = testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable())
        val favorites = Favorites(store, damaged, lists)

        assertEquals(setOf(SC_OLD), favorites.teams.first())
        lists.value = sources
        assertEquals(setOf(SC_OLD, SC), favorites.teams.first())

        // The file goes before any list is read, and the list's groups are kept beside the stars.
        val keeping = launch { favorites.keepSameSchool() }
        assertEquals(sameSchool(sources).kept(), store.data.first { SAME_SCHOOL in it }[SAME_SCHOOL])
        assertFalse(damaged.exists())
        keeping.cancelAndJoin()
    }

    @Test
    fun `with a copy beside the stars, the file the build before keeps is neither counted nor removed`() = runTest {
        // That build, installed again after this one, kept South Carolina's two entries as one school; this one kept none.
        val stars = starsWithCopy(setOf(SC_OLD), SameSchool.Unknown)
        val oldCopy = oldCopyFile(sameSchool(sources))
        val favorites = Favorites(testPreferencesStore(stars, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()), oldCopy, flow { emit(null) })

        assertEquals(setOf(SC_OLD), favorites.teams.first())
        favorites.keepSameSchool()
        assertTrue(oldCopy.exists())
    }

    /** Where the builds before this one kept the copy; absent unless a test writes it ([oldCopyFile]). */
    private fun noOldCopy() = File(folder.root, "same_school.preferences_pb")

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

    /** The copy the builds before this one kept in a file of its own, holding [same]. */
    private suspend fun oldCopyFile(same: SameSchool): File = written("same_school.preferences_pb") { it[SAME_SCHOOL] = same.kept() }

    private suspend fun written(name: String, write: suspend (MutablePreferences) -> Unit): File {
        val file = File(folder.root, name)
        val opened = Job()
        testPreferencesStore(file, scope = CoroutineScope(Dispatchers.IO + opened)).edit(write)
        opened.cancelAndJoin()
        return file
    }
}
