package app.sideline.radio.reminders

import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreStep
import app.sideline.radio.core.DailyRefresh
import app.sideline.radio.core.ReminderAlarms
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.ReminderNotices
import app.sideline.radio.core.ReminderPorts
import app.sideline.radio.core.ReminderRefresh
import app.sideline.radio.core.Reminding
import app.sideline.radio.core.Snapshots
import app.sideline.radio.core.Switches
import app.sideline.radio.core.snapshotFrom
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.SnapshotFile
import app.sideline.radio.data.emptiedWhenUnreadable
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Instant

/** The broadcasts 0.3.0 listed, each with when its reminder goes off: ten minutes before its game, or its window when it has none. */
private val TWELVE: Map<String, Instant> = mapOf(
    "gonzaga:allaccess-Live-550" to "2026-12-14T19:50:00Z",
    "uoregon:allaccess-Live-18915" to "2026-12-14T20:50:00Z",
    "uoregon:allaccess-Live-18916" to "2026-12-15T20:50:00Z",
    "uoregon:allaccess-Live-18917" to "2026-12-16T20:50:00Z",
    "uoregon:allaccess-Live-18982" to "2026-12-16T22:50:00Z",
    "uoregon:allaccess-Live-18951" to "2026-12-17T03:20:00Z",
    "uoregon:allaccess-Live-18918" to "2026-12-17T20:50:00Z",
    "uoregon:allaccess-Live-18919" to "2026-12-18T20:50:00Z",
    "gonzaga:allaccess-Live-502" to "2026-12-19T18:50:00Z",
    "gonzaga:allaccess-Live-529" to "2026-12-19T21:50:00Z",
    "uoregon:allaccess-Live-18983" to "2026-12-19T21:50:00Z",
    "uoregon:allaccess-Live-18952" to "2026-12-20T21:20:00Z",
).mapValues { (_, at) -> Instant.parse(at) }

/**
 * What the core's plan makes of the reminders release 0.3.0 left on a phone (store-v0.3.0, captured 2026-12-14 with
 * Gonzaga and Oregon starred and twelve alarms set), read in through the app's own stores as the first process after
 * the upgrade reads them: the key, the list of broadcasts beside it, and the stars.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RemindersAfterV030Test {

    @get:Rule
    val folder = TemporaryFolder()

    /** Five minutes after the capture's last play, at 19:30. */
    private var now = Instant.parse("2026-12-14T19:35:00Z")

    private val calls = mutableListOf<String>()
    private val set = mutableMapOf<String, Instant>()

    private val alarms = object : ReminderAlarms {
        override fun set(reminder: Reminder, exact: Boolean) {
            set[reminder.contentUid] = reminder.at
            calls += "set ${reminder.contentUid}"
        }

        override fun cancel(contentUid: String) {
            set -= contentUid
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
    fun `a restart after the upgrade sets again the twelve alarms the release set, each for its time, and cancels none`() = runTest {
        val upgraded = upgraded()
        assertTrue(settle(upgraded) { ticket -> ReminderEvent.Asked(ReminderRefresh.Restart, ticket) })
        assertEquals(TWELVE, set)
        assertEquals(TWELVE.keys, upgraded.key.read())
        assertFalse(calls.any { call -> call.startsWith("cancel") })
        assertEquals("daily true", calls.last())
        assertTrue("the list is read until a snapshot is written", upgraded.legacy.exists())
    }

    @Test
    fun `an alarm the release set goes off and is shown once, and those of a team unstarred since are cancelled, the list then kept in the snapshot`() = runTest {
        val upgraded = upgraded()
        now = Instant.parse("2026-12-14T19:50:00Z")
        // As ReminderReceiver reads the alarm 0.3.0 set for Gonzaga's 20:00 broadcast (toReminder).
        val gonzaga = Reminder("gonzaga:allaccess-Live-550", at = now, startsAt = Instant.parse("2026-12-14T20:00:00Z"), title = "Gonzaga", sport = null, sourceUids = listOf("oas-1503"))
        assertTrue(settle(upgraded) { ticket -> ReminderEvent.Fired(gonzaga, ticket) })
        assertTrue(settle(upgraded) { ticket -> ReminderEvent.Fired(gonzaga, ticket) })
        assertEquals("shown once", listOf("show gonzaga:allaccess-Live-550"), calls.filter { call -> call.startsWith("show") })
        assertEquals(TWELVE.keys - gonzaga.contentUid, upgraded.key.read())

        upgraded.core.post(CoreEvent.StarsRead(setOf("oas-1503")))
        calls.clear()
        assertTrue(settle(upgraded) { ticket -> ReminderEvent.Asked(ReminderRefresh.Restart, ticket) })
        val oregon = TWELVE.keys.filter { id -> id.startsWith("uoregon:") }
        assertEquals(oregon.map { id -> "cancel $id" }.toSet(), calls.filter { call -> call.startsWith("cancel") }.toSet())
        val gonzagaLater = setOf("gonzaga:allaccess-Live-502", "gonzaga:allaccess-Live-529")
        assertEquals(gonzagaLater, upgraded.key.read())
        // The broadcast just reminded of is kept until its start, as the release kept it.
        assertEquals(gonzagaLater + gonzaga.contentUid, snapshotFrom(upgraded.snapshot.readText())?.starred?.mapTo(mutableSetOf()) { item -> item.contentUid })
        assertFalse("and the list 0.3.0 kept deleted", upgraded.legacy.exists())
    }

    /** The first process after the upgrade, its stores read in, at [now]. */
    private suspend fun TestScope.upgraded(): Upgraded {
        val files = folder.newFolder("files")
        val legacy = copyOf("reminders.json", files)
        val snapshot = File(files, "snapshot.json")
        val key = ReminderStore(testPreferencesStore(copyOf("reminders.preferences_pb", files), backgroundScope, ReplaceFileCorruptionHandler { emptyPreferences() }))
        val favorites = Favorites(testPreferencesStore(copyOf("favorites.preferences_pb", files), backgroundScope, emptiedWhenUnreadable()), File(files, "same_school.preferences_pb"), MutableStateFlow(null))
        val clock = object : Clock {
            override fun now(): Instant = now

            override fun zone(): TimeZone = TimeZone.of("America/Los_Angeles")
        }
        lateinit var snapshots: Snapshots
        lateinit var reminding: Reminding
        val core = Core(clock, backgroundScope) { step ->
            when (step) {
                is CoreStep.Persist -> snapshots.perform(step)
                is CoreStep.Remind -> reminding.perform(step)
                else -> Unit
            }
        }
        snapshots = Snapshots(SnapshotFile(snapshot, StandardTestDispatcher(testScheduler), legacyStarred = legacy), backgroundScope, core::post)
        reminding = Reminding(snapshots, ReminderPorts(key, alarms, notices, DailyRefresh { on -> calls += "daily $on" }), backgroundScope, core::post)
        snapshots.restore()
        reminding.restore()
        core.post(CoreEvent.StarsRead(favorites.teams.first()))
        // As Settings reads the capture's file: the scores switch off, the reminders' never set, so on.
        core.post(CoreEvent.SwitchesRead(Switches(scores = false, tipOffReminders = true)))
        core.post(ReminderEvent.ExactAlarms(allowed = true))
        runCurrent()
        return Upgraded(core, reminding, key, snapshot, legacy)
    }

    private suspend fun TestScope.settle(upgraded: Upgraded, asked: (Long) -> ReminderEvent): Boolean {
        val settled = async { upgraded.reminding.settle(upgraded.core, asked) }
        runCurrent()
        return settled.await()
    }

    private fun copyOf(name: String, dir: File): File = File(checkNotNull(javaClass.getResource("/store-v0.3.0/$name")).toURI()).copyTo(File(dir, name))

    private data class Upgraded(val core: Core, val reminding: Reminding, val key: ReminderStore, val snapshot: File, val legacy: File)
}
