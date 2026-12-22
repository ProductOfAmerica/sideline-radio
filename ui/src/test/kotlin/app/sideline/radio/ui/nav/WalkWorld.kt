package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.reminders.ExactAlarmsRoute
import app.sideline.radio.ui.drive.CarDrive
import app.sideline.radio.ui.drive.CarEvent
import app.sideline.radio.ui.drive.after
import app.sideline.radio.ui.drive.carEvent
import app.sideline.radio.ui.drive.driveOpen
import app.sideline.radio.ui.drive.followCar
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.player.PlaybackSpeedRoute
import app.sideline.radio.ui.podcasts.PodcastShowRoute
import app.sideline.radio.ui.teams.TeamRoute

/*
 * The world the navigation walk moves through: the real Navigator, NavigationState, saver and CarDrive. What the shell
 * does between them (the player dropped with nothing loaded, the car's two watchers) is written out here.
 */

internal val TABS: Set<NavKey> = linkedSetOf(LiveRoute, SearchRoute, ListenRoute)
internal val GAME = GameRoute("game")
private const val CAR = "car"

internal enum class Loaded { None, Live, EpisodeA, EpisodeB }

internal enum class Restore { No, Rotation, NewProcess }

internal data class World(
    val tab: NavKey,
    val stacks: Map<NavKey, List<NavKey>>,
    val car: CarDrive,
    val bluetooth: Boolean,
    val loaded: Loaded,
    val offered: Boolean,
    /** Whether the car's output is marked as the car. */
    val marked: Boolean = true,
) {
    val stack: List<NavKey> get() = stacks.getValue(tab)
    val current: NavKey get() = stack.last()
    val navigation: Pair<NavKey, Map<NavKey, List<NavKey>>> get() = tab to stacks
}

/** Something that happens: what it loads, what it changes around the app, and what it calls on the navigator. */
internal data class Move(
    val name: String,
    val load: Loaded? = null,
    val bluetooth: Boolean? = null,
    val marked: Boolean? = null,
    val offer: Boolean = false,
    val restore: Restore = Restore.No,
    val outside: Boolean = false,
    val navigate: ((Navigator) -> Unit)? = null,
)

/** A state found by the walk, and how it was reached. */
internal class Node(val world: World, private val parent: Node?, private val move: String) {
    fun path(): List<String> = if (parent == null) emptyList() else parent.path() + move
}

internal fun step(world: World, move: Move): World {
    val start = restored(world, move.restore)
    val state = NavigationState(startRoute = LiveRoute, topLevelRoute = start.tab, stacks = start.stacks)
    val navigator = Navigator(state)
    val loaded = move.load ?: start.loaded
    val offers = move.offer && !start.offered
    if (offers) navigator.navigate(ExactAlarmsRoute)
    move.navigate?.invoke(navigator)

    var car = watchScreen(start.car, state)
    val bluetooth = move.bluetooth ?: start.bluetooth
    val marked = move.marked ?: start.marked
    val carSeen = move.bluetooth != null || move.marked != null || move.restore != Restore.No
    if (carSeen) car = watchCar(car, bluetooth, navigator, marked, justMarked = marked && !start.marked)
    // The shell's effects, run as what is loaded changes and as drive mode goes.
    if (loaded == Loaded.None) navigator.nothingLoaded()
    if (loaded == Loaded.Live) navigator.withdraw(PlaybackSpeedRoute)
    car = watchScreen(car, state)
    val stacks = state.backStacks.mapValues { it.value.toList() }
    return World(state.topLevelRoute, stacks, car, bluetooth, loaded, start.offered || offers, marked)
}

internal fun name(route: NavKey): String = when (route) {
    is PodcastShowRoute -> route.showUid
    is TeamRoute -> "Team"
    is GameRoute -> "Game"
    else -> route.toString().substringBefore("Route").substringAfterLast('.')
}

/** [world] as it comes back from what was saved of it; a process started again has nothing loaded. */
private fun restored(world: World, restore: Restore): World {
    if (restore == Restore.No) return world
    val saved = savedNavigation(world.tab, TABS.map(world.stacks::getValue), process = "one")
    val process = if (restore == Restore.Rotation) "one" else "two"
    val restored = restoredNavigation(saved, LiveRoute, TABS, process)
    val loaded = if (restore == Restore.NewProcess) Loaded.None else world.loaded
    return world.copy(tab = restored.tab, stacks = restored.stacks, loaded = loaded)
}

private fun watchScreen(car: CarDrive, state: NavigationState): CarDrive {
    if (state.driveOpen == car.driveOpen) return car
    return car.after(if (state.driveOpen) CarEvent.EnteredDriveMode else CarEvent.LeftDriveMode)
}

private fun watchCar(car: CarDrive, bluetooth: Boolean, navigator: Navigator, marked: Boolean, justMarked: Boolean): CarDrive {
    val outputs = if (bluetooth) setOf(CAR) else emptySet()
    val name = if (marked) CAR else null
    val seen = car.carEvent(name, outputs, justMarked)?.let(car::after) ?: car
    return navigator.followCar(seen) ?: seen
}
