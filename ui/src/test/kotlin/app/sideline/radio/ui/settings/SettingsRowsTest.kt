package app.sideline.radio.ui.settings

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import app.sideline.radio.core.Clock
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateState
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/** The rows Settings lists, by their keys: nothing is drawn. */
class SettingsRowsTest {

    private val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-12-22T18:00:00Z")

        override fun zone(): TimeZone = TimeZone.UTC
    }

    @Test
    fun `the page ends with Report a problem and the version, after Clear listening history`() {
        assertEquals(
            listOf("top-gap", "scores", "tip-off", "drive-mode", "android-auto", "scheduled-label", "scheduled-none", "clear-history", "report", "version"),
            keys(),
        )
    }

    @Test
    fun `an update the app can install itself comes first, and the version stays last`() {
        val withUpdate = keys(offered(ApkFile(bytes = 4_733_514, sha256 = "c0d7")))

        assertEquals(listOf("top-gap", "update", "scores"), withUpdate.take(3))
        assertEquals("nothing else moves", keys(), withUpdate - "update")
    }

    @Test
    fun `an update comes over what may be wrong with the reminders, and under a notice of a reset`() {
        val update = offered(ApkFile(bytes = 4_733_514, sha256 = "c0d7"))

        assertEquals(listOf("top-gap", "update", "exact-alarms", "scores"), keys(update, exactAlarms = false).take(4))
        assertEquals(listOf("update", "exact-alarms", "scores"), keys(update, exactAlarms = false, noticesAbove = true).take(3))
        assertEquals("as before without one", listOf("exact-alarms", "scores"), keys(exactAlarms = false).take(2))
        assertEquals(listOf("scores", "tip-off"), keys(noticesAbove = true).take(2))
    }

    @Test
    fun `a release the app cannot install itself has no row of its own`() {
        assertEquals(keys(), keys(offered(apk = null)))
    }

    private fun offered(apk: ApkFile?): UpdateRow? = updateRow(NewerRelease("0.7.0", apk), UpdateState.Idle, playing = false)

    private fun keys(update: UpdateRow? = null, exactAlarms: Boolean = true, noticesAbove: Boolean = false): List<Any?> {
        val keys = mutableListOf<Any?>()
        val list = object : LazyListScope {
            override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
                keys += key
            }

            override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
                repeat(count) { index -> keys += key?.invoke(index) }
            }
        }
        val page = SettingsPage.Read(liveScores = true, tipOffReminders = true, scheduledToday = Today.Listed(emptyList()))
        val facts = SettingsFacts(notificationsShown = true, exactAlarmsAllowed = exactAlarms, historyRow = HistoryRow.Offered, cars = null, noticesAbove = noticesAbove, version = "0.5.0", newer = null, update = update, crashKept = false)
        list.settingsRows(page, facts, clock, SettingsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}))
        return keys
    }
}
