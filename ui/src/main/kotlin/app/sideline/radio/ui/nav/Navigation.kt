package app.sideline.radio.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.util.UUID

/** Another in each process, so a restore can tell a rotation, which keeps its sheet, from a process started again. */
private val THIS_PROCESS = UUID.randomUUID().toString()

// The tabs. A feature's deeper routes live in that feature's own package.

@Serializable
data object LiveRoute : NavKey

@Serializable
data object ListenRoute : NavKey

@Serializable
data object SearchRoute : NavKey

/**
 * A route shown over the screen below it: a sheet in a window of its own, which its entry asks for with
 * [SheetSceneStrategy.sheet], or the player, which the shell draws. [Navigator] keeps one only on top of a stack, the
 * player under its own sheets too ([OverPlayer]), and a state saved by another process comes back without them.
 */
interface Sheet : NavKey

/** The player, the card the shell draws over whichever tab is showing (ui/player/PlayerSurface.kt). */
@Serializable
data object PlayerRoute : Sheet

/** A small sheet of the open player's own, such as its sleep timer's choices: it opens over the player and leaves it there. */
interface OverPlayer : Sheet

/** Drive mode: few, large targets for the car. Opens on top of whichever tab is showing. */
@Serializable
data object DriveRoute : NavKey

// One back stack per tab, so a tab keeps its place and scroll position while another is open.
// See https://github.com/android/nav3-recipes/tree/main/app/src/main/java/com/example/nav3recipes/multiplestacks

/**
 * Kept across a rotation and the process being stopped as one string ([savedNavigation]). Restored by
 * [restoredNavigation], so a route this build no longer has is left out rather than stopping the app.
 */
@Composable
fun rememberNavigationState(startRoute: NavKey, topLevelRoutes: Set<NavKey>): NavigationState = rememberSaveable(saver = navigationSaver(startRoute, topLevelRoutes)) {
    NavigationState(startRoute, startRoute, topLevelRoutes.associateWith { listOf(it) })
}

/**
 * Null, which starts afresh on [start], for a value that is not this saver's string. The build before
 * Live, Listen and Search kept its selected tab at the same place in the saved state, as a MutableState:
 * this function opens no group, so its value sits where the caller's first saved value did.
 */
internal fun navigationSaver(start: NavKey, tabs: Set<NavKey>) = Saver<NavigationState, Any>(
    save = { savedNavigation(it.topLevelRoute, it.backStacks.values) },
    restore = { saved -> (saved as? String)?.let { text -> restoredNavigation(text, start, tabs) }?.let { restored -> NavigationState(startRoute = start, topLevelRoute = restored.tab, stacks = restored.stacks) } },
)

/** Read by the shell; changed only through [Navigator]. [stacks] holds each tab's back stack, the tab first. */
class NavigationState internal constructor(val startRoute: NavKey, topLevelRoute: NavKey, stacks: Map<NavKey, List<NavKey>>) {
    var topLevelRoute: NavKey by mutableStateOf(topLevelRoute)

    /** Each tab's back stack, the tab first; live, so it follows [Navigator]'s changes. */
    val backStacks: Map<NavKey, List<NavKey>> get() = mutableStacks

    /** The route on screen. */
    val current: NavKey get() = backStacks.getValue(topLevelRoute).last()

    /** Whether the player is open: on top of the current tab, or under only sheets of its own ([OverPlayer]). */
    val playerOpen: Boolean get() = backStacks.getValue(topLevelRoute).lastOrNull { it !is OverPlayer } == PlayerRoute

    private val mutableStacks: Map<NavKey, NavBackStack<NavKey>> = stacks.mapValues { (_, stack) -> NavBackStack(stack.toMutableStateList()) }

    /**
     * Puts [route] on top of the current tab. What opens over a [Sheet] takes its place, but for an [OverPlayer] sheet,
     * which the player stays under.
     */
    internal fun open(route: NavKey) {
        val stack = mutableStacks.getValue(topLevelRoute)
        while (stack.last().givesWayTo(route)) stack.removeAt(stack.lastIndex)
        // A second tap during the transition must not stack the same screen twice.
        if (stack.last() != route) stack.add(route)
    }

    /** Takes the route on top off the current tab, or leaves the tab for the start tab when it is at its root. */
    internal fun back() {
        val stack = mutableStacks.getValue(topLevelRoute)
        if (stack.last() == topLevelRoute) {
            topLevelRoute = startRoute
        } else {
            stack.removeLastOrNull()
        }
    }

    @Composable
    fun toDecoratedEntriesByTab(entryProvider: (NavKey) -> NavEntry<NavKey>): Map<NavKey, List<NavEntry<NavKey>>> = mutableStacks.mapValues { (_, stack) ->
        rememberDecoratedNavEntries(
            backStack = stack,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator<NavKey>(),
            ),
            entryProvider = entryProvider,
        )
    }
}

class Navigator(private val state: NavigationState) {

    private val searchAsks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Each tap on Search's tab while its own screen is on top: it asks that screen for its field, ready to type. */
    val searchAsked: SharedFlow<Unit> = searchAsks.asSharedFlow()

    /**
     * Switches tab when [route] is one, otherwise opens it on top of the current tab. What opens over
     * a [Sheet] takes its place, so a sheet is only ever on top, or the player under an [OverPlayer]
     * one: under a page, the page's back gesture would draw the sheet's window while it runs.
     * Search's tab, its own screen on top, asks it for its field ([searchAsked]).
     */
    fun navigate(route: NavKey) {
        if (route in state.backStacks) {
            if (route == SearchRoute && state.current == SearchRoute) searchAsks.tryEmit(Unit)
            state.topLevelRoute = route
        } else {
            state.open(route)
        }
    }

    fun goBack() = state.back()

    /**
     * Goes back only while [route] is the screen on top. A screen keeps taking taps while it
     * animates out, so a second close, or one after a system back, then leaves the screen below alone.
     */
    fun close(route: NavKey) {
        if (state.current == route) goBack()
    }

    /** Closes the open player, and first any sheet of its own over it; nothing while it is not open. */
    fun closePlayer() {
        while (state.playerOpen) goBack()
    }
}

// Saving and restoring. Each route is saved by its class's name and its fields, as NavKeySerializer
// writes it, so any route a feature declares is saved without being listed here.

/** A saved [NavigationState] as this build can show it: the selected tab, and each tab's back stack in tab order. */
internal data class RestoredNavigation(val tab: NavKey, val stacks: Map<NavKey, List<NavKey>>)

internal fun savedNavigation(tab: NavKey, stacks: Collection<List<NavKey>>, process: String = THIS_PROCESS): String = Json.encodeToString(SavedNavigation(tab.saved(), stacks.map { stack -> stack.map { route -> route.saved() } }, process))

/**
 * [saved] for this build, whose tabs are [tabs] with [start] the first. A route that this build no
 * longer has, or can no longer read, is left out: a selected tab that is not one of [tabs] (Tonight,
 * Teams or Podcasts, the tabs before Live, Listen and Search) gives [start]; a back stack whose first
 * route is not one of [tabs] goes, and each tab without a stack starts afresh; any other such route in a
 * stack goes on its own. A [Sheet] goes too unless [process] saved it: a rotation keeps the sheet it
 * had, but a process started again opens on the screen under it, the one the launch screen waits for.
 */
internal fun restoredNavigation(saved: String, start: NavKey, tabs: Set<NavKey>, process: String = THIS_PROCESS): RestoredNavigation {
    val navigation = try {
        Json.decodeFromString<SavedNavigation>(saved)
    } catch (_: SerializationException) {
        // Saved in another shape, by another build.
        return RestoredNavigation(start, tabs.associateWith { listOf(it) })
    }
    val keepsSheets = navigation.process == process
    val stacks = navigation.stacks.mapNotNull { stack ->
        val tab = stack.firstOrNull()?.let(::restoredRoute)?.takeIf { route -> route in tabs } ?: return@mapNotNull null
        val shown = stack.asSequence().drop(1).mapNotNull(::restoredRoute).filter { route -> keepsSheets || route !is Sheet }
        // With a route left out, the same screen can come twice in a row, which the navigator never stacks.
        val above = shown.fold(emptyList<NavKey>()) { kept, route -> if (kept.lastOrNull() == route) kept else kept + route }
        tab to listOf(tab) + above
    }.toMap()
    val tab = restoredRoute(navigation.tab)?.takeIf { it in tabs } ?: start
    return RestoredNavigation(tab, tabs.associateWith { stacks[it] ?: listOf(it) })
}

/** The selected tab and each tab's back stack, the tab first. [process] is the saving process's [THIS_PROCESS]; the build before sheets saved none. */
@Serializable
private data class SavedNavigation(val tab: JsonElement, val stacks: List<List<JsonElement>>, val process: String? = null)

private fun NavKey.saved(): JsonElement = Json.encodeToJsonElement(NavKeySerializer<NavKey>(), this)

/** Null for a route whose class this build no longer has, or whose fields it can no longer read. */
// Null rather than a failure: restoredNavigation leaves an unreadable route out, with its stack when it is the first.
@Suppress("NullForError")
private fun restoredRoute(saved: JsonElement): NavKey? = try {
    Json.decodeFromJsonElement(NavKeySerializer<NavKey>(), saved)
} catch (_: ClassNotFoundException) {
    null
} catch (_: SerializationException) {
    null
}

/** Whether this route, on top of a stack, is taken off it as [next] opens. */
private fun NavKey.givesWayTo(next: NavKey): Boolean {
    val staysUnder = this == PlayerRoute && next is OverPlayer
    return this is Sheet && this != next && !staysUnder
}
