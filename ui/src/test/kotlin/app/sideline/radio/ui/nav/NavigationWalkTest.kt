package app.sideline.radio.ui.nav

import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.drive.CarDrive
import org.junit.Test

/** Past this many states something stacks without end. */
private const val MOST_STATES = 600_000

/** A tab's own screen and five over it: every rule broke, when it broke at all, well within this. */
private const val DEEPEST_EXPANDED = 6

private val SHOW_OR_EPISODE = Regex("show-[AB]|Episode[AB]")

private val CAR_MOVES = setOf("tap LiveRoute tab", "Settings", "Drive mode row", "Exit drive mode", "back", "car connects", "car disconnects", "rotate")

private val PAGE_MOVES = setOf("tap LiveRoute tab", "tap ListenRoute tab", "All shows", "show show-A", "show show-B", "mini player", "About the show", "play EpisodeA", "play EpisodeB", "back")

/**
 * Walks the states the navigation can be put in, breadth first from the first launch, and checks in each that what was
 * opened closes back onto what was there ([edges]).
 */
class NavigationWalkTest {

    @Test
    fun `everything opened closes onto what was there`() {
        val walk = Walk()
        walk(start(offered = false), ::alike) { node ->
            walk.invariants(node)
            walk.edges(node)
            val world = node.world
            if (world.stack.size >= DEEPEST_EXPANDED) return@walk emptyList()
            // A rotation gives back the same state, which edges() has checked.
            onScreen(world) + listOfNotNull(backOf(world)) + fromOutside(world).filter { move -> move !== ROTATE }
        }
        walk.report()
    }

    /**
     * Show pages and the player only, every stack exact, as deep as they go: the walk above stops too soon to stack one
     * page a second time with others between.
     */
    @Test
    fun `however they are reached, a page is on a stack once and there is one player`() {
        val walk = Walk()
        walk(start(offered = true), { world -> world }) { node ->
            walk.invariants(node)
            val moves = (onScreen(node.world) + listOfNotNull(backOf(node.world))).filter { move -> move.name in PAGE_MOVES }
            moves.filter(::opensShow).forEach { move -> walk.keepsAll(node, move) }
            moves
        }
        walk.report()
    }

    @Test
    fun `marking or clearing the car moves nothing`() {
        val walk = Walk()
        walk(start(offered = true), { world -> world }) { node ->
            walk.invariants(node)
            markMoves(node.world).forEach { move ->
                val after = step(node.world, move)
                walk.check("marking or clearing the car moves nothing", after.navigation == node.world.navigation, node, move.name, after)
            }
            val moves = onScreen(node.world) + listOfNotNull(backOf(node.world)) + fromOutside(node.world)
            moves.filter { move -> move.name in CAR_MOVES } + markMoves(node.world)
        }
        walk.report()
    }

    private fun opensShow(move: Move) = move.name == "About the show" || move.name.startsWith("show ")

    /** A page opened takes nothing off, but for the player closing onto the page right under it. */
    private fun Walk.keepsAll(node: Node, move: Move) {
        val before = node.world
        val after = step(before, move)
        val closedOnto = before.stack.getOrNull(before.stack.lastIndex - 1)?.shows(after.current) == true
        check("opening a page takes nothing off", closedOnto || after.stack.containsAll(before.stack), node, move.name, after)
    }

    private fun start(offered: Boolean) = World(LiveRoute, TABS.associateWith { listOf(it) }, CarDrive.Away, bluetooth = false, loaded = Loaded.None, offered = offered)

    /** Visits the states from [start], each once as [key] tells them apart, going on by the moves [visit] gives. */
    private fun walk(start: World, key: (World) -> Any, visit: (Node) -> List<Move>) {
        val seen = hashSetOf(key(start))
        val queue = arrayListOf(Node(start, parent = null, move = "start"))
        var next = 0
        while (next < queue.size && next < MOST_STATES) {
            val node = queue[next++]
            visit(node).forEach { move -> found(node, move, key, seen, queue) }
        }
    }

    private fun found(from: Node, move: Move, key: (World) -> Any, seen: HashSet<Any>, queue: MutableList<Node>) {
        val world = step(from.world, move)
        if (seen.add(key(world))) queue.add(Node(world, from, move.name))
    }

    /**
     * The stack on screen exactly; a tab not shown by what matters when it is shown again. The two shows are alike, so
     * they are named in the order they come up.
     */
    private fun alike(world: World): String {
        val others = TABS.filter { it != world.tab }.joinToString(",") { tab -> glimpse(world.stacks.getValue(tab)) }
        val exact = "${world.stack.joinToString(">", transform = ::name)}|$others|${world.loaded}|${world.car}|${world.bluetooth}|${world.offered}"
        val first = SHOW_OR_EPISODE.find(exact)?.value?.takeLast(1)
        return if (first == "B") swapped(swapped(exact, kind = "show-"), kind = "Episode") else exact
    }

    private fun glimpse(stack: List<NavKey>) = "${name(stack.last())}:${PlayerRoute in stack}"

    private fun swapped(text: String, kind: String) = text
        .replace(oldValue = "${kind}A", newValue = "$kind?")
        .replace(oldValue = "${kind}B", newValue = "${kind}A")
        .replace(oldValue = "$kind?", newValue = "${kind}B")
}
