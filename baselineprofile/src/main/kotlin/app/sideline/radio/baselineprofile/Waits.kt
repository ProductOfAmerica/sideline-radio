package app.sideline.radio.baselineprofile

import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Condition
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

/** Long enough for the app to load a list from the network. */
private const val TIMEOUT_MILLIS = 20_000L

/** What matches [selector], once it shows. */
internal fun UiDevice.await(selector: BySelector): UiObject2 = checkNotNull(wait(Until.findObject(selector), TIMEOUT_MILLIS)) { "Never showed: $selector" }

/** What [find] gives, once it gives something. [what] names it when it never does. */
internal fun UiDevice.await(what: String, find: (UiDevice) -> UiObject2?): UiObject2 = checkNotNull(wait(Condition<UiDevice, UiObject2?> { device -> find(device) }, TIMEOUT_MILLIS)) { "Never showed: $what" }

/** Returns once nothing matches [selector]. */
internal fun UiDevice.awaitGone(selector: BySelector) {
    check(wait(Until.gone(selector), TIMEOUT_MILLIS)) { "Never went away: $selector" }
}
