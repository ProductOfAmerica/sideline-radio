package app.sideline.radio.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.rules.startTime
import app.sideline.radio.ui.components.BackHeader
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.PanelNotice
import app.sideline.radio.ui.components.ResetNotice
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.SwitchRow
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.theme.Sideline

private const val CLEAR_HISTORY = "Clear listening history"

@Composable
fun SettingsScreen(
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
    onBack: () -> Unit,
    onDismissReset: (ResetStore) -> Unit,
    onLiveScores: (Boolean) -> Unit,
    onTipOffReminders: (Boolean) -> Unit,
    onDriveMode: () -> Unit,
    historyRow: HistoryRow,
    onClearHistory: () -> Unit,
) {
    val actions = SettingsActions(onAllowExactAlarms, onLiveScores, onTipOffReminders, onDriveMode, onClearHistory)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
        item(key = "header") { BackHeader("Settings", onBack) }
        items(resets, key = { store -> "reset-${store.name}" }) { store -> ResetNotice(store.notice, onDismiss = { onDismissReset(store) }) }
        when (page) {
            SettingsPage.Reading -> Unit
            is SettingsPage.Read -> settingsRows(page, SettingsFacts(notificationsShown, exactAlarmsAllowed, historyRow), clock, actions)
        }
    }
}

/** What a tap on the settings does. */
private data class SettingsActions(
    val onAllowExactAlarms: () -> Unit,
    val onLiveScores: (Boolean) -> Unit,
    val onTipOffReminders: (Boolean) -> Unit,
    val onDriveMode: () -> Unit,
    val onClearHistory: () -> Unit,
)

/** What the rows are drawn from besides the page: whether a reminder would be seen, whether alarms may be exact, the and the history row. */
private data class SettingsFacts(val notificationsShown: Boolean, val exactAlarmsAllowed: Boolean, val historyRow: HistoryRow)

private fun LazyListScope.settingsRows(page: SettingsPage.Read, facts: SettingsFacts, clock: Clock, actions: SettingsActions) {
    // As the sheet that offers them: a late reminder matters only where one would be seen.
    val reminderMayComeLate = page.tipOffReminders && facts.notificationsShown && !facts.exactAlarmsAllowed
    if (reminderMayComeLate) {
        item(key = "exact-alarms") { PanelNotice(text = "Alarms & reminders is off for Sideline, so a reminder can come late.", action = "Allow", onAction = actions.onAllowExactAlarms) }
    }
    panelRows(SettingsRow.entries, key = SettingsRow::name) { row ->
        when (row) {
            SettingsRow.Scores -> SettingRow(label = "Scores", explanation = "Show live scores during games, and final scores", on = page.liveScores, onChange = actions.onLiveScores)
            SettingsRow.TipOffReminders -> TipOffRemindersRow(on = page.tipOffReminders, notificationsShown = facts.notificationsShown, onChange = actions.onTipOffReminders)
            SettingsRow.DriveMode -> DriveModeRow(actions.onDriveMode)
        }
    }
    scheduledGroup(page.scheduledToday, clock)
    item(key = "history-label") { SectionLabel("Listening history") }
    panelRows(listOf(facts.historyRow), key = { "clear-history" }) { ClearHistoryRow(it, actions.onClearHistory) }
}

@Composable
private fun TipOffRemindersRow(on: Boolean, notificationsShown: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow(
        label = "Tip-off reminders",
        explanation = "A notification before your teams go on air",
        on = on,
        onChange = onChange,
        // Switched on, yet nothing would appear. Switching it on again asks for notifications.
        notice = "Notifications are off, so no reminder can appear.".takeIf { on && !notificationsShown },
    )
}

private enum class SettingsRow { Scores, TipOffReminders, DriveMode }

private val ResetStore.notice: String
    get() = when (this) {
        ResetStore.Settings -> "Your settings could not be read and were set back to their defaults."
        ResetStore.Reminders -> "Your tip-off reminders could not be read and were reset."
        ResetStore.Car -> "The car you marked for drive mode could not be read and was cleared."
    }

@Composable
private fun SettingRow(
    label: String,
    explanation: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
    /** What keeps the setting from working, when something does. */
    notice: String? = null,
) {
    SwitchRow(on, onChange, Modifier.fillMaxWidth()) {
        Column {
            BasicText(label, style = Sideline.type.label.copy(color = Sideline.colors.ink))
            BasicText(explanation, style = Sideline.type.caption.copy(color = Sideline.colors.secondary), modifier = Modifier.padding(top = 3.dp))
            notice?.let {
                BasicText(it, style = Sideline.type.caption.copy(color = Sideline.colors.ink), modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

@Composable
private fun DriveModeRow(onClick: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Car, colors.ink, Modifier.size(18.dp))
        BasicText("Drive mode", style = Sideline.type.label.copy(color = colors.ink), modifier = Modifier.weight(1f).padding(start = 10.dp))
        // Where the spec draws a 48 dp chevron button. The whole row is the button, so it is as tall.
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.ChevronRight, colors.ink, Modifier.size(16.dp))
        }
    }
}

/**
 * Frame 8's row, laid out as the Drive mode row. It clears at once, as the frame draws no
 * confirmation, and then says so in place of its button.
 */
@Composable
private fun ClearHistoryRow(row: HistoryRow, onClear: () -> Unit) {
    when (row) {
        HistoryRow.Offered -> HistoryLine(CLEAR_HISTORY, note = null, offered = true, onClear)
        HistoryRow.Failed -> HistoryLine(CLEAR_HISTORY, note = "It could not be cleared.", offered = true, onClear)
        HistoryRow.Clearing -> HistoryLine(CLEAR_HISTORY, note = null, offered = false, onClear)
        HistoryRow.Cleared -> HistoryLine("Listening history cleared", note = null, offered = false, onClear)
    }
}

/** The history row as [ClearHistoryRow] lays it out: [label], [note] under it, and the chevron, which only an [offered] row (one a tap clears) has. */
@Composable
private fun HistoryLine(label: String, note: String?, offered: Boolean, onClear: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().clickable(enabled = offered, role = Role.Button, onClick = onClear).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            BasicText(label, style = Sideline.type.label.copy(color = colors.ink))
            note?.let { BasicText(it, style = Sideline.type.caption.copy(color = colors.ink), modifier = Modifier.padding(top = 3.dp)) }
        }
        // As tall as the chevron button the spec draws, whether or not it shows.
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (offered) Icon(Icons.ChevronRight, colors.ink, Modifier.size(16.dp))
        }
    }
}

/** Read only: each reminder still to go off today, and when, in the zone [clock] gives. */
private fun LazyListScope.scheduledGroup(today: Today, clock: Clock) {
    when (today) {
        Today.Unreadable -> item(key = "scheduled-unreadable") { SectionLabel("Today's reminders could not be read") }

        is Today.Listed -> if (today.reminders.isEmpty()) {
            item(key = "scheduled-none") { SectionLabel("Nothing scheduled today") }
        } else {
            item(key = "scheduled-label") { SectionLabel("Scheduled today") }
            panelRows(today.reminders, key = Reminder::contentUid) { ScheduledRow(it, clock) }
        }
    }
}

@Composable
private fun ScheduledRow(reminder: Reminder, clock: Clock) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            reminder.title,
            style = Sideline.type.label.copy(color = Sideline.colors.ink),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        BasicText(startTime(reminder.at, clock.zone()), style = Sideline.type.small.copy(color = Sideline.colors.secondary), modifier = Modifier.padding(start = 12.dp))
    }
}
