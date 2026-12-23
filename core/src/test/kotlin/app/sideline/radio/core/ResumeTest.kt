package app.sideline.radio.core

import app.sideline.radio.data.Crest
import app.sideline.radio.data.Crests
import app.sideline.radio.data.LastLive
import app.sideline.radio.data.Listened
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.Progress
import app.sideline.radio.data.ReplayTeam
import app.sideline.radio.playback.loaded
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** What a play button from outside resumes. */
class ResumeTest {
    private val now = Instant.parse("2026-12-22T20:00:00Z")

    private val live = LastLive(id = "live", title = "Iowa v Liberty", subtitle = "Men's basketball", artworkUrl = null, endsAt = now + 1.hours)
    private val replay = entry("replay", Progress.Unfinished(60_000))
    private val kept = Resumable(live, replay)

    private val onAir = loaded("live", isLive = true).copy(endsAt = now + 1.hours).picked()
    private val replayed = loaded("replay").picked()

    @Test
    fun `the replay or episode kept is the newest unfinished one`() {
        val finished = entry("finished", Progress.Finished)
        assertEquals(Resumable(null, replay), resumableOf(null, listOf(finished, replay, entry("older", Progress.Unfinished(1)))))
        assertEquals(Resumable(live, null), resumableOf(live, listOf(finished)))
    }

    @Test
    fun `a live broadcast still on air resumes`() = runTest {
        assertEquals(onAir, resumedFrom(kept, onAir, replayed))
    }

    @Test
    fun `one that is over gives way to the replay`() = runTest {
        val ended = loaded("live", isLive = true).copy(endsAt = now).picked()
        val replayedSince = loaded("live").picked()
        assertEquals(replayed, resumedFrom(kept, ended, replayed))
        assertEquals(replayed, resumedFrom(kept, replayedSince, replayed))
        assertEquals(replayed, resumedFrom(kept, replayed))
    }

    @Test
    fun `with nothing to resume, nothing is picked`() = runTest {
        assertNull(resumedFrom(Resumable(null, null)))
        assertNull(resumedFrom(Resumable(live, null)))
        assertNull(resumedFrom(Resumable(null, replay)))
    }

    @Test
    fun `a live broadcast that cannot be looked up gives way only past its end`() {
        val offline: suspend (String) -> Picked? = { id -> if (id == "live") throw IOException("offline") else replayed }
        assertThrows(IOException::class.java) { runTest { resumed(kept, now, offline) } }
        runTest { assertEquals(replayed, resumed(kept, now + 2.hours, offline)) }
    }

    @Test
    fun `with no request, the live broadcast is offered until its end, then the replay`() {
        assertEquals(ResumeCard(id = "live", title = "Iowa v Liberty", subtitle = "Men's basketball", artworkUrl = null), kept.card(now))
        val utah = Crests(home = Crest("https://example.com/utah.png"), away = Crest(logoUrl = null))
        assertEquals(ResumeCard(id = "replay", title = "Utah v Iowa", subtitle = "Football", artworkUrl = "https://example.com/utah.png", crests = utah), kept.card(now + 1.hours))
        assertNull(Resumable(live, null).card(now + 1.hours))
    }

    /** [resumed] with [records] the only ones the lookup finds. */
    private suspend fun resumedFrom(kept: Resumable, vararg records: Picked): Picked? = resumed(kept, now) { id -> records.firstOrNull { record -> record.item.id == id } }

    private fun entry(id: String, progress: Progress): Listened {
        val item = ListenedItem.Replay(
            home = ReplayTeam(name = "Utah", logoUrl = "https://example.com/utah.png"),
            away = ReplayTeam(name = "Iowa", logoUrl = null),
            title = "vs. Iowa",
            sport = "Football",
        )
        return Listened(id, item, progress, lengthMs = null, lastPlayed = now)
    }
}
