package app.sideline.radio.ui.player

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The share of its way down that a back gesture takes the open card, as it takes a sheet. */
private const val BACK_SHARE = 0.25f

/** A card let go slower than a flick goes to the nearer end. */
private const val HALF_WAY = 0.5f

/** The numbers of a sheet's way back (components/SheetMotion.kt): 0.001 of the card's way is under 2 px of 1862. */
private val SPRING = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 700f, visibilityThreshold = 0.001f)

/** Where the card is going or rests: over the whole window, as the mini player, or off the screen below. */
internal enum class PlayerPlace { Open, Mini, Gone }

/**
 * Where the player's card is and what moves it, between the mini player ([progress] 0) and the window (1), and off the
 * screen below ([away]). Read its positions in layout, draw and layer blocks only, so that a move composes nothing.
 * Its springs run in [scope], which carries the system's animation scale.
 */
@Stable
internal class PlayerMotion(private val scope: CoroutineScope, initial: PlayerPlace) {
    /** What the route and the loaded item say, written by [follow] only. */
    var wanted by mutableStateOf(initial)
        private set

    /** Where the card is going or rests. */
    var heading by mutableStateOf(initial)
        private set

    /** 1 slid off below the screen, 0 in place. */
    var away by mutableFloatStateOf(if (initial == PlayerPlace.Gone) 1f else 0f)
        private set

    /** Whether a finger holds it. */
    var held by mutableStateOf(false)
        private set

    /** The pixels from the mini player's top to the window's, which a drag covers: set as the surface is measured. */
    var miniTop by mutableFloatStateOf(0f)

    /** The pixels from the window's left edge to the mini player: set with [miniTop]. */
    var miniLeft by mutableFloatStateOf(0f)

    /** The pixels from the mini player to the window's right edge. */
    var miniRight by mutableFloatStateOf(0f)

    /** From the mini player, 0, to the window, 1, with a back gesture's preview. */
    val progress: Float get() = (position - back * BACK_SHARE).coerceIn(0f, 1f)

    /**
     * [progress] as the page's own alpha follows it: a back gesture's preview leaves the page solid, and a card that goes
     * on from one fades it from there.
     */
    val pageProgress: Float get() = (position / solidFrom).coerceIn(0f, 1f)

    /** Whether a finger is down on the card, moving it or not, as the card tells it. */
    var touched = false

    val moving by derivedStateOf { held || settling }

    /** Whether the open card rests over the whole window, so nothing under it needs placing. */
    val covering by derivedStateOf { heading == PlayerPlace.Open && !moving && progress == 1f && away == 0f }

    val pageShown by derivedStateOf { progress > 0f }

    val miniShown by derivedStateOf { progress < 1f }

    /** Whether it is between its ends, where the art is in flight. */
    val flying by derivedStateOf { progress > 0f && progress < 1f }

    val onScreen by derivedStateOf { away < 1f }

    val leaving by derivedStateOf { wanted == PlayerPlace.Gone }

    private var position by mutableFloatStateOf(if (initial == PlayerPlace.Open) 1f else 0f)
    private var back by mutableFloatStateOf(0f)

    /** The way of the card at and above which the page is solid. */
    private var solidFrom by mutableFloatStateOf(1f)
    private var settling by mutableStateOf(false)

    /** Of [position], per second. */
    private var speed = 0f

    /** The pixels moved under the finger since it took hold. */
    private var travelled = 0f
    private var job: Job? = null
    private var returning: Job? = null

    /**
     * Heads for [place] when what is wanted of the card changes, or is there [atOnce], for a card that nothing shows.
     * The route and the item win over a finger on it.
     */
    fun follow(place: PlayerPlace, atOnce: Boolean = false) {
        if (place == wanted) return
        wanted = place
        held = false
        if (atOnce) jump(place) else head(place, speed)
    }

    /** A finger takes hold: a settling card stops where it is. */
    fun grab() {
        travelled = 0f
        if (!settling) return
        job?.cancel()
        settling = false
        held = true
    }

    /** Moves the card [pixels] down (negative up) and returns the part it took. A card that is leaving takes none. */
    fun drag(pixels: Float): Float {
        if (wanted == PlayerPlace.Gone || miniTop <= 0f) return 0f
        val to = (position - pixels / miniTop).coerceIn(0f, 1f)
        if (to == position) return 0f
        job?.cancel()
        settling = false
        held = true
        travelled += abs(pixels)
        val used = (position - to) * miniTop
        position = to
        return used
    }

    /**
     * The finger lets go at [velocity] px/s, down positive. A flick of [minFling] or more decides where the card goes; a
     * touch that moved no further than [slop] leaves it heading where it was, so that a second tap, or one that catches
     * it, does not send it back; else it goes to the nearer end. [follows] takes the route there and says whether it
     * could; where it could not, the card goes back to where it is wanted. Returns where it goes, or null when nothing was
     * moved or the card is leaving.
     */
    fun release(velocity: Float, minFling: Float, slop: Float, follows: (PlayerPlace) -> Boolean = { true }): PlayerPlace? {
        // A page's own scroll let go, with the card at rest.
        if (!held && velocity < minFling) return null
        held = false
        val moved = travelled
        travelled = 0f
        if (wanted == PlayerPlace.Gone) {
            head(PlayerPlace.Gone, 0f)
            return null
        }
        val chosen = when {
            moved <= slop && abs(velocity) < minFling -> heading
            releaseOpens(position, velocity, minFling) -> PlayerPlace.Open
            else -> PlayerPlace.Mini
        }
        val place = if (follows(chosen)) chosen else wanted
        head(place, if (miniTop > 0f) -velocity / miniTop else 0f)
        return place
    }

    /** A back gesture [fraction] of the way: the open card follows it down by up to [BACK_SHARE] of its way. */
    fun back(fraction: Float) {
        returning?.cancel()
        back = fraction
    }

    /** A back gesture called off: the card eases back up. */
    fun cancelBack() {
        returning = scope.launch { animate(initialValue = back, targetValue = 0f, animationSpec = SPRING) { value, _ -> back = value } }
    }

    private fun jump(place: PlayerPlace) {
        job?.cancel()
        returning?.cancel()
        back = 0f
        solidFrom = 1f
        speed = 0f
        settling = false
        heading = place
        position = if (place == PlayerPlace.Open) 1f else 0f
        away = if (place == PlayerPlace.Gone) 1f else 0f
    }

    private fun head(place: PlayerPlace, velocity: Float) {
        // At either end nothing shows of it; on the way the page would step in its fade.
        if (position == 0f || position == 1f) solidFrom = 1f
        // A committed back gesture goes on from its preview.
        if (back > 0f) {
            returning?.cancel()
            position = progress
            solidFrom = position.coerceAtLeast(1f - BACK_SHARE)
            back = 0f
        }
        val bound = settling || isAt(place)
        if (place == heading && bound) return
        val resting = !settling && !held
        heading = place
        job?.cancel()
        // The mini player comes and goes at once: a card at rest there has no way to travel.
        val atMini = resting && position == 0f
        if (atMini && place != PlayerPlace.Open) {
            away = if (place == PlayerPlace.Gone) 1f else 0f
            settling = false
            return
        }
        if (resting && away == 1f) away = 0f
        settle(place, velocity)
    }

    private fun isAt(place: PlayerPlace): Boolean = when (place) {
        PlayerPlace.Open -> position == 1f && away == 0f
        PlayerPlace.Mini -> position == 0f && away == 0f
        PlayerPlace.Gone -> away == 1f
    }

    private fun settle(place: PlayerPlace, velocity: Float) {
        settling = true
        speed = velocity
        job = scope.launch {
            coroutineScope {
                launch { settlePosition(if (place == PlayerPlace.Open) 1f else 0f) }
                launch { animate(initialValue = away, targetValue = if (place == PlayerPlace.Gone) 1f else 0f, animationSpec = SPRING) { value, _ -> away = value } }
            }
            settling = false
            solidFrom = 1f
            speed = 0f
        }
    }

    // From the finger's speed, and no further: a fast one would carry the spring past its end.
    private suspend fun settlePosition(target: Float) {
        AnimationState(initialValue = position, initialVelocity = speed).animateTo(target, SPRING) {
            position = value.coerceIn(0f, 1f)
            speed = this.velocity
            if (position == target) cancelAnimation()
        }
        position = target
    }
}

/**
 * A drag the page scrolls with moves the card: up while the card is not open, and down with what the page leaves over at
 * its top, as a sheet's does (components/Sheet.kt, SheetScroll). [letGo] settles the card.
 */
internal class PlayerScroll(private val motion: PlayerMotion, private val letGo: (velocity: Float) -> Unit) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = if (available.y < 0f) drag(available.y, source) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = if (available.y != 0f) drag(available.y, source) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity { // Let go short of open while moving up: the card settles, and the page does not fling.
        val cardFirst = motion.held && motion.progress < 1f
        if (available.y >= 0f || !cardFirst) return Velocity.Zero
        letGo(available.y)
        return available
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        // Only a drag that moved the card can close it: a flick that runs the page to its top leaves the card be.
        if (!motion.held) return Velocity.Zero
        letGo(available.y)
        return available
    }

    // A screen reader scrolls with no finger, and nothing then lets the card go: the page scrolls, and the card stays.
    private fun drag(pixels: Float, source: NestedScrollSource): Offset {
        val byFinger = source == NestedScrollSource.UserInput && (motion.touched || motion.held)
        return if (byFinger) Offset(0f, motion.drag(pixels)) else Offset.Zero
    }
}

/** Whether a card let go at [velocity] px/s (down positive) opens: a flick decides, else the nearer end. */
internal fun releaseOpens(position: Float, velocity: Float, minFling: Float): Boolean = if (abs(velocity) >= minFling) velocity < 0f else position >= HALF_WAY

/**
 * The finger lets go: the card settles ([PlayerMotion.release]) and the route follows where it goes. It cannot close with a
 * sheet or drive mode over the player.
 */
internal fun letGo(motion: PlayerMotion, navigator: Navigator, velocity: Float, minFling: Float, slop: Float) {
    motion.release(velocity, minFling, slop) { place ->
        when (place) {
            PlayerPlace.Mini -> navigator.close(PlayerRoute)

            PlayerPlace.Open -> {
                navigator.navigate(PlayerRoute)
                true
            }

            PlayerPlace.Gone -> true
        }
    }
}

/** Tells [motion] while a finger is down on this, taking nothing from what is under or in it. */
internal fun Modifier.touches(motion: PlayerMotion): Modifier = pointerInput(motion) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        motion.touched = true
        try {
            awaitAllUp()
        } finally {
            motion.touched = false
        }
    }
}

private suspend fun AwaitPointerEventScope.awaitAllUp() {
    do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
    } while (event.changes.any { it.pressed })
}
