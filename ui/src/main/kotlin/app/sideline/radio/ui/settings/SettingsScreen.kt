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

@Composable
fun SettingsScreen(
    page: SettingsPage,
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
        item(key = "header") { BackHeader("Settings", onBack) }
        items(resets, key = { store -> "reset-${store.name}" }) { store -> ResetNotice(store.notice, onDismiss = { onDismissReset(store) }) }
        when (page) {
            SettingsPage.Reading -> Unit

            is SettingsPage.Read -> {
                // As the sheet that offers them: a late reminder matters only where one would be seen.
                if (page.tipOffReminders && notificationsShown && !exactAlarmsAllowed) {
                    item(key = "exact-alarms") { PanelNotice(text = "Alarms & reminders is off for Sideline, so a reminder can come late.", action = "Allow", onAction = onAllowExactAlarms) }
                }
                panelRows(SettingsRow.entries, key = SettingsRow::name) { row ->
                    when (row) {
                        SettingsRow.Scores -> SettingRow(label = "Scores", explanation = "Show live scores during games, and final scores", on = page.liveScores, onChange = onLiveScores)

                        SettingsRow.TipOffReminders -> SettingRow(
                            label = "Tip-off reminders",
                            explanation = "A notification before your teams go on air",
                            on = page.tipOffReminders,
                            onChange = onTipOffReminders,
                            // Switched on, yet nothing would appear. Switching it on again asks for notifications.
                            notice = "Notifications are off, so no reminder can appear.".takeIf { page.tipOffReminders && !notificationsShown },
                        )

                        SettingsRow.DriveMode -> DriveModeRow(onDriveMode)
                    }
                }
                scheduledGroup(page.scheduledToday)
                item(key = "history-label") { SectionLabel("Listening history") }
                panelRows(listOf(historyRow), key = { "clear-history" }) { ClearHistoryRow(it, onClearHistory) }
            }
        }
    }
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
    val colors = Sideline.colors
    val offered = when (row) {
        HistoryRow.Offered, HistoryRow.Failed -> true
        HistoryRow.Clearing, HistoryRow.Cleared -> false
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = offered, role = Role.Button, onClick = onClear).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            val label = when (row) {
                HistoryRow.Offered, HistoryRow.Clearing, HistoryRow.Failed -> "Clear listening history"
                HistoryRow.Cleared -> "Listening history cleared"
            }
            BasicText(label, style = Sideline.type.label.copy(color = colors.ink))
            when (row) {
                HistoryRow.Failed -> BasicText(
                    "It could not be cleared.",
                    style = Sideline.type.caption.copy(color = colors.ink),
                    modifier = Modifier.padding(top = 3.dp),
                )

                HistoryRow.Offered, HistoryRow.Clearing, HistoryRow.Cleared -> Unit
            }
        }
        // As tall as the chevron button the spec draws, whether or not it shows.
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (offered) Icon(Icons.ChevronRight, colors.ink, Modifier.size(16.dp))
        }
    }
}

/** Read only: each reminder still to go off today, and when. */
private fun LazyListScope.scheduledGroup(today: Today) {
    when (today) {
        Today.Unreadable -> item(key = "scheduled-unreadable") { SectionLabel("Today's reminders could not be read") }

        is Today.Listed -> if (today.reminders.isEmpty()) {
            item(key = "scheduled-none") { SectionLabel("Nothing scheduled today") }
        } else {
            item(key = "scheduled-label") { SectionLabel("Scheduled today") }
            panelRows(today.reminders, key = Reminder::contentUid) { ScheduledRow(it) }
        }
    }
}

@Composable
private fun ScheduledRow(reminder: Reminder) {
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
        BasicText(startTime(reminder.at), style = Sideline.type.small.copy(color = Sideline.colors.secondary), modifier = Modifier.padding(start = 12.dp))
    }
}
