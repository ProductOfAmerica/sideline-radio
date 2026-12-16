package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.rules.detail
import kotlinx.datetime.TimeZone

// What the mini player and Drive's now playing say of the playing game's score, as the session carries it.

/** The game with its score while the session has one ("Iowa 54, Liberty 50"), else the item's title. */
internal fun NowPlaying.scoredTitle(): String? = score?.title ?: item?.title

/** [statusLine] with the playing game's clock after it, as a row writes it in [zone]: "On air · 9:55 - 2nd". */
internal fun NowPlaying.scoredStatusLine(zone: TimeZone): String? {
    val line = statusLine() ?: return null
    val shown = score ?: return line
    return "$line · ${shown.detail(zone)}"
}
