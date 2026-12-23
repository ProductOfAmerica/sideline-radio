package app.sideline.radio.ui.listen

import app.sideline.radio.data.InProgress
import app.sideline.radio.data.Listened
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.Progress
import app.sideline.radio.data.Reset
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.time.EPOCH
import app.sideline.radio.ui.components.RowTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Verifies [Opening] transitions for Continue listening rows, including yielding when the app starts audio elsewhere. */
class ContinueListeningTest {

    @Test
    fun `tapping fetches, playing returns to Idle, and a newer audio start cancels Fetching without touching Failed`() {
        val fetching = Opening.Idle.after(OpeningEvent.Tapped("ep-1"))
        assertEquals(Opening.Fetching("ep-1"), fetching)

        // The listener starts something else while ep-1 is fetching: cancelled back to Idle.
        assertEquals(Opening.Idle, fetching.after(OpeningEvent.Cancelled))
        // A start with nothing being fetched changes nothing.
        assertEquals(Opening.Idle, Opening.Idle.after(OpeningEvent.Cancelled))

        // A failure stays shown on its row until the listener taps again, even if another item plays meanwhile.
        val failed = Opening.Idle
            .after(OpeningEvent.Tapped("ep-1"))
            .after(OpeningEvent.FetchFailed("ep-1", OpenFailure.Unloadable))
        assertEquals(Opening.Failed("ep-1", OpenFailure.Unloadable), failed)
        assertEquals(failed, failed.after(OpeningEvent.Cancelled))

        // Normal completion returns to Idle; stale completion for another id is rejected.
        val retried = failed.after(OpeningEvent.Tapped("ep-1"))
        assertThrows(IllegalStateException::class.java) { retried.after(OpeningEvent.Played("ep-2")) }
        assertEquals(Opening.Idle, retried.after(OpeningEvent.Played("ep-1")))
    }

    @Test
    fun `Listen is washed in the newest unfinished item's color, and not at all while reading, with none unfinished or when its record has no color`() {
        fun row(color: ArgbColor?) = InProgress(Listened("id", ListenedItem.Episode(title = "T", show = "S", artworkUrl = null, color = color), Progress.Unfinished(1_000), 60_000, EPOCH), 1.seconds)
        fun card(vararg rows: InProgress) = ContinueCard.Read(rows.toList(), Reset.None, Opening.Idle)
        val red = ArgbColor(0xFFCC0000.toInt())

        assertNull(ContinueCard.Reading.resumeColor())
        assertNull(card().resumeColor())
        assertEquals(red, card(row(red), row(null)).resumeColor())
        // An older item's color does not stand in for the newest's.
        assertNull(card(row(null), row(red)).resumeColor())
    }

    @Test
    fun `the time left of an unfinished item is one piece, which takes its line without the dot`() {
        assertEquals("Football replay\u00A0· 3\u00A0hr\u00A021\u00A0min\u00A0left", withTimeLeft("Football replay", 3.hours + 21.minutes))
        assertEquals("Replay", withTimeLeft("Replay", left = null))
    }

    @Test
    fun `a tap on an unfinished item plays it, and opens the player when it is the one loaded`() {
        assertEquals(RowTap.Play, continueTap("ep-1", loadedId = null))
        assertEquals(RowTap.Play, continueTap("ep-1", loadedId = "ep-2"))
        assertEquals(RowTap.OpenPlayer, continueTap("ep-1", loadedId = "ep-1"))
    }
}
