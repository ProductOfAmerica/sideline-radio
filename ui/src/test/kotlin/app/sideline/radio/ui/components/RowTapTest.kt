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

/** What a tap on a broadcast row does: what can play now plays, any other game or show opens its sheet. */
class RowTapTest {

    private val start = Instant.parse("2026-12-12T19:00:00Z")
    private val end = Instant.parse("2026-12-12T21:30:00Z")
    private val onAir = BroadcastStatus.OnAir(end)

    @Test
    fun `a broadcast on air plays, and opens the player once it is the one loaded, by its id or a crew's`() {
        assertEquals(RowTap.Play, rowTap(game(onAir), loadedId = null))
        assertEquals(RowTap.Play, rowTap(game(onAir), loadedId = "another"))
        assertEquals(RowTap.OpenPlayer, rowTap(game(onAir), loadedId = "row"))
        assertEquals(RowTap.OpenPlayer, rowTap(game(onAir), loadedId = "crew"))
        assertEquals(RowTap.Play, rowTap(show(onAir), loadedId = null))
    }

    @Test
    fun `an open pregame plays as a broadcast on air does`() {
        val pregame = BroadcastStatus.Pregame(start, end)

        assertEquals(RowTap.Play, rowTap(game(pregame), loadedId = null))
        assertEquals(RowTap.OpenPlayer, rowTap(game(pregame), loadedId = "row"))
    }

    @Test
    fun `a game or show not started, finished or with no clock time opens its sheet, loaded or not`() {
        val notStarted = BroadcastStatus.StartsAt(start, opens = start, endsAt = end)
        val final = BroadcastStatus.Final(end)
        val day = LocalDate(2026, 12, 12)
        val untimed = listOf(
            BroadcastStatus.UntimedNotOpen(day, BroadcastStatus.Untimed.Kind.TimeTbd, opens = start, endsAt = end),
            BroadcastStatus.UntimedOpen(day, BroadcastStatus.Untimed.Kind.AllDay, endsAt = end),
        )

        (listOf(notStarted, final) + untimed).forEach { status ->
            assertEquals("$status", RowTap.GameDetails, rowTap(game(status), loadedId = null))
            assertEquals("$status", RowTap.GameDetails, rowTap(game(status), loadedId = "row"))
            assertEquals("$status", RowTap.ShowDetails, rowTap(show(status), loadedId = null))
        }
    }

    @Test
    fun `a broadcast on air with nothing to play opens its sheet`() {
        assertEquals(RowTap.GameDetails, rowTap(game(onAir, streamUrl = null), loadedId = null))
        assertEquals(RowTap.ShowDetails, rowTap(show(onAir, streamUrl = null), loadedId = null))
    }

    @Test
    fun `a replay plays, or opens the player once loaded, and with nothing to play is no tap`() {
        val replay = BroadcastStatus.Replay(start)

        assertEquals(RowTap.Play, rowTap(game(replay), loadedId = null))
        assertEquals(RowTap.OpenPlayer, rowTap(game(replay), loadedId = "row"))
        assertNull(rowTap(game(replay, streamUrl = null), loadedId = null))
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

    private companion object {
        const val STREAM = "https://example.com/stream"
    }
}
