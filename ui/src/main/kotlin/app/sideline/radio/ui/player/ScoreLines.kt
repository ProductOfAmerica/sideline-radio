package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.rules.detail

// What the mini player and Drive's now playing say of the playing game's score, as the session carries it.

/** The game with its score while the session has one ("Iowa 54, Liberty 50"), else the item's title. */
internal fun NowPlaying.scoredTitle(): String? = score?.title ?: item?.title

/** [statusLine] with the playing game's clock after it, as a row writes it: "On air · 9:55 - 2nd". */
internal fun NowPlaying.scoredStatusLine(): String? = statusLine()?.let { line -> score?.let { shown -> "$line · ${shown.detail}" } ?: line }
