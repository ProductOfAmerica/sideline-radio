package app.sideline.radio.ui.components

import app.sideline.radio.core.stateAt
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.facts
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.liveList
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.lists.SavedOn
import app.sideline.radio.lists.SearchPage
import app.sideline.radio.lists.Searched
import app.sideline.radio.lists.Titles
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.searchState
import app.sideline.radio.lists.widgetContent
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.ShownAs
import app.sideline.radio.ui.live.todayAt
import app.sideline.radio.ui.teams.ChipReplays
import app.sideline.radio.ui.teams.SchoolDay
import app.sideline.radio.ui.teams.SchoolPage
import app.sideline.radio.ui.teams.schoolPage
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/** Every list shows the same game the same way at the same moment: Live, Search, the Team page and the widget. */
class SameGameTest {

    private val at = Instant.parse("2026-12-12T19:45:00Z")
    private val chicago = TimeZone.of("America/Chicago")
    private val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "15:02 - 1st", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "8"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "4")))
    private val shownAs = ShownAs(emptySet(), scores = true, Board(mapOf(topicsOf("mbball").single() to TopicState.Current(listOf(inPlay)))))

    @Test
    fun `a game in play reads the same, status and score, on every list`() {
        val items = liveList()
        val live = todayAt(at, items, chicago, board = shownAs.board).onAir
        val searched = Searched.For("oklahoma", Load.Loaded(items, LastRefresh.Ok), Load.Loaded(emptyList(), LastRefresh.Ok))
        val search = ((checkNotNull(searchState("Oklahoma", searched, stateAt(at, board = shownAs.board, zone = chicago))).page as SearchPage.Results).titles as Titles.Asked).broadcasts.let { it as Load.Loaded }.value
        val team = schoolPage(OK_STATE.substringBefore(':'), Load.Loaded(SchoolDay(website = null, sports = emptyList(), items = items), LastRefresh.Ok), ChipReplays(chip = null, Load.Loading), stateAt(at, board = shownAs.board, zone = chicago)) as SchoolPage.Shown
        val teamRows = (team.today as Load.Loaded).value.day.onAir
        val widget = (widgetContent(items.facts(), SavedOn.Today, shownAs, at, chicago) as WidgetContent.Rows).rows

        val shown = listOf(live, search, teamRows, widget).map { rows -> rows.single { row -> row.id == OK_STATE }.let(::seen) }

        assertEquals(List(4) { BroadcastStatus.OnAir::class to GameScore(home = "8", away = "4", state = ScoreState.Current("15:02 - 1st")) }, shown)
    }

    private fun seen(row: Matchup) = row.status::class to row.gameScore
}
