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
import app.sideline.radio.core.endingGame
import app.sideline.radio.playback.setSleepTimer
import app.sideline.radio.playback.setSpeed
import app.sideline.radio.ui.components.ChoiceSheet
import app.sideline.radio.ui.components.SheetHeight
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.SheetSceneStrategy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Duration

/** The sheets of the listener's choices of how the loaded item plays. */
internal fun EntryProviderScope<NavKey>.playerChoiceEntries(app: AppGraph, navigator: Navigator) {
    entry<PlaybackSpeedRoute>(metadata = { SheetSceneStrategy.sheet(it, SheetHeight.Partial) }) { route ->
        PlaybackSpeedSheet(app, close = { navigator.close(route) })
    }
    entry<SleepTimerRoute>(metadata = { SheetSceneStrategy.sheet(it, SheetHeight.Partial) }) { route ->
        SleepTimerSheet(app, close = { navigator.close(route) })
    }
}

/**
 * What the player page shows of the choices: the speed as kept, the sleep timer as it runs for an item at [position] of
 * [duration], and the sheets that change them.
 */
@Composable
internal fun rememberPlaybackChoices(app: AppGraph, navigator: Navigator, position: Duration, duration: Duration?): PlaybackChoices {
    val speed by app.settings.playbackSpeed.collectAsStateWithLifecycle(1f)
    val timer by rememberSleepTimer(app)
    val counted = rememberSleepLeft(timer, app.clock)
    val left = if (timer?.choice == SleepChoice.EndOfItem) duration?.let { itemLeft(position, it, speed) } else counted
    return PlaybackChoices(
        speed = speed,
        sleep = sleepShown(timer, left),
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

/** "Off", the lengths and the end of what is loaded, the running one filled. Choosing the running length again starts it over. */
@Composable
private fun SleepTimerSheet(app: AppGraph, close: () -> Unit) {
    val timer by rememberSleepTimer(app)
    val player by remember { app.core.playing }.collectAsStateWithLifecycle(app.core.playingNow)
    val gameToWait by remember { app.core.state.map { it.endingGame() != null }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(app.core.state.value.endingGame() != null)
    val item = player.item?.description
    ChoiceSheet(
        title = "Sleep timer",
        line = sleepLine(timer, rememberSleepLeft(timer, app.clock), item),
        options = listOf(null) + SLEEP_LENGTHS.map(SleepChoice::After) + listOfNotNull(endChoice(player, gameToWait, timer?.choice)),
        selected = timer?.choice,
        label = { sleepLabel(it, item) },
        onChoose = { chosen ->
            app.player.setSleepTimer(chosen)
            close()
        },
    )
}
