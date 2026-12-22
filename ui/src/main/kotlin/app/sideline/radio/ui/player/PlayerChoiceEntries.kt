package app.sideline.radio.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.AppGraph
import app.sideline.radio.playback.setSpeed
import app.sideline.radio.ui.components.ChoiceSheet
import app.sideline.radio.ui.components.SheetHeight
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.SheetSceneStrategy

/** The sheets of the listener's choices of how the loaded item plays. */
internal fun EntryProviderScope<NavKey>.playerChoiceEntries(app: AppGraph, navigator: Navigator) {
    entry<PlaybackSpeedRoute>(metadata = { SheetSceneStrategy.sheet(it, SheetHeight.Partial) }) { route ->
        PlaybackSpeedSheet(app, close = { navigator.close(route) })
    }
}

/** What the player page shows of the choices: the speed as kept, and the sheet that changes it. */
@Composable
internal fun rememberPlaybackChoices(app: AppGraph, navigator: Navigator): PlaybackChoices {
    val speed by app.settings.playbackSpeed.collectAsStateWithLifecycle(1f)
    return PlaybackChoices(speed, onSpeed = { navigator.navigate(PlaybackSpeedRoute) })
}

/** The speeds, the chosen one filled. Closes itself when nothing is loaded or a live item replaces the replay. */
@Composable
private fun PlaybackSpeedSheet(app: AppGraph, close: () -> Unit) {
    val speed by app.settings.playbackSpeed.collectAsStateWithLifecycle(1f)
    LaunchedEffect(Unit) {
        app.core.playing.collect { playing -> if (playing.id == null || playing.isLive) close() }
    }
    ChoiceSheet(
        title = "Playback speed",
        line = null,
        options = PLAYBACK_SPEEDS,
        selected = speed,
        label = ::speedText,
        onChoose = { chosen ->
            app.player.setSpeed(chosen)
            close()
        },
    )
}
