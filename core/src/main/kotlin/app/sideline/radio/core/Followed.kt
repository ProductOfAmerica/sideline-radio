package app.sideline.radio.core

import app.sideline.radio.data.Matchup
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.Wants
import app.sideline.radio.data.scores.wants
import kotlin.time.Instant

/** What the live scores follow for the core ([CoreState.followed]). */
data class Followed(
    /** The rows whose live scores the surfaces on screen want, as present makes them with no board, at the last change of what they list or of the time. */
    val rows: List<Matchup> = emptyList(),
    /** The game the media service's player plays live while the listener wants it heard, whatever is on screen; null for none. */
    val playing: FeedKey? = null,
)

/** The topics wanted at [now], by what the [board] holds with the playing game's [hold]: the [Followed.rows]' and the [Followed.playing] game's. */
fun Followed.wants(board: Board, now: Instant, hold: HeldGame?): Wants {
    val ofRows = rows.wants(board, now, hold)
    val ofGame = playing?.wants(board, now, hold) ?: return ofRows
    return Wants(ofRows.topics + ofGame.topics, listOfNotNull(ofRows.changesAt, ofGame.changesAt).minOrNull())
}

/**
 * This state with [Followed.playing] made again from what the player reports: the live item's game while the player is
 * set to play it ([NowPlaying.wantsAudio]), a call holding it back included.
 */
internal fun CoreState.followingPlay(): CoreState {
    val game = playing.item?.takeIf { item -> item.isLive && playing.wantsAudio }?.feedKey
    return if (game == followed.playing) this else copy(followed = followed.copy(playing = game))
}
