package app.sideline.radio

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.rules.ShownBoard
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What a widget row or a reminder does once its broadcast is looked up, online or from the saved schedule. */
class IntentBroadcastTest {

    private val schedule: List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
    private val rhodeIsland = schedule[1] // opens 2026-12-05T16:30Z, game at 17:00Z, ends 20:30Z
    private val beforeItOpens = Instant.parse("2026-12-05T15:00:00Z")
    private val inItsPregame = Instant.parse("2026-12-05T16:45:00Z")
    private val newYork = TimeZone.of("America/New_York")

    @Test
    fun `offline, a broadcast in the saved schedule plays once it is open`() {
        val outcome = resolveIntentBroadcast(fetched = null, saved = schedule, contentUid = rhodeIsland.contentUid, now = inItsPregame, zone = newYork, board = ShownBoard())

        assertEquals(rhodeIsland.contentUid, (outcome as IntentBroadcastOutcome.Play).playable.id)
        // What its play intent hands the core, so its phase is known though the catalog may not hold it.
        assertEquals(rhodeIsland.facts(held = listOf(rhodeIsland) + schedule), outcome.facts)
    }

    @Test
    fun `offline, a broadcast in the saved schedule that has not opened says when it starts`() {
        val outcome = resolveIntentBroadcast(fetched = null, saved = schedule, contentUid = rhodeIsland.contentUid, now = beforeItOpens, zone = newYork, board = ShownBoard())

        val notice = (outcome as IntentBroadcastOutcome.SayNotStarted).notice
        assertTrue(notice, notice.startsWith("Starts "))
    }

    @Test
    fun `the record fetched wins over the saved one`() {
        // Saved when the broadcast was to open an hour later than it now does.
        val saved = schedule.map { if (it.contentUid == rhodeIsland.contentUid) it.copy(publishDate = Instant.parse("2026-12-05T17:30:00Z")) else it }

        val outcome = resolveIntentBroadcast(fetched = rhodeIsland, saved = saved, contentUid = rhodeIsland.contentUid, now = inItsPregame, zone = newYork, board = ShownBoard())

        assertTrue("$outcome", outcome is IntentBroadcastOutcome.Play)
    }

    @Test
    fun `offline, a broadcast in no saved list, as a reminder's often is, just opens the app`() {
        assertEquals(
            IntentBroadcastOutcome.OpenQuietly,
            resolveIntentBroadcast(fetched = null, saved = schedule, contentUid = "missing", now = inItsPregame, zone = newYork, board = ShownBoard()),
        )
        assertEquals(
            IntentBroadcastOutcome.OpenQuietly,
            resolveIntentBroadcast(fetched = null, saved = emptyList(), contentUid = rhodeIsland.contentUid, now = inItsPregame, zone = newYork, board = ShownBoard()),
        )
    }
}
