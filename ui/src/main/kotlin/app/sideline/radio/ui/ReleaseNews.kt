package app.sideline.radio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sideline.radio.data.Releases
import app.sideline.radio.ui.components.Notices
import kotlinx.coroutines.flow.first

/**
 * Each time the app comes on screen, asks for a newer release ([Releases.askIfDue]) and says once that one is out: over
 * the first screen, not the launch screen ([gate]), and not over drive mode ([driveOpen]), which is read at a glance.
 */
@Composable
internal fun ReleaseNews(releases: Releases, gate: FirstFrameGate, driveOpen: () -> Boolean, notices: Notices) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, releases) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            gate.shown()
            releases.askIfDue()
            snapshotFlow(driveOpen).first { !it }
            releases.claimNews()?.let { version -> notices.show("Version $version is out. See Settings.") }
        }
    }
}
