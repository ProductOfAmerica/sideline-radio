package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Side
import app.sideline.radio.ui.theme.Sideline

/** kit.css's .tn: the gap between a team's name and its star. */
private val TRAILING_GAP = 6.dp

/** How far the middle may reach over the discs' top before the discs move down to make it room. */
private val OVERHANG = 10.dp

/** What stays clear between the two names where a long one reaches toward the other. */
private val NAMES_GAP = 16.dp

/** kit.css's .team line-height. */
private const val TEAM_LINE_HEIGHT = 1.2f

/** One side of a [MatchupLockup]: its team, what goes to its [disc] and what follows its name. */
internal data class LockupTeam(val side: Side, val disc: Modifier, val trailing: (@Composable () -> Unit)?)

/**
 * A [MatchupLockup]'s two discs with [middle] between them, and each team's name under its disc. Only the name is centered
 * there, as kit.css's .tn centers the name with its 16 px star beside. A wide score brings the discs apart to the edges,
 * and a name that its disc's side of the lockup would cut then reaches toward the other, under the score. A middle much
 * taller than the discs, as with large text, moves them down rather than rise over what is above.
 */
@Composable
internal fun LockupTeams(home: LockupTeam, away: LockupTeam, disc: Dp, size: LockupSize, middle: @Composable () -> Unit) {
    val style = Sideline.type.team.copy(color = Sideline.colors.ink, fontSize = size.team, lineHeight = size.team * TEAM_LINE_HEIGHT, textAlign = TextAlign.Center)
    val homeNeeds = rememberTwoLineWidth(home.side.name.orEmpty(), style)
    val awayNeeds = rememberTwoLineWidth(away.side.name.orEmpty(), style)
    Layout(
        contents = listOf({ TeamParts(home, disc, style) }, middle, { TeamParts(away, disc, style) }),
        modifier = Modifier.fillMaxWidth(),
    ) { (homeParts, middleParts, awayParts), constraints ->
        val width = constraints.maxWidth
        val between = middleParts.single().measure(Constraints(maxWidth = width))
        // As kit.css's .disc (flex: none): a wide score narrows a team's column, and the disc reaches past it, still round.
        val column = ((width - between.width) / 2).coerceAtLeast(0)
        val room = ((width - NAMES_GAP.roundToPx()) / 2).coerceAtLeast(column)
        val gap = TRAILING_GAP.roundToPx()
        val left = measureTeam(homeParts, NameRoom(center = column / 2, column = column, room = room, needs = homeNeeds, gap = gap))
        val right = measureTeam(awayParts, NameRoom(center = room - column / 2, column = column, room = room, needs = awayNeeds, gap = gap))
        val discHeight = disc.roundToPx()
        val underDiscs = discHeight + size.nameGap.roundToPx()
        val middleBottom = (discHeight + between.height) / 2
        // With large text the middle hangs below the discs, where a name that reaches under it would run into it.
        val namesTop = if (left.nameEnd > column || right.nameStart < room - column) maxOf(underDiscs, middleBottom) else underDiscs
        val discTop = ((between.height - discHeight) / 2 - OVERHANG.roundToPx()).coerceAtLeast(0)
        layout(width, height = discTop + maxOf(namesTop + maxOf(left.nameHeight, right.nameHeight), middleBottom)) {
            between.place(x = column, y = discTop + (discHeight - between.height) / 2)
            place(left, from = 0, top = discTop, namesTop = discTop + namesTop)
            place(right, from = width - room, top = discTop, namesTop = discTop + namesTop)
        }
    }
}

/**
 * Where a team's name of width [name] starts across the [room] it has: with its middle at [center], its disc's, else as
 * far from there as it and [trailing] (what follows the name, with its gap) need to fit.
 */
internal fun nameStart(center: Int, name: Int, trailing: Int, room: Int): Int = (center - name / 2).coerceAtMost(room - name - trailing).coerceAtLeast(0)

/** The narrowest a name of these [words] can be on two lines with none of them broken, each text as wide as [width] says. */
internal fun twoLineWidth(words: List<String>, width: (String) -> Int): Int {
    if (words.size < 2) return width(words.joinToString(" "))
    fun firstLine(count: Int): Int = width(words.take(count).joinToString(" "))
    fun secondLine(count: Int): Int = width(words.drop(count).joinToString(" "))
    // A word moved up only widens the first line and narrows the second, so the best break is on one side or the other of
    // where the first becomes the wider: found by halving, as trying every break lays the whole name out once a word.
    val breaks = (1..<words.size).toList()
    val firstIsWider = breaks.binarySearch { count -> if (firstLine(count) < secondLine(count)) -1 else 1 }.inv()
    return listOf(firstIsWider - 1, firstIsWider).mapNotNull(breaks::getOrNull).minOf { count -> maxOf(firstLine(count), secondLine(count)) }
}

/** [team]'s disc of [disc], its name in [style], and what follows the name, if anything does. */
@Composable
private fun TeamParts(team: LockupTeam, disc: Dp, style: TextStyle) {
    LogoDisc(team.side.logoUrl, disc, Modifier.requiredSize(disc).then(team.disc), image = HERO_LOGO)
    BasicText(team.side.name.orEmpty(), style = style, maxLines = lines(2), overflow = TextOverflow.Ellipsis, autoSize = wholeWords(style))
    team.trailing?.invoke()
}

/** [twoLineWidth] of [name] in [style], in pixels. */
@Composable
private fun rememberTwoLineWidth(name: String, style: TextStyle): Int {
    val measurer = rememberTextMeasurer()
    return remember(measurer, name, style) { twoLineWidth(name.split(' ')) { text -> measurer.measure(text, style, softWrap = false, maxLines = 1).size.width } }
}

/**
 * What a name can have, in pixels: the [room] on its side of the lockup, its disc's [column] of that with the disc's middle
 * at [center], and the [gap] before what follows it. It [needs] so much to stand whole.
 */
private data class NameRoom(val center: Int, val column: Int, val room: Int, val needs: Int, val gap: Int) {
    /** As wide as the disc's column lets it be, or as it needs, in what [trailing] leaves of the room. */
    fun widthBeside(trailing: Int): Int = maxOf(column - trailing, needs).coerceAtMost(room - trailing).coerceAtLeast(0)
}

/** A team's parts as measured, with where in its [room] its name starts and what follows the name ends. */
private class MeasuredTeam(val disc: Placeable, val name: Placeable, val after: Placeable?, val trailing: Int, val room: NameRoom) {
    val nameHeight: Int get() = if (after == null) name.height else maxOf(name.height, after.height)
    val nameStart: Int get() = nameStart(center = room.center, name = name.width, trailing = trailing, room = room.room)
    val nameEnd: Int get() = nameStart + name.width + trailing
}

private fun measureTeam(parts: List<Measurable>, room: NameRoom): MeasuredTeam {
    val after = parts.getOrNull(2)?.measure(Constraints())
    val trailing = if (after == null) 0 else after.width + room.gap
    val name = parts[1].measure(Constraints(maxWidth = room.widthBeside(trailing)))
    return MeasuredTeam(disc = parts[0].measure(Constraints()), name = name, after = after, trailing = trailing, room = room)
}

/** Places [team] in its room, which starts at [from], with its disc [top] down and its name [namesTop] down. */
private fun Placeable.PlacementScope.place(team: MeasuredTeam, from: Int, top: Int, namesTop: Int) {
    team.disc.place(x = from + team.room.center - team.disc.width / 2, y = top)
    val start = from + team.nameStart
    team.name.place(x = start, y = namesTop + (team.nameHeight - team.name.height) / 2)
    team.after?.let { after -> after.place(x = start + team.name.width + team.trailing - after.width, y = namesTop + (team.nameHeight - after.height) / 2) }
}
