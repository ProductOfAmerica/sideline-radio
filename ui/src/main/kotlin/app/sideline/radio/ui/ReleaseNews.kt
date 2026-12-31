package app.sideline.radio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.core.Updating
import app.sideline.radio.data.Releases
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.ui.components.NoticeAction
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.settings.startOrSay
import kotlinx.coroutines.flow.first

/**
 * Each time the app comes on screen, asks for a newer release ([Releases.askIfDue]) and says once that one is out: over
 * the first screen, not the launch screen ([gate]), and not over drive mode ([driveOpen]), which is read at a glance. Its
 * button starts the update ([updates]) and opens Settings with [openSettings], where the update is.
 */
@Composable
internal fun ReleaseNews(releases: Releases, updates: Updating, gate: FirstFrameGate, driveOpen: () -> Boolean, notices: Notices, openSettings: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, releases) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            gate.shown()
            releases.askIfDue()
            snapshotFlow(driveOpen).first { !it }
            releases.claimNews()?.let { version ->
                notices.tellOf(version, updates.newer.first()) { release -> updates.startFromNotice(release, notices, openSettings) }
            }
        }
    }
}

/** What the notice's button does with [release]: [openSettings], where the progress is, and [startOrSay]. */
internal fun Updating.startFromNotice(release: NewerRelease, notices: Notices, openSettings: () -> Unit) {
    openSettings()
    startOrSay(release, notices)
}

/** Says that [version] is out: with a button for [onUpdate] when it is the [newest] and the app can install that itself, else where to read of it. */
internal fun Notices.tellOf(version: String, newest: NewerRelease?, onUpdate: (NewerRelease) -> Unit) {
    val release = newest?.takeIf { release -> release.version == version && release.apk != null }
    if (release == null) show("Version $version is out. See Settings.") else show("Version $version is out.", NoticeAction("Update") { onUpdate(release) })
}
