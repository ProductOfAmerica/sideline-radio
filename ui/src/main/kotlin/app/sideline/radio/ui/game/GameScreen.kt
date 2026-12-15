package app.sideline.radio.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.GameDetails
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.Site
import app.sideline.radio.data.shownStart
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.CardShape
import app.sideline.radio.ui.components.CrewSwitch
import app.sideline.radio.ui.components.Hairline
import app.sideline.radio.ui.components.LinkButtons
import app.sideline.radio.ui.components.ListImage
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.MatchupHeroCard
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.RetryCard
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.TitleHeroCard
import app.sideline.radio.ui.components.isLoadedIn
import app.sideline.radio.ui.components.ringed
import app.sideline.radio.ui.components.rowStatus
import app.sideline.radio.ui.components.washColor
import app.sideline.radio.ui.components.withFeedScore
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/**
 * A game's sheet, spec frames 12 and 13: its matchup card (a title card for a show), a star for each of
 * our schools in it, the details the API gives, the crew switch when crews are linked, and, kept at the
 * bottom, Listen or when it starts.
 */
@Composable
fun GameScreen(
    game: Load<GameDetail>,
    player: NowPlaying,
    onStar: (School) -> Unit,
    onLink: (String) -> Unit,
    onListen: (GameBottom.Listen) -> Unit,
    onRetry: () -> Unit,
) {
    when (game) {
        Load.Loading -> Scrolling(pinned = false) {
            BasicText(
                "Loading this game",
                style = Sideline.type.label.copy(color = Sideline.colors.secondary),
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 24.dp),
            )
        }

        is Load.Failed -> Scrolling(pinned = false) { RetryCard(game.reason, onRetry, Modifier.padding(top = 8.dp)) }

        is Load.Loaded -> Game(game.value, player, onStar, onLink, onListen)
    }
}

/** Whether [Details] has at least one row or link to render. */
internal fun GameDetails.hasShownDetails(withEvent: Boolean): Boolean = (withEvent && tournament != null) ||
    site != null ||
    city != null ||
    venue != null ||
    tv != null ||
    boxScoreUrl != null ||
    liveStatsUrl != null ||
    watchUrl != null

/**
 * Only what the API gives: where, the channel, and the links, which open in the browser, as spec frames
 * 9, 10, 12 and 13 draw them. The player shows it too, with the tournament first as [withEvent] asks
 * (frames 9 and 10); this sheet names the tournament under its title instead (frame 12).
 */
@Composable
internal fun Details(
    game: GameDetails,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    withEvent: Boolean = false,
    heading: String? = null,
) {
    val rows = game.detailRows(withEvent)
    val links = listOfNotNull(
        // First once it is posted, the game being over (frames 9 and 10).
        game.boxScoreUrl?.let { "Box score" to it },
        game.liveStatsUrl?.let { "Live stats" to it },
        game.watchUrl?.let { "Watch" to it },
    )
    if (rows.isEmpty() && links.isEmpty()) return
    Panel(modifier) {
        if (heading != null) {
            val summary = listOfNotNull(
                game.tournament?.takeIf { withEvent },
                game.city,
                game.venue,
                game.tv,
            ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
                BasicText(
                    heading,
                    style = Sideline.type.status.copy(color = Sideline.colors.ink),
                    modifier = Modifier.semantics { heading() },
                )
                summary?.let {
                    BasicText(
                        it,
                        style = Sideline.type.caption.copy(color = Sideline.colors.secondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Hairline()
        }
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) Hairline()
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
                BasicText(label, style = Sideline.type.small.copy(color = Sideline.colors.secondary))
                BasicText(
                    value,
                    style = Sideline.type.small.copy(color = Sideline.colors.ink, textAlign = TextAlign.End),
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
            }
        }
        if (links.isNotEmpty()) {
            if (rows.isNotEmpty()) Hairline()
            LinkButtons(links, onLink, Modifier.padding(8.dp))
        }
    }
}

@Composable
private fun Game(
    detail: GameDetail,
    player: NowPlaying,
    onStar: (School) -> Unit,
    onLink: (String) -> Unit,
    onListen: (GameBottom.Listen) -> Unit,
) {
    val row = detail.row
    var chosen by rememberSaveable { mutableStateOf(row.id) }
    val bottom = rememberBottom(row, row.crews.firstOrNull { it.id == chosen }, detail.today)
    Column(Modifier.fillMaxWidth()) {
        Scrolling(pinned = bottom != GameBottom.NoStream, Modifier.weight(1f, fill = false)) {
            Header(row, player, detail.today)
            // A bare opponent's name is no school of ours; a linked crew's school is.
            val schools = (listOfNotNull(row.school) + row.crews.mapNotNull(Crew::school)).distinctBy(School::id)
            if (schools.isNotEmpty()) {
                Panel(Modifier.padding(bottom = 8.dp)) {
                    schools.forEachIndexed { index, school ->
                        if (index > 0) Hairline()
                        SchoolRow(school, starred = school.id in detail.starred, onStar)
                    }
                }
            }
            row.game?.let { Details(it, onLink, Modifier.padding(bottom = 8.dp)) }
            if (row.crews.isNotEmpty()) CrewSwitch(row, chosen, onChoose = { chosen = it })
        }
        PinnedBottom(bottom, onListen)
    }
}

/** The sheet's scrolling part, clear of the system bar unless [pinned] keeps Listen or its start line under it. */
@Composable
private fun Scrolling(pinned: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 14.dp, end = 14.dp, bottom = if (pinned) 0.dp else LocalBottomChrome.current + 16.dp),
    ) { content() }
}

/** The matchup card, or for a show with no opponent its title card, saying what its row says, its day named from [today]. */
@Composable
private fun Header(row: Matchup, player: NowPlaying, today: LocalDate) {
    val status = rowStatus(row, listening = row.isLoadedIn(player) && player.status == NowPlaying.Status.Playing, withDay = withDay(row, today), today)
    val context = listOfNotNull(row.genderedSport?.label, row.game?.tournament).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    val wash = washColor(row.school?.color)
    val shown = row.withFeedScore()
    val away = shown.away
    Box(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
        if (away == null) {
            TitleHeroCard(row.title, context, status, wash)
        } else {
            MatchupHeroCard(
                row = shown,
                away = away,
                badge = null,
                wash = wash,
                minHeight = 0.dp,
                embeddedCrews = emptyList(),
                selectedCrew = null,
                onChooseCrew = {},
                context = context.orEmpty(),
                status = status,
            )
        }
    }
}

/**
 * [Matchup.bottomFor] now, and again when the broadcast it says has not opened opens: the sheet then
 * offers Listen without being opened again. Read again as [today] moves on, as the notice names the day of a start not today.
 */
@Composable
private fun rememberBottom(row: Matchup, crew: Crew?, today: LocalDate): GameBottom {
    var now by remember(today) { mutableStateOf(Clock.System.now()) }
    val bottom = row.bottomFor(crew, now)
    val opens = (bottom as? GameBottom.NotOpen)?.opens
    LaunchedEffect(opens) {
        if (opens == null) return@LaunchedEffect
        // By the wall clock, which delay does not follow, and past the millisecond toMillis cuts off.
        while (Clock.System.now() < opens) delay((opens - Clock.System.now()).inWholeMilliseconds + 1)
        now = Clock.System.now()
    }
    return bottom
}

/** Whether the row's status line gives the weekday: for a start not [today], as frame 13's "Sun 1:00 pm". */
private fun withDay(row: Matchup, today: LocalDate): Boolean {
    val zone = TimeZone.currentSystemDefault()
    return when (val status = row.status) {
        is BroadcastStatus.NotStarted -> shownStart(status).toLocalDateTime(zone).date != today
        is BroadcastStatus.Untimed -> status.day != today
        is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> false
    }
}

@Composable
private fun SchoolRow(school: School, starred: Boolean, onStar: (School) -> Unit) {
    val colors = Sideline.colors
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // A row's badge, as CompactRows draws it.
        Box(Modifier.size(24.dp).ringed(colors.inner), contentAlignment = Alignment.Center) {
            // The rows' logo files, so a logo Live has shown comes from the disk.
            ListImage(school.logoUrl, ROW_LOGO, ROW_LOGO, Modifier.size(18.dp))
        }
        BasicText(
            school.name,
            style = Sideline.type.label.copy(color = colors.ink),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        StarButton(starred, school.name, onClick = { onStar(school) })
    }
}

/** The label and value rows: the event when [withEvent] asks for it, where, and the channel. */
private fun GameDetails.detailRows(withEvent: Boolean): List<Pair<String, String>> = listOfNotNull(
    tournament?.takeIf { withEvent }?.let { "Event" to it },
    site?.let {
        "Site" to when (it) {
            Site.Home -> "Home"
            Site.Away -> "Away"
            Site.Neutral -> "Neutral site"
        }
    },
    listOfNotNull(city, venue).takeIf { it.isNotEmpty() }?.let { "Location" to it.joinToString(" · ") },
    tv?.let { "TV" to it },
)

@Composable
private fun Panel(modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(CardShape).background(Sideline.colors.panel)) { content() }
}
