package app.sideline.radio.ui.listen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.InProgress
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.ui.components.Art
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.Badges
import app.sideline.radio.ui.components.CornerIndication
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.RingPlayButton
import app.sideline.radio.ui.components.washColor
import app.sideline.radio.ui.theme.Sideline
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

private val RESUME_SHAPE = RoundedCornerShape(20.dp)
private val RESUME_INDICATION = CornerIndication(20.dp)

/** How much of the item's color the card's top takes over the panel: the artwork card's 0.48. */
private const val RESUME_TINT = 0.48f
private val RESUME_LOGO = 44.dp
private val RESUME_LOGO_OVERLAP = 12.dp
private val RESUME_ARTWORK = 64.dp

// What Continue listening draws of an unfinished item: the resume card and the rows under it.

/**
 * The hero: the newest unfinished item on a 20 dp card tinted with its color, its logos or artwork, title, what it
 * is and how much is left, the progress bar, and the white disc that does what a tap on the card does: resumes it,
 * or opens the player when [loadedId] is it.
 */
@Composable
internal fun ResumeCard(row: InProgress, opening: Opening, loadedId: String?, onOpen: () -> Unit) {
    val colors = Sideline.colors
    val entry = row.entry
    val item = entry.item
    val tint = lerp(colors.panel, washColor(item.color), RESUME_TINT)
    val failed = opening.failureOf(entry.id) != null
    Row(
        Modifier
            .padding(start = 12.dp, end = 12.dp, top = 2.dp)
            .fillMaxWidth()
            .clip(RESUME_SHAPE)
            .background(Brush.verticalGradient(listOf(tint, colors.panel)))
            .border(1.dp, colors.hairline, RESUME_SHAPE)
            .clickable(interactionSource = null, indication = RESUME_INDICATION, role = Role.Button, onClick = onOpen)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResumeArt(item)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            BasicText(title(item).orEmpty(), style = Sideline.type.heading.copy(color = colors.ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText(
                caption(row, opening),
                style = Sideline.type.label.copy(color = if (failed) colors.ink else colors.mutedOnWash),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            entry.length?.let { length -> ProgressBar((row.position / length).toFloat(), Modifier.padding(top = 8.dp)) }
        }
        val name = title(item) ?: "the item"
        PrimaryDisc(Icons.Play, if (entry.id == loadedId) "Open the player for $name" else "Resume $name", onClick = onOpen)
    }
}

/**
 * The spec's card row: the logos or the artwork, the names or the title, what it is and how much is
 * left, the progress bar, and a play button that does what a tap on the row does.
 */
@Composable
internal fun ContinueRow(row: InProgress, opening: Opening, onOpen: () -> Unit) {
    val colors = Sideline.colors
    val entry = row.entry
    val item = entry.item
    // The spec's .p-panel-pad, 10 by 12 px, and its 10 px gaps, at 48 dp to its 44 px.
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 13.dp, end = 13.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (item) {
            is ListenedItem.Replay -> {
                val away = item.away
                if (away != null) Badges(home = item.home.logoUrl, away = away.logoUrl) else Art(item.home.logoUrl)
            }

            is ListenedItem.Episode -> Artwork(item.artworkUrl, size = 36.dp, corner = 7.dp)
        }
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            BasicText(title(item).orEmpty(), style = Sideline.type.label.copy(color = colors.ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(
                caption(row, opening),
                style = Sideline.type.caption.copy(color = if (opening.failureOf(entry.id) != null) colors.ink else colors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            entry.length?.let { length -> ProgressBar((row.position / length).toFloat(), Modifier.padding(top = 6.dp)) }
        }
        RingPlayButton(playing = false, onClick = onOpen)
    }
}

/** Why the row [id] could not be played, when the last tap was on it and failed. */
private fun Opening.failureOf(id: String): OpenFailure? = when (this) {
    Opening.Idle, is Opening.Fetching -> null
    is Opening.Failed -> failure.takeIf { this.id == id }
}

/** What [row] says under its title: Loading while it is fetched, why it could not be played, else what it is and how much is left. */
private fun caption(row: InProgress, opening: Opening): String {
    val item = row.entry.item
    val failure = opening.failureOf(row.entry.id)
    return when {
        (opening as? Opening.Fetching)?.id == row.entry.id -> "Loading"
        failure != null -> failureLine(item, failure)
        else -> kindAndTimeLeft(item = item, position = row.position, length = row.entry.length)
    }
}

/** The card's logos, each on a [LogoDisc], or its episode's artwork. */
@Composable
private fun ResumeArt(item: ListenedItem) {
    when (item) {
        is ListenedItem.Replay -> ReplayArt(item)
        is ListenedItem.Episode -> Artwork(item.artworkUrl, size = RESUME_ARTWORK, corner = 14.dp)
    }
}

@Composable
private fun ReplayArt(item: ListenedItem.Replay) {
    val away = item.away
    if (away == null) {
        LogoDisc(item.home.logoUrl, RESUME_LOGO)
    } else {
        Box {
            LogoDisc(item.home.logoUrl, RESUME_LOGO)
            LogoDisc(away.logoUrl, RESUME_LOGO, Modifier.padding(start = RESUME_LOGO - RESUME_LOGO_OVERLAP))
        }
    }
}

/** "Texas Tech v Utah", never with a score (none is kept); a show's or an episode's own title, null when the API sent none. */
private fun title(item: ListenedItem): String? = when (item) {
    is ListenedItem.Replay -> item.away?.let { "${item.home.name.orEmpty()} v ${it.name}" } ?: item.title
    is ListenedItem.Episode -> item.title
}

/** "Football replay · 19 min left", "Carolina Insider · 1 hr 5 min left"; without the time when the length is not known. */
private fun kindAndTimeLeft(item: ListenedItem, position: Duration, length: Duration?): String {
    val what = when (item) {
        is ListenedItem.Replay -> item.sport?.let { "$it replay" } ?: "Replay"
        is ListenedItem.Episode -> item.show ?: "Episode"
    }
    return listOfNotNull(what, length?.let { timeLeft(it - position) }).joinToString(" · ")
}

/** Rounded up: an item with less than half a minute left counts as finished and is not listed. */
private fun timeLeft(left: Duration): String {
    val minutes = ceil(left.toDouble(DurationUnit.MINUTES)).toLong()
    return minutes.toDuration(DurationUnit.MINUTES).toComponents { hours, minutesOfHour, _, _ ->
        when {
            hours == 0L -> "$minutes min left"
            minutesOfHour == 0 -> "$hours hr left"
            else -> "$hours hr $minutesOfHour min left"
        }
    }
}

private fun failureLine(item: ListenedItem, failure: OpenFailure): String {
    val what = when (item) {
        is ListenedItem.Replay -> "This replay"
        is ListenedItem.Episode -> "This episode"
    }
    return when (failure) {
        OpenFailure.Unloadable -> "$what could not be loaded"
        OpenFailure.NothingToPlay -> "$what can no longer be played"
    }
}

/** The spec's bar: 4 px, round, the played part lighter on the track. The only progress bar outside the player. */
@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier) {
    val colors = Sideline.colors
    Box(
        modifier.fillMaxWidth().height(4.dp).drawBehind {
            val corner = CornerRadius(size.height / 2)
            drawRoundRect(colors.track, cornerRadius = corner)
            drawRoundRect(colors.listened, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height), cornerRadius = corner)
        },
    )
}
