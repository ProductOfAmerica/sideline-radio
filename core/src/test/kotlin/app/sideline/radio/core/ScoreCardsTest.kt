package app.sideline.radio.core

import app.sideline.radio.core.ScoreCardEvent.Followed
import app.sideline.radio.core.ScoreCardEvent.Unfollowed
import app.sideline.radio.core.SurfaceEvent.Lists
import app.sideline.radio.core.SurfaceEvent.Shown
import app.sideline.radio.core.SurfaceEvent.Woke
import app.sideline.radio.data.api.Alternate
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.Link
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.SILENCE
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.liveList
import app.sideline.radio.data.scores.okState
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.rules.LoadEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val MENS = topicsOf("mbball").single()

// Oklahoma State v Oklahoma: its broadcast opens at 18:30Z, and its game starts at 19:30Z.
private val START = Instant.parse("2026-12-12T19:30:00Z")
private val item = liveList().single { it.contentUid == OK_STATE }.copy(isLive = true)
private val inPlay = okStateGame().copy(
    phase = Phase.In,
    shortDetail = "2:10 - 2nd",
    teams = listOf(
        FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "60"),
        FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "58"),
    ),
)
private val playing = START.plus(300.seconds)

/** The followed games' cards, as the core makes them, and whether the game-time service runs for them. */
class ScoreCardsTest {

    private val CoreTurn.posted: List<ScoreCard> get() = steps.filterIsInstance<ScoreCardStep.Post>().map(ScoreCardStep.Post::card)

    private val CoreTurn.finished: List<ScoreCard> get() = steps.filterIsInstance<ScoreCardStep.Finish>().map(ScoreCardStep.Finish::card)

    private val CoreTurn.alarms: List<ScoreCardStep.AlarmAt> get() = steps.filterIsInstance<ScoreCardStep.AlarmAt>()

    private val CoreTurn.persisted: List<Snapshot> get() = steps.filterIsInstance<CoreStep.Persist>().map(CoreStep.Persist::snapshot)

    @Test
    fun `following a game posts its card, and unfollowing cancels it`() {
        val followed = state(playing).turn(Followed(item))
        assertEquals(listOf(OK_STATE), followed.state.scoreCards.games.map(ContentItem::contentUid))
        assertEquals(listOf(OK_STATE), followed.posted.map(ScoreCard::contentUid))
        // Nothing new to say, nothing posted.
        assertEquals(emptyList<ScoreCard>(), followed.state.turn(Woke).posted)

        val unfollowed = followed.state.turn(Unfollowed(OK_STATE))
        assertEquals(listOf(ScoreCardStep.Cancel(OK_STATE)), unfollowed.steps.filterIsInstance<ScoreCardStep>())
        assertEquals(emptyList<ContentItem>(), unfollowed.state.scoreCards.games)
        assertEquals(emptyMap<String, ScoreCard>(), unfollowed.state.scoreCards.posted)
    }

    @Test
    fun `a broadcast with no game to find in the feed is not followed`() {
        val turn = state(playing).turn(Followed(item.copy(game = null)))

        assertEquals(emptyList<ContentItem>(), turn.state.scoreCards.games)
        assertEquals(emptyList<ScoreCard>(), turn.posted)
    }

    @Test
    fun `a game not started says when it starts, and from ten minutes before it asks to be a Live Update that counts down`() {
        val early = state(START.minus(3600.seconds)).turn(Followed(item)).posted.single()
        assertEquals(
            ScoreCard(OK_STATE, title = "Oklahoma State v Oklahoma", line = "Starts at 7:30 pm", chip = "", startsAt = null, homeLogo = early.homeLogo, awayLogo = early.awayLogo, promoted = false, over = false),
            early,
        )
        val due = state(START.minus(600.seconds)).turn(Followed(item)).posted.single()
        assertEquals(early.copy(chip = null, startsAt = START, promoted = true), due)
        // Past its start with no word from the feed, the broadcast is on air and the score is what is waited for.
        assertEquals("Waiting for the score", state(START.plus(60.seconds)).turn(Followed(item)).posted.single().line)
        // The feed, current, has not started the game.
        val late = state(START.plus(60.seconds)).turn(Followed(item)).state.heard(board(okStateGame()), START.plus(90.seconds))
        assertEquals("Not started yet" to "", late.state.card().let { it.line to it.chip })
    }

    @Test
    fun `a game in play reads as its score and clock, with the score in the chip`() {
        val card = state(playing).then(Lists(2, Listed.Cards(wantsScores = true)), Followed(item)).heard(board(inPlay), playing).state.card()
        assertEquals("Oklahoma State 60, Oklahoma 58", card.title)
        assertEquals("2:10 - 2nd", card.line)
        assertEquals("60-58", card.chip)
        assertEquals(true, card.promoted)
        assertEquals(null, card.startsAt)
    }

    @Test
    fun `a score reads as of when it was last heard once the display is off or the socket goes quiet`() {
        val lit = state(playing).then(Lists(2, Listed.Cards(wantsScores = true)), Followed(item)).heard(board(inPlay), playing).state
        assertEquals("2:10 - 2nd", lit.card().line)

        val dark = lit.turn(Lists(2, Listed.Cards(wantsScores = false))).state.card()
        assertEquals("Oklahoma State 60, Oklahoma 58", dark.title)
        assertEquals("as of 7:35 pm" to "", dark.line to dark.chip)

        val socket = lit.scores.socket.copy(link = Link.Open(sid = "sid", since = playing, heardAt = playing.minus(31.seconds)))
        assertEquals("as of 7:34 pm", lit.copy(scores = lit.scores.copy(socket = socket)).turn(Followed(item)).state.card().line)

        // The watchdog drops a silent connection, which leaves the topic stale.
        assertEquals("as of 7:35 pm", reduce(lit, Woke, playing.plus(SILENCE)).state.card().line)
    }

    @Test
    fun `a game being played stays live with the display off, and reads as the session does when it is held behind live`() {
        val crew = okState(playing).crews.single()
        val theirs = checkNotNull(okState(playing).playableAt(crew, playing))
        val listening = state(playing).then(Followed(item)).heard(board(inPlay), playing).state.copy(playing = NowPlaying(theirs, NowPlaying.Status.Playing, wantsAudio = true))
        val live = listening.turn(Followed(item)).state
        assertEquals("2:10 - 2nd", live.card().line)

        val heard = inPlay.copy(shortDetail = "4:12 - 1st", teams = scored(inPlay, home = "40", away = "38"))
        val behind = listening.copy(hold = HeldGame("mbball", heard)).turn(Followed(item)).state
        val session = checkNotNull(nowPlaying(behind).score)
        assertEquals("Oklahoma State 40, Oklahoma 38", session.title)
        assertEquals(session.title, behind.card().title)
        assertEquals("4:12 - 1st · behind live" to "40-38", behind.card().line to behind.card().chip)
    }

    @Test
    fun `a held game's card shows neither a final nor a result posted since`() {
        val posted = item.copy(game = item.game?.copy(result = GameResult(teamScore = "71", opponentScore = "64", status = "W")))
        val held = state(playing).copy(hold = HeldGame("mbball", inPlay))
        val card = held.then(Followed(posted)).card()
        assertEquals("Oklahoma State 60, Oklahoma 58", card.title)
        assertEquals("2:10 - 2nd · behind live", card.line)
        assertEquals(false, card.over)

        // The board's final, taken while the listener is still behind it.
        val final = inPlay.copy(phase = Phase.Post, shortDetail = "Final", teams = scored(inPlay, home = "71", away = "64"))
        val behind = state(playing).then(Followed(item)).heard(board(inPlay), playing).state
        val taken = behind.copy(scores = behind.scores, board = board(final), hold = HeldGame("mbball", inPlay)).turn(Followed(item)).state.card()
        assertEquals("2:10 - 2nd · behind live" to "60-58", taken.line to taken.chip)
    }

    @Test
    fun `a game that is over ends its follow with a last card, by the feed's final or Varsity Network's result`() {
        val final = inPlay.copy(phase = Phase.Post, shortDetail = "Final", teams = scored(inPlay, home = "71", away = "64"))
        val over = state(playing).then(Followed(item)).boardTurn(board(final), playing)
        val card = over.finished.single()
        assertEquals(
            ScoreCard(OK_STATE, title = "Oklahoma State 71, Oklahoma 64", line = "Final", chip = "", startsAt = null, homeLogo = card.homeLogo, awayLogo = card.awayLogo, promoted = false, over = true),
            card,
        )
        assertEquals(emptyList<ScoreCard>(), over.posted)
        assertEquals(emptyList<ContentItem>(), over.state.scoreCards.games)
        assertEquals(emptyMap<String, ScoreCard>(), over.state.scoreCards.posted)

        val posted = item.copy(game = item.game?.copy(result = GameResult(teamScore = "68", opponentScore = "66", status = "W")))
        val result = state(playing).turn(Followed(posted)).finished.single()
        assertEquals("Oklahoma State 68, Oklahoma 66" to "Final", result.title to result.line)
    }

    @Test
    fun `a game the feed does not have ends its follow only once it has started, and never for a topic waiting or refused`() {
        val other = inPlay.copy(uid = "s:40~l:41~e:401", teams = listOf(FeedTeam(id = "2", location = "Auburn", shortDisplayName = "Auburn", abbreviation = "AUB", score = "41"), FeedTeam(id = "333", location = "Alabama", shortDisplayName = "Alabama", abbreviation = "ALA", score = "39")))
        val before = state(START.minus(300.seconds)).then(Followed(item)).boardTurn(board(other), START.minus(300.seconds))
        assertEquals(emptyList<ScoreCard>(), before.finished)

        val after = reduce(before.state, Woke, START.plus(60.seconds))
        val card = after.finished.single()
        assertEquals("Oklahoma State v Oklahoma" to "Live score not available", card.title to card.line)
        assertEquals(false, card.promoted)
        assertEquals(emptyList<ContentItem>(), after.state.scoreCards.games)

        for (topic in listOf(TopicState.Waiting, TopicState.Missing("unknown topic"))) {
            val waiting = state(START.plus(60.seconds)).then(Followed(item)).boardTurn(Board(mapOf(MENS to topic)), START.plus(60.seconds))
            assertEquals("$topic", emptyList<ScoreCard>(), waiting.finished)
            assertEquals("$topic", 1, waiting.state.scoreCards.games.size)
        }
    }

    @Test
    fun `switching scores off ends every follow and removes its card`() {
        val off = state(playing).then(Followed(item)).turn(CoreEvent.SwitchesRead(Switches(scores = false, tipOffReminders = false)))
        assertEquals(listOf(ScoreCardStep.Cancel(OK_STATE)), off.steps.filterIsInstance<ScoreCardStep>())
        assertEquals(emptyList<ContentItem>(), off.state.scoreCards.games)
        assertEquals(emptyMap<String, ScoreCard>(), off.state.scoreCards.posted)
    }

    @Test
    fun `with exact alarms the service waits for its alarm ten minutes before a followed game, and without them runs from the follow`() {
        val early = state(START.minus(3600.seconds)).then(ReminderEvent.ExactAlarms(true))
        val followed = early.turn(Followed(item))
        assertEquals(listOf(ScoreCardStep.AlarmAt(START.minus(600.seconds))), followed.alarms)
        assertEquals(false, scoreCardsRun(followed.state))
        assertEquals(null, followed.state.serviceCard())
        assertEquals(listOf(ScoreCardStep.AlarmAt(null)), followed.state.turn(Unfollowed(OK_STATE)).alarms)

        // As the alarm comes, which a turn at that moment leaves be.
        val due = reduce(followed.state, Woke, START.minus(600.seconds))
        assertEquals(emptyList<ScoreCardStep.AlarmAt>(), due.alarms)
        assertEquals(true, scoreCardsRun(due.state))
        assertEquals(OK_STATE, due.state.serviceCard()?.contentUid)

        val refused = state(START.minus(3600.seconds)).then(ReminderEvent.ExactAlarms(false)).turn(Followed(item))
        assertEquals(emptyList<ScoreCardStep.AlarmAt>(), refused.alarms)
        assertEquals(true, scoreCardsRun(refused.state))
        assertEquals(OK_STATE, refused.state.serviceCard()?.contentUid)
    }

    @Test
    fun `a follow is kept in the snapshot, and one unfollowed before the snapshot is read stays gone`() {
        val followed = state(playing).turn(Followed(item))
        assertEquals(listOf(listOf(item)), followed.persisted.map(Snapshot::followedGames))
        assertEquals(listOf(emptyList<ContentItem>()), followed.state.turn(Unfollowed(OK_STATE)).persisted.map(Snapshot::followedGames))

        // A process just started: the stores are read, the snapshot not yet.
        val starting = stateAt(playing)
        val read = CoreEvent.SnapshotRead(Snapshot(followedGames = listOf(item)))
        val restored = starting.turn(read)
        assertEquals(listOf(OK_STATE), restored.posted.map(ScoreCard::contentUid))
        assertEquals("the copy read in is not written again", emptyList<Snapshot>(), restored.persisted)

        val swiped = starting.then(Unfollowed(OK_STATE)).turn(read)
        assertEquals(emptyList<ScoreCard>(), swiped.posted)
        assertEquals(emptyList<ContentItem>(), swiped.state.scoreCards.games)
        assertEquals(listOf(emptyList<ContentItem>()), swiped.persisted.map(Snapshot::followedGames))
    }

    @Test
    fun `a moved start in today's list moves the followed game, its card and the alarm`() {
        val followed = state(START.minus(3600.seconds)).then(ReminderEvent.ExactAlarms(true), Followed(item))
        val later = START.plus(1800.seconds)
        val moved = item.copy(game = item.game?.let { game -> game.copy(dateInfo = game.dateInfo?.copy(startDateTime = later)) })
        val answered = followed.then(CoreEvent.Attached(Host.Screen), CatalogEvent.Needed(CatalogList.Today)).turn(CatalogEvent.TodayFetched(1, LoadEvent.Arrived(listOf(moved))))
        assertEquals(listOf(moved), answered.state.scoreCards.games)
        assertEquals(listOf("Starts at 8:00 pm"), answered.posted.map(ScoreCard::line))
        assertEquals(listOf(ScoreCardStep.AlarmAt(later.minus(600.seconds))), answered.alarms)
        assertEquals(listOf(listOf(moved)), answered.persisted.map(Snapshot::followedGames))
    }

    @Test
    fun `a game still to be played or in play can be followed, and one followed can be stopped from its row or a crew's`() {
        val state = state(playing)
        assertEquals(FollowOffer.Start, state.followOffer(okState(START.minus(7200.seconds))))
        assertEquals(FollowOffer.Start, state.followOffer(okState(START.minus(60.seconds))))
        assertEquals(FollowOffer.Start, state.followOffer(okState(playing)))
        // Over by Varsity Network's result, a replay, or with scores off.
        assertEquals(null, state.followOffer(okState(playing, result = GameResult(teamScore = "71", opponentScore = "64", status = "W"))))
        assertEquals(null, state.followOffer(okState(playing, live = false)))
        assertEquals(null, state(playing, scores = false).followOffer(okState(playing)))
        // No opponent, or a sport the live scores do not have.
        assertEquals(null, state.followOffer(okState(playing).copy(away = null, feedKey = null)))
        assertEquals(null, state.followOffer(okState(playing).let { row -> row.copy(feedKey = row.feedKey?.copy(sport = "wvolley")) }))

        // Oklahoma's crew of the game, followed: Oklahoma State's row offers to stop it.
        val crew = okState(playing).crews.single()
        val theirs = item.copy(contentUid = crew.id, alternates = emptyList<Alternate>())
        val following = state.turn(Followed(theirs)).state
        assertEquals(FollowOffer.Stop(crew.id), following.followOffer(okState(playing)))
    }

    @Test
    fun `the game-time service runs for a followed game with no widget, and follows its score while the display is on`() {
        val listed = state(playing).copy(widget = WidgetPlan(placed = false)).then(Lists(1, Listed.Widget(wantsScores = true)), Shown(1, shown = true))
        assertEquals(false, gameTimeRuns(listed, 1))
        assertEquals(false, gameTimeDue(listed))
        val following = listed.then(Followed(item), Lists(2, Listed.Cards(wantsScores = true)), Shown(2, shown = true))
        assertEquals(true, gameTimeRuns(following, 1))
        assertEquals(true, gameTimeDue(following))
        assertEquals("the widget's games are not followed with no widget", listOf(OK_STATE), following.followed.rows.map { row -> row.id })
        val dark = following.then(Lists(2, Listed.Cards(wantsScores = false)))
        assertEquals(emptyList<Any>(), dark.followed.rows)
        assertEquals(false, gameTimeRuns(following.then(Unfollowed(OK_STATE)), 1))
    }

    @Test
    fun `removing the widget leaves the game-time service running for a followed game`() {
        val placed = state(playing).copy(widget = WidgetPlan(placed = true))
        val following = placed.then(Lists(1, Listed.Widget(wantsScores = true)), Shown(1, shown = true), Followed(item), Lists(2, Listed.Cards(wantsScores = true)), Shown(2, shown = true))
        val removed = following.then(WidgetEvent.Removed)
        assertEquals(true, gameTimeRuns(removed, 1))
        assertEquals(listOf(OK_STATE), removed.followed.rows.map { row -> row.id })
    }

    private fun state(now: Instant, scores: Boolean = true): CoreState = stateAt(now, scores = scores).copy(snapshot = Snapshot())

    private fun CoreState.turn(event: CoreEvent): CoreTurn = reduce(this, event, now)

    private fun CoreState.then(vararg events: CoreEvent): CoreState = events.fold(this) { state, event -> state.turn(event).state }

    /** The turns in which the core takes [board] at [at] over a connection heard from then, which makes its cards fresh. */
    private fun CoreState.heard(board: Board, at: Instant): CoreTurn {
        val taken = boardTurn(board, at).state
        val socket = taken.scores.socket.copy(link = Link.Open(sid = "sid", since = at, heardAt = at))
        return reduce(taken.copy(scores = taken.scores.copy(socket = socket)), Woke, at)
    }

    private fun board(event: FeedEvent): Board = Board(mapOf(MENS to TopicState.Current(listOf(event))))

    private fun CoreState.card(): ScoreCard = scoreCards.posted.getValue(OK_STATE)

    private fun scored(game: FeedEvent, home: String, away: String): List<FeedTeam> = listOf(game.teams[0].copy(score = home), game.teams[1].copy(score = away))
}
