package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.playback.PlayerConnection

/** Whether a button that says Listen or Play has something to do for what is loaded: it is not already playing or trying to. */
internal fun NowPlaying.isStopped(): Boolean = mainAction() != MainAction.Pause

/** Resumes what is loaded, or tries it again, as [shown] offers; what already plays is left as it is. */
fun PlayerConnection.playIfStopped(shown: NowPlaying) {
    if (shown.isStopped()) perform(shown)
}
