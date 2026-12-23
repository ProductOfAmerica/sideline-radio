package app.sideline.radio.ui.listen

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import app.sideline.radio.data.InProgress
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.NO_BREAK_SPACE
import app.sideline.radio.ui.components.PlayRow
import app.sideline.radio.ui.components.ProgressLine
import app.sideline.radio.ui.components.ROW_ART
import app.sideline.radio.ui.components.ROW_ART_CORNER
import app.sideline.radio.ui.components.ROW_LOGO_DISC
import app.sideline.radio.ui.components.RingRemoveButton
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.RowTap
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.tapHaptic
import app.sideline.radio.ui.components.timeLeft
import kotlin.time.Duration

// What Continue listening draws of an unfinished item: plain rows, as large as every row under them.

/**
 * One unfinished item as kit.js's replay() and episode() draw it: its logos or artwork, title, a line (what it is and how
 * much is left, "Loading", or why it could not be played), its progress line, and a ring button. [playing] shows pause
 * on the ring; a tap on the ring of the loaded one pauses it or plays it on ([actions]), and a tap anywhere else on the row calls [onOpen], which does [tap].
 * With [onRemove], as while the list is edited, a remove button takes the ring's place and the row is no tap target.
 */
@Composable
internal fun ContinueRow(row: InProgress, opening: Opening, playing: Boolean, tap: RowTap, onOpen: () -> Unit, actions: RowActions, onRemove: (() -> Unit)?) {
    val entry = row.entry
    val item = entry.item
    val open = hapticClick({ tapHaptic(tap) }, onOpen)
    val name = title(item)
    PlayRow(
        title = name?.let(::AnnotatedString),
        line = caption(row, opening),
        lead = { ContinueArt(item) },
        playing = playing,
        onTap = if (onRemove == null) open else null,
        onPause = actions.onPause,
        // [continueTap] says it opens the player for the loaded item alone.
        loaded = tap == RowTap.OpenPlayer,
        onPlayLoaded = actions.onPlayLoaded,
        clickLabel = tap.label,
        instead = onRemove?.let { remove -> { RingRemoveButton(removeLabel(name), remove) } },
        // Beside another column the line may not fit, and the time left is at its end.
        lineLines = 2,
        below = { entry.length?.let { length -> ProgressLine((row.position / length).toFloat()) } },
    )
}

/** What a tap on the unfinished item [id] does: it opens the player when it is the item [loadedId], else plays it. */
internal fun continueTap(id: String, loadedId: String?): RowTap = if (id == loadedId) RowTap.OpenPlayer else RowTap.Play

/** [what] an item is, and how much of it is [left] when known, which moves to a second line in one piece, its dot left behind. */
internal fun withTimeLeft(what: String, left: Duration?): String = listOfNotNull(what, left?.let { timeLeft(it).replace(oldChar = ' ', newChar = NO_BREAK_SPACE) }).joinToString("$NO_BREAK_SPACE· ")

/** What a screen reader calls the remove button of the row titled [title]. */
private fun removeLabel(title: String?): String = listOfNotNull("Remove", title, "from Continue listening").joinToString(" ")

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

/** A replay's two logos (or its show's school logo), or an episode's artwork, as a row's lead. */
@Composable
private fun ContinueArt(item: ListenedItem) {
    when (item) {
        is ListenedItem.Replay -> {
            val away = item.away
            if (away != null) LogoPair(home = item.home.logoUrl, away = away.logoUrl, size = ROW_LOGO_DISC) else ShowLogo(item.home.logoUrl, ROW_ART)
        }

        is ListenedItem.Episode -> Artwork(item.artworkUrl, size = ROW_ART, corner = ROW_ART_CORNER)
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
    return withTimeLeft(what, length?.let { it - position })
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
