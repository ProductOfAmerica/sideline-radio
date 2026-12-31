package app.sideline.radio.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.Clock
import app.sideline.radio.reminders.REMINDER_EXPLANATION
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.startTime
import app.sideline.radio.ui.components.BackHeader
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.InfoLine
import app.sideline.radio.ui.components.ListRow
import app.sideline.radio.ui.components.MessageLine
import app.sideline.radio.ui.components.ResetNotice
import app.sideline.radio.ui.components.RowTexts
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.SettingText
import app.sideline.radio.ui.components.SwitchRow
import app.sideline.radio.ui.components.endsAboveChrome
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.theme.Sideline

private const val CLEAR_HISTORY = "Clear listening history"

/** The widest the settings' one column is. */
private val COLUMN_WIDEST = 720.dp

// kit.css's .set.icon: a 24 dp icon, then the title 16 dp on; the car rows start under that title.
private val SET_ICON = 24.dp
private val SET_GAP = 16.dp

/**
 * Settings as one flat list (kit's "Settings"): notices, the update the app can install itself, the switches, "Drive mode"
 * and the car rows under it, "Android Auto", today's reminders, "Clear listening history", "Report a problem" and the
 * version. [cars] are the car rows, null until read, [update] the update's row, and [newer] the release newer than this
 * build that has no such row, null while there is none, which the version's row then tells of.
 */
@Composable
internal fun SettingsScreen(
    page: SettingsPage,
    /** Gives the zone the reminders' times are written in. */
    clock: Clock,
    /** The stores to tell of having been reset, in this order. */
    resets: List<ResetStore>,
    /** Whether a reminder would be seen: notifications allowed for the app and its reminders. */
    notificationsShown: Boolean,
    /** Whether the reminders' alarms may be exact: refused, Android can hold them back. */
    exactAlarmsAllowed: Boolean,
    onAllowExactAlarms: () -> Unit,
    onAllowNotifications: () -> Unit,
    onBack: () -> Unit,
    onDismissReset: (ResetStore) -> Unit,
    onLiveScores: (Boolean) -> Unit,
    onTipOffReminders: (Boolean) -> Unit,
    onDriveMode: () -> Unit,
    historyRow: HistoryRow,
    onClearHistory: () -> Unit,
    cars: List<CarRow>?,
    onToggleCar: (String) -> Unit,
    /** The app's version name, as it was built. */
    version: String,
    newer: String?,
    onRelease: (String) -> Unit,
    update: UpdateRow?,
    onUpdate: (NewerRelease) -> Unit,
    /** Whether a crash is kept, which a report then includes. */
    crashKept: Boolean,
    onReport: () -> Unit,
    onAndroidAuto: () -> Unit,
) {
    val actions = SettingsActions(onAllowExactAlarms, onAllowNotifications, onLiveScores, onTipOffReminders, onDriveMode, onClearHistory, onToggleCar, onReport, onAndroidAuto, onRelease, onUpdate)
    val list = rememberLazyListState()
    BringUpdateIntoView(asked = update?.takeIf(UpdateRow::asked)?.release?.version, inView = { list.layoutInfo.visibleItemsInfo.any { item -> item.key == UPDATE_KEY } }, toTop = { list.requestScrollToItem(0) })
    LazyColumn(Modifier.fillMaxSize().endsAboveChrome(), state = list, contentPadding = screenPadding(widest = COLUMN_WIDEST)) {
        item(key = "header") { BackHeader("Settings", onBack) }
        items(resets, key = { store -> "reset-${store.name}" }) { store -> ResetNotice(store.notice, onDismiss = { onDismissReset(store) }) }
        when (page) {
            SettingsPage.Reading -> Unit
            is SettingsPage.Read -> settingsRows(page, SettingsFacts(notificationsShown, exactAlarmsAllowed, historyRow, cars, noticesAbove = resets.isNotEmpty(), version = version, newer = newer, update = update, crashKept = crashKept), clock, actions)
        }
    }
}

/** What a tap on the settings does. */
internal data class SettingsActions(
    val onAllowExactAlarms: () -> Unit,
    val onAllowNotifications: () -> Unit,
    val onLiveScores: (Boolean) -> Unit,
    val onTipOffReminders: (Boolean) -> Unit,
    val onDriveMode: () -> Unit,
    val onClearHistory: () -> Unit,
    val onToggleCar: (String) -> Unit,
    val onReport: () -> Unit,
    val onAndroidAuto: () -> Unit,
    val onRelease: (String) -> Unit,
    val onUpdate: (NewerRelease) -> Unit,
)

/** What the rows are drawn from besides the page: whether a reminder would be seen, whether alarms may be exact, the history row, the car rows, whether reset notices already head the list, the app's version, the newer release that has no row of its own, the row of the one the app can install itself, each null while there is none, and whether a crash is kept. */
internal data class SettingsFacts(
    val notificationsShown: Boolean,
    val exactAlarmsAllowed: Boolean,
    val historyRow: HistoryRow,
    val cars: List<CarRow>?,
    val noticesAbove: Boolean,
    val version: String,
    val newer: String?,
    val update: UpdateRow?,
    val crashKept: Boolean,
)

internal fun LazyListScope.settingsRows(page: SettingsPage.Read, facts: SettingsFacts, clock: Clock, actions: SettingsActions) {
    // As the sheet that offers them: a late reminder matters only where one would be seen.
    val reminderMayComeLate = page.tipOffReminders && facts.notificationsShown && !facts.exactAlarmsAllowed
    val update = facts.update
    // The header and the first row are 8 dp apart, unless notices come between them.
    val noticeFirst = facts.noticesAbove || (reminderMayComeLate && update == null)
    if (!noticeFirst) item(key = "top-gap") { Spacer(Modifier.height(8.dp)) }
    if (update != null) item(key = UPDATE_KEY) { UpdateItem(update, actions.onUpdate, actions.onRelease) }
    if (reminderMayComeLate) {
        item(key = "exact-alarms") { InfoLine("Alarms & reminders is off for Sideline Radio, so a reminder can come late.", action = "Allow", onAction = actions.onAllowExactAlarms) }
    }
    item(key = "scores") { SettingsSwitch(title = "Scores", line = "Show live scores during games, and final scores", on = page.liveScores, onChange = actions.onLiveScores) }
    item(key = "tip-off") { SettingsSwitch(title = "Game reminders", line = REMINDER_EXPLANATION, on = page.tipOffReminders, onChange = actions.onTipOffReminders) }
    // Switched on, yet nothing would appear.
    if (page.tipOffReminders && !facts.notificationsShown) {
        item(key = "notifications-off") { InfoLine("Notifications are off, so no reminder can appear.", action = "Allow", onAction = actions.onAllowNotifications) }
    }
    item(key = "drive-mode") { LinkRow("Drive mode", end = Icons.ChevronRight, onClick = actions.onDriveMode, icon = Icons.Car) }
    carRowItems(facts.cars, actions.onToggleCar)
    item(key = "android-auto") { LinkRow("Android Auto", end = Icons.ChevronRight, onClick = actions.onAndroidAuto, line = "Show Sideline Radio on your car's screen") }
    scheduledGroup(page.scheduledToday, clock)
    item(key = "clear-history") { ClearHistoryRow(facts.historyRow, actions.onClearHistory) }
    // Leaves the app for the browser, so it ends with the mark of a link out.
    item(key = "report") { LinkRow("Report a problem", end = Icons.ExternalLink, onClick = actions.onReport, line = "Includes details of the last crash".takeIf { facts.crashKept }) }
    item(key = "version") {
        val newer = facts.newer
        if (newer == null) {
            QuietLine("Version ${facts.version}")
        } else {
            LinkRow("Version $newer is out", end = Icons.ExternalLink, onClick = { actions.onRelease(newer) }, line = "You have ${facts.version}")
        }
    }
}

/**
 * A row that leads somewhere, its whole self the button: an [icon] before it (kit.css's .set.icon), its [title] with a
 * [line] under it, and [end] after, saying where it goes.
 */
@Composable
internal fun LinkRow(title: String, end: ImageVector, onClick: () -> Unit, line: String? = null, icon: ImageVector? = null) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 62.dp).padding(horizontal = 20.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(SET_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, colors.ink, Modifier.size(SET_ICON)) }
        SettingText(title, line, Modifier.weight(1f))
        Icon(end, colors.secondary, Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsSwitch(title: String, line: String, on: Boolean, onChange: (Boolean) -> Unit) {
    SwitchRow(on, onChange, Modifier.fillMaxWidth()) { SettingText(title, line) }
}

private val ResetStore.notice: String
    get() = when (this) {
        ResetStore.Settings -> "Your settings could not be read and were set back to their defaults."
        ResetStore.Reminders -> "Your game reminders could not be read and were reset."
        ResetStore.Car -> "The car you marked for drive mode could not be read and was cleared."
    }

/**
 * [cars] under the "Drive mode" row, in line with its title: a switch each, or the way to get one when there are none.
 * Nothing until they are read, so the hint does not flash before a car's row.
 */
private fun LazyListScope.carRowItems(cars: List<CarRow>?, onToggle: (String) -> Unit) {
    when {
        cars == null -> Unit

        cars.isEmpty() -> item(key = "car-hint") {
            BasicText(
                "Connect to your car's Bluetooth to have drive mode open by itself.",
                style = Sideline.type.message.copy(color = Sideline.colors.secondary, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp + SET_ICON + SET_GAP, end = 20.dp, bottom = 10.dp),
            )
        }

        else -> items(cars, key = { "car-${it.name}" }) { car -> CarSwitchRow(car, onToggle) }
    }
}

@Composable
private fun CarSwitchRow(car: CarRow, onToggle: (String) -> Unit) {
    // The mockup's row has 4 dp above its text, not the 13 of a switch row; its height stays 62, so only its content moves.
    SwitchRow(car.isCar, { onToggle(car.name) }, Modifier.fillMaxWidth().offset(y = (-4.5).dp)) {
        Row {
            Spacer(Modifier.width(SET_ICON + SET_GAP))
            SettingText("Open drive mode when connected to ${car.name}", line = null)
        }
    }
}

/**
 * "Clear listening history" as its row stands: it clears at once, with no confirmation, and opens no page, so it has no
 * chevron. A notice says it cleared; a failure is said under the row. Only a row that [HistoryRow.Offered] or
 * [HistoryRow.Failed] takes a tap, and a row that does not is dimmed once it has cleared.
 */
@Composable
private fun ClearHistoryRow(row: HistoryRow, onClear: () -> Unit) {
    val tappable = when (row) {
        HistoryRow.Offered, HistoryRow.Failed -> true
        HistoryRow.Clearing, HistoryRow.Cleared -> false
    }
    Spacer(Modifier.height(18.dp))
    Row(
        Modifier.fillMaxWidth().clickable(enabled = tappable, role = Role.Button, onClick = onClear).heightIn(min = 62.dp).padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingText(CLEAR_HISTORY, line = null, Modifier.weight(1f), dimmed = row == HistoryRow.Cleared)
    }
    if (row == HistoryRow.Failed) QuietLine("It could not be cleared.")
}

/** A quiet line under a row, as what came of it: kit's msg with no top padding, at 13 px. */
@Composable
private fun QuietLine(text: String) {
    BasicText(text, style = Sideline.type.message.copy(color = Sideline.colors.secondary, fontSize = 13.sp), modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
}

/** Read only: each reminder still to go off today, and when, in the zone [clock] gives. */
private fun LazyListScope.scheduledGroup(today: Today, clock: Clock) {
    item(key = "scheduled-label") { SectionLabel("Today's reminders") }
    when (today) {
        Today.Unreadable -> item(key = "scheduled-unreadable") { MessageLine("Today's reminders could not be read") }

        is Today.Listed -> if (today.reminders.isEmpty()) {
            item(key = "scheduled-none") { MessageLine("No reminders today") }
        } else {
            items(today.reminders, key = Reminder::contentUid) { ScheduledRow(it, clock) }
        }
    }
}

/** One reminder: its title and, at the end, its time as a row's start is drawn ("9:00" and a small "pm"). */
@Composable
private fun ScheduledRow(reminder: Reminder, clock: Clock) {
    val colors = Sideline.colors
    val type = Sideline.type
    val written = startTime(reminder.at, clock.zone())
    ListRow(
        slim = true,
        end = {
            Row {
                BasicText(written.substringBeforeLast(' '), style = type.time.copy(color = colors.ink), maxLines = 1, modifier = Modifier.alignByBaseline())
                BasicText(written.substringAfterLast(' '), style = type.timeMarker.copy(color = colors.secondary), maxLines = 1, modifier = Modifier.alignByBaseline().padding(start = 2.dp))
            }
        },
    ) {
        RowTexts(AnnotatedString(reminder.title), line = null, titleLines = 2)
    }
}
