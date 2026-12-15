package app.sideline.radio.core

import app.sideline.radio.core.SurfaceEvent.Lists
import app.sideline.radio.core.SurfaceEvent.Shown
import app.sideline.radio.core.SurfaceEvent.Woke
import app.sideline.radio.data.Chip
import app.sideline.radio.data.api.Alternate
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.Team
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.feedKey
import app.sideline.radio.data.sportOf
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.rules.LoadEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** What the surfaces list, the one wake worked out from it, and the rows whose live scores they want. */
@OptIn(ExperimentalCoroutinesApi::class)
class SurfacesTest {

    private val start = CoreState(now = Instant.parse("2026-12-12T17:00:00Z"))

    // Opens 18:30Z, its game starts 19:30Z, it ends 00:00Z.
    private val okState = game("okstate", sport = "mbball", opens = "2026-12-12T18:30:00Z", start = "2026-12-12T19:30:00Z", ends = "2026-12-13T00:00:00Z")

    // Opens 18:00Z, its game starts 20:00Z, it ends 23:00Z.
    private val toledo = game("toledo", sport = "wbball", opens = "2026-12-12T18:00:00Z", start = "2026-12-12T20:00:00Z", ends = "2026-12-12T23:00:00Z")

    @Test
    fun `a surface on screen wakes the core at the next change of its rows, and again at each one after`() {
        val turns = start.turns(Lists(1, Listed.Own(listOf(okState, toledo))) to null, Shown(1, shown = true) to null, Woke to at("2026-12-12T18:00:00.001Z"), Woke to at("2026-12-12T18:30:00.001Z"))
        assertEquals("listed, not shown", emptyList<CoreStep>(), turns[0].steps)
        assertEquals("Toledo opens", listOf(CoreStep.WakeAt(at("2026-12-12T18:00:00Z"))), turns[1].steps)
        assertEquals("Oklahoma State opens", listOf(CoreStep.WakeAt(at("2026-12-12T18:30:00Z"))), turns[2].steps)
        assertEquals("Oklahoma State's game starts", listOf(CoreStep.WakeAt(at("2026-12-12T19:30:00Z"))), turns[3].steps)
        assertEquals(at("2026-12-12T19:30:00Z"), turns[3].state.wakeAt)
    }

    @Test
    fun `a wake that comes early waits again for the same moment`() {
        val shown = start.then(Lists(1, Listed.Own(listOf(okState))), Shown(1, shown = true))
        assertEquals(listOf(CoreStep.WakeAt(at("2026-12-12T18:30:00Z"))), reduce(shown, Woke, at("2026-12-12T18:29:59Z")).steps)
    }

    @Test
    fun `a crew of a row changing wakes the core, as the row shows its crews' statuses`() {
        // Oklahoma State's game, linked to its Spanish call, which opens at 18:10Z: before the broadcast itself, at 18:30Z.
        val itself = Alternate(contentUid = "okstate", publishDate = okState.publishDate, expireDate = okState.expireDate, isLive = true)
        val spanish = Alternate(contentUid = "okstate-es", title = "Oklahoma State - Spanish", publishDate = at("2026-12-12T18:10:00Z"), expireDate = okState.expireDate, isLive = true)
        val shown = start.then(Lists(1, Listed.Own(listOf(okState.copy(alternates = listOf(itself, spanish))))), Shown(1, shown = true))
        assertEquals(at("2026-12-12T18:10:00Z"), shown.wakeAt)
    }

    @Test
    fun `a game whose broadcast ended before it started wakes the core when it starts, as its row turns to on air`() {
        // Toledo's broadcast cut to a minute after it opens at 18:00Z; its game still starts at 20:00Z.
        val cut = toledo.copy(expireDate = at("2026-12-12T18:01:00Z"))
        val shown = start.copy(now = at("2026-12-12T18:30:00Z")).then(Lists(1, Listed.Own(listOf(cut))), Shown(1, shown = true))
        assertEquals(at("2026-12-12T20:00:00Z"), shown.wakeAt)
    }

    @Test
    fun `Search wakes the core when a broadcast of today's list, which lends it logos, ends`() {
        val shown = start.answeredToday(okState, toledo).showing(Listed.Found(emptyList()), now = at("2026-12-12T22:00:00Z"))
        assertEquals("Toledo's broadcast ends", at("2026-12-12T23:00:00Z"), shown.wakeAt)
    }

    @Test
    fun `Search wakes the core when today's list grows too old to lend it logos`() {
        // Answered at 17:00:03Z, it stands in for twelve hours.
        val shown = start.answeredToday(okState, toledo).showing(Listed.Found(emptyList()), now = at("2026-12-13T01:00:00Z"))
        assertEquals(at("2026-12-13T05:00:03Z"), shown.wakeAt)
    }

    @Test
    fun `a surface on screen wakes the core as a day starts where the listener is, as the days it names move on`() {
        val chicago = TimeZone.of("America/Chicago")
        // Nothing listed changes with time: Oklahoma State's broadcast ended at 00:00Z, 18:00 in Chicago.
        val shown = start.copy(zone = chicago).showing(Listed.Own(listOf(okState)), now = at("2026-12-13T01:00:00Z"))
        assertEquals("Chicago's midnight", at("2026-12-13T06:00:00Z"), shown.wakeAt)
        val woke = reduce(shown, Woke, at("2026-12-13T06:00:00.001Z"))
        assertEquals("the next one", listOf(CoreStep.WakeAt(at("2026-12-14T06:00:00Z"))), woke.steps)
    }

    @Test
    fun `Upcoming wakes the core as a row on air passes the start of one whose broadcast opens after its game starts`() {
        // On air since 16:30Z, so listed at the time the rows are made; Baylor's game starts at 18:00Z, its broadcast opens at 18:30Z.
        val kansas = game("kansas", sport = "mbball", opens = "2026-12-12T16:00:00Z", start = "2026-12-12T16:30:00Z", ends = "2026-12-12T20:00:00Z")
        val baylor = game("baylor", sport = "mbball", opens = "2026-12-12T18:30:00Z", start = "2026-12-12T18:00:00Z", ends = "2026-12-12T21:00:00Z")
        val week = start.then(
            CoreEvent.Attached(Host.Screen),
            CatalogEvent.Needed(CatalogList.Week),
            CatalogEvent.WeekFetched(1, LoadEvent.Arrived(Scheduled(listOf(kansas, baylor), listedUntil = null))),
        )
        val shown = week.showing(Listed.Live(LiveDay.Upcoming, todayChip = null, weekChip = null), now = at("2026-12-12T17:10:00Z"))
        assertEquals(at("2026-12-12T18:00:00Z"), shown.wakeAt)
    }

    @Test
    fun `nothing on screen wakes nothing and follows nothing, and a surface that leaves the screen or goes cancels its wake`() {
        val listed = start.then(Lists(1, Listed.Own(listOf(okState))), Lists(2, Listed.Own(listOf(toledo))), Shown(2, shown = true))
        assertEquals(at("2026-12-12T18:00:00Z"), listed.wakeAt)
        assertEquals(listOf(CoreStep.WakeAt(null)), reduce(listed, Shown(2, shown = false), listed.now).steps)
        val gone = reduce(listed, Lists(2, listed = null), listed.now)
        assertEquals(listOf(CoreStep.WakeAt(null)), gone.steps)
        assertEquals(emptySet<Int>(), gone.state.shown)
        assertEquals(emptyList<Any>(), gone.state.followed.rows)
    }

    @Test
    fun `the rows followed are those the surfaces on screen want the scores of, made at the time without the board`() {
        val shown = start.then(Lists(1, Listed.Own(listOf(okState))), Lists(2, Listed.Own(listOf(toledo))), Shown(1, shown = true))
        assertEquals(listOf("okstate"), shown.followed.rows.map { row -> row.id })
        val both = shown.then(Shown(2, shown = true))
        assertEquals(listOf("okstate", "toledo"), both.followed.rows.map { row -> row.id })
    }

    @Test
    fun `a list whose scores are not wanted still wakes the core, and its rows are followed again once they are`() {
        val off = start.then(Lists(1, Listed.Own(listOf(okState), wantsScores = false)), Shown(1, shown = true))
        assertEquals(at("2026-12-12T18:30:00Z"), off.wakeAt)
        assertEquals(emptyList<Any>(), off.followed.rows)
        val on = off.then(Lists(1, Listed.Own(listOf(okState))))
        assertEquals(listOf("okstate"), on.followed.rows.map { row -> row.id })
    }

    @Test
    fun `drive mode follows today's list as the catalog holds it, and Live the day it shows, as its chip keeps it`() {
        val womens = Chip.SportChip(checkNotNull(sportOf("wbball")))
        val week = listOf(game("kansas", sport = "mbball", opens = "2026-12-13T00:30:00Z", start = "2026-12-13T01:00:00Z", ends = "2026-12-13T04:00:00Z"))
        val catalog = start.then(
            CoreEvent.Attached(Host.Screen),
            CatalogEvent.Needed(CatalogList.Today),
            CatalogEvent.TodayFetched(1, LoadEvent.Arrived(listOf(okState, toledo))),
            CatalogEvent.Needed(CatalogList.Week),
            CatalogEvent.WeekFetched(2, LoadEvent.Arrived(Scheduled(week, listedUntil = null))),
        )
        val drive = catalog.then(Lists(1, Listed.Today), Shown(1, shown = true))
        assertEquals(listOf("okstate", "toledo"), drive.followed.rows.map { row -> row.id })
        val live = catalog.then(Lists(2, Listed.Live(LiveDay.Today, todayChip = womens, weekChip = null)), Shown(2, shown = true))
        assertEquals(listOf("toledo"), live.followed.rows.map { row -> row.id })
        assertEquals("Live wakes for the week too", at("2026-12-12T18:00:00Z"), live.wakeAt)
        val upcoming = live.then(Lists(2, Listed.Live(LiveDay.Upcoming, todayChip = womens, weekChip = null)))
        assertEquals(listOf("kansas"), upcoming.followed.rows.map { row -> row.id })
    }

    @Test
    fun `a change of the board, the stars or the player leaves the wake and the rows followed as they were, while what plays has no change of its own`() {
        val shown = start.then(Lists(1, Listed.Own(listOf(okState))), Shown(1, shown = true))
        val later = shown.now.plus(1.seconds)
        val turns = mapOf(
            "the board" to shown.boardTurn(Board(cannotConnect = true), later),
            "the stars" to reduce(shown, CoreEvent.StarsRead(setOf("oas-okstate")), later),
            // The catalog does not hold it, and the item's own facts give it no change.
            "the player" to reduce(shown, CoreEvent.PlayerChanged(NowPlaying(loaded("okstate"))), later),
        )
        for ((changed, turn) in turns) {
            assertEquals(changed, emptyList<CoreStep>(), turn.steps)
            assertSame(changed, shown.followed, turn.state.followed)
        }
    }

    @Test
    fun `the game played live is followed while the player is set to play it, whatever is on screen, and the rows beside it`() {
        val key = checkNotNull(feedKey(sport = "mbball", start = at("2026-12-12T19:30:00Z"), home = "okstate", away = "Opponent"))
        val live = loaded("okstate").copy(feedKey = key)
        val playing = start.then(CoreEvent.PlayerChanged(NowPlaying(live, status = NowPlaying.Status.Playing, wantsAudio = true)))
        assertEquals(Followed(playing = key), playing.followed)
        val paused = playing.then(CoreEvent.PlayerChanged(NowPlaying(live, status = NowPlaying.Status.Paused)))
        assertEquals("paused", Followed(), paused.followed)
        // A call holds it back, and the player is still set to play it.
        val held = playing.then(CoreEvent.PlayerChanged(NowPlaying(live, status = NowPlaying.Status.Paused, wantsAudio = true)))
        assertSame("held back", playing.followed, held.followed)
        val replay = start.then(CoreEvent.PlayerChanged(NowPlaying(live.copy(isLive = false), status = NowPlaying.Status.Playing, wantsAudio = true)))
        assertEquals("a replay", Followed(), replay.followed)
        val shown = playing.then(Lists(1, Listed.Own(listOf(toledo))), Shown(1, shown = true))
        assertEquals(listOf("toledo"), shown.followed.rows.map { row -> row.id })
        assertEquals(key, shown.followed.playing)
        assertEquals("the service ends", Followed(rows = shown.followed.rows), shown.then(CoreEvent.PlayerChanged(NowPlaying())).followed)
    }

    @Test
    fun `what plays wakes the core as its phase changes, as its row would, and reads on air from its game's start`() {
        val turns = start.answeredToday(okState).turns(
            CoreEvent.PlayerChanged(NowPlaying(loaded("okstate"), status = NowPlaying.Status.Playing)) to at("2026-12-12T19:00:00Z"),
            Woke to at("2026-12-12T19:30:00.001Z"),
            CoreEvent.PlayerChanged(NowPlaying()) to null,
        )
        assertEquals("its game starts", listOf(CoreStep.WakeAt(at("2026-12-12T19:30:00Z"))), turns[0].steps)
        assertEquals(NowPlaying.Status.Pregame, nowPlaying(turns[0].state).status)
        assertEquals("its broadcast ends", listOf(CoreStep.WakeAt(at("2026-12-13T00:00:00Z"))), turns[1].steps)
        assertEquals(NowPlaying.Status.Playing, nowPlaying(turns[1].state).status)
        assertEquals("nothing loaded", listOf(CoreStep.WakeAt(null)), turns[2].steps)
    }

    @Test
    fun `the waker posts a wake a millisecond after the moment named, and a newer step replaces the wait`() = runTest {
        val woke = mutableListOf<Long>()
        val clock = Clock { Instant.fromEpochMilliseconds(currentTime) }
        val waker = Waker(backgroundScope, clock) { event -> if (event == Woke) woke += currentTime }
        waker.perform(CoreStep.WakeAt(Instant.fromEpochMilliseconds(1_000)))
        advanceTimeBy(500)
        waker.perform(CoreStep.WakeAt(Instant.fromEpochMilliseconds(2_000)))
        advanceTimeBy(1_600)
        runCurrent()
        assertEquals(listOf(2_001L), woke)
        waker.perform(CoreStep.WakeAt(Instant.fromEpochMilliseconds(3_000)))
        waker.perform(CoreStep.WakeAt(null))
        advanceTimeBy(5_000)
        assertEquals(listOf(2_001L), woke)
    }

    private fun game(id: String, sport: String, opens: String, start: String, ends: String) = ContentItem(
        contentUid = id,
        type = "av",
        publishDate = Instant.parse(opens),
        expireDate = Instant.parse(ends),
        isLive = true,
        sources = listOf(Source(sourceUid = "oas-$id", name = id)),
        game = Game(sportGlobalShortname = sport, opponent = Team(name = "Opponent"), dateInfo = DateInfo(startDateTime = Instant.parse(start))),
    )

    /** [events] applied in order from this state, each at the time it carries or a second after the last. */
    private fun CoreState.turns(vararg events: Pair<CoreEvent, Instant?>): List<CoreTurn> = events.toList().runningFold(CoreTurn(this)) { turn, (event, at) ->
        reduce(turn.state, event, at ?: turn.state.now.plus(1.seconds))
    }.drop(1)

    private fun CoreState.then(vararg events: CoreEvent): CoreState = turns(*events.map { event -> event to null }.toTypedArray()).last().state

    private fun at(instant: String): Instant = Instant.parse(instant)

    /** With [items] as today's list, answered three seconds on. */
    private fun CoreState.answeredToday(vararg items: ContentItem): CoreState = then(
        CoreEvent.Attached(Host.Screen),
        CatalogEvent.Needed(CatalogList.Today),
        CatalogEvent.TodayFetched(1, LoadEvent.Arrived(items.toList())),
    )

    /** Surface 1 listing [listed] at [now], then on screen a second later. */
    private fun CoreState.showing(listed: Listed, now: Instant): CoreState = turns(Lists(1, listed) to now, Shown(1, shown = true) to null).last().state
}
