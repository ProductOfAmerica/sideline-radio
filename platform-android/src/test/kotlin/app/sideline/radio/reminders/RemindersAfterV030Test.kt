package app.sideline.radio.reminders

import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreWiring
import app.sideline.radio.core.DailyRefresh
import app.sideline.radio.core.ReminderAlarms
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.ReminderNotices
import app.sideline.radio.core.ReminderPorts
import app.sideline.radio.core.Reminding
import app.sideline.radio.core.Switches
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.SnapshotFile
import app.sideline.radio.data.emptiedWhenUnreadable
import app.sideline.radio.data.scores.JavaZlibInflater
import app.sideline.radio.data.testPreferencesStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Instant

/** The broadcasts whose alarms 0.3.0 set, as its `scheduled` key lists them. */
private val TWELVE = setOf(
    "gonzaga:allaccess-Live-550",
    "uoregon:allaccess-Live-18915",
    "uoregon:allaccess-Live-18916",
    "uoregon:allaccess-Live-18917",
    "uoregon:allaccess-Live-18982",
    "uoregon:allaccess-Live-18951",
    "uoregon:allaccess-Live-18918",
    "uoregon:allaccess-Live-18919",
    "gonzaga:allaccess-Live-502",
    "gonzaga:allaccess-Live-529",
    "uoregon:allaccess-Live-18983",
    "uoregon:allaccess-Live-18952",
)

/**
 * What the core's plan makes of the reminders release 0.3.0 left on a phone (store-v0.3.0, captured 2026-12-14 with
 * Gonzaga and Oregon starred and twelve alarms set), read in through the app's own stores as the first process after
 * the upgrade reads them: the key and the stars.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RemindersAfterV030Test {

    @get:Rule
    val folder = TemporaryFolder()

    /** Five minutes after the capture's last play, at 19:30. */
    private var now = Instant.parse("2026-12-14T19:35:00Z")

    private val calls = mutableListOf<String>()

    private val alarms = object : ReminderAlarms {
        override fun set(reminder: Reminder, exact: Boolean) {
            calls += "set ${reminder.contentUid}"
        }

        override fun cancel(contentUid: String) {
            calls += "cancel $contentUid"
        }
    }

    private val notices = object : ReminderNotices {
        override fun makeChannel() = Unit

        override fun show(reminder: Reminder) {
            calls += "show ${reminder.contentUid}"
        }
    }

    @Test
    fun `an alarm the release set goes off and is shown once`() = runTest {
        val upgraded = upgraded()
        now = Instant.parse("2026-12-14T19:50:00Z")
        // As ReminderReceiver reads the alarm 0.3.0 set for Gonzaga's 20:00 broadcast (toReminder).
        val gonzaga = Reminder("gonzaga:allaccess-Live-550", at = now, startsAt = Instant.parse("2026-12-14T20:00:00Z"), title = "Gonzaga", sport = null, sourceUids = listOf("oas-1503"))
        assertTrue(settle(upgraded) { ticket -> ReminderEvent.Fired(gonzaga, ticket) })
        assertTrue(settle(upgraded) { ticket -> ReminderEvent.Fired(gonzaga, ticket) })
        assertEquals("shown once", listOf("show gonzaga:allaccess-Live-550"), calls.filter { call -> call.startsWith("show") })
        assertEquals(TWELVE - gonzaga.contentUid, upgraded.key.read())
    }

    /** The first process after the upgrade, its stores read in, at [now]. */
    private suspend fun TestScope.upgraded(): Upgraded {
        val files = folder.newFolder("files")
        val key = ReminderStore(testPreferencesStore(copyOf("reminders.preferences_pb", files), backgroundScope, ReplaceFileCorruptionHandler { emptyPreferences() }))
        val favorites = Favorites(testPreferencesStore(copyOf("favorites.preferences_pb", files), backgroundScope, emptiedWhenUnreadable()), MutableStateFlow(null))
        val clock = object : Clock {
            override fun now(): Instant = now

            override fun zone(): TimeZone = TimeZone.of("America/Los_Angeles")
        }
        // The app's wiring, faked only where it leaves the process: no list is fetched, no score feed opened.
        val wiring = CoreWiring(
            clock,
            backgroundScope,
            content = { error("no list is fetched") },
            store = { SnapshotFile(File(files, "snapshot.json"), StandardTestDispatcher(testScheduler)) },
            ports = { ReminderPorts(key, alarms, notices, DailyRefresh { on -> calls += "daily $on" }) },
            transport = { error("no score feed is opened") },
            zlib = JavaZlibInflater,
            play = {},
            widget = {},
            scoreCards = {},
        )
        val core = wiring.core
        wiring.snapshots.restore()
        wiring.reminding.restore()
        core.post(CoreEvent.StarsRead(favorites.teams.first()))
        // As Settings reads the capture's file: the scores switch off, the reminders' never set, so on.
        core.post(CoreEvent.SwitchesRead(Switches(scores = false, tipOffReminders = true)))
        core.post(ReminderEvent.ExactAlarms(allowed = true))
        runCurrent()
        return Upgraded(wiring.reminding, key)
    }

    private suspend fun TestScope.settle(upgraded: Upgraded, asked: (Long) -> ReminderEvent): Boolean {
        val settled = async { upgraded.reminding.settle(asked) }
        runCurrent()
        return settled.await()
    }

    private fun copyOf(name: String, directory: File): File = File(checkNotNull(javaClass.getResource("/store-v0.3.0/$name")).toURI()).copyTo(File(directory, name))

    private data class Upgraded(val reminding: Reminding, val key: ReminderStore)
}
