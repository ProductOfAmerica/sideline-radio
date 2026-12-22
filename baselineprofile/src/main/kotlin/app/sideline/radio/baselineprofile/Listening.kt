package app.sideline.radio.baselineprofile

import android.os.SystemClock
import android.widget.SeekBar
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern

// What a listener does with something playing: a replay played, and the player opened from the mini player.

/** The player's own button, which no screen under it has. */
private val PLAYER: BySelector = By.desc("Drive mode")

/** The mini player's button, and a playing row's ring. */
private val PLAY_OR_PAUSE: BySelector = By.desc(Pattern.compile("Play|Pause"))

/** The mini player's button is in the bottom quarter of the screen, above the tab bar. */
private const val MINI_PLAYER_BELOW = 0.75

/** A tap on the mini player left of its button, on its title. */
private const val MINI_PLAYER_TITLE = 0.4

/** Where along the seek bar a tap seeks to. */
private const val SEEK_TO = 0.3

/** How far down the screen the drag back starts: short of the way the player was scrolled, so that it is not dragged shut. */
private const val SCROLL_BACK_FROM = 0.5

/** How far down the screen the drag shut ends: well past half of the way, from where the player closes at any speed. */
private const val DRAG_SHUT_TO = 0.9

/** A drag's steps, 5 ms each: slow enough not to fling. */
private const val DRAG_STEPS = 100

/** Plays the first replay on Listen and waits for the mini player. */
internal fun MacrobenchmarkScope.playReplay() {
    openReplays()
    awaitReplayRow().click()
    awaitMiniPlayerButton()
}

/** Opens the player from the mini player. */
internal fun MacrobenchmarkScope.openPlayer() {
    val button = awaitMiniPlayerButton()
    device.click((device.displayWidth * MINI_PLAYER_TITLE).toInt(), button.visibleCenter.y)
    device.await(PLAYER)
    SystemClock.sleep(SETTLE_MILLIS)
}

/** Taps along the player's seek bar. */
internal fun MacrobenchmarkScope.seekInPlayer() {
    val bar = device.await(By.clazz(SeekBar::class.java)).visibleBounds
    device.click(bar.left + (bar.width() * SEEK_TO).toInt(), bar.centerY())
    SystemClock.sleep(SETTLE_MILLIS)
}

/** Scrolls the player to what lies under its controls, and part of the way back. */
internal fun MacrobenchmarkScope.scrollPlayer() {
    swipeUpOrDown(from = SWIPE_LOW, to = SWIPE_HIGH)
    SystemClock.sleep(SETTLE_MILLIS)
    swipeUpOrDown(from = SCROLL_BACK_FROM, to = SWIPE_LOW, steps = DRAG_STEPS)
    SystemClock.sleep(SETTLE_MILLIS)
}

/** Closes the player by its Close button: the smallest thing saying so, as the scrim behind the player says it too. */
internal fun MacrobenchmarkScope.closePlayer() {
    val close = By.desc("Close")
    device.await(close)
    device.findObjects(close).minBy { it.visibleBounds.width() * it.visibleBounds.height() }.click()
    device.awaitGone(PLAYER)
    SystemClock.sleep(SETTLE_MILLIS)
}

/** Drags the player up out of the mini player, and back down into it. */
internal fun MacrobenchmarkScope.dragPlayerOpenAndShut() {
    val title = (device.displayWidth * MINI_PLAYER_TITLE).toInt()
    device.swipe(title, awaitMiniPlayerButton().visibleCenter.y, title, (device.displayHeight * SWIPE_HIGH).toInt(), DRAG_STEPS)
    device.await(PLAYER)
    SystemClock.sleep(SETTLE_MILLIS)
    swipeUpOrDown(from = SWIPE_HIGH, to = DRAG_SHUT_TO, steps = DRAG_STEPS)
    device.awaitGone(PLAYER)
    SystemClock.sleep(SETTLE_MILLIS)
}

private fun MacrobenchmarkScope.awaitMiniPlayerButton(): UiObject2 = device.await("the mini player") { ui ->
    ui.findObjects(PLAY_OR_PAUSE).firstOrNull { button -> button.visibleCenter.y > ui.displayHeight * MINI_PLAYER_BELOW }
}
