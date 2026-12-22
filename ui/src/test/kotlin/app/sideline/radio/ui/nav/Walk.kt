package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.drive.driveOpen
import app.sideline.radio.ui.player.PlaybackSpeedRoute
import org.junit.Assert.fail

/** The longest a stack gets in any state where no rule is broken. */
private const val MOST_ON_A_STACK = 8

/** The rules broken so far in a walk, each with the shortest way found to break it. */
internal class Walk {
    private val failures = LinkedHashMap<String, String>()

    fun report() {
        if (failures.isNotEmpty()) fail(failures.entries.joinToString("\n", "\n") { (rule, how) -> "BROKEN: $rule\n      $how" })
    }

    fun check(rule: String, holds: Boolean, node: Node, did: String, after: World) {
        if (holds || rule in failures) return
        val path = (node.path() + did).joinToString(" -> ")
        failures[rule] = "$path\n      before ${describe(node.world)}\n      after  ${describe(after)}"
    }

    /** What must be true of every state, [world], reached from [node] by [did]; of those past the deepest expanded too. */
    fun invariants(node: Node, did: String = "(state)", world: World = node.world) {
        stackRules(world).forEach { (rule, holds) -> check(rule, holds, node, did, world) }
        worldRules(world).forEach { (rule, holds) -> check(rule, holds, node, did, world) }
    }

    private fun describe(world: World): String {
        val stacks = TABS.joinToString(" ") { tab -> describe(world.stacks.getValue(tab), shown = tab == world.tab) }
        return "$stacks ${world.car} ${world.loaded}"
    }

    private fun describe(stack: List<NavKey>, shown: Boolean): String {
        val mark = if (shown) "*" else ""
        return mark + stack.joinToString(separator = ">", prefix = "[", postfix = "]", transform = ::name)
    }

    private fun stackRules(world: World): List<Pair<String, Boolean>> = world.stacks.flatMap { (tab, stack) -> stackRules(stack, shown = tab == world.tab, tab) }

    private fun stackRules(stack: List<NavKey>, shown: Boolean, tab: NavKey): List<Pair<String, Boolean>> {
        val windows = stack.dropWhile { it !is Sheet }
        val twice = stack.indices.any { later -> stack.take(later).any { earlier -> earlier.shows(stack[later]) } }
        val bare = stack.indices.any { at -> stack[at] is OverPlayer && PlayerRoute !in stack.take(at) }
        val driveLast = stack.last() == DriveRoute && shown
        return listOf(
            "a stack starts with its tab" to (stack.first() == tab),
            "a page or sheet is on a stack once" to !twice,
            "nothing but a sheet or drive mode is over a sheet's window" to windows.all { it is Sheet || it == DriveRoute },
            "drive mode is last, on the current tab" to (DriveRoute !in stack || driveLast),
            "a sheet of the player's has the player under it" to !bare,
            "a stack stays short" to (stack.size <= MOST_ON_A_STACK),
        )
    }

    private fun worldRules(world: World): List<Pair<String, Boolean>> {
        val held = world.stacks.values.flatten()
        val choices = held.filterIsInstance<OverPlayer>()
        val speedStays = world.loaded == Loaded.Live && PlaybackSpeedRoute in choices
        val nothing = world.loaded == Loaded.None
        val idlePlayer = nothing && world.current != DriveRoute && PlayerRoute in held
        return listOf(
            "one player" to (held.count { it == PlayerRoute } <= 1),
            "no player with nothing loaded, drive mode aside" to !idlePlayer,
            "the car's state knows whether drive mode is up" to (world.car.driveOpen == (world.current == DriveRoute)),
            "a sheet of the player's applies to what is loaded, under drive mode too" to !(speedStays || (nothing && choices.isNotEmpty())),
        )
    }
}
