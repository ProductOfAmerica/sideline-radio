package app.sideline.radio.widget

import app.sideline.radio.core.CatalogEvent
import app.sideline.radio.core.CatalogList
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.CoreStep
import app.sideline.radio.core.CoreTurn
import app.sideline.radio.core.KeptToday
import app.sideline.radio.core.KeptWidget
import app.sideline.radio.core.Listed
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Picked
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.Snapshot
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.Switches
import app.sideline.radio.core.WidgetEvent
import app.sideline.radio.core.WidgetStep
import app.sideline.radio.core.boardTurn
import app.sideline.radio.core.gameTimeDue
import app.sideline.radio.core.gameTimeRuns
import app.sideline.radio.core.reduce
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.SILENCE
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.liveList
import app.sideline.radio.data.scores.okState
import app.sideline.radio.data.scores.okStateFacts
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.playback.loaded
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val FITS = 20
private const val SURFACE = 1
private val MENS = topicsOf("mbball").single()
private val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "2:10 - 2nd", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "60"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "58")))
private val okStateItem = loaded(OK_STATE, isLive = true)
private val other = inPlay.copy(uid = "s:40~l:41~e:401", teams = listOf(FeedTeam(id = "2", location = "Auburn", shortDisplayName = "Auburn", abbreviation = "AUB", score = "41"), FeedTeam(id = "333", location = "Alabama", shortDisplayName = "Alabama", abbreviation = "ALA", score = "39")))

/** The widget's plan as the core works it out: the events it takes and the steps it hands the device, one test per rule of the widget and the game-time service. */
class WidgetPlanTest {

    // Five broadcasts on air at 19:45Z, Oklahoma State v Oklahoma among them, its game started at 19:30Z.
    private val at = Instant.parse("2026-12-12T19:45:00Z")
    private val zone = TimeZone.of("America/Chicago")

    private val CoreTurn.widgetSteps: List<WidgetStep> get() = steps.filterIsInstance<WidgetStep>()

    private val CoreTurn.persisted: List<Snapshot> get() = steps.filterIsInstance<CoreStep.Persist>().map(CoreStep.Persist::snapshot)

    private val CoreState.drawn: WidgetContent get() = checkNotNull(widget.drawn) { "Not drawn" }.content

    @Test
    fun `the widget's events and the changes it follows never ask the server, whatever the hosts`() {
        val placed = placed()
        val turns = listOf(
            placed.turn(WidgetEvent.Asked(fits = FITS)),
            placed.turn(WidgetEvent.Showed(rows = 3)),
            placed.boardTurn(board(inPlay), at),
            readIn().turn(WidgetEvent.Placed(placed = true, fits = FITS)),
            placed.turn(WidgetEvent.Removed),
        )
        assertTrue(turns.flatMap(CoreTurn::steps).none { step -> step is CoreStep.Fetch })
        // Its rows come from the copy of today's list kept on this device.
        assertTrue(rows(placed.then(WidgetEvent.Asked(fits = FITS)).drawn).any { row -> row.id == OK_STATE })
    }

    @Test
    fun `never answered, answered an earlier day or over twelve hours ago, and answered today with nothing left are told apart`() {
        fun drawnWith(answered: Instant?, items: List<ContentItem> = liveList()) = readIn(answered = answered, items = items).then(WidgetEvent.Asked(fits = FITS)).drawn
        assertEquals(WidgetContent.NothingSaved, drawnWith(answered = null))
        // 14:00 the day before in Chicago.
        assertEquals(WidgetContent.OutOfDate, drawnWith(answered = Instant.parse("2026-12-11T20:00:00Z")))
        // 01:44 today in Chicago: too old to stand in, though answered today.
        assertEquals(WidgetContent.OutOfDate, drawnWith(answered = at.minus((12 * 3600 + 1).seconds)))
        assertEquals(WidgetContent.NothingOn, drawnWith(answered = at.minus(600.seconds), items = emptyList()))
    }

    @Test
    fun `a starred team's finished game goes after the games still on air or to come`() {
        val okStateTeam = okState(at).sourceUids.toSet()
        val final = okStateGame().copy(phase = Phase.Post, shortDetail = "Final", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "71"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "64")))
        val drawn = rows(placed(stars = okStateTeam).boardTurn(board(final), at).state.drawn)
        assertEquals(OK_STATE, drawn.last().id)
        assertTrue(drawn.last().status is BroadcastStatus.Final)
        assertTrue(drawn.dropLast(1).none { row -> row.status is BroadcastStatus.Final })
    }

    @Test
    fun `a change draws the widget again only when a row a layout of it showed reads otherwise, a larger layout draws the rows it then shows, and the system's ask makes the rows again at its time`() {
        // Before its first draw in this process, any change draws it.
        assertEquals(listOf<WidgetStep>(WidgetStep.Draw), placed().boardTurn(board(inPlay), at).widgetSteps.filter { it == WidgetStep.Draw })

        val asked = placed().turn(WidgetEvent.Asked(fits = FITS))
        assertTrue("Glance draws it as it asks", WidgetStep.Draw !in asked.widgetSteps)
        val okStateAt = rows(asked.state.drawn).indexOfFirst { row -> row.id == OK_STATE }
        assertTrue(okStateAt > 0)
        val above = asked.state.then(WidgetEvent.Showed(rows = okStateAt))

        // Oklahoma State's game, in the row below the last it shows.
        val scored = above.boardTurn(board(inPlay), at)
        assertTrue(WidgetStep.Draw !in scored.widgetSteps)
        assertEquals("what it draws stays", asked.state.widget.drawn, scored.state.widget.drawn)

        // A layout that shows that row too draws it as the board has it now.
        val larger = scored.state.turn(WidgetEvent.Showed(rows = okStateAt + 1))
        assertTrue(WidgetStep.Draw in larger.widgetSteps)
        assertEquals(ScoreState.Current("2:10 - 2nd"), rows(larger.state.drawn)[okStateAt].gameScore?.state)

        // Its clock, now in a row shown; another game, in no row.
        assertTrue(WidgetStep.Draw in larger.state.boardTurn(board(inPlay.copy(shortDetail = "1:58 - 2nd")), at).widgetSteps)
        assertTrue(WidgetStep.Draw !in larger.state.boardTurn(board(inPlay, other), at).widgetSteps)

        // Made smaller, it still counts the row it showed.
        val smaller = larger.state.then(WidgetEvent.Showed(rows = okStateAt))
        assertTrue(WidgetStep.Draw in smaller.boardTurn(board(inPlay.copy(shortDetail = "1:40 - 2nd")), at).widgetSteps)

        // Asked a minute later, the rows are made at that time.
        assertEquals(at.plus(60.seconds), larger.state.turn(WidgetEvent.Asked(fits = FITS), at.plus(60.seconds)).state.widget.drawn?.at)
    }

    @Test
    fun `what plays draws the widget again only when it marks another of the rows a layout showed, and an ask draws what plays then`() {
        val asked = placed().then(WidgetEvent.Asked(fits = FITS))
        assertEquals(null, asked.widget.drawn?.playing)
        val okStateAt = rows(asked.drawn).indexOfFirst { row -> row.id == OK_STATE }
        val shown = asked.then(WidgetEvent.Showed(rows = okStateAt + 1))

        val heard = shown.turn(player(NowPlaying.Status.Playing))
        assertTrue(WidgetStep.Draw in heard.widgetSteps)
        assertEquals(OK_STATE, heard.state.widget.drawn?.playing)
        val paused = heard.state.turn(player(NowPlaying.Status.Paused))
        assertTrue(WidgetStep.Draw in paused.widgetSteps)
        assertEquals(null, paused.state.widget.drawn?.playing)

        // In a row below the last it shows, or in none.
        assertTrue(WidgetStep.Draw !in asked.then(WidgetEvent.Showed(rows = okStateAt)).turn(player(NowPlaying.Status.Playing)).widgetSteps)
        assertTrue(WidgetStep.Draw !in shown.turn(CoreEvent.PlayerChanged(NowPlaying(loaded("an-episode"), status = NowPlaying.Status.Playing))).widgetSteps)

        assertEquals(OK_STATE, heard.state.then(WidgetEvent.Asked(fits = FITS)).widget.drawn?.playing)
    }

    @Test
    fun `a broadcast playing in its pregame is marked already, so the time alone taking it out of its pregame draws nothing`() {
        // Oklahoma State's broadcast opened at 18:30Z, and its game starts at 19:30Z.
        val pregame = Instant.parse("2026-12-12T19:20:00Z")
        val start = Instant.parse("2026-12-12T19:30:00Z")
        val asked = placed(now = pregame).then(WidgetEvent.Asked(fits = FITS))
        val shown = asked.then(WidgetEvent.Showed(rows = rows(asked.drawn).indexOfFirst { row -> row.id == OK_STATE } + 1))

        val heard = shown.copy(picked = Picked(okStateItem, okStateFacts())).then(player(NowPlaying.Status.Playing))
        assertEquals("in its pregame its audio plays, so its ring pauses it", OK_STATE, heard.widget.drawn?.playing)
        val woke = heard.turn(SurfaceEvent.Woke, at = start)
        assertTrue(WidgetStep.Draw !in woke.widgetSteps)
        assertEquals(OK_STATE, woke.state.widget.drawn?.playing)
    }

    @Test
    fun `a rebuffer keeps the ring of what plays and draws nothing`() {
        val asked = placed().then(WidgetEvent.Asked(fits = FITS))
        val shown = asked.then(WidgetEvent.Showed(rows = rows(asked.drawn).indexOfFirst { row -> row.id == OK_STATE } + 1))
        val heard = shown.turn(player(NowPlaying.Status.Playing)).state

        val rebuffering = heard.turn(player(NowPlaying.Status.Loading))
        assertTrue(WidgetStep.Draw !in rebuffering.widgetSteps)
        assertEquals(OK_STATE, rebuffering.state.widget.drawn?.playing)
        assertTrue(WidgetStep.Draw !in rebuffering.state.turn(player(NowPlaying.Status.Playing)).widgetSteps)
    }

    @Test
    fun `the next redraw is at the next change of a row, or SILENCE after each change of a current score, the ones that draw nothing included`() {
        val quiet = placed().turn(WidgetEvent.Asked(fits = FITS))
        // Florida's broadcast ends first.
        assertEquals(listOf(WidgetStep.RedrawAt(Instant.parse("2026-12-12T21:30:00Z"), exact = true)), quiet.widgetSteps.filterIsInstance<WidgetStep.RedrawAt>())

        val heard = quiet.state.boardTurn(board(inPlay), at.plus(5.seconds))
        assertEquals(listOf(WidgetStep.RedrawAt(at.plus(5.seconds) + SILENCE, exact = true)), heard.widgetSteps.filterIsInstance<WidgetStep.RedrawAt>())
        // Shown in no row a layout showed: nothing is drawn, and the redraw still moves on.
        val again = heard.state.boardTurn(board(inPlay.copy(shortDetail = "1:58 - 2nd")), at.plus(20.seconds))
        assertTrue(WidgetStep.Draw !in again.widgetSteps)
        assertEquals(listOf(WidgetStep.RedrawAt(at.plus(20.seconds) + SILENCE, exact = true)), again.widgetSteps.filterIsInstance<WidgetStep.RedrawAt>())

        // A process started by something else after the redraw it kept was due draws it then; before, it waits for it.
        fun started(redrawAt: Instant) = CoreState(now = at, zone = zone).then(
            CoreEvent.StarsRead(emptySet()),
            CoreEvent.SwitchesRead(Switches(scores = true, tipOffReminders = false)),
            ReminderEvent.ExactAlarms(true),
            CoreEvent.SnapshotRead(Snapshot(today = KeptToday(liveList(), at.minus(600.seconds)), widget = KeptWidget(redrawAt = redrawAt))),
        ).turn(WidgetEvent.Placed(placed = true, fits = FITS))
        assertTrue(WidgetStep.Draw in started(redrawAt = at.minus(60.seconds)).widgetSteps)
        assertTrue(WidgetStep.Draw !in started(redrawAt = at.plus(60.seconds)).widgetSteps)
    }

    @Test
    fun `the redraw is on time with exact alarms, and within a window without them`() {
        assertEquals(listOf(true), placed().turn(WidgetEvent.Asked(fits = FITS)).widgetSteps.filterIsInstance<WidgetStep.RedrawAt>().map(WidgetStep.RedrawAt::exact))
        assertEquals(listOf(false), placed(exact = false).turn(WidgetEvent.Asked(fits = FITS)).widgetSteps.filterIsInstance<WidgetStep.RedrawAt>().map(WidgetStep.RedrawAt::exact))
    }

    @Test
    fun `the games drawn are kept without their clocks and written when a game's phase or the minute changes, a score with them, and a process started again draws them as of`() {
        val asked = placed().then(WidgetEvent.Asked(fits = FITS))
        val first = asked.boardTurn(board(inPlay), at)
        val kept = mapOf(MENS to LastSeen(listOf(inPlay.copy(shortDetail = "")), at))
        assertEquals(listOf(kept), first.persisted.map { snapshot -> snapshot.widget.drawn })

        // The clock, and the topic current later in the same minute.
        assertEquals(emptyList<Snapshot>(), first.state.boardTurn(board(inPlay.copy(shortDetail = "1:58 - 2nd")), at.plus(20.seconds)).persisted)
        // A score, kept but not written alone.
        val basket = inPlay.copy(teams = listOf(inPlay.teams[0].copy(score = "62"), inPlay.teams[1]))
        val scored = first.state.boardTurn(board(basket), at.plus(30.seconds))
        assertEquals(mapOf(MENS to LastSeen(listOf(basket.copy(shortDetail = "")), at.plus(30.seconds))), scored.state.widget.kept)
        assertEquals(emptyList<Snapshot>(), scored.persisted)
        // The next minute writes it, with the time it was current.
        val minute = scored.state.boardTurn(board(basket.copy(shortDetail = "1:02 - 2nd")), at.plus(61.seconds))
        assertEquals(listOf(mapOf(MENS to LastSeen(listOf(basket.copy(shortDetail = "")), at.plus(61.seconds)))), minute.persisted.map { snapshot -> snapshot.widget.drawn })
        // The game ending writes at once.
        val over = basket.copy(phase = Phase.Post, shortDetail = "Final")
        assertEquals(listOf(Phase.Post), minute.state.boardTurn(board(over), at.plus(70.seconds)).persisted.map { snapshot -> snapshot.widget.drawn.getValue(MENS).events.single().phase })

        // Killed, and started again by the system's ask before the redraw kept is due, asked before what the rows are made
        // from is read in: no board yet.
        val restartedAt = at.plus(80.seconds)
        assertTrue(checkNotNull(minute.persisted.single().widget.redrawAt) > restartedAt)
        val restarted = CoreState(now = restartedAt, zone = zone).then(
            WidgetEvent.Asked(fits = FITS),
            CoreEvent.StarsRead(emptySet()),
            CoreEvent.SwitchesRead(Switches(scores = true, tipOffReminders = false)),
            ReminderEvent.ExactAlarms(true),
            CoreEvent.SnapshotRead(minute.persisted.single()),
        )
        val okStateRow = rows(restarted.drawn).single { row -> row.id == OK_STATE }
        assertEquals(ScoreState.AsOf(at.plus(61.seconds)), okStateRow.gameScore?.state)
        assertEquals("62", okStateRow.gameScore?.home)
    }

    @Test
    fun `with exact alarms refused no game-time alarm is set, and the app on screen finds the service due`() {
        val okStateTeam = okState(at).sourceUids.toSet()
        val before = Instant.parse("2026-12-12T19:00:00Z")
        val refused = placed(now = before, stars = okStateTeam, exact = false).turn(WidgetEvent.Asked(fits = FITS))
        assertEquals(listOf(WidgetStep.GameTimeAt(null)), refused.widgetSteps.filterIsInstance<WidgetStep.GameTimeAt>())
        // Oklahoma State's game in play, the switch on and a widget placed; and not with the switch off, or with no widget.
        assertTrue(gameTimeDue(placed()))
        assertTrue(!gameTimeDue(placed(scores = false)))
        assertTrue(!gameTimeDue(readIn()))
    }

    @Test
    fun `the game-time service runs while a game of the widget's wants its scores with the switch on, and lets the socket go while the display is off`() {
        val listing = { state: CoreState, on: Boolean -> state.then(SurfaceEvent.Lists(SURFACE, Listed.Widget(wantsScores = on)), SurfaceEvent.Shown(SURFACE, shown = true)) }
        assertEquals(true, gameTimeRuns(listing(placed(), true), SURFACE))
        assertEquals(false, gameTimeRuns(listing(placed(scores = false), true), SURFACE))
        assertEquals(null, gameTimeRuns(placed(), SURFACE))
        assertEquals(null, gameTimeRuns(listing(CoreState(now = at), true), SURFACE))
        // None of its games wants scores.
        assertEquals(false, gameTimeRuns(listing(readIn(items = emptyList()), true), SURFACE))

        val displayOn = listing(placed(), true)
        val displayOff = listing(placed(), false)
        assertTrue(displayOn.followed.rows.any { row -> row.id == OK_STATE })
        assertEquals(emptyList<Matchup>(), displayOff.followed.rows)
        assertNotEquals("its rows still wake the core", null, displayOff.wakeAt)
    }

    @Test
    fun `only a starred team's game sets the game-time alarm, at its start`() {
        val before = Instant.parse("2026-12-12T19:00:00Z")
        val okStateTeam = okState(at).sourceUids.toSet()
        assertEquals(listOf(WidgetStep.GameTimeAt(Instant.parse("2026-12-12T19:30:00Z"))), placed(now = before, stars = okStateTeam).turn(WidgetEvent.Asked(fits = FITS)).widgetSteps.filterIsInstance<WidgetStep.GameTimeAt>())
        assertEquals(listOf(WidgetStep.GameTimeAt(null)), placed(now = before).turn(WidgetEvent.Asked(fits = FITS)).widgetSteps.filterIsInstance<WidgetStep.GameTimeAt>())
    }

    @Test
    fun `removing the last widget cancels its alarms, lets the service stop, and nothing more is drawn`() {
        val listed = placed().then(SurfaceEvent.Lists(SURFACE, Listed.Widget(wantsScores = true)), SurfaceEvent.Shown(SURFACE, shown = true), WidgetEvent.Asked(fits = FITS))
        assertEquals(true, gameTimeRuns(listed, SURFACE))
        val removed = listed.turn(WidgetEvent.Removed)
        assertEquals(listOf(WidgetStep.RedrawAt(null, exact = false), WidgetStep.GameTimeAt(null)), removed.widgetSteps)
        assertEquals(false, gameTimeRuns(removed.state, SURFACE))
        assertEquals("its games are no longer followed", emptyList<Matchup>(), removed.state.followed.rows)
        assertEquals(emptyList<WidgetStep>(), removed.state.boardTurn(board(inPlay), at).widgetSteps)
        assertEquals(emptyList<WidgetStep>(), removed.state.turn(CatalogEvent.Needed(CatalogList.Today)).widgetSteps)
    }

    /**
     * The core at [now], everything the plan reads read in and no widget told of: [stars], the scores switch [scores],
     * whether alarms may be exact ([exact]), and today's [items] answered at [answered] and kept on this device.
     */
    private fun readIn(now: Instant = at, stars: Set<String> = emptySet(), scores: Boolean = true, exact: Boolean = true, answered: Instant? = now.minus(600.seconds), items: List<ContentItem> = liveList()): CoreState = CoreState(now = now, zone = zone).then(
        CoreEvent.StarsRead(stars),
        CoreEvent.SwitchesRead(Switches(scores, tipOffReminders = false)),
        ReminderEvent.ExactAlarms(exact),
        CoreEvent.SnapshotRead(Snapshot(today = answered?.let { savedAt -> KeptToday(items, savedAt) })),
    )

    /** As [readIn], with a widget on the home screen as the process starts, any number of rows fitting it. */
    private fun placed(now: Instant = at, stars: Set<String> = emptySet(), scores: Boolean = true, exact: Boolean = true): CoreState = readIn(now, stars, scores, exact).then(WidgetEvent.Placed(placed = true, fits = FITS))

    private fun CoreState.then(vararg events: CoreEvent): CoreState = events.fold(this) { state, event -> reduce(state, event, state.now).state }

    private fun CoreState.turn(event: CoreEvent, at: Instant = now): CoreTurn = reduce(this, event, at)

    private fun rows(content: WidgetContent): List<Matchup> = (content as WidgetContent.Rows).rows

    /** The player reporting Oklahoma State's broadcast loaded, in [status]. */
    private fun player(status: NowPlaying.Status) = CoreEvent.PlayerChanged(NowPlaying(okStateItem, status = status))

    private fun board(vararg games: FeedEvent) = Board(mapOf(MENS to TopicState.Current(games.toList())))
}
