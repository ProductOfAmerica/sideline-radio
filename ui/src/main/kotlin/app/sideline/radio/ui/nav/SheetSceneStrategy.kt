package app.sideline.radio.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.get
import androidx.navigation3.runtime.metadata
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.Sheet
import app.sideline.radio.ui.components.SheetState
import app.sideline.radio.ui.components.rememberSheetState

// Routes shown as sheets over the screen they opened on. Modelled on the bottom sheet recipe for
// Navigation 3, with Material's sheet replaced by ours. See
// https://github.com/android/nav3-recipes/tree/main/app/src/main/java/com/example/nav3recipes/bottomsheet

/**
 * Shows the route on top as a [Sheet] when its entry asks for one with [sheet], over the screen under
 * it, which stays as it is. Back, the scrim, a drag and the sheet's own buttons all end in
 * [Navigator.close]; the sheet then slides away before it goes. The sheet on top shows [notices]. Under drive mode no
 * sheet has a window, which would be over it; the sheet is kept, and is back at rest as drive mode closes.
 */
class SheetSceneStrategy(private val navigation: NavigationState, private val navigator: Navigator, private val notices: Notices) : SceneStrategy<NavKey> {

    override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>): Scene<NavKey>? {
        val entry = entries.lastOrNull()
        val route = entry?.metadata?.get(SheetKey)
        if (entry == null || route == null) return null
        return SheetScene(entry = entry, under = entries.dropLast(1), route = route, navigation = navigation, navigator = navigator, notices = notices)
    }

    private object SheetKey : NavMetadataKey<Sheet>

    companion object {
        /** An entry's metadata showing [route] as a sheet. */
        fun sheet(route: Sheet): Map<String, Any> = metadata { put(SheetKey, route) }
    }

    private class SheetScene(
        entry: NavEntry<NavKey>,
        /** The entries under the sheet, which stay on screen behind it. */
        under: List<NavEntry<NavKey>>,
        route: Sheet,
        navigation: NavigationState,
        navigator: Navigator,
        notices: Notices,
    ) : OverlayScene<NavKey> {
        override val key: Any = entry.contentKey
        override val previousEntries: List<NavEntry<NavKey>> = under
        override val overlaidEntries: List<NavEntry<NavKey>> = under
        override val entries: List<NavEntry<NavKey>> = listOf(entry)

        // As last seen: a sheet sliding away is on no stack, and keeps the window it has.
        private var sheetsUnder = emptyList<NavKey>()

        // Handed over by the content, which NavDisplay composes before it can remove the scene.
        private var sheetState: SheetState? = null

        override val content: @Composable () -> Unit = {
            val state = rememberSheetState()
            SideEffect { sheetState = state }
            val driveOpen = navigation.driveOpen
            // Windows stack in the order they are made: one over other sheets is made a frame after them, so it stays on top,
            // and made again when one is put under it, as what is tapped outside is under an unanswered offer.
            navigation.sheetsUnder(route)?.let { sheetsUnder = it }
            var afterUnder by remember(driveOpen, sheetsUnder) { mutableStateOf(false) }
            if (sheetsUnder.isNotEmpty()) {
                LaunchedEffect(driveOpen, sheetsUnder) {
                    withFrameNanos {}
                    afterUnder = true
                }
            }
            val beforeUnder = sheetsUnder.isNotEmpty() && !afterUnder
            if (!driveOpen && !beforeUnder) {
                Sheet(
                    state,
                    // Read here, where it recomposes, so the notice line moves between the shell and the sheet in one frame.
                    onTop = navigation.current == route,
                    notices = notices,
                    onClose = { navigator.close(route) },
                ) { entry.Content() }
            }
        }

        // Equal by key alone: NavDisplay keys a sheet's composition by its scene, and only under an equal
        // key does the activity made again after a rotation find what the sheet saved.
        override fun equals(other: Any?): Boolean = other is SheetScene && other.key == key

        override fun hashCode(): Int = key.hashCode()

        override suspend fun onRemove() {
            sheetState?.hide()
        }
    }
}
