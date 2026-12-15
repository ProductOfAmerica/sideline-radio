package app.sideline.radio.data

import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.CoreStep
import app.sideline.radio.core.KeptToday
import app.sideline.radio.core.Snapshots
import app.sideline.radio.core.Switches
import app.sideline.radio.core.snapshotFrom
import app.sideline.radio.core.todayAnsweredAt
import app.sideline.radio.core.todayListed
import app.sideline.radio.core.widgetShown
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.lists.WidgetContent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Instant

/**
 * What the first processes after the upgrade make of today's list release 0.3.0 saved (store-v0.3.0/schedule.json,
 * written by 0.3.0's own ContentApi: SOURCE.txt there says how), with no network and before the app is opened: the
 * files where 0.3.0 left them, read through the app's own stores as SidelineApp wires them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleAfterV030Test {

    @get:Rule
    val folder = TemporaryFolder()

    // 0.3.0 saved the list when its request answered, at noon in Chicago; the next start comes an hour later.
    private val savedAt = Instant.parse("2026-12-12T18:00:00Z")
    private val now = Instant.parse("2026-12-12T19:00:00Z")

    private val items: List<ContentItem> = Json { ignoreUnknownKeys = true }.decodeFromString(resource("schedule.json").readText())

    @Test
    fun `with no network and before the app is opened, a start lists what the release saved, on Live and in the widget, dated when it saved it`() = runTest {
        val device = device()

        started(device).core.state.value.shows()

        // Read again by the next start until a snapshot is written.
        assertTrue(device.schedule.exists())
        started(device).core.state.value.shows()
    }

    @Test
    fun `the first snapshot written keeps the list, and the release's files go`() = runTest {
        val device = device()
        val first = started(device)

        first.snapshots.perform(CoreStep.Persist(checkNotNull(first.core.state.value.snapshot)))
        runCurrent()

        assertEquals(KeptToday(items, savedAt), snapshotFrom(device.snapshot.readText())?.today)
        assertFalse(device.schedule.exists())
        assertFalse(device.reminders.exists())
        assertFalse(device.widgetGames.exists())
        started(device).core.state.value.shows()
    }

    private fun device(): Device {
        val files = folder.newFolder("files")
        val schedule = resource("schedule.json").copyTo(File(folder.newFolder("cache", "saved"), "schedule.json"))
        schedule.setLastModified(savedAt.toEpochMilliseconds())
        // Nothing reads it, so what it holds does not matter here.
        val widgetGames = File(folder.newFolder("no_backup"), "widget-games.json").apply { writeText("[]") }
        return Device(snapshot = File(files, "snapshot.json"), reminders = resource("reminders.json").copyTo(File(files, "reminders.json")), schedule = schedule, widgetGames = widgetGames)
    }

    /** A process started on [device], its snapshot and stores read in, as SidelineApp starts one. No surface asks for anything. */
    private fun TestScope.started(device: Device): Started {
        val clock = object : Clock {
            override fun now(): Instant = now

            override fun zone(): TimeZone = TimeZone.of("America/Chicago")
        }
        lateinit var snapshots: Snapshots
        val core = Core(clock, backgroundScope) { step -> if (step is CoreStep.Persist) snapshots.perform(step) }
        val store = SnapshotFile(device.snapshot, StandardTestDispatcher(testScheduler), legacyStarred = device.reminders, legacyToday = device.schedule, legacyUnread = listOf(device.widgetGames))
        snapshots = Snapshots(store, backgroundScope, core::post)
        snapshots.restore()
        core.post(CoreEvent.StarsRead(emptySet()))
        core.post(CoreEvent.SwitchesRead(Switches(scores = false, tipOffReminders = true)))
        runCurrent()
        return Started(core, snapshots)
    }

    private fun CoreState.shows() {
        // Live's list, as a cold start shows it before its own request answers, and the widget's.
        assertEquals(items.map(ContentItem::contentUid), catalog.todayListed(now)?.map(ContentItem::contentUid))
        assertEquals(savedAt, todayAnsweredAt)
        val widget = widgetShown(this)
        assertTrue("$widget", widget is WidgetContent.Rows)
    }

    private fun resource(name: String): File = File(checkNotNull(javaClass.getResource("/store-v0.3.0/$name")).toURI())

    /** The files 0.3.0 left: its list of the reminders' broadcasts, today's list, and the games its widget last drew. */
    private data class Device(val snapshot: File, val reminders: File, val schedule: File, val widgetGames: File)

    private data class Started(val core: Core, val snapshots: Snapshots)
}
