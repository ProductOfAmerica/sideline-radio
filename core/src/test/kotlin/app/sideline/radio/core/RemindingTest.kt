package app.sideline.radio.core

import app.sideline.radio.core.ReminderStep.CancelAlarm
import app.sideline.radio.core.ReminderStep.Daily
import app.sideline.radio.core.ReminderStep.Keep
import app.sideline.radio.core.ReminderStep.MakeChannel
import app.sideline.radio.core.ReminderStep.SetAlarm
import app.sideline.radio.core.ReminderStep.Show
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import app.sideline.radio.reminders.Reminder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Instant

/** How a plan reaches the device: the snapshot, then the `scheduled` key, then the alarms, stopping at a failed write. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemindingTest {

    private val now = Instant.parse("2026-12-14T15:00:00Z")
    private val tonight = Reminder(contentUid = "a-tonight", at = Instant.parse("2026-12-14T19:50:00Z"), startsAt = Instant.parse("2026-12-14T20:00:00Z"), title = "A", sport = null, sourceUids = listOf("oas-1"))
    private val earlier = tonight.copy(contentUid = "a-earlier", at = Instant.parse("2026-12-14T14:50:00Z"), startsAt = Instant.parse("2026-12-14T15:00:00Z"))
    private val kept = Snapshot(starred = emptyList())

    /** Every call to the ports and the snapshot's store, in order. */
    private val calls = mutableListOf<String>()

    /** Each write of the snapshot or the key in turn fails when the next of these is true, while there is one. */
    private val snapshotFails = ArrayDeque<Boolean>()
    private val keyFails = ArrayDeque<Boolean>()

    private var key: Set<String>? = setOf("a-tonight")
    private var keyUnreadable = false

    private val snapshotStore = object : SnapshotStore {
        override suspend fun read(): String? = null

        override suspend fun write(text: String) {
            if (snapshotFails.removeFirstOrNull() == true) throw IOException("No space left on device")
            calls += "snapshot"
        }
    }

    private val scheduledStore = object : ScheduledStore {
        override suspend fun read(): Set<String> = if (keyUnreadable) throw IOException("unreadable") else key.orEmpty()

        override suspend fun write(scheduled: Set<String>?) {
            if (keyFails.removeFirstOrNull() == true) throw IOException("No space left on device")
            key = scheduled
            calls += "key $scheduled"
        }
    }

    private val alarms = object : ReminderAlarms {
        override fun set(reminder: Reminder, exact: Boolean) {
            calls += "set ${reminder.contentUid} exact=$exact"
        }

        override fun cancel(contentUid: String) {
            calls += "cancel $contentUid"
        }
    }

    private val notices = object : ReminderNotices {
        override fun makeChannel() {
            calls += "channel"
        }

        override fun show(reminder: Reminder) {
            calls += "show ${reminder.contentUid}"
        }
    }

    private val plan = CoreStep.Remind(
        steps = listOf(Keep(setOf("a-tonight")), CancelAlarm("a-dropped"), SetAlarm(tonight, exact = false), MakeChannel, Daily(on = true)),
        snapshot = kept,
    )

    @Test
    fun `a plan's snapshot is written first, its key next, and only then are the alarms changed, the channel made and the daily job kept`() = runTest {
        reminding().perform(plan)
        runCurrent()
        assertEquals(listOf("snapshot", "key [a-tonight]", "cancel a-dropped", "set a-tonight exact=false", "channel", "daily true"), calls)
    }

    @Test
    fun `at a write that fails the rest of the plan is not carried out, but a reminder due is shown, and the next plan is carried out whole`() = runTest {
        val went = CoreStep.Remind(steps = listOf(Keep(emptySet()), Show(tonight)) + plan.steps, snapshot = kept)
        snapshotFails += true
        val reminding = reminding()
        reminding.perform(went)
        runCurrent()
        assertEquals("the snapshot's write failed", listOf("show a-tonight"), calls)
        calls.clear()
        keyFails += true
        reminding.perform(went)
        runCurrent()
        assertEquals("the key's write failed", listOf("snapshot", "show a-tonight"), calls)
        assertEquals("and the key is as it was", setOf("a-tonight"), key)
        calls.clear()
        reminding.perform(plan)
        runCurrent()
        assertEquals(listOf("snapshot", "key [a-tonight]", "cancel a-dropped", "set a-tonight exact=false", "channel", "daily true"), calls)
    }

    @Test
    fun `a plan that keeps nothing removes the key before any alarm is cancelled`() = runTest {
        reminding().perform(CoreStep.Remind(listOf(Keep(null), CancelAlarm("a-tonight"), Daily(on = false))))
        runCurrent()
        assertEquals(listOf("key null", "cancel a-tonight", "daily false"), calls)
        assertNull(key)
    }

    @Test
    fun `the key is read in at process start, or posted as unreadable`() = runTest {
        val posted = mutableListOf<CoreEvent>()
        reminding(posted::add).restore()
        runCurrent()
        keyUnreadable = true
        reminding(posted::add).restore()
        runCurrent()
        assertEquals(listOf(ReminderEvent.ScheduledRead(setOf("a-tonight")), ReminderEvent.ScheduledRead(null)), posted)
    }

    @Test
    fun `a refresh asked by a receiver or a job returns once its plan is carried out, saying whether whole`() = runTest {
        lateinit var reminding: Reminding
        val clock = object : Clock {
            override fun now(): Instant = now

            override fun zone(): TimeZone = TimeZone.of("UTC")
        }
        val core = Core(clock, backgroundScope) { step -> if (step is CoreStep.Remind) reminding.perform(step) }
        reminding = reminding(core::post)
        val known = listOf(
            ContentItem(
                contentUid = "a-tonight",
                type = "av",
                publishDate = Instant.parse("2026-12-14T19:00:00Z"),
                isLive = true,
                sources = listOf(Source(sourceUid = "oas-1", name = "A")),
            ),
        )
        listOf(
            CoreEvent.StarsRead(setOf("oas-1")),
            CoreEvent.SwitchesRead(Switches(scores = true, tipOffReminders = true)),
            CoreEvent.SnapshotRead(Snapshot(starred = known)),
            ReminderEvent.ExactAlarms(allowed = true),
        ).forEach(core::post)
        reminding.restore()
        runCurrent()
        val whole = async { reminding.settle(core) { ticket -> ReminderEvent.Asked(ReminderRefresh.Restart, ticket) } }
        runCurrent()
        assertTrue(whole.await())
        assertTrue("its plan was carried out first", "key [a-tonight]" in calls)
        keyFails += true
        val failed = async { reminding.settle(core) { ticket -> ReminderEvent.Asked(ReminderRefresh.Restart, ticket) } }
        runCurrent()
        assertFalse(failed.await())
        val unchecked = async { reminding.settle(core) { ticket -> ReminderEvent.Fired(earlier, ticket) } }
        runCurrent()
        assertTrue("an alarm that went off is settled too", unchecked.await())
    }

    private fun TestScope.reminding(post: (CoreEvent) -> Unit = {}): Reminding {
        val snapshots = Snapshots(snapshotStore, backgroundScope, post)
        return Reminding(snapshots, ReminderPorts(scheduledStore, alarms, notices, { on -> calls += "daily $on" }), backgroundScope, post)
    }
}
