package app.sideline.radio.ui.components

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Side
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

private const val STREAM = "https://example.com/stream"

/** What a tap on a broadcast row does: a finished one opens its sheet; else the loaded one opens the player, what can play now plays, the rest open their sheets. */
class RowTapTest {

    private val start = Instant.parse("2026-12-12T19:00:00Z")
    private val end = Instant.parse("2026-12-12T21:30:00Z")
    private val opens = Instant.parse("2026-12-12T17:30:00Z")
    private val beforeOpening = Instant.parse("2026-12-12T17:00:00Z")
    private val day = LocalDate(year = 2026, month = 12, day = 12)
    private val onAir = BroadcastStatus.OnAir(end)

    @Test
    fun `a broadcast on air plays, and opens the player once it is the one loaded, by its id or a crew's`() {
        assertEquals(RowTap.Play, rowTap(game(onAir), loadedId = null, now = start))
        assertEquals(RowTap.Play, rowTap(game(onAir), loadedId = "another", now = start))
        assertEquals(RowTap.OpenPlayer, rowTap(game(onAir), loadedId = "row", now = start))
        assertEquals(RowTap.OpenPlayer, rowTap(game(onAir), loadedId = "crew", now = start))
        assertEquals(RowTap.Play, rowTap(show(onAir), loadedId = null, now = start))
        assertEquals(RowTap.Play, rowTap(game(BroadcastStatus.Pregame(time = start, endsAt = end)), loadedId = null, now = opens))
    }

    @Test
    fun `the loaded broadcast opens the player whatever its status, but Final`() {
        val statuses = listOf(
            BroadcastStatus.UntimedOpen(day, BroadcastStatus.Untimed.Kind.AllDay, endsAt = end),
            BroadcastStatus.UntimedNotOpen(day, BroadcastStatus.Untimed.Kind.TimeTbd, opens = opens, endsAt = end),
            BroadcastStatus.StartsAt(start, opens = opens, endsAt = end),
            BroadcastStatus.Replay(start),
        )

        statuses.forEach { status -> assertEquals("$status", RowTap.OpenPlayer, rowTap(game(status), loadedId = "row", now = beforeOpening)) }
    }

    @Test
    fun `a row that says Final opens its sheet, though its postgame can play or is the one loaded`() {
        val final = BroadcastStatus.Final(end)
        listOf(null, "another", "row", "crew").forEach { loaded ->
            assertEquals("loaded $loaded", RowTap.GameDetails, rowTap(game(final), loadedId = loaded, now = start))
            assertEquals("loaded $loaded", RowTap.ShowDetails, rowTap(show(final), loadedId = loaded, now = start))
        }
        assertEquals("see game details", rowTap(game(final), loadedId = "row", now = start)?.label)
    }

    @Test
    fun `an untimed broadcast that can play now plays`() {
        assertEquals(RowTap.Play, rowTap(game(BroadcastStatus.UntimedOpen(day, BroadcastStatus.Untimed.Kind.TimeTbd, endsAt = end)), loadedId = null, now = start))
        // Drawn once its window has opened, an untimed row plays.
        val notOpen = BroadcastStatus.UntimedNotOpen(day, BroadcastStatus.Untimed.Kind.AllDay, opens = opens, endsAt = end)
        assertEquals(RowTap.Play, rowTap(game(notOpen), loadedId = null, now = start))
    }

    @Test
    fun `a broadcast that cannot play now opens its sheet`() {
        val notStarted = BroadcastStatus.StartsAt(start, opens = opens, endsAt = end)
        val notOpen = BroadcastStatus.UntimedNotOpen(day, BroadcastStatus.Untimed.Kind.TimeTbd, opens = opens, endsAt = end)

        listOf(notStarted, notOpen).forEach { status ->
            assertEquals("$status", RowTap.GameDetails, rowTap(game(status), loadedId = null, now = beforeOpening))
            assertEquals("$status", RowTap.ShowDetails, rowTap(show(status), loadedId = "another", now = beforeOpening))
        }
        // Nothing to play: on air, or finished, with no stream.
        listOf(onAir, BroadcastStatus.Final(end)).forEach { status ->
            assertEquals("$status", RowTap.GameDetails, rowTap(game(status, streamUrl = null), loadedId = null, now = start))
            assertEquals("$status", RowTap.ShowDetails, rowTap(show(status, streamUrl = null), loadedId = null, now = start))
        }
    }

    @Test
    fun `a replay plays, or opens the player once loaded, and with nothing to play is no tap`() {
        val replay = BroadcastStatus.Replay(start)

        assertEquals(RowTap.Play, rowTap(game(replay), loadedId = null, now = end))
        assertEquals(RowTap.OpenPlayer, rowTap(game(replay), loadedId = "row", now = end))
        assertNull(rowTap(game(replay, streamUrl = null), loadedId = null, now = end))
    }

    @Test
    fun `each tap is named for what it does, as a screen reader says it`() {
        assertEquals(
            listOf("play", "open the player", "see game details", "see show details"),
            listOf(RowTap.Play, RowTap.OpenPlayer, RowTap.GameDetails, RowTap.ShowDetails).map(RowTap::label),
        )
    }

    private fun game(status: BroadcastStatus, streamUrl: String? = STREAM): Matchup = row(status, streamUrl, away = Side("Tulane", logoUrl = null, score = null))

    private fun show(status: BroadcastStatus, streamUrl: String? = STREAM): Matchup = row(status, streamUrl, away = null)

    private fun row(status: BroadcastStatus, streamUrl: String?, away: Side?): Matchup = Matchup(
        id = "row",
        title = "Rhode Island MBB vs. Tulane",
        home = Side("Rhode Island", logoUrl = null, score = null),
        away = away,
        sport = null,
        status = status,
        streamUrl = streamUrl,
        sourceUids = emptyList(),
        genderedSport = null,
        conference = null,
        school = null,
        crew = "Rhode Island crew",
        game = null,
        crews = listOf(Crew("crew", label = "Tulane crew", school = null, status = status, streamUrl = STREAM)),
        carriesGame = true,
        feedKey = null,
        gameScore = null,
    )
}
