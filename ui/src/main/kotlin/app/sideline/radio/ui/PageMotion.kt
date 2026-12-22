package app.sideline.radio.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import app.sideline.radio.ui.components.LocalStatusStrip
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.statusStrip
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.nav.Sheet

/** Material's emphasized decelerate, for what comes forward or goes deeper. */
internal val FORWARD = CubicBezierEasing(a = 0.2f, b = 0f, c = 0f, d = 1f)

/** Android's curve for a predictive back. See https://developer.android.com/design/ui/mobile/guides/patterns/predictive-back */
internal val PREVIEW = CubicBezierEasing(a = 0.1f, b = 0.1f, c = 0f, d = 1f)

/** A back gesture, as far as the finger has taken it. */
internal val PAGE_PREVIEW: ContentTransform =
    scaleIn(tween(PREVIEW_MILLIS, easing = PREVIEW), initialScale = PREVIEW_IN_SCALE) +
        fadeIn(tween(PREVIEW_FADE_IN_MILLIS, delayMillis = PREVIEW_FADE_OUT_MILLIS, easing = LinearEasing)) togetherWith
        scaleOut(tween(PREVIEW_MILLIS, easing = PREVIEW), targetScale = PREVIEW_OUT_SCALE) +
        fadeOut(tween(PREVIEW_FADE_OUT_MILLIS, easing = LinearEasing))

/** The new page on the first frame, and none of the old one: something else moves, or nothing should. */
internal val AT_ONCE: ContentTransform = EnterTransition.None togetherWith fadeOut(snap())

private const val PAGE_MILLIS = 250

/** A page slides this fraction of its width. */
private const val SLIDE_SHARE = 12

// Faded through, so that the text of two pages is never on screen together: one is gone before the other shows.
private const val FADE_OUT_MILLIS = 90
private const val FADE_IN_MILLIS = 160

private const val PREVIEW_MILLIS = 300
private const val PREVIEW_OUT_SCALE = 0.9f
private const val PREVIEW_IN_SCALE = 1.1f
private const val PREVIEW_FADE_OUT_MILLIS = 105
private const val PREVIEW_FADE_IN_MILLIS = 195

/** A deeper page comes in from the right, over one that leaves to the left. */
private val PUSH = page(towardsStart = true)

/** Going back: the page leaves to the right. */
private val POP = page(towardsStart = false)

/**
 * How a page opened, or brought to the top, comes in. [withTab]: it came with its tab being switched to
 * ([TabArrival]). A page opened from the player is already there as the player's card folds off it.
 */
internal fun NavigationState.pushMotion(withTab: Boolean): ContentTransform = if (withTab || pageFromPlayer) AT_ONCE else PUSH

/** How the page under comes back. One the open player covers is not seen to: only the card moves. */
internal fun NavigationState.popMotion(withTab: Boolean): ContentTransform = if (withTab || playerOpen) AT_ONCE else POP

/**
 * Tells a page on top that changed as its tab was switched to, such as by a link that closes a tab's pages to show its
 * own screen: a tab switch moves nothing. [see] takes what each composition shows.
 */
internal class TabArrival(private var top: Any?, private var shown: Boolean) {
    /** The page on top that came with its tab, or null. */
    var page: Any? = null
        private set

    /** [top] is the page on top of the tab, and [shown] whether the tab is the one on screen. */
    fun see(top: Any?, shown: Boolean) {
        if (top != this.top) {
            page = top.takeUnless { this.shown && shown }
            this.top = top
        }
        this.shown = shown
    }
}

/** What a tab's NavDisplay is handed: each page in its [PageLayer], and whether a scene came with its tab being switched to. */
internal data class TabPages(val entries: List<NavEntry<NavKey>>, val cameWithTab: (Scene<NavKey>) -> Boolean)

/** The pages of the tab whose back stack is [stack], from its [decorated] entries; [active] is whether it is on screen. */
@Composable
internal fun rememberTabPages(stack: List<NavKey>, decorated: List<NavEntry<NavKey>>, active: Boolean): TabPages {
    // The shell draws the player (PlayerSurface) and drive mode (DriveLayer), so NavDisplay is never handed their routes.
    val screens = decorated.indices.filter { index -> stack.getOrNull(index).let { route -> route != PlayerRoute && route != DriveRoute } }
    // An inactive tab must not keep a Dialog sheet window mounted over the active tab.
    val kept = if (active) screens else screens.dropLastWhile { index -> stack.getOrNull(index) is Sheet }
    // A sheet is a window of its own; everything else is a page that moves. A wrapped entry is kept while its entry is
    // equal: a new one reads to NavDisplay as a change of scene.
    val entries = kept.map { index ->
        val entry = decorated[index]
        key(entry.contentKey) { remember(entry) { if (stack.getOrNull(index) is Sheet) entry else entry.asPage() } }
    }
    val top = kept.lastOrNull { index -> stack.getOrNull(index) !is Sheet }?.let { index -> decorated[index].contentKey }
    val arrival = remember { TabArrival(top, active) }
    arrival.see(top, active)
    return TabPages(entries) { scene -> arrival.page != null && scene.entries.lastOrNull()?.contentKey == arrival.page }
}

/**
 * One page as it moves. It takes its status bar strip, with its own wash, with it. Once it is leaving it takes no
 * touches, and once it has faded out it is not placed, so that a touch reaches the page under it.
 *
 * Back before a page is all the way in turns it round: Compose then fades the two pages by springs at once, over each
 * other, so the page going back fades itself out fast.
 */
@Composable
internal fun PageLayer(content: @Composable () -> Unit) {
    val transition = LocalNavAnimatedContentScope.current.transition
    val leaving = transition.targetState != EnterExitState.Visible
    // A page turned round heads back to where it came in from, not to where a leaving page goes.
    val turnedBack = transition.targetState == EnterExitState.PreEnter
    // Runs beside the fade, which cannot be read. A spring, unlike a tween, is kept when the transition is turned round.
    val presence = transition.animateFloat(
        transitionSpec = {
            if (targetState == EnterExitState.PreEnter) spring(stiffness = Spring.StiffnessHigh) else tween(PREVIEW_FADE_OUT_MILLIS, easing = LinearEasing)
        },
        label = "presence",
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
    val gone by remember(presence) { derivedStateOf { presence.value == 0f } }
    val statusBar = WindowInsets.statusBars
    val strip = remember { mutableStateOf<(() -> Wash)?>(null) }
    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(width = placeable.width, height = placeable.height) { if (!gone) placeable.place(0, 0) }
            }
            .then(if (leaving) Modifier.takingNoTouches() else Modifier)
            .graphicsLayer { alpha = if (turnedBack) presence.value.coerceIn(0f, 1f) else 1f }
            .statusStrip(statusBar, strip),
    ) {
        CompositionLocalProvider(LocalStatusStrip provides strip, content = content)
    }
}

private fun page(towardsStart: Boolean): ContentTransform {
    val way = if (towardsStart) 1 else -1
    return slideInHorizontally(tween(PAGE_MILLIS, easing = FORWARD)) { way * it / SLIDE_SHARE } +
        fadeIn(tween(FADE_IN_MILLIS, delayMillis = FADE_OUT_MILLIS)) togetherWith
        slideOutHorizontally(tween(PAGE_MILLIS, easing = FORWARD)) { -way * it / SLIDE_SHARE } +
        fadeOut(tween(FADE_OUT_MILLIS))
}

private fun NavEntry<NavKey>.asPage(): NavEntry<NavKey> = NavEntry(navEntry = this) { PageLayer { Content() } }

/** Consumes every touch before anything inside sees it, so that a press already down is let go of too. */
private fun Modifier.takingNoTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
