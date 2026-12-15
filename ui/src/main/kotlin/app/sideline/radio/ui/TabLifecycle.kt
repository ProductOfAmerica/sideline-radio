package app.sideline.radio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * A tab's lifecycle: its parent's, capped at [maxLifecycle] as the frame that composes the cap is applied, so the tab
 * shown is resumed, and the one hidden paused, before that frame is drawn. rememberLifecycleOwner caps it in a
 * LaunchedEffect, which runs after the frame is drawn: for that frame the status bar kept the hidden tab's wash
 * (PublishStatusStrip) over the tab shown.
 */
@Composable
internal fun rememberTabLifecycleOwner(maxLifecycle: Lifecycle.State): LifecycleOwner {
    val parent = LocalLifecycleOwner.current
    val owner = remember(parent) { TabLifecycleOwner() }
    DisposableEffect(key1 = owner, key2 = parent) {
        val observer = LifecycleEventObserver { _, event -> owner.parent = event.targetState }
        parent.lifecycle.addObserver(observer)
        onDispose {
            parent.lifecycle.removeObserver(observer)
            owner.parent = Lifecycle.State.DESTROYED
        }
    }
    SideEffect { owner.max = maxLifecycle }
    return owner
}

private class TabLifecycleOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)

    var parent = Lifecycle.State.INITIALIZED
        set(value) {
            field = value
            follow()
        }

    var max = Lifecycle.State.INITIALIZED
        set(value) {
            field = value
            follow()
        }

    private fun follow() {
        val state = minOf(parent, max)
        // A lifecycle never created cannot be destroyed (LifecycleRegistry throws), as rememberLifecycleOwner skips it.
        if (lifecycle.currentState == Lifecycle.State.INITIALIZED && state == Lifecycle.State.DESTROYED) return
        lifecycle.currentState = state
    }
}
