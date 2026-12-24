package app.sideline.radio.playback

import android.content.Context
import android.view.accessibility.AccessibilityManager

/**
 * Tells [onChange] whether a screen reader such as TalkBack is on: at once, and at each change until [release]. Main
 * thread only.
 */
internal class ScreenReaderWatch(context: Context, private val onChange: (on: Boolean) -> Unit) {
    private val manager = context.getSystemService(AccessibilityManager::class.java)

    // Touch exploration is what a screen reader turns on; other accessibility services, such as a password manager's, do not.
    private val listener = AccessibilityManager.TouchExplorationStateChangeListener { on -> onChange(on) }

    init {
        manager.addTouchExplorationStateChangeListener(listener)
        onChange(manager.isTouchExplorationEnabled)
    }

    fun release() {
        manager.removeTouchExplorationStateChangeListener(listener)
    }
}
