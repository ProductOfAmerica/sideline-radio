package app.sideline.radio.baselineprofile

import android.os.SystemClock
import android.widget.EditText
import android.widget.TextView
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import kotlin.math.abs

// What a listener does on the tabs, one step a function, each found by the words and descriptions they see or hear, so a
// new layout of the same words keeps working.

/** The app the journeys drive. */
internal const val TARGET_PACKAGE = "app.sideline.radio"

/** Longer than a sheet or the player takes to slide, or a flung list to stop. */
internal const val SETTLE_MILLIS = 1_000L

/** Where a swipe starts and ends, as shares of the screen's height: clear of the status bar and the mini player. */
internal const val SWIPE_HIGH = 0.3
internal const val SWIPE_LOW = 0.7

/** A swipe's steps, 5 ms each: quick enough to fling. */
private const val FLING_STEPS = 10

private const val FLINGS = 3

private const val SEARCH_TAB = "Search"
private const val LISTEN_TAB = "Listen"
private const val UPCOMING = "Upcoming"
private const val REPLAYS = "Replays"
private const val PODCASTS = "Podcasts"

/** The school whose page is opened from Search. */
private const val SCHOOL = "Michigan"

/** A game's row: "Gonzaga v Yale". */
private val GAME: BySelector = By.textContains(" v ")

private val SEARCH_FIELD: BySelector = By.clazz(EditText::class.java)

private val CLOSE: BySelector = By.desc("Close")

/** Starts the app from the launcher in a new process and waits for Live's list. */
internal fun MacrobenchmarkScope.coldStartOnLive() {
    killProcess()
    pressHome()
    startActivityAndWait()
    device.await(By.text(UPCOMING))
    device.awaitGone(By.text("Loading today's games"))
}

/** Flings the list on screen down a few times. */
internal fun MacrobenchmarkScope.scrollDown() {
    repeat(FLINGS) {
        swipeUpOrDown(from = SWIPE_LOW, to = SWIPE_HIGH)
        device.waitForIdle()
    }
}

/** [scrollDown], and back. A swipe back that reaches the top pulls to refresh. */
internal fun MacrobenchmarkScope.scrollDownAndBack() {
    scrollDown()
    repeat(FLINGS) {
        swipeUpOrDown(from = SWIPE_HIGH, to = SWIPE_LOW)
        device.waitForIdle()
    }
    // waitForIdle can return while the list still glides, and a tap then only stops it.
    SystemClock.sleep(SETTLE_MILLIS)
}

/** A swipe down the middle of the screen [from] one share of its height [to] another, in [steps] of 5 ms. */
internal fun MacrobenchmarkScope.swipeUpOrDown(from: Double, to: Double, steps: Int = FLING_STEPS) {
    val middle = device.displayWidth / 2
    device.swipe(middle, (device.displayHeight * from).toInt(), middle, (device.displayHeight * to).toInt(), steps)
}

/** Live's Upcoming, scrolled, and one of its games' sheet opened and closed: a game still to come opens its sheet. */
internal fun MacrobenchmarkScope.browseUpcoming() {
    device.await(By.text(UPCOMING)).click()
    device.await(GAME)
    scrollDownAndBack()
    openAndCloseGameSheet()
}

/** A school typed into Search, its page opened and scrolled, and back to the results. */
internal fun MacrobenchmarkScope.searchForSchool() {
    openTab(SEARCH_TAB)
    device.await(SEARCH_FIELD).text = SCHOOL
    device.await(By.clazz(TextView::class.java).text(SCHOOL)).click()
    device.await(By.desc("Back"))
    scrollDownAndBack()
    device.pressBack()
    device.await(SEARCH_FIELD)
    scrollDownAndBack()
}

/** Listen's replays and latest podcast episodes, each scrolled. */
internal fun MacrobenchmarkScope.browseListen() {
    openReplays()
    awaitReplayRow()
    scrollDownAndBack()
    device.await(By.text(PODCASTS)).click()
    device.await(By.text("LATEST EPISODES"))
    scrollDownAndBack()
}

/** Listen with its replays showing. */
internal fun MacrobenchmarkScope.openReplays() {
    openTab(LISTEN_TAB)
    device.await(By.text(REPLAYS)).click()
}

/** The first replay listed: the highest full-width tap target under the sport chips. */
internal fun MacrobenchmarkScope.awaitReplayRow(): UiObject2 {
    val chipsBottom = device.await(By.text("All")).visibleBounds.bottom
    return device.await("a replay's row") { ui ->
        ui.findObjects(By.clickable(true))
            .filter { row -> row.visibleBounds.top > chipsBottom && row.visibleBounds.width() == ui.displayWidth }
            .minByOrNull { row -> row.visibleBounds.top }
    }
}

/** Taps [tab] in the bar at the bottom: the lowest text saying so, as a screen's title says it too. */
private fun MacrobenchmarkScope.openTab(tab: String) {
    device.await(By.text(tab))
    device.findObjects(By.text(tab)).maxBy { it.visibleBounds.top }.click()
}

private fun MacrobenchmarkScope.openAndCloseGameSheet() {
    device.await(GAME)
    device.findObjects(GAME).minBy { abs(it.visibleCenter.y - device.displayHeight / 2) }.click()
    device.await(CLOSE)
    SystemClock.sleep(SETTLE_MILLIS)
    // Not by a tap on the scrim: a long sheet leaves little of it but what lies under the status bar, which takes the tap.
    device.pressBack()
    device.awaitGone(CLOSE)
}
