package app.sideline.radio.core

import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.liveList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/** What a receiver asks of the score cards, done once it is kept on this device. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardSettlingTest {

    private val item = liveList().single { it.contentUid == OK_STATE }.copy(isLive = true)
    private val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-12-12T19:35:00Z")

        override fun zone(): TimeZone = TimeZone.UTC
    }

    @Test
    fun `an unfollow in a process just started is done only once it is written`() = runTest {
        val store = HeldStore(snapshotText(Snapshot(followedGames = listOf(item))))
        val process = process(store)
        var done = false

        // As the receiver asks, before the snapshot is read in.
        process.settling.unfollow(OK_STATE) { done = true }
        process.snapshots.restore()
        runCurrent()
        assertEquals(false, done)

        store.write.complete(Unit)
        runCurrent()
        assertEquals(true, done)
        assertEquals(listOf(snapshotText(Snapshot())), store.written)
    }

    @Test
    fun `a restart starts the service only for a followed game that needs it, once that is read`() = runTest {
        // Followed games, and whether alarms may be exact: Oklahoma State's game started at 19:30Z, so it is due.
        val started = listOf(Snapshot(followedGames = listOf(item)), Snapshot()).map { kept ->
            val process = process(HeldStore(snapshotText(kept)))
            val calls = mutableListOf<String>()
            process.settling.resume(start = { calls += "start" }, done = { calls += "done" })
            process.snapshots.restore()
            process.core.post(CoreEvent.SwitchesRead(Switches(scores = true, tipOffReminders = false)))
            runCurrent()
            assertEquals("whether alarms may be exact is not read yet", emptyList<String>(), calls)
            process.core.post(ReminderEvent.ExactAlarms(true))
            runCurrent()
            calls
        }
        assertEquals(listOf(listOf("start", "done"), listOf("done")), started)
    }

    private fun TestScope.process(store: SnapshotStore): Process {
        lateinit var core: Core
        val snapshots = Snapshots(store, backgroundScope) { event -> core.post(event) }
        core = Core(clock, backgroundScope) { step -> if (step is CoreStep.Persist) snapshots.perform(step) }
        return Process(core, snapshots, CardSettling(core, snapshots, backgroundScope))
    }

    private data class Process(val core: Core, val snapshots: Snapshots, val settling: CardSettling)

    /** A store that holds [kept], and whose writes wait for [write]. */
    private class HeldStore(private val kept: String) : SnapshotStore {
        val write = CompletableDeferred<Unit>()
        val written = mutableListOf<String>()

        override suspend fun read(): String = kept

        override suspend fun write(text: String) {
            write.await()
            written += text
        }
    }
}
