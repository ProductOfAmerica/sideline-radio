package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Side
import app.sideline.radio.data.isShownAtFullStrength
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.shownStart
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.dayName
import app.sideline.radio.rules.replayDate
import app.sideline.radio.rules.scoreClock
import app.sideline.radio.rules.startTime
import app.sideline.radio.rules.untimedLabel
import app.sideline.radio.rules.withoutLiveMark
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.toLocalDateTime
import kotlin.math.min

private const val TODAY = "Today"

/** kit.css's .tn: the gap between a team's name and its star. */
private val TRAILING_GAP = 6.dp

/** kit.css's .score: between the two. */
private val SCORE_GAP = 16.dp

/** A score of two digits, whose room [LockupCenter.Unknown] takes: with figures of one width, any two take as much. */
private const val TWO_DIGITS = "00"

/** kit.css's .team line-height. */
private const val TEAM_LINE_HEIGHT = 1.2f

/**
 * The type sizes and spacing of a [MatchupLockup]. [Hero] is kit.css's .mu, for Live's hero, a team's page and the game
 * sheet, its middle never narrower than 112 dp so a short score does not let the names crowd it; [Player] is its .player
 * overrides, larger, with a middle as wide as its lines and 14 dp beside them.
 */
// One value for each mockup rule it sets.
@Suppress("LongParameterList")
enum class LockupSize(
    internal val team: TextUnit,
    internal val nameGap: Dp,
    internal val score: TextUnit,
    internal val scoreTracking: TextUnit,
    internal val clock: TextUnit,
    internal val middleMinWidth: Dp,
    internal val middleSides: Dp,
    internal val under: TextUnit,
    internal val underTop: Dp,
    internal val context: TextUnit,
    internal val contextTop: Dp,
) {
    Hero(
        team = 15.sp,
        nameGap = 10.dp,
        score = 38.sp,
        scoreTracking = (-1.2).sp,
        clock = 34.sp,
        middleMinWidth = 112.dp,
        middleSides = 0.dp,
        under = 12.sp,
        underTop = 7.dp,
        context = 12.5.sp,
        contextTop = 14.dp,
    ),
    Player(
        team = 16.sp,
        nameGap = 12.dp,
        score = 48.sp,
        scoreTracking = (-1.6).sp,
        clock = 42.sp,
        middleMinWidth = 0.dp,
        middleSides = 14.dp,
        under = 13.sp,
        underTop = 8.dp,
        context = 13.sp,
        contextTop = 18.dp,
    ),
}

/** One line over or under the middle of a [MatchupLockup]: [text], in on-air green after a dot when [onAir]. */
data class LockupLine(val text: String, val onAir: Boolean = false)

/** What sits between a [MatchupLockup]'s two logos. */
sealed interface LockupCenter {
    /**
     * Both scores, each at full strength ([homeFull], [awayFull]) or dimmed as the trailing side's is. They are [game]'s:
     * another game's do not roll in from them. [state] is how far the feed's numbers can be trusted, which says whether
     * a change of them rolls; null for numbers that are not the feed's, which never do.
     */
    data class Score(val game: String, val home: String, val away: String, val homeFull: Boolean, val awayFull: Boolean, val state: ScoreState?) : LockupCenter

    /** A start, [time] and its smaller [marker]: "8:00" "pm". */
    data class Start(val time: String, val marker: String) : LockupCenter

    /** A game with no clock time: "Time TBD", "All day". */
    data class Word(val text: String) : LockupCenter

    /** No score yet: "vs". */
    data object Versus : LockupCenter

    /** The score is not known yet: nothing is drawn or said, in the room two scores of two digits take. */
    data object Unknown : LockupCenter
}

/** The middle of a [MatchupLockup]: a small line [over] the [center] and one [under] it, each when there is one. */
data class LockupMiddle(val over: LockupLine?, val center: LockupCenter, val under: LockupLine?)

/**
 * The middle of [row]'s lockup, its days and times written from [today]: on air with the score and the game clock, a
 * start with its day, a final score, or a replay's score and date. The feed's score is shown when it has one.
 */
fun lockupMiddle(row: Matchup, today: ListenerDay): LockupMiddle {
    val score = scoreOf(row)
    return when (val status = row.status) {
        is BroadcastStatus.OnAir -> LockupMiddle(
            over = LockupLine("On air", onAir = !withoutLiveMark(row.gameScore?.state)),
            center = score ?: LockupCenter.Versus,
            under = row.gameScore?.let { scoreClock(it.state, today.zone) }?.let(::LockupLine),
        )

        is BroadcastStatus.Final -> LockupMiddle(LockupLine("Final"), score ?: LockupCenter.Versus, under = null)

        is BroadcastStatus.NotStarted -> startMiddle(status, today)

        is BroadcastStatus.Untimed -> LockupMiddle(
            over = LockupLine(if (status.day == today.date) TODAY else dayName(day = status.day, today = today.date)),
            center = LockupCenter.Word(untimedLabel(status.kind)),
            under = null,
        )

        is BroadcastStatus.Replay -> LockupMiddle(
            over = score?.let { LockupLine("Final") },
            center = score ?: LockupCenter.Versus,
            under = LockupLine(replayDate(status.date, today.date, today.zone)),
        )
    }
}

/**
 * A game as a hero: [home]'s and [away]'s logos on white discs of [disc] with their names under them, [middle] between
 * them, and the [context] line under it all. No ground of its own: it sits on the screen's wash. [homeTrailing] and
 * [awayTrailing] follow a team's name, such as its [TeamStar], without moving the name off the middle of its disc unless
 * they would not fit. [size] sets its type sizes and spacing; [homeDisc] and [awayDisc] go to each team's disc.
 */
@Composable
fun MatchupLockup(
    home: Side,
    away: Side,
    middle: LockupMiddle,
    disc: Dp,
    modifier: Modifier = Modifier,
    context: String? = null,
    homeTrailing: (@Composable () -> Unit)? = null,
    awayTrailing: (@Composable () -> Unit)? = null,
    size: LockupSize = LockupSize.Hero,
    homeDisc: Modifier = Modifier,
    awayDisc: Modifier = Modifier,
) {
    // Read as one by a screen reader: "Michigan, On air, 58, 51, 2nd 8:42, Louisville".
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            LockupTeam(home, disc, homeTrailing, size, logo = homeDisc, modifier = Modifier.weight(1f))
            Middle(middle, disc, size)
            LockupTeam(away, disc, awayTrailing, size, logo = awayDisc, modifier = Modifier.weight(1f))
        }
        context?.let {
            BasicText(
                it,
                // Balanced, so a second line is not one orphaned word.
                style = Sideline.type.context.copy(color = LocalMutedInk.current, fontSize = size.context, textAlign = TextAlign.Center, lineBreak = LineBreak.Heading),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = size.contextTop),
            )
        }
    }
}

/**
 * Where a team's name of width [name] starts across [width]: centered, else as far left as [trailing] (what follows the
 * name, with its gap) needs to fit after it.
 */
internal fun nameStart(width: Int, name: Int, trailing: Int): Int = min(a = (width - name) / 2, b = width - name - trailing)

/** A game not started's middle: the day it starts over its start time, and Pregame under once its window opens. */
private fun startMiddle(status: BroadcastStatus.NotStarted, today: ListenerDay): LockupMiddle {
    val time = shownStart(status)
    val written = startTime(time, today.zone)
    val day = time.toLocalDateTime(today.zone).date
    return LockupMiddle(
        over = LockupLine(if (day == today.date) TODAY else dayName(day, today.date)),
        center = LockupCenter.Start(time = written.substringBeforeLast(' '), marker = written.substringAfterLast(' ')),
        under = if (status is BroadcastStatus.Pregame) LockupLine("Pregame", onAir = true) else null,
    )
}

/** The row's scores as its lockup shows them, or null until both sides have one. */
private fun scoreOf(row: Matchup): LockupCenter.Score? {
    val shown = row.withFeedScore()
    val home = shown.home
    val away = shown.away ?: return null
    val homeScore = home.score ?: return null
    val awayScore = away.score ?: return null
    // As a row does: a score only as of a past moment is dimmed whole.
    val current = row.gameScore?.state !is ScoreState.AsOf
    return LockupCenter.Score(
        game = row.id,
        home = homeScore,
        away = awayScore,
        homeFull = current && isShownAtFullStrength(side = home, other = away),
        awayFull = current && isShownAtFullStrength(side = away, other = home),
        state = row.gameScore?.state,
    )
}

@Composable
private fun LockupTeam(side: Side, disc: Dp, trailing: (@Composable () -> Unit)?, size: LockupSize, logo: Modifier, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(size.nameGap)) {
        // As kit.css's .disc (flex: none): a wide score narrows a team's column, and the disc reaches past it, still round.
        LogoDisc(side.logoUrl, disc, Modifier.requiredSize(disc).then(logo), image = HERO_LOGO)
        val style = Sideline.type.team.copy(color = Sideline.colors.ink, fontSize = size.team, lineHeight = size.team * TEAM_LINE_HEIGHT, textAlign = TextAlign.Center)
        NameAndTrailing(side.name.orEmpty(), style, trailing)
    }
}

/**
 * [name] in [style] centered under its disc, up to two lines in the width [trailing] leaves, with [trailing] just after it. Only the
 * name is centered, as kit.css's .tn centers the name with its 16 px star beside; the two move left together only as
 * far as [trailing] needs to stay inside.
 */
@Composable
private fun NameAndTrailing(name: String, style: TextStyle, trailing: (@Composable () -> Unit)?) {
    Layout(
        content = {
            BasicText(name, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
            trailing?.invoke()
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val after = measurables.getOrNull(1)?.measure(Constraints())
        val reserved = after?.let { placed -> placed.width + TRAILING_GAP.roundToPx() } ?: 0
        val text = measurables.first().measure(Constraints(maxWidth = (constraints.maxWidth - reserved).coerceAtLeast(0)))
        val width = constraints.maxWidth
        val height = if (after != null && after.height > text.height) after.height else text.height
        layout(width, height) {
            val start = nameStart(width = width, name = text.width, trailing = reserved)
            text.place(x = start, y = (height - text.height) / 2)
            after?.place(x = start + text.width + reserved - after.width, y = (height - after.height) / 2)
        }
    }
}

/** kit.css's .mid: as tall as a disc, its lines centred on the discs' middle however far they reach past it. */
@Composable
private fun Middle(middle: LockupMiddle, disc: Dp, size: LockupSize) {
    val colors = Sideline.colors
    val type = Sideline.type
    val muted = LocalMutedInk.current
    Box(Modifier.height(disc).widthIn(min = size.middleMinWidth).padding(horizontal = size.middleSides), contentAlignment = Alignment.Center) {
        Column(Modifier.wrapContentHeight(unbounded = true), horizontalAlignment = Alignment.CenterHorizontally) {
            middle.over?.let { line ->
                val modifier = Modifier.padding(bottom = 6.dp)
                if (line.onAir) DotLabel(line.text, colors.onAir, type.over, modifier) else BasicText(line.text.uppercase(), style = type.over.copy(color = muted), maxLines = 1, modifier = modifier)
            }
            Center(middle.center, size)
            middle.under?.let { line ->
                val modifier = Modifier.padding(top = size.underTop)
                if (line.onAir) DotLabel(line.text, colors.onAir, type.tag, modifier) else BasicText(line.text, style = type.under.copy(color = muted, fontSize = size.under), maxLines = 1, modifier = modifier)
            }
        }
    }
}

@Composable
private fun Center(center: LockupCenter, size: LockupSize) {
    val colors = Sideline.colors
    val type = Sideline.type
    val muted = LocalMutedInk.current
    val clock = type.clock.copy(color = colors.ink, fontSize = size.clock, lineHeight = size.clock)
    val score = type.bigScore.copy(fontSize = size.score, letterSpacing = size.scoreTracking, lineHeight = size.score, fontFeatureSettings = "tnum")
    when (center) {
        is LockupCenter.Score -> Scores(center, score, muted)

        LockupCenter.Unknown -> Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(SCORE_GAP)) {
            repeat(2) { BasicText(TWO_DIGITS, style = score.copy(color = Color.Transparent), maxLines = 1) }
        }

        is LockupCenter.Start -> Row {
            BasicText(center.time, style = clock, maxLines = 1, modifier = Modifier.alignByBaseline())
            BasicText(center.marker, style = type.clockMarker.copy(color = muted), maxLines = 1, modifier = Modifier.alignByBaseline().padding(start = 3.dp))
        }

        // Smaller than a start: "Time TBD" at a start's size would crowd the teams' names.
        is LockupCenter.Word -> BasicText(center.text, style = type.heading.copy(color = colors.ink), maxLines = 1)

        LockupCenter.Versus -> BasicText("vs", style = clock, maxLines = 1)
    }
}

/** Both sides' numbers in [style], a dimmed one in [muted], each rolling as a play is heard in its game ([RollingScore]). */
@Composable
private fun Scores(score: LockupCenter.Score, style: TextStyle, muted: Color) {
    val ink = Sideline.colors.ink
    key(score.game) {
        val rolls = isJustHeard(score.state?.let { ShownScore(game = score.game, home = score.home, away = score.away, state = it) })
        Row(horizontalArrangement = Arrangement.spacedBy(SCORE_GAP)) {
            RollingScore(score.home, style, color = if (score.homeFull) ink else muted, rolls = rolls)
            RollingScore(score.away, style, color = if (score.awayFull) ink else muted, rolls = rolls)
        }
    }
}
