package app.sideline.radio.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.Updating
import app.sideline.radio.core.audioUnderWay
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.ui.components.BesideOrUnder
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.components.ProgressLine
import app.sideline.radio.ui.components.SettingText
import app.sideline.radio.ui.components.announced
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [updateRow] as it is now and as it changes, for what the [core] plays. */
@Composable
internal fun rememberUpdateRow(newest: NewerRelease?, updates: Updating, core: StateFlow<CoreState>): UpdateRow? {
    val state by updates.state.collectAsStateWithLifecycle()
    val underWay = remember(core) { core.map { now -> now.audioUnderWay }.distinctUntilChanged() }
    val playing by underWay.collectAsStateWithLifecycle(initialValue = remember(core) { core.value.audioUnderWay })
    return updateRow(newest, state, playing)
}

/** Starts the update to [release] for a tap, or says why it does not: it would close the app on what plays. */
internal fun Updating.startOrSay(release: NewerRelease, notices: Notices) {
    if (!start(release)) notices.show("Updating closes the app, so stop listening first.")
}

/** An update as [updateRow] words it, the page's one filled button at its end: [onUpdate] for that, and [onRelease] for the way to the page of its version. */
@Composable
internal fun UpdateItem(row: UpdateRow, onUpdate: (NewerRelease) -> Unit, onRelease: (String) -> Unit) {
    Column {
        BesideOrUnder(
            Sideline.type.settingTitle.fontSize,
            gap = 16.dp,
            under = Alignment.Start,
            Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(horizontal = 20.dp, vertical = 13.dp),
            end = { row.button?.let { word -> PrimaryPill(word, { onUpdate(row.release) }) } },
        ) {
            UpdateTexts(row)
        }
        if (row.releasePage) LinkRow("Open the release page", end = Icons.ExternalLink, onClick = { onRelease(row.release.version) })
    }
}

/** [row]'s texts, read out as they change, but for how much has come so far, which changes all the time. */
@Composable
private fun UpdateTexts(row: UpdateRow) {
    val counting = row.progress != null && row.progress < 1f
    SettingText(title = row.title, line = row.line.takeUnless { counting }, Modifier.announced())
    if (counting) BasicText(row.line, style = Sideline.type.settingLine.copy(color = Sideline.colors.secondary), modifier = Modifier.padding(top = 3.dp))
    row.progress?.let { progress -> ProgressLine(progress) }
}
