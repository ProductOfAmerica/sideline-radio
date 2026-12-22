package app.sideline.radio.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.AppGraph
import app.sideline.radio.core.SleepChoice
import app.sideline.radio.core.SleepTimer
import app.sideline.radio.playback.setSleepTimer
import app.sideline.radio.playback.setSpeed
import app.sideline.radio.ui.components.ChoiceSheet
import app.sideline.radio.ui.components.SheetHeight
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.SheetSceneStrategy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The sheets of the listener's choices of how the loaded item plays. */
internal fun EntryProviderScope<NavKey>.playerChoiceEntries(app: AppGraph, navigator: Navigator) {
    entry<PlaybackSpeedRoute>(metadata = { SheetSceneStrategy.sheet(it, SheetHeight.Partial) }) { route ->
        PlaybackSpeedSheet(app, close = { navigator.close(route) })
    }
    entry<SleepTimerRoute>(metadata = { SheetSceneStrategy.sheet(it, SheetHeight.Partial) }) { route ->
        SleepTimerSheet(app, close = { navigator.close(route) })
    }
}

/** What the player page shows of the choices: the speed as kept, the sleep timer as it runs, and the sheets that change them. */
@Composable
internal fun rememberPlaybackChoices(app: AppGraph, navigator: Navigator): PlaybackChoices {
    val speed by app.settings.playbackSpeed.collectAsStateWithLifecycle(1f)
    val timer by rememberSleepTimer(app)
    return PlaybackChoices(
        speed = speed,
        sleep = sleepShown(timer, rememberSleepLeft(timer, app.clock)),
        onSpeed = { navigator.navigate(PlaybackSpeedRoute) },
        onSleepTimer = { navigator.navigate(SleepTimerRoute) },
    )
}

@Composable
private fun rememberSleepTimer(app: AppGraph): State<SleepTimer?> = remember { app.core.state.map { it.sleepTimer }.distinctUntilChanged() }
    .collectAsStateWithLifecycle(app.core.state.value.sleepTimer)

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

/** "Off" and the lengths, the running one filled. Choosing the running length again starts it over. */
@Composable
private fun SleepTimerSheet(app: AppGraph, close: () -> Unit) {
    val timer by rememberSleepTimer(app)
    ChoiceSheet(
        title = "Sleep timer",
        line = sleepLine(timer, rememberSleepLeft(timer, app.clock)),
        options = listOf(null) + SLEEP_LENGTHS.map(SleepChoice::After),
        selected = timer?.choice,
        label = ::sleepLabel,
        onChoose = { chosen ->
            app.player.setSleepTimer(chosen)
            close()
        },
    )
}
