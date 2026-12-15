package app.sideline.radio.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import app.sideline.radio.reminders.ReminderStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private val UNACKNOWLEDGED_RESET = booleanPreferencesKey("unacknowledged_reset")
private val VERSION = intPreferencesKey("version")

/**
 * The one damage rule, for each of the listener's stores: a file that cannot be read is replaced by an empty one marked
 * as reset, which stays marked, as the app finds it after being closed, until the listener is told.
 */
class ResetTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a Preferences file that cannot be read is replaced by one holding only the mark and the version, until acknowledged`() = runTest {
        val file = damaged("favorites.preferences_pb")

        val opened = Job()
        val store = preferences(file, CoroutineScope(Dispatchers.IO + opened), handled = true)
        assertEquals(preferencesOf(UNACKNOWLEDGED_RESET to true, VERSION to 1), store.data.first())
        opened.cancelAndJoin()

        val reopened = preferences(file, backgroundScope, handled = false).asDocument()
        assertEquals(Reset.Unacknowledged, reopened.reset.first())
        reopened.acknowledgeReset()
        reopened.acknowledgeReset()
        assertEquals(Reset.None, reopened.reset.first())
        assertEquals(preferencesOf(VERSION to 1), reopened.data.first())
    }

    @Test
    fun `the stars`() = runTest {
        assertResetRule("favorites.preferences_pb", empty = emptySet<String>()) { file, scope, handled ->
            val favorites = Favorites(preferences(file, scope, handled), File(folder.root, "same_school.preferences_pb"), MutableStateFlow(null))
            Opened(favorites.reset, read = { favorites.teams.first() }, acknowledge = favorites::acknowledgeReset)
        }
    }

    @Test
    fun `the switches, which read as on`() = runTest {
        assertResetRule("settings.preferences_pb", empty = listOf(true, true)) { file, scope, handled ->
            val settings = Settings(preferences(file, scope, handled))
            Opened(settings.reset, read = { listOf(settings.liveScores.first(), settings.tipOffReminders.first()) }, acknowledge = settings::acknowledgeReset)
        }
    }

    @Test
    fun `the listening history`() = runTest {
        assertResetRule("listening_history.json", empty = emptyList<Listened>()) { file, scope, handled ->
            val history = ListeningHistory(testDataStore(HistorySerializer, file, scope, corruptionHandler = if (handled) clearedWhenUnreadable() else null))
            Opened(history.reset, read = { history.entries.first() }, acknowledge = history::acknowledgeReset)
        }
    }

    @Test
    fun `the car`() = runTest {
        assertResetRule("car.preferences_pb", empty = null) { file, scope, handled ->
            val car = Car(preferences(file, scope, handled))
            Opened(car.reset, read = { car.name.first() }, acknowledge = car::acknowledgeReset)
        }
    }

    @Test
    fun `the reminders' bookkeeping`() = runTest {
        assertResetRule("reminders.preferences_pb", empty = listOf(emptySet<String>(), false)) { file, scope, handled ->
            val reminders = ReminderStore(preferences(file, scope, handled))
            Opened(reminders.reset, read = { listOf(reminders.read(), reminders.askedForNotifications()) }, acknowledge = reminders::acknowledgeReset)
        }
    }

    /**
     * [name] made unreadable and opened with [open], with the store's corruption handler: emptied and marked. Opened again
     * with none, as the app finds it after being closed (a file still unreadable would throw): still marked, and holding
     * what an empty store does, [empty], until acknowledged.
     */
    private suspend fun TestScope.assertResetRule(name: String, empty: Any?, open: (file: File, scope: CoroutineScope, handled: Boolean) -> Opened) {
        val file = damaged(name)

        val opened = Job()
        val first = open(file, CoroutineScope(Dispatchers.IO + opened), true)
        assertEquals(Reset.Unacknowledged, first.reset.first())
        assertEquals(empty, first.read())
        opened.cancelAndJoin()

        val again = open(file, backgroundScope, false)
        assertEquals(Reset.Unacknowledged, again.reset.first())
        again.acknowledge()
        // A second tap on the notice, saved after the first.
        again.acknowledge()
        assertEquals(Reset.None, again.reset.first())
        assertEquals(empty, again.read())
    }

    // "g" is field 12 with wire type 7, which does not exist, so the Preferences parser rejects the file; nor is it JSON.
    private fun damaged(name: String): File = folder.newFile(name).apply { writeText("garbage") }

    private fun preferences(file: File, scope: CoroutineScope, handled: Boolean) = testPreferencesStore(file, scope, corruptionHandler = if (handled) emptiedWhenUnreadable() else null)

    /** What the test reads of one store, through its own class. */
    private data class Opened(val reset: Flow<Reset>, val read: suspend () -> Any?, val acknowledge: suspend () -> Unit)
}
