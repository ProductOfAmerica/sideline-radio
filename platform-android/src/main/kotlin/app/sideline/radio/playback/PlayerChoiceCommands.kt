package app.sideline.radio.playback

// The listener's choices about how the loaded item plays. Extensions, as pause() is one.

/**
 * Plays replays and episodes at [speed], the loaded one and those after it: the service keeps the choice
 * ([app.sideline.radio.data.Settings.playbackSpeed]). Ignored while a live broadcast is loaded, which plays at 1x,
 * and dropped while the activity is stopped.
 */
fun PlayerConnection.setSpeed(speed: Float) = connection.command { controller -> controller.setPlaybackSpeed(speed) }
