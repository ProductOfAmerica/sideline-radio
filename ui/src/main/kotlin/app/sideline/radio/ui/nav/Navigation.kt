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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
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
 * A route shown as a sheet in a window of its own, over everything in the app window; its entry asks for it with
 * [SheetSceneStrategy.sheet]. A page or the player opening takes its place; drive mode and another sheet leave it.
 */
interface Sheet : NavKey

/** A sheet the app raised by itself. Its offer is made once, so what arrives from outside opens under it. */
interface Offer : Sheet

/** The player, the card the shell draws over whichever tab is showing. It stays under a page or drive mode opened over it. */
@Serializable
data object PlayerRoute : NavKey

/** A sheet of the open player's own, such as its sleep timer's choices: it goes when the player goes. */
interface OverPlayer : Sheet

/** Drive mode: few, large targets for the car. Always on top of its stack; the shell draws it over everything. */
@Serializable
data object DriveRoute : NavKey

/** A page about one thing among several of its kind, such as one show's: [subject] says which, whatever else the route carries. */
interface PageOf : NavKey {
    val subject: String
}

/** Whether this and [other] show the same page or sheet. */
internal fun NavKey.shows(other: NavKey): Boolean = this == other || (this is PageOf && other is PageOf && javaClass == other.javaClass && subject == other.subject)

// One back stack per tab, so a tab keeps its place and scroll position while another is open.
// See https://github.com/android/nav3-recipes/tree/main/app/src/main/java/com/example/nav3recipes/multiplestacks

/**
 * Where the listener is: the selected tab and what they opened on it. Left out is what the app puts there or takes away
 * by itself (an [Offer], drive mode, which the car opens and closes, and the player with its choices, which go with what
 * they play), so that none of it reads as the listener having moved on. What they do to the player is a touch or a Back,
 * which the shell notes.
 */
data class Place(val tab: NavKey, val stack: List<NavKey>)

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

    /** The route on top. */
    val current: NavKey get() = stack.last()

    val place: Place get() = Place(topLevelRoute, stack.filterNot { it is Offer || it == DriveRoute || it == PlayerRoute || it is OverPlayer })

    /** The screen under any sheets and drive mode: a page, a tab's own screen, or the player. */
    val screen: NavKey get() = stack.last { it !is Sheet && it != DriveRoute }

    val playerOpen: Boolean get() = screen == PlayerRoute

    val driveOpen: Boolean get() = current == DriveRoute

    /** Whether the player is on a stack, open or under a page. */
    val playerKept: Boolean get() = backStacks.values.any { PlayerRoute in it }

    /** Whether the page on top was opened from the player, which is right under it. */
    val pageFromPlayer: Boolean get() = stack.getOrNull(stack.lastIndex - 1) == PlayerRoute && current !is Sheet && current != DriveRoute

    private val mutableStacks: Map<NavKey, NavBackStack<NavKey>> = stacks.mapValues { (_, stack) -> NavBackStack(stack.toMutableStateList()) }

    private val stack: List<NavKey> get() = backStacks.getValue(topLevelRoute)

    /** The sheets under [sheet] on the current tab, from the bottom up, or null while [sheet] is not on it. */
    fun sheetsUnder(sheet: NavKey): List<NavKey>? {
        val at = stack.indexOf(sheet)
        return if (at < 0) null else stack.take(at).filterIsInstance<Sheet>()
    }

    /**
     * Puts [route] on top of the current tab. Nothing is lost by opening: what it opens over is there when it closes,
     * but for a sheet's window, which a page or the player takes the place of. A stack holds a page once, and all the
     * stacks together one player: opening one that is there already brings it to the top, except the page right under
     * the player, which the player closes onto. While drive mode is up, everything else opens under it.
     */
    internal fun open(route: NavKey) {
        val stack = mutableStacks.getValue(topLevelRoute)
        if (stack.last().shows(route)) return
        val drive = if (stack.last() == DriveRoute) stack.removeAt(stack.lastIndex) else null
        put(stack, route)
        drive?.let(stack::add)
    }

    /** [route], tapped outside the app: the sheets in its way go, and an [Offer] not yet answered stays on top of it. */
    internal fun arrive(route: NavKey) {
        val stack = mutableStacks.getValue(topLevelRoute)
        val offer = stack.firstOrNull { held -> held is Offer }
        offer?.let(stack::remove)
        if (route is Sheet) closeWindows()
        open(route)
        offer?.let(stack::add)
    }

    /** Takes the sheets in windows off the top of the current tab. */
    internal fun closeWindows() {
        val stack = mutableStacks.getValue(topLevelRoute)
        while (stack.last() is Sheet) stack.removeAt(stack.lastIndex)
    }

    /** Takes what is [gone] off every stack, leaving what is over it. */
    internal fun drop(gone: (NavKey) -> Boolean) {
        mutableStacks.values.forEach { stack -> stack.removeAll { held -> gone(held) } }
    }

    /** Takes the player and its sheets off every stack. */
    internal fun dropPlayer() = drop { it == PlayerRoute || it is OverPlayer }

    /** Takes everything off [tab] but its own screen, and says whether there was anything. */
    internal fun popToRoot(tab: NavKey): Boolean {
        val stack = mutableStacks.getValue(tab)
        val popped = stack.size > 1
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        return popped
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

    private fun put(stack: NavBackStack<NavKey>, route: NavKey) {
        when {
            route == DriveRoute -> stack.add(route)

            route is Sheet -> {
                // One of the player's choice sheets at a time.
                if (route is OverPlayer && stack.last() is OverPlayer) stack.removeAt(stack.lastIndex)
                if (!stack.last().shows(route)) stack.add(route)
            }

            route == PlayerRoute -> {
                closeWindows()
                dropPlayer()
                stack.add(route)
            }

            else -> placePage(stack, route)
        }
    }

    private fun placePage(stack: NavBackStack<NavKey>, page: NavKey) {
        closeWindows()
        if (stack.last() == PlayerRoute && stack.getOrNull(stack.lastIndex - 1)?.shows(page) == true) {
            stack.removeAt(stack.lastIndex)
            return
        }
        // The route already there keeps its scroll and what it loaded.
        val held = stack.firstOrNull { it.shows(page) } ?: page
        stack.removeAll { it.shows(page) }
        stack.add(held)
    }
}

class Navigator(private val state: NavigationState) {

    /** Where the listener is now, to hand back to [arrive] by a tap that has something to load first. */
    val place: Place get() = state.place

    private val reselects = MutableSharedFlow<NavKey>(extraBufferCapacity = 1)

    /** Each tap on the selected tab while its own screen is on top: that screen scrolls to its top. */
    val reselected: SharedFlow<NavKey> = reselects.asSharedFlow()

    /** Search's part of [reselected]: its field, ready to type. */
    val searchAsked: Flow<Unit> = reselected.filter { it == SearchRoute }.map { }

    private val fresh = Channel<NavKey>(Channel.CONFLATED)

    /** A tab a link has just opened ([openTab]): its screen shows itself from the start. Held until that screen is there to read it. */
    val openedAfresh: Flow<NavKey> = fresh.receiveAsFlow()

    /**
     * A tab: switches to it, or, tapped while selected, closes every page on it, and with none says so
     * ([reselected]). Anything else opens over the current tab ([NavigationState.open]).
     */
    fun navigate(route: NavKey) {
        when {
            route !in state.backStacks -> state.open(route)
            route != state.topLevelRoute -> state.topLevelRoute = route
            !state.popToRoot(route) -> reselects.tryEmit(route)
        }
    }

    /** A link that names a tab's own screen, such as "Edit": that tab with nothing on it, from the start. */
    fun openTab(tab: NavKey) {
        state.popToRoot(tab)
        state.topLevelRoute = tab
        fresh.trySend(tab)
    }

    /**
     * Something tapped outside the app: over the screen the listener was on. [since] is [place] as it was at the tap,
     * so that one that took a while to load opens nothing once the listener has moved on. Drive mode is never covered
     * from outside. False when nothing was opened.
     */
    fun arrive(route: NavKey, since: Place = place): Boolean {
        if (state.driveOpen || place != since) return false
        state.arrive(route)
        return true
    }

    fun goBack() = state.back()

    /**
     * Goes back only while [route] is the screen on top. A screen keeps taking taps while it
     * animates out, so a second close, or one after a system back, then leaves the screen below alone.
     * False when something else is on top, and so nothing closed.
     */
    fun close(route: NavKey): Boolean {
        if (state.current != route) return false
        goBack()
        return true
    }

    /** Closes the open player, first any sheet of its own over it; nothing while something else is over it. */
    fun closePlayer() {
        while (state.current == PlayerRoute || state.current is OverPlayer) goBack()
    }

    /**
     * Nothing is loaded: the player's choice sheets go, and the player, from wherever they are, without touching what is
     * over them. Under drive mode the player waits, as the listener may play something else before leaving: call again as
     * drive mode goes.
     */
    fun nothingLoaded() {
        if (state.driveOpen) state.drop { it is OverPlayer } else state.dropPlayer()
    }

    /** [choice] no longer applies to what is loaded: it goes from wherever it is, under drive mode too, where it cannot close itself. */
    fun withdraw(choice: OverPlayer) = state.drop { it == choice }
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
    // The player goes with what it played, which a process started again does not have.
    val keepsPlayer = navigation.process == process
    val stacks = navigation.stacks.mapNotNull { stack ->
        val tab = stack.firstOrNull()?.let(::restoredRoute)?.takeIf { route -> route in tabs } ?: return@mapNotNull null
        val shown = stack.asSequence().drop(1).mapNotNull(::restoredRoute).filter { route -> keepsPlayer || (route != PlayerRoute && route !is OverPlayer) }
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
