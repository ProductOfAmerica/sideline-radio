package app.sideline.radio.updates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.core.content.IntentCompat
import app.sideline.radio.AppGraph
import app.sideline.radio.rules.ConfirmScreen
import app.sideline.radio.rules.InstallMessage
import app.sideline.radio.rules.InstallStatus

private const val TAG = "SidelineUpdate"

/** How a status message begins, on every version, when a check of the phone's refused the app: with PackageManager's name for INSTALL_FAILED_VERIFICATION_FAILURE or _TIMEOUT. */
private const val REFUSED_BY_CHECK = "INSTALL_FAILED_VERIFICATION_"

/**
 * Hears from Android's installer how the update of the app goes, and hands it to the one that waits for it
 * ([app.sideline.radio.core.Updating]). Not exported, so that only Android, in this app's own name, can send to it: any app
 * could send to Signal's, which was its hole of 2026 (https://securitylab.github.com/advisories/GHSL-2026-102_Android_SignalApp/).
 */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = intent.installMessage() ?: return
        Log.i(TAG, "$message: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        (context.applicationContext as AppGraph).updates.answered(message)
    }
}

/**
 * What opens this screen of Android's for the install in [session]. It is made anew, of nothing but the screen's action and
 * package and this app's own session: an intent that came in a message is never opened, nor anything else of it taken along,
 * as Signal opened one with its flags, which lent an attacker its files.
 */
fun ConfirmScreen.intent(session: Int): Intent = Intent(action).setPackage(packageName).putExtra(PackageInstaller.EXTRA_SESSION_ID, session)

/** What an installer's message says; null, which does nothing, for one that names no status or no session. */
internal fun Intent.installMessage(): InstallMessage? {
    if (!hasExtra(PackageInstaller.EXTRA_STATUS) || !hasExtra(PackageInstaller.EXTRA_SESSION_ID)) return null
    val session = getIntExtra(PackageInstaller.EXTRA_SESSION_ID, Int.MIN_VALUE)
    // No default of -1: that is STATUS_PENDING_USER_ACTION, and a message with no status would read as a question.
    val status = installStatus(getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE))
    if (status != InstallStatus.AsksListener) return InstallMessage(session, status)
    val asked = IntentCompat.getParcelableExtra(this, Intent.EXTRA_INTENT, Intent::class.java)
    return InstallMessage(session, status, action = asked?.action, packageName = asked?.`package`)
}

private fun Intent.installStatus(code: Int): InstallStatus = when (code) {
    PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallStatus.AsksListener

    PackageInstaller.STATUS_SUCCESS -> InstallStatus.Installed

    PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallStatus.Blocked

    PackageInstaller.STATUS_FAILURE_ABORTED -> abortedStatus()

    PackageInstaller.STATUS_FAILURE_INVALID -> InstallStatus.Invalid

    PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallStatus.Conflict

    PackageInstaller.STATUS_FAILURE_STORAGE -> InstallStatus.NoRoom

    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallStatus.Incompatible

    PackageInstaller.STATUS_FAILURE_TIMEOUT -> InstallStatus.TimedOut

    // STATUS_FAILURE, and any a later Android adds.
    else -> InstallStatus.Failed
}

/** Which of those who can abort an install did. The reason extra is Android 16's, from its second release on (API 36.1). */
private fun Intent.abortedStatus(): InstallStatus {
    val reason = PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON
    return when {
        !hasExtra(reason) -> if (getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.startsWith(REFUSED_BY_CHECK) == true) InstallStatus.RefusedByCheck else InstallStatus.Aborted
        getIntExtra(reason, PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_UNKNOWN) == PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_DEVELOPER_BLOCKED -> InstallStatus.DeveloperUnregistered
        else -> InstallStatus.DeveloperUnchecked
    }
}
