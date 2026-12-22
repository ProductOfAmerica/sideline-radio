package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.reminders.ExactAlarmsRoute
import app.sideline.radio.ui.player.PlaybackSpeedRoute

/* The rules of what each move from a state of the navigation walk does. */

/** Checks every move from [node]'s state. */
internal fun Walk.edges(node: Node) {
    back(node)
    if (screenOf(node.world) == Screen.Page) tabs(node)
    onScreenMoves(node)
    restores(node)
    slowArrivals(node)
    fromOutside(node.world).filter { it.outside || it.offer }.forEach { arrival(node, it) }
}

private fun isPlayers(route: NavKey): Boolean = route == PlayerRoute || route is OverPlayer

private fun Map<NavKey, List<NavKey>>.without(drop: (NavKey) -> Boolean) = mapValues { (_, stack) -> stack.filterNot(drop) }

/** What the listener themselves put on screen: the tab, and its pages and sheets. Written out here, not taken from [Place], so that a wrong Place shows. */
private fun openedByListener(world: World) = world.tab to world.stack.filterNot { it is Offer || it == DriveRoute || isPlayers(it) }

/** Whether this is [before] with some routes taken off, the rest in their order. */
private fun List<NavKey>.isKeptFrom(before: List<NavKey>): Boolean {
    var from = 0
    return all { route ->
        val at = (from until before.size).firstOrNull { index -> before[index] == route } ?: return false
        from = at + 1
        true
    }
}

private fun Walk.back(node: Node) {
    val world = node.world
    val back = backOf(world) ?: return
    val after = step(world, back)
    val expected = if (world.stack.size > 1) {
        val popped = world.stacks + (world.tab to world.stack.dropLast(1))
        // With nothing loaded, leaving drive mode drops the player it covered.
        world.tab to if (world.loaded == Loaded.None) popped.without(::isPlayers) else popped
    } else {
        LiveRoute to world.stacks
    }
    val speedGone = after.current != PlaybackSpeedRoute && expected.second.getValue(expected.first).last() == PlaybackSpeedRoute
    check("Back takes off the top, or goes to Live from another tab's own screen", after.navigation == expected || speedGone, node, "back", after)
}

private fun Walk.tabs(node: Node) {
    val world = node.world
    for (tab in TABS) {
        val there = step(world, tabTap(tab))
        if (tab == world.tab) {
            val own = world.stacks + (tab to listOf(tab))
            check("the selected tab goes to its own screen", there.stacks == own && there.tab == tab, node, "tap $tab", there)
        } else {
            val home = step(there, tabTap(world.tab))
            check("another tab and back changes nothing", home.navigation == world.navigation, node, "tap $tab, tap ${world.tab}", home)
        }
    }
}

private fun Walk.restores(node: Node) {
    val world = node.world
    val rotated = step(world, ROTATE)
    check("rotation changes nothing", rotated.navigation == world.navigation && rotated.car == world.car, node, "rotate", rotated)
    val killed = step(world, KILL)
    val kept = world.stacks.without(::isPlayers)
    check("a new process loses the player and its sheets only", killed.tab == world.tab && killed.stacks == kept, node, "kill", killed)
}

private fun Walk.onScreenMoves(node: Node) {
    val moves = onScreen(node.world) + listOf(CAR_ON).filter { !node.world.bluetooth }
    for (move in moves.filterNot { it.name.startsWith("tap ") }) {
        val opened = step(node.world, move)
        invariants(node, move.name, opened)
        if (move.name == "Edit") edit(node, opened) else open(node, move, opened)
    }
}

private fun Walk.edit(node: Node, opened: World) {
    check("Edit shows Search's own screen", opened.tab == SearchRoute && opened.stack == listOf(SearchRoute), node, "Edit", opened)
    val home = step(opened, checkNotNull(backOf(opened)))
    check("one Back from Edit returns to Live", home.tab == LiveRoute && home.current == node.world.current, node, "Edit, back", home)
}

/** What [move] opened, in [opened], closes back onto what was there. */
private fun Walk.open(node: Node, move: Move, opened: World) {
    val world = node.world
    if (opened.current == world.current) return
    val underPlayer = world.stack.getOrNull(world.stack.lastIndex - 1)
    if (move.name == "About the show" && underPlayer?.shows(opened.current) == true) {
        check("About the show already under the player closes the player onto it", opened.stack == world.stack.dropLast(1), node, move.name, opened)
        return
    }
    // Stop, a choice made and Exit only take away.
    if (opened.tab == world.tab && opened.stack.isKeptFrom(world.stack)) return
    val opener = screenOf(world)
    when {
        opened.current == DriveRoute -> drive(node, move, opened)
        opened.current is Sheet -> if (opensSheet(world, opened)) sheet(node, move.name, opened)
        opened.current == PlayerRoute -> if (opener != Screen.Drive && opener != Screen.Player) player(node, move.name, opened)
        opener != Screen.Window -> page(node, move.name, opened)
    }
}

/** Whether [opened] has a sheet on top that closes back: one stacked, or the offer, over anything but drive mode. */
private fun opensSheet(from: World, opened: World): Boolean {
    val stacked = opened.stack.size > from.stack.size || opened.current is Offer
    return stacked && screenOf(from) != Screen.Drive
}

private fun Walk.drive(node: Node, move: Move, opened: World) {
    if (node.world.current == DriveRoute) return
    val leaving = listOf(EXIT_DRIVE, Move("back") { it.close(DriveRoute) }) + listOf(CAR_OFF).filter { move === CAR_ON }
    for (way in leaving) {
        val after = step(opened, way)
        check("leaving drive mode gives back what was there", after.navigation == node.world.navigation, node, "${move.name}, ${way.name}", after)
    }
}

private fun Walk.sheet(node: Node, did: String, opened: World) {
    val after = step(opened, checkNotNull(backOf(opened)))
    check("closing a sheet gives back what was there", after.navigation == node.world.navigation, node, "$did, back", after)
}

private fun Walk.player(node: Node, did: String, opened: World) {
    val world = node.world
    if (world.current is OverPlayer) return
    val after = step(opened, checkNotNull(backOf(opened)))
    // The player leaves wherever it was, and so does the sheet it was asked for from.
    val closed = world.stacks.without(::isPlayers)
    val expected = if (world.current is Sheet) closed + (world.tab to closed.getValue(world.tab).dropLast(1)) else closed
    check("closing the player gives back what was there", after.tab == world.tab && after.stacks == expected, node, "$did, back", after)
}

private fun Walk.page(node: Node, did: String, opened: World) {
    val world = node.world
    val after = step(opened, checkNotNull(backOf(opened)))
    check("Back from a page returns to the screen it was opened from", after.current == world.current && after.tab == world.tab, node, "$did, back", after)
    val kept = world.stack.filterNot { it.shows(opened.current) }
    check("opening a page loses nothing", after.stacks.getValue(after.tab) == kept, node, "$did, back", after)
}

/** A tap from outside that loads for a while: what the listener does meanwhile wins over it, and what the app does by itself does not. */
private fun Walk.slowArrivals(node: Node) {
    val world = node.world
    val appsOwn = fromOutside(world).filter { it.offer || it === CAR_ON || it === CAR_OFF }
    for (move in onScreen(world) + listOfNotNull(backOf(world)) + appsOwn) {
        slowArrival(node, move, PlayerRoute, Loaded.Live)
        slowArrival(node, move, GAME, load = null)
    }
}

private fun Walk.slowArrival(node: Node, move: Move, route: NavKey, load: Loaded?) {
    val world = node.world
    val tappedAt = NavigationState(startRoute = LiveRoute, topLevelRoute = world.tab, stacks = world.stacks).place
    val moved = step(world, move)
    // The item alone, then the item and what was tapped.
    val played = step(moved, Move("loaded", load = load))
    val arrived = step(moved, Move("loaded and shown", load = load, outside = true) { it.arrive(route, tappedAt) })
    val did = "tap $route outside, ${move.name}, it loads"
    val (rule, holds) = when {
        openedByListener(moved) != openedByListener(world) -> "a slow tap opens nothing once the listener has moved on" to (arrived.navigation == played.navigation)
        moved.current == DriveRoute -> "a slow tap does not cover drive mode" to (arrived.navigation == played.navigation)
        else -> "a slow tap still arrives while the listener stays put" to (arrived.stack.lastOrNull { it !is Offer } == route)
    }
    check(rule, holds, node, did, arrived)
    invariants(node, did, arrived)
}

/** A tap from outside, or the offer. */
private fun Walk.arrival(node: Node, move: Move) {
    val world = node.world
    val after = step(world, move)
    check("nothing from outside moves the car's state", after.car == world.car, node, move.name, after)
    if (ExactAlarmsRoute in world.stack) {
        check("an unanswered offer stays up whatever arrives", ExactAlarmsRoute in after.stacks.getValue(after.tab), node, move.name, after)
    }
    when {
        world.current != DriveRoute -> if (move.outside) shown(node, move.name, after) else offerOver(node, move.name, after)
        move.outside -> uncovered(node, move.name, after)
        else -> offerWaits(node, move.name, after)
    }
}

private fun Walk.offerOver(node: Node, did: String, after: World) {
    val over = if (node.world.offered) node.world.stack else node.world.stack + ExactAlarmsRoute
    check("the offer opens over what is there and takes nothing off", after.stack == over, node, did, after)
}

private fun Walk.uncovered(node: Node, did: String, after: World) {
    // A live broadcast taken from a row takes a speed sheet waiting under drive mode with it.
    val stacks = node.world.stacks
    val untouched = if (after.loaded == Loaded.Live) stacks.without { it == PlaybackSpeedRoute } else stacks
    check("drive mode is not covered or changed from outside", after.current == DriveRoute && after.stacks == untouched, node, did, after)
}

private fun Walk.offerWaits(node: Node, did: String, after: World) {
    val left = step(after, EXIT_DRIVE)
    val plain = step(node.world, EXIT_DRIVE)
    val waits = after.current == DriveRoute && left.current == ExactAlarmsRoute
    val answered = waits && step(left, checkNotNull(backOf(left))).navigation == plain.navigation
    check("the offer waits under drive mode", answered, node, "$did, Exit, back", left)
}

private fun Walk.shown(node: Node, did: String, after: World) {
    val world = node.world
    val route = after.stack.last { it !is Offer }
    check("what was tapped outside is on screen, or under an unanswered offer", route == PlayerRoute || route == GAME, node, did, after)
    val answered = if (after.current is Offer) step(after, checkNotNull(backOf(after))) else after
    val closed = step(answered, checkNotNull(backOf(answered)))
    val kept = world.stacks + (world.tab to world.stack.dropLastWhile { it is Sheet })
    val playerGone = route == PlayerRoute || after.loaded == Loaded.None
    val expected = if (playerGone) kept.without(::isPlayers) else kept
    check("Back from what was tapped outside returns to the screen that was there", closed.tab == world.tab && closed.stacks == expected, node, "$did, back", closed)
}
