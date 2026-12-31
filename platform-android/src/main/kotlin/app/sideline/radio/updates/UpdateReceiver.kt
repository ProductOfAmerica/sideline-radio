package app.sideline.radio.updates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import app.sideline.radio.AppGraph
import app.sideline.radio.rules.InstallMessage
import app.sideline.radio.rules.InstallStatus

/**
 * Hears from Android's installer how the update of the app goes, and hands it to the one that waits for it
 * ([app.sideline.radio.core.Updating]). Not exported, so that only Android, in this app's own name, can send to it: any app
 * could send to Signal's, which was its hole of 2026 (https://securitylab.github.com/advisories/GHSL-2026-102_Android_SignalApp/).
 */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.installMessage()?.let((context.applicationContext as AppGraph).updates::answered)
    }
}

/** What an installer's message says; null, which does nothing, for one that names no status or no session. */
internal fun Intent.installMessage(): InstallMessage? {
    if (!hasExtra(PackageInstaller.EXTRA_STATUS) || !hasExtra(PackageInstaller.EXTRA_SESSION_ID)) return null
    // No default of -1: that is STATUS_PENDING_USER_ACTION, and a message with no status would read as a question.
    val status = getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)
    return InstallMessage(session = getIntExtra(PackageInstaller.EXTRA_SESSION_ID, Int.MIN_VALUE), status = installStatus(status))
}

private fun installStatus(code: Int): InstallStatus = when (code) {
    PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallStatus.AsksListener

    PackageInstaller.STATUS_SUCCESS -> InstallStatus.Installed

    PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallStatus.Blocked

    PackageInstaller.STATUS_FAILURE_ABORTED -> InstallStatus.Aborted

    PackageInstaller.STATUS_FAILURE_INVALID -> InstallStatus.Invalid

    PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallStatus.Conflict

    PackageInstaller.STATUS_FAILURE_STORAGE -> InstallStatus.NoRoom

    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallStatus.Incompatible

    PackageInstaller.STATUS_FAILURE_TIMEOUT -> InstallStatus.TimedOut

    // STATUS_FAILURE, and any a later Android adds.
    else -> InstallStatus.Failed
}
