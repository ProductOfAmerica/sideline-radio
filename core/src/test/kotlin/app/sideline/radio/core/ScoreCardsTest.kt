package app.sideline.radio.core

import app.sideline.radio.core.ScoreCardEvent.Followed
import app.sideline.radio.core.ScoreCardEvent.Unfollowed
import app.sideline.radio.core.SurfaceEvent.Lists
import app.sideline.radio.core.SurfaceEvent.Shown
import app.sideline.radio.core.SurfaceEvent.Woke
import app.sideline.radio.data.api.Alternate
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.Link
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.liveList
import app.sideline.radio.data.scores.okState
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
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
    fun `a game not started says when it starts, and from ten minutes before it asks to be a Live Update that counts down`() {
        val early = state(START.minus(3600.seconds)).turn(Followed(item)).posted.single()
        assertEquals(
            ScoreCard(OK_STATE, title = "Oklahoma State v Oklahoma", line = "Starts at 7:30 pm", chip = "", startsAt = null, homeLogo = early.homeLogo, awayLogo = early.awayLogo, promoted = false),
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
        val card = state(playing).turn(Followed(item)).state.heard(board(inPlay), playing).state.card()
        assertEquals("Oklahoma State 60, Oklahoma 58", card.title)
        assertEquals("2:10 - 2nd", card.line)
        assertEquals("60-58", card.chip)
        assertEquals(true, card.promoted)
        assertEquals(null, card.startsAt)
    }

    @Test
    fun `a game still to be played or in play can be followed, and one followed can be stopped from its row or a crew's`() {
        val state = state(playing)
        assertEquals(FollowOffer.Start, state.followOffer(okState(START.minus(7200.seconds))))
        assertEquals(FollowOffer.Start, state.followOffer(okState(START.minus(60.seconds))))
        assertEquals(FollowOffer.Start, state.followOffer(okState(playing)))
        // Over by Varsity Network's result, a replay, or with scores off.
        assertEquals(null, state.followOffer(okState(playing, result = GameResult("71", "64", "W"))))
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

    private val CoreTurn.posted: List<ScoreCard> get() = steps.filterIsInstance<ScoreCardStep.Post>().map(ScoreCardStep.Post::card)
}
