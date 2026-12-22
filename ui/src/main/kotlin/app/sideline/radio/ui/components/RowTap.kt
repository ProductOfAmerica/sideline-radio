package app.sideline.radio.ui.components

import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.playTapped
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.playableAt
import app.sideline.radio.rules.notStartedNotice
import kotlin.time.Instant

/** What a tap on a broadcast row does. [label] says it to a screen reader: "Double tap to see game details". */
enum class RowTap(val label: String) {
    /** Tunes in to what can play now: on air, an open pregame, a replay. */
    Play("play"),

    /** The row's broadcast is the one loaded, playing or not. */
    OpenPlayer("open the player"),

    /** Opens the game's sheet, where its stars are: a game that cannot play now, or one that is over. */
    GameDetails("see game details"),

    /** As [GameDetails], for a broadcast with no opponent. */
    ShowDetails("see show details"),
}

/**
 * What a tap on [row] does at [now], the time its row is drawn at, [loadedId] being the broadcast the player has loaded:
 * a row that says Final opens its sheet, even with its postgame playable or loaded, as the sheet's Listen offers that;
 * otherwise the loaded one opens the player, what can play at [now] ([playableAt]) plays, and any other game or show
 * opens its sheet. Null for a replay with nothing to play.
 */
fun rowTap(row: Matchup, loadedId: String?, now: Instant): RowTap? = when {
    row.status is BroadcastStatus.Final -> row.sheetTap()
    row.isPlaying(loadedId) -> RowTap.OpenPlayer
    row.playableAt(now) != null -> RowTap.Play
    row.status is BroadcastStatus.Replay -> null
    else -> row.sheetTap()
}

/**
 * What the player has, as rows and pause controls read it: [listening] is heard now, which a row's Listening says
 * ([NowPlaying.listeningId]); [pausable] is playing as a pause control reads it, which a ring, pill or disc shows as pause
 * and pauses ([NowPlaying.pausableId]); [loaded] is loaded, playing or not, which a tap opens the player for ([rowTap]).
 * Read with `collectPlaying(::playerIds)`.
 */
data class PlayerIds(val listening: String?, val pausable: String?, val loaded: String?)

/** [playing]'s [PlayerIds]. */
fun playerIds(playing: NowPlaying): PlayerIds = PlayerIds(listening = playing.listeningId, pausable = playing.pausableId, loaded = playing.id)

/**
 * What a tap on a broadcast row does with the [RowTap] its row was drawn with ([onTap]), and the [clock] it is decided
 * by. [onPause] answers a tap on the ring of the replay that plays, and [onPlayLoaded] one on the ring of the loaded
 * item that is stopped.
 */
data class RowActions(val clock: Clock, val onPause: () -> Unit, val onPlayLoaded: () -> Unit, val onTap: (Matchup, RowTap) -> Unit)

/**
 * Does this tap on [row]: plays it at the time [clock] gives, or [openPlayer], or [openSheet] (its game's or show's).
 */
// What tuneIn needs and the two places a tap can open, each handed in by a screen's entries, which hold no type for them.
@Suppress("LongParameterList")
fun RowTap.perform(row: Matchup, core: Core, notices: Notices, clock: Clock, openPlayer: () -> Unit, openSheet: () -> Unit) = when (this) {
    RowTap.Play -> tuneIn(row, core, notices, clock)
    RowTap.OpenPlayer -> openPlayer()
    RowTap.GameDetails, RowTap.ShowDetails -> openSheet()
}

/**
 * A first tap on [row] at the time and in the zone [clock] gives: plays it once its broadcast has opened (pregame too),
 * and otherwise says when it starts, as Live's hero does for a game still to start.
 */
fun tuneIn(row: Matchup, core: Core, notices: Notices, clock: Clock) {
    val now = clock.now()
    val playable = row.playableAt(now)
    if (playable != null) core.playTapped(playable) else notStartedNotice(row, now, clock.zone())?.let(notices::show)
}

/** The tap that opens [Matchup]'s sheet: the game's, or the show's for one with no opponent. */
private fun Matchup.sheetTap(): RowTap = if (away != null) RowTap.GameDetails else RowTap.ShowDetails
