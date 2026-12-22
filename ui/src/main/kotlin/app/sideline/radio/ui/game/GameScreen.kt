package app.sideline.radio.ui.game

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.schoolOf
import app.sideline.radio.data.shownStart
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.CrewSwitch
import app.sideline.radio.ui.components.FlashSurface
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.LocalSheetWash
import app.sideline.radio.ui.components.MatchupLockup
import app.sideline.radio.ui.components.MessageLine
import app.sideline.radio.ui.components.PlayerIds
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.SchoolRow
import app.sideline.radio.ui.components.ScoreFlash
import app.sideline.radio.ui.components.TeamStar
import app.sideline.radio.ui.components.TitleHeroCard
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.lockupMiddle
import app.sideline.radio.ui.components.matchupWash
import app.sideline.radio.ui.components.rememberNow
import app.sideline.radio.ui.components.rememberScoreFlash
import app.sideline.radio.ui.components.rowStatus
import app.sideline.radio.ui.components.shownScore
import app.sideline.radio.ui.follow.FollowTap
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.toLocalDateTime

/** kit's game sheet hero: its logos' discs. */
private val TEAM_DISC = 68.dp

/**
 * A game's sheet: its matchup lockup on a wash of its teams' colors, a star beside each of our schools in it (a show
 * keeps its title and one school row), the crew switch when crews are linked, the details the API gives, and, kept at
 * the bottom, the follow control of a game that offers one, and Listen or Pause for the chosen crew. [player] says what
 * the player has: the broadcast heard, which the hero of a show says, and the one playing, whose pill says Pause.
 */
@Composable
fun GameScreen(
    game: Load<GameDetail>,
    player: PlayerIds,
    clock: Clock,
    onStar: (School) -> Unit,
    onLink: (String) -> Unit,
    onListen: (GameBottom.Listen) -> Unit,
    onPause: () -> Unit,
    followTap: FollowTap,
    onRetry: () -> Unit,
) {
    when (game) {
        Load.Loading -> {
            HandUpWash(Wash.None)
            Scrolling(pinned = false) { MessageLine("Loading this game") }
        }

        is Load.Failed -> {
            HandUpWash(Wash.None)
            Scrolling(pinned = false) { RetryLine(game.reason, onRetry) }
        }

        is Load.Loaded -> Game(game.value, player, clock, onStar, onLink, onListen, onPause, followTap)
    }
}

@Composable
private fun Game(
    detail: GameDetail,
    player: PlayerIds,
    clock: Clock,
    onStar: (School) -> Unit,
    onLink: (String) -> Unit,
    onListen: (GameBottom.Listen) -> Unit,
    onPause: () -> Unit,
    followTap: FollowTap,
) {
    val row = detail.row
    var chosen by rememberSaveable { mutableStateOf(row.id) }
    val crew = row.crews.firstOrNull { it.id == chosen }
    val bottom = rememberBottom(row, crew, detail.today, clock)
    val schoolColors = LocalSchoolColors.current
    val wash = remember(row, schoolColors) { matchupWash(row, schoolColors) }
    HandUpWash(wash, rememberScoreFlash(row.shownScore(), FlashSurface.Sheet))
    CompositionLocalProvider(LocalMutedInk provides Sideline.colors.mutedOnWash) {
        Column(Modifier.fillMaxWidth()) {
            Scrolling(pinned = bottom is GameBottom.Listen || detail.follow != null, Modifier.weight(1f, fill = false)) {
                Hero(row, player.listening, detail, onStar)
                if (row.away == null) ShowSchools(row, detail.starred, onStar)
                if (row.crews.isNotEmpty()) CrewSwitch(row, chosen, onChoose = { chosen = it })
                bottom.crewStartsLine(crew)?.let { line -> MessageLine(line) }
                row.game?.let { Details(it, onLink) }
            }
            val offered = (bottom as? GameBottom.Listen)?.playable?.id
            PinnedBottom(bottom, detail.follow, playing = offered != null && offered == player.pausable, onListen, onPause, followTap)
        }
    }
}

/** Gives the sheet the [wash] it draws behind its content from its top, [flash] over it, and takes it back when this leaves. */
@Composable
private fun HandUpWash(wash: Wash, flash: ScoreFlash? = null) {
    val handedUp = LocalSheetWash.current ?: return
    DisposableEffect(handedUp, wash, flash) {
        handedUp.value = { flash?.over(wash) ?: wash }
        onDispose { handedUp.value = null }
    }
}

/** The sheet's scrolling part, clear of the system bar unless [pinned] keeps controls under it. */
@Composable
private fun Scrolling(pinned: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = if (pinned) 0.dp else LocalBottomChrome.current + 16.dp),
    ) { content() }
}

/**
 * The matchup lockup with a star beside each of our schools' names ([schoolOf]), or for a show with no opponent its plain
 * title, which says Listening while [listeningId] is it. A bare opponent's name is no school of ours, so it has no star.
 */
@Composable
private fun Hero(row: Matchup, listeningId: String?, detail: GameDetail, onStar: (School) -> Unit) {
    val today = detail.today
    val context = listOfNotNull(row.genderedSport?.label, row.game?.tournament).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    val away = row.away
    if (away == null) {
        val status = rowStatus(row, listening = row.isPlaying(listeningId), withDay = withDay(row, today), today)
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 14.dp)) { TitleHeroCard(row.title, context, status) }
        return
    }
    val middle = remember(row, today) { lockupMiddle(row, today) }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp)) {
        MatchupLockup(
            home = row.home,
            away = away,
            middle = middle,
            disc = TEAM_DISC,
            context = context,
            homeTrailing = row.schoolOf(row.home)?.let { school -> { Star(school, detail.starred, onStar) } },
            awayTrailing = row.schoolOf(away)?.let { school -> { Star(school, detail.starred, onStar) } },
        )
    }
}

@Composable
private fun Star(school: School, starred: Set<String>, onStar: (School) -> Unit) {
    TeamStar(school.id in starred, school.name, onClick = { onStar(school) })
}

/** A show's schools, its own and its linked crews', each with its star. */
@Composable
private fun ShowSchools(row: Matchup, starred: Set<String>, onStar: (School) -> Unit) {
    val schools = (listOfNotNull(row.school) + row.crews.mapNotNull(Crew::school)).distinctBy(School::id)
    schools.forEach { school -> SchoolRow(school, starred = school.id in starred, onStar = { onStar(school) }) }
}

/**
 * [Matchup.bottomFor] now, and again when the broadcast it says has not opened opens: the sheet then
 * offers Listen without being opened again. Read again as [today] moves on, as the hero names the day of a start not today.
 */
@Composable
private fun rememberBottom(row: Matchup, crew: Crew?, today: ListenerDay, clock: Clock): GameBottom {
    val now = rememberNow(today, clock) { at -> (row.bottomFor(crew, at, today.zone) as? GameBottom.NotOpen)?.opens }
    return row.bottomFor(crew, now, today.zone)
}

/** Whether the row's status line gives the weekday: for a start not on [today], in its zone. */
private fun withDay(row: Matchup, today: ListenerDay): Boolean = when (val status = row.status) {
    is BroadcastStatus.NotStarted -> shownStart(status).toLocalDateTime(today.zone).date != today.date
    is BroadcastStatus.Untimed -> status.day != today.date
    is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> false
}
