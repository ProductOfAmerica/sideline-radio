package app.sideline.radio.ui.player

import androidx.compose.ui.graphics.vector.ImageVector
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.rules.LiveEdge
import app.sideline.radio.rules.withoutLiveMark
import app.sideline.radio.ui.components.HeroBadge
import app.sideline.radio.ui.components.Icons
import kotlin.time.Duration

// What the player page and the mini player say and offer in each playback status. Every `when`
// lists all statuses, so a new one has to be placed on purpose.

/** The one short status line, or null while a replay or an episode simply plays. */
internal fun NowPlaying.statusLine(): String? = when (status) {
    Status.Idle -> null

    Status.Loading -> "Connecting"

    Status.Playing -> playingLine()

    Status.Pregame -> "Pregame"

    // Behind live wins: it holds wherever the playhead is, and a rewind may reach back into the game, where "Postgame" would be wrong.
    Status.Postgame -> if (isBehindLive()) "Behind live" else "Postgame"

    Status.Paused -> "Paused"

    Status.Ended -> if (isLive) "Broadcast ended" else "Finished"

    Status.Failed -> "Playback stopped after an error"

    Status.NotOnAir -> "Not on air yet"

    Status.NoLongerOnAir -> "No longer on air"
}

/** A line of explanation under the status, for the player page, which has room for it. */
internal fun NowPlaying.explanation(): String? = when (status) {
    Status.NotOnAir -> "The station has not started this broadcast."
    Status.NoLongerOnAir -> "This broadcast has ended."
    Status.Idle, Status.Loading, Status.Playing, Status.Pregame, Status.Postgame, Status.Paused, Status.Ended, Status.Failed -> null
}

/**
 * The status line takes the on-air green only while a live broadcast's game is in progress or
 * about to be: on air at its edge, or in its pregame as the rows show it. Never in its postgame,
 * nor beside a score held behind live or only as of a past moment.
 */
internal fun NowPlaying.isOnAir(): Boolean = when (status) {
    Status.Playing -> isLive && !isBehindLive() && !withoutLiveMark(score?.state)
    Status.Pregame -> true
    Status.Idle, Status.Loading, Status.Postgame, Status.Paused, Status.Ended, Status.Failed, Status.NotOnAir, Status.NoLongerOnAir -> false
}

/** The matchup card's badge for [row] as this plays it, or null for none. */
internal fun NowPlaying.heroBadge(row: Matchup): HeroBadge? {
    val onAir = isOnAir()
    val label = when {
        status == Status.Pregame -> "PREGAME"
        onAir -> "LIVE"
        isBehindLive() -> "DVR"
        !isLive -> "REPLAY"
        row.status is BroadcastStatus.Final || status == Status.Postgame -> "FINAL"
        else -> null
    } ?: return null
    return HeroBadge(label, onAir)
}

/** Behind its live edge a broadcast is not heard as it happens: the player page offers "Jump to live". */
internal fun NowPlaying.isBehindLive(): Boolean = when (liveEdge) {
    LiveEdge.Behind -> true
    LiveEdge.AtEdge, LiveEdge.Unknown -> false
}

/** What the main button does. */
internal enum class MainAction(val icon: ImageVector, val label: String) {
    Play(Icons.Play, "Play"),
    Pause(Icons.Pause, "Pause"),

    /** After a failure, before a broadcast is on air, or when one closed: [PlayerConnection.retry] starts it afresh. */
    Retry(Icons.Play, "Try again"),
}

/** Follows [PlayerConnection.togglePlayPause]: a stream that is trying to play offers pause. */
internal fun NowPlaying.mainAction(): MainAction = when (status) {
    Status.Loading, Status.Playing, Status.Pregame, Status.Postgame -> MainAction.Pause

    Status.Idle, Status.Paused -> MainAction.Play

    // A replay or an episode that played to its end starts over from play.
    Status.Ended -> if (isLive) MainAction.Retry else MainAction.Play

    Status.Failed, Status.NotOnAir, Status.NoLongerOnAir -> MainAction.Retry
}

/** Does what the main button drawn from [shown] offers. */
internal fun PlayerConnection.perform(shown: NowPlaying) = when (shown.mainAction()) {
    MainAction.Play, MainAction.Pause -> togglePlayPause(shown.status)
    MainAction.Retry -> retry()
}

/** The kind of transport for what is loaded, beside the main button. The player page and drive mode both draw from it. */
internal sealed interface Transport {
    /** Nothing to seek: a radio stream, or any stream whose length is not known yet. Stop only. */
    data object Unseekable : Transport

    /** A live broadcast's window, [duration] long: back 15 and the seek bar, and "Jump to live" while behind its edge. No forward 30: nothing is ahead of the edge. */
    data class LiveWindow(val duration: Duration) : Transport

    /** A replay or an episode of [duration]: back 15, forward 30 and the seek bar. */
    data class OnDemand(val duration: Duration) : Transport
}

internal fun NowPlaying.transport(): Transport {
    val known = duration ?: return Transport.Unseekable
    return if (isLive) Transport.LiveWindow(known) else Transport.OnDemand(known)
}

/** Whether the player's back-15 button is active in the 5-slot transport row. */
internal fun NowPlaying.canSeekBack(): Boolean = mainAction() != MainAction.Retry && when (transport()) {
    is Transport.OnDemand, is Transport.LiveWindow -> true
    Transport.Unseekable -> false
}

/** Whether the player's forward-30 button is active: on demand, or on a live window while behind live. */
internal fun NowPlaying.canSeekForward(): Boolean = mainAction() != MainAction.Retry && when (transport()) {
    is Transport.OnDemand -> true
    is Transport.LiveWindow -> isBehindLive()
    Transport.Unseekable -> false
}

private fun NowPlaying.playingLine(): String? = when {
    !isLive -> null
    isBehindLive() -> "Behind live"
    else -> "On air"
}
