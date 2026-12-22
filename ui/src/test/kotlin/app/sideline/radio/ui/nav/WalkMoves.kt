package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.player.PlaybackSpeedRoute
import app.sideline.radio.ui.player.SleepTimerRoute
import app.sideline.radio.ui.podcasts.AllShowsRoute
import app.sideline.radio.ui.podcasts.PodcastShowRoute
import app.sideline.radio.ui.settings.SettingsRoute
import app.sideline.radio.ui.teams.TeamRoute

/* What can be done in each state of the navigation walk: which button calls what, from each feature's *Entries.kt. */

internal val EXIT_DRIVE = Move("Exit drive mode") { it.close(DriveRoute) }
internal val CAR_ON = Move("car connects", bluetooth = true)
internal val CAR_OFF = Move("car disconnects", bluetooth = false)
internal val ROTATE = Move("rotate", restore = Restore.Rotation)
internal val KILL = Move("process killed, reopened", restore = Restore.NewProcess)

private val TEAM = TeamRoute(sourceUid = "school", name = "Tennessee", logoUrl = null)
private val SHOWS = mapOf("show-A" to Loaded.EpisodeA, "show-B" to Loaded.EpisodeB)
private val COLOR = ArgbColor(0xFFB54D00.toInt())

/** The switch in Settings that marks the car, or clears the mark. */
internal fun markMoves(world: World): List<Move> {
    if (world.current != SettingsRoute) return emptyList()
    return listOf(if (world.marked) Move("clear the car mark", marked = false) else Move("mark the car", marked = true))
}

internal enum class Screen { Drive, Window, Player, Page }

internal fun screenOf(world: World): Screen = when {
    world.current == DriveRoute -> Screen.Drive
    world.current is Sheet -> Screen.Window
    world.current == PlayerRoute -> Screen.Player
    else -> Screen.Page
}

/** Back, or the close control: null where it leaves the app. */
internal fun backOf(world: World): Move? {
    val top = world.current
    return when {
        screenOf(world) == Screen.Player -> Move("back") { it.closePlayer() }
        screenOf(world) != Screen.Page -> Move("back") { it.close(top) }
        world.stack.size > 1 || world.tab != LiveRoute -> Move("back") { it.goBack() }
        else -> null
    }
}

internal fun tabTap(tab: NavKey): Move = Move("tap $tab tab") { it.navigate(tab) }

/** What the listener can do on what is on screen. */
internal fun onScreen(world: World): List<Move> = when (screenOf(world)) {
    Screen.Drive -> onDrive(world)
    Screen.Window -> onSheet(world)
    Screen.Player -> onPlayer(world)
    Screen.Page -> onPage(world)
}

/** What happens to the app from outside it. */
internal fun fromOutside(world: World): List<Move> = buildList {
    addAll(listOf(ROTATE, KILL, if (world.bluetooth) CAR_OFF else CAR_ON))
    if (world.loaded != Loaded.None) {
        add(Move("Stop on the notification", load = Loaded.None))
        add(Move("media notification tapped", outside = true) { it.arrive(PlayerRoute) })
    }
    add(Move("widget row or reminder for a broadcast", load = Loaded.Live, outside = true) { it.arrive(PlayerRoute) })
    add(Move("game with nothing to play, or not-started row", outside = true) { it.arrive(GAME) })
    if (!world.offered) add(Move("offer of exact alarms arrives", offer = true))
}

private fun go(name: String, route: NavKey) = Move(name) { it.navigate(route) }

private fun play(what: Loaded) = Move("play $what", load = what)

private fun star(world: World): List<Move> = if (world.offered) emptyList() else listOf(Move("star a first team", offer = true))

private fun onDrive(world: World): List<Move> {
    val stop = Move("drive Stop", load = Loaded.None)
    return listOf(EXIT_DRIVE, play(Loaded.Live)) + listOf(stop).filter { world.loaded != Loaded.None }
}

private fun onSheet(world: World): List<Move> {
    val top = world.current
    if (top !is GameRoute) return listOf(Move("choose or answer") { it.close(top) })
    val another = Move("Listen, another broadcast", load = Loaded.Live) { it.close(top) }
    val same = go("Listen, the loaded broadcast", PlayerRoute)
    return listOf(another) + listOf(same).filter { world.loaded == Loaded.Live } + star(world)
}

private fun onPlayer(world: World): List<Move> = buildList {
    add(Move("Stop", load = Loaded.None) { it.closePlayer() })
    add(go("Drive mode", DriveRoute))
    SHOWS.filterValues { it == world.loaded }.keys.forEach { add(go("About the show", PodcastShowRoute(it))) }
    if (world.loaded != Loaded.Live) add(go("speed", PlaybackSpeedRoute))
    add(go("sleep timer", SleepTimerRoute))
    addAll(star(world))
}

private fun onPage(world: World): List<Move> {
    val miniPlayer = listOf(go("mini player", PlayerRoute)).filter { world.loaded != Loaded.None }
    return TABS.map(::tabTap) + miniPlayer + onPageBody(world)
}

private fun onPageBody(world: World): List<Move> = when (val top = world.current) {
    LiveRoute -> onLive()
    ListenRoute -> listOf(go("game row", GAME), play(Loaded.EpisodeB), go("All shows", AllShowsRoute), go("Settings", SettingsRoute))
    SearchRoute -> onSearch(world)
    is TeamRoute -> listOf(go("game row", GAME), play(Loaded.EpisodeB)) + star(world)
    AllShowsRoute -> SHOWS.keys.map { go("show $it", PodcastShowRoute(it, COLOR)) }
    is PodcastShowRoute -> listOf(play(SHOWS.getValue(top.showUid)))
    SettingsRoute -> onSettings(world)
    else -> emptyList()
}

// Latest episodes, of any show, on Live; Search's results too.
private fun playAnything() = listOf(play(Loaded.Live), play(Loaded.EpisodeA), play(Loaded.EpisodeB))

private fun onLive(): List<Move> = listOf(go("game row", GAME), Move("Edit") { it.openTab(SearchRoute) }, go("Settings", SettingsRoute)) + playAnything()

private fun onSearch(world: World): List<Move> = listOf(go("game row", GAME), go("school", TEAM), go("Settings", SettingsRoute)) + playAnything() + star(world)

private fun onSettings(world: World): List<Move> {
    val reminders = Move("reminders switched on", offer = true)
    return listOf(go("Drive mode row", DriveRoute)) + listOf(reminders).filter { !world.offered }
}
