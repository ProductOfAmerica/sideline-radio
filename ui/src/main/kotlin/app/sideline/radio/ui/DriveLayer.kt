package app.sideline.radio.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalStatusStrip
import app.sideline.radio.ui.components.NoticeLine
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.noticePlace
import app.sideline.radio.ui.components.statusStrip
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

private const val FADE_IN_MILLIS = 200
private const val FADE_OUT_MILLIS = 150
private const val SCALE_MILLIS = 250

/** The size drive mode comes forward from, and leaves at. */
private const val AWAY_SCALE = 0.96f

private val FORWARD = CubicBezierEasing(a = 0.2f, b = 0f, c = 0f, d = 1f)

/** Android's curve for a predictive back. See https://developer.android.com/design/ui/mobile/guides/patterns/predictive-back */
private val PREVIEW = CubicBezierEasing(a = 0.1f, b = 0.1f, c = 0f, d = 1f)

/** How much a back gesture, all the way, shrinks drive mode, and by how far of its way drive mode has faded out. */
private const val PREVIEW_SHRINK = 0.1f
private const val PREVIEW_FADED = 0.35f

private const val RETURN_STIFFNESS = 700f

/** The drive route's entry on the current tab, while drive mode is up. */
internal fun NavigationState.driveEntry(decoratedByTab: Map<NavKey, List<NavEntry<NavKey>>>): NavEntry<NavKey>? {
    if (!driveOpen) return null
    return decoratedByTab.getValue(topLevelRoute).getOrNull(backStacks.getValue(topLevelRoute).indexOf(DriveRoute))
}

/** Where the drive layer is in coming, going and following a back gesture. */
@Stable
internal class DriveCover(open: Boolean) {
    val shown = MutableTransitionState(open)

    /** How far a back gesture has gone, 0 to 1. */
    val back = Animatable(0f)

    /** Whether drive mode is all there is to see, so nothing under it needs placing. */
    val covering: Boolean get() = shown.isIdle && shown.currentState && back.value == 0f
}

/** The cover of drive mode as [open] asks, at rest where it is as this is first composed. */
@Composable
internal fun rememberDriveCover(open: Boolean): DriveCover {
    val cover = remember { DriveCover(open) }
    cover.shown.targetState = open
    return cover
}

/**
 * [content], which drive mode covers: once it has all of the window ([DriveCover.covering]), [content] stays placed, and
 * is not drawn, read out or focused.
 */
@Composable
internal fun UnderDrive(cover: DriveCover, content: @Composable BoxScope.() -> Unit) {
    val covered = cover.covering
    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent { if (!cover.covering) drawContent() }
            .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)
            .focusProperties { onEnter = { if (cover.covering) cancelFocusChange() } }
            .focusGroup(),
        content = content,
    )
}

/**
 * Drive mode over everything in the app window, under which nothing changes. [entry] is the drive route's while it is up;
 * the last one is kept while the layer leaves, and its view model with it. [notices] shows over it while it is up, and
 * [onBack] closes drive mode.
 */
@Composable
internal fun BoxScope.DriveLayer(cover: DriveCover, entry: NavEntry<NavKey>?, notices: Notices, onBack: () -> Unit) {
    val last = remember { LastEntry() }
    if (entry != null) last.entry = entry
    DriveBack(cover, enabled = entry != null, onBack)
    val strip = remember { mutableStateOf<(() -> Wash)?>(null) }
    AnimatedVisibility(
        visibleState = cover.shown,
        enter = fadeIn(tween(FADE_IN_MILLIS)) + scaleIn(tween(SCALE_MILLIS, easing = FORWARD), initialScale = AWAY_SCALE),
        exit = fadeOut(tween(FADE_OUT_MILLIS)) + scaleOut(tween(SCALE_MILLIS, easing = FORWARD), targetScale = AWAY_SCALE),
    ) {
        val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val scale = 1f - PREVIEW_SHRINK * PREVIEW.transform(cover.back.value)
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - cover.back.value / PREVIEW_FADED).coerceIn(0f, 1f)
                }
                .background(Sideline.colors.field)
                // Taps and drags stop here rather than reach what is under.
                .pointerInput(Unit) {}
                .statusStrip(WindowInsets.statusBars, strip),
        ) {
            CompositionLocalProvider(LocalBottomChrome provides navigationBar, LocalStatusStrip provides strip) {
                last.entry?.Content()
            }
            // Drive's list, with no bar over it, is kept from showing through the navigation bar as the bar's is. Taps
            // and drags on it do not reach the rows it covers.
            NavigationBarGround(Modifier.align(Alignment.BottomCenter).pointerInput(Unit) {})
        }
    }
    if (entry != null) NoticeLine(notices, noticePlace())
}

private class LastEntry {
    var entry: NavEntry<NavKey>? = null
}

/** Back closes drive mode, which shrinks and fades with the gesture first. */
@Composable
private fun DriveBack(cover: DriveCover, enabled: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    // A committed gesture leaves the layer where it was; it starts over the next time.
    LaunchedEffect(enabled) {
        if (enabled) cover.back.snapTo(0f)
    }
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { event -> cover.back.snapTo(event.progress) }
            onBack()
        } catch (cancellation: CancellationException) {
            scope.launch { cover.back.animateTo(0f, spring(stiffness = RETURN_STIFFNESS)) }
            throw cancellation
        }
    }
}
