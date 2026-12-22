package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.playback.PlayerConnection

// Apart from PlayerStatus.kt, which holds as many functions as detekt lets a file.

/** Plays what is loaded, drawn as [shown], unless it already plays or is trying to: what a control that asks to listen does. */
fun PlayerConnection.playIfStopped(shown: NowPlaying) {
    if (shown.mainAction() != MainAction.Pause) perform(shown)
}
