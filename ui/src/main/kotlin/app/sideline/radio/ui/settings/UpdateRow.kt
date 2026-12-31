package app.sideline.radio.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Updating
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateState
import app.sideline.radio.rules.leadsToReleasePage
import app.sideline.radio.rules.mayPassNextTime
import app.sideline.radio.rules.words
import app.sideline.radio.ui.components.BesideOrUnder
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.OutlineSize
import app.sideline.radio.ui.components.SettingText
import app.sideline.radio.ui.theme.Sideline

private const val UPDATE = "Update"

private const val BYTES_IN_TENTH_OF_MB = 100_000L
private const val TENTHS = 10

/** The row of a [release] the app installs itself: its words, the word on its button while a tap does something, and whether the release page is offered under it. */
internal data class UpdateRow(val release: NewerRelease, val title: String, val line: String, val button: String? = null, val releasePage: Boolean = false)

/**
 * The row for [newest], the newest release there is, with the update as [state] has it; null when there is nothing newer, or
 * nothing the app can install itself, which leaves the version's row to tell of it.
 */
internal fun updateRow(newest: NewerRelease?, state: UpdateState): UpdateRow? = when (state) {
    UpdateState.Idle -> newest?.let(::offered)
    is UpdateState.Downloading -> underWay(state.release)
    is UpdateState.Checking -> underWay(state.release)
    is UpdateState.WithAndroid -> if (state.overdue) unanswered(state.release) else underWay(state.release)
    is UpdateState.Held -> if (state.release == newest) held(newest) else newest?.let(::offered)
    is UpdateState.Failed -> if (state.release.version == newest?.version) failed(newest, state.failure) else newest?.let(::offered)
}

/** Starts the update to [release] for a tap, or says why it does not: it would close the app on what plays. */
internal fun Updating.startOrSay(release: NewerRelease, notices: Notices) {
    if (!start(release)) notices.show("Updating closes the app. Stop listening first, then tap $UPDATE.")
}

/** An update as [updateRow] words it: [onUpdate] for its button, and [onRelease] for the way to the page of its version. */
@Composable
internal fun UpdateItem(row: UpdateRow, onUpdate: (NewerRelease) -> Unit, onRelease: (String) -> Unit) {
    Column {
        BesideOrUnder(
            Sideline.type.settingTitle.fontSize,
            gap = 16.dp,
            under = Alignment.Start,
            Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(horizontal = 20.dp, vertical = 13.dp),
            end = { row.button?.let { word -> OutlineButton(word, { onUpdate(row.release) }, size = OutlineSize.Small) } },
        ) {
            SettingText(title = row.title, line = row.line)
        }
        if (row.releasePage) LinkRow("Open the release page", end = Icons.ExternalLink, onClick = { onRelease(row.release.version) })
    }
}

private fun offered(release: NewerRelease): UpdateRow? = release.apk?.let { apk ->
    UpdateRow(release, title = "Version ${release.version} is out", line = "Downloads ${megabytes(apk.bytes)}. The app closes to install it.", button = UPDATE)
}

private fun underWay(release: NewerRelease): UpdateRow = UpdateRow(release, title = "Updating to version ${release.version}", line = "The app closes to install it.")

private fun unanswered(release: NewerRelease): UpdateRow = UpdateRow(release, title = "Version ${release.version} is ready", line = "Android has not installed it so far. The app closes when it does.", button = UPDATE)

private fun held(release: NewerRelease): UpdateRow = UpdateRow(release, title = "Version ${release.version} is ready", line = "The app closes to install it, so stop listening first.", button = UPDATE)

private fun failed(release: NewerRelease, failure: UpdateFailure): UpdateRow = UpdateRow(
    release,
    title = "Version ${release.version} was not installed",
    line = failure.words(),
    button = "Try again".takeIf { failure.mayPassNextTime() },
    releasePage = failure.leadsToReleasePage(),
)

/** [bytes] as "4.7 MB", to the nearest tenth. */
private fun megabytes(bytes: Long): String {
    val tenths = (bytes + BYTES_IN_TENTH_OF_MB / 2) / BYTES_IN_TENTH_OF_MB
    return "${tenths / TENTHS}.${tenths % TENTHS} MB"
}
