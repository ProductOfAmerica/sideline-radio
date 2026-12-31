package app.sideline.radio.updates

import android.app.PendingIntent
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageInstaller
import app.sideline.radio.rules.ConfirmScreen
import app.sideline.radio.rules.InstallMessage
import app.sideline.radio.rules.InstallStatus
import app.sideline.radio.rules.UpdateEvent
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SESSION = 41
private const val INSTALLER = "com.google.android.packageinstaller"
private const val OWN = "app.sideline.radio"
private const val CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL"

/** What is read of a message to UpdateReceiver, what is opened for it, and the PendingIntent it comes through. */
class InstallMessageTest {
    @Test
    fun `each of Android's statuses is read as itself`() {
        val statuses = mapOf(
            PackageInstaller.STATUS_PENDING_USER_ACTION to InstallStatus.AsksListener,
            PackageInstaller.STATUS_SUCCESS to InstallStatus.Installed,
            PackageInstaller.STATUS_FAILURE to InstallStatus.Failed,
            PackageInstaller.STATUS_FAILURE_BLOCKED to InstallStatus.Blocked,
            PackageInstaller.STATUS_FAILURE_ABORTED to InstallStatus.Aborted,
            PackageInstaller.STATUS_FAILURE_INVALID to InstallStatus.Invalid,
            PackageInstaller.STATUS_FAILURE_CONFLICT to InstallStatus.Conflict,
            PackageInstaller.STATUS_FAILURE_STORAGE to InstallStatus.NoRoom,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE to InstallStatus.Incompatible,
            PackageInstaller.STATUS_FAILURE_TIMEOUT to InstallStatus.TimedOut,
            // One this build has not heard of.
            99 to InstallStatus.Failed,
        )

        assertEquals(statuses.mapValues { (_, status) -> InstallMessage(SESSION, status) }, statuses.mapValues { (code, _) -> message(code).installMessage() })
    }

    @Test
    fun `an abort is the listener's no unless a reason or Android's own message says otherwise`() {
        assertEquals(InstallStatus.Aborted, aborted(message = null))
        assertEquals(InstallStatus.Aborted, aborted(message = "INSTALL_FAILED_ABORTED: User rejected permissions"))
        assertEquals("Play Protect", InstallStatus.RefusedByCheck, aborted(message = "INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed for file"))
        assertEquals(InstallStatus.RefusedByCheck, aborted(message = "INSTALL_FAILED_VERIFICATION_TIMEOUT"))
        // As Android 17 sends them, each with the same message.
        val rejected = "INSTALL_FAILED_VERIFICATION_FAILURE: Verifier rejected the installation"
        assertEquals(InstallStatus.DeveloperUnregistered, aborted(rejected, PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_DEVELOPER_BLOCKED))
        assertEquals(InstallStatus.DeveloperUnchecked, aborted(rejected, PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_NETWORK_UNAVAILABLE))
        assertEquals(InstallStatus.DeveloperUnchecked, aborted(rejected, PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_UNKNOWN))
    }

    @Test
    fun `a message with no status, or of no session, says nothing`() {
        assertNull(Intent().installMessage())
        assertNull("no status, as Signal's receiver was sent", hostile(Intent(CONFIRM_INSTALL).setPackage(INSTALLER)).installMessage())
        assertNull("no session", Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).installMessage())
    }

    @Test
    fun `a status or a session that is not a number is not read as a question of session -1`() {
        val odd = Intent().putExtra(name = PackageInstaller.EXTRA_SESSION_ID, value = "41").putExtra(name = PackageInstaller.EXTRA_STATUS, value = "-1").installMessage()

        assertEquals(InstallMessage(Int.MIN_VALUE, InstallStatus.Failed), odd)
    }

    @Test
    fun `of the screen Android wants opened, only its action and package are taken, and it is opened for the app's own session`() {
        val asked = asking(Intent(CONFIRM_INSTALL).setPackage(INSTALLER).putExtra(PackageInstaller.EXTRA_SESSION_ID, SESSION)).installMessage()

        assertEquals(InstallMessage(SESSION, InstallStatus.AsksListener, action = CONFIRM_INSTALL, packageName = INSTALLER), asked)
        val opened = ConfirmScreen(action = CONFIRM_INSTALL, packageName = INSTALLER).intent(SESSION)
        assertEquals(listOf(CONFIRM_INSTALL, INSTALLER), listOf(opened.action, opened.packageName))
        assertEquals(mapOf<String, Any?>(PackageInstaller.EXTRA_SESSION_ID to SESSION), opened.held)
    }

    @Test
    fun `nothing else of an inner intent comes along, whatever it holds`() {
        val hostile = Intent(CONFIRM_INSTALL).setPackage(INSTALLER)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, 666)
            .putExtra(name = "android.intent.extra.NOT_UNKNOWN_SOURCE", value = "true")
        hostile.component = ComponentName("com.attacker", "com.attacker.Exfiltrate")
        hostile.selector = Intent("android.intent.action.VIEW")
        hostile.clipData = ClipData(null, null, null)
        // FLAG_GRANT_READ_URI_PERMISSION and FLAG_GRANT_WRITE_URI_PERMISSION, which made Signal lend its attachments.
        hostile.flags = 3

        val read = checkNotNull(asking(hostile).installMessage())
        assertEquals("nothing but these two is read", InstallMessage(SESSION, InstallStatus.AsksListener, action = CONFIRM_INSTALL, packageName = INSTALLER), read)
        val opened = ConfirmScreen(action = checkNotNull(read.action), packageName = checkNotNull(read.packageName)).intent(read.session)

        assertEquals(listOf(null, null, null, null), listOf(opened.component, opened.selector, opened.clipData, opened.data))
        assertEquals(0, opened.flags)
        assertEquals(mapOf<String, Any?>(PackageInstaller.EXTRA_SESSION_ID to SESSION), opened.held)
    }

    @Test
    fun `an inner intent that is not a question of Android's opens nothing`() {
        val refused = UpdateEvent.Refused(SESSION, UpdateFailure.Unexplained)
        val inner = mapOf(
            "no intent at all" to null,
            "an attacker's activity" to Intent(CONFIRM_INSTALL).setPackage("com.attacker"),
            "an activity of no package" to Intent(CONFIRM_INSTALL).also { intent -> intent.component = ComponentName("com.attacker", "com.attacker.Exfiltrate") },
            "a private activity of this app" to Intent(CONFIRM_INSTALL).setPackage(OWN),
            "another action of the installer's" to Intent("android.intent.action.UNINSTALL_PACKAGE").setPackage(INSTALLER),
            "no action" to Intent().setPackage(INSTALLER),
        )

        inner.forEach { (what, intent) -> assertEquals(what, refused, asking(intent).installMessage()?.event(OWN) { packageName -> packageName == INSTALLER || packageName == OWN }) }
    }

    @Test
    fun `the intent that comes with a failure is not even read`() {
        val refused = asking(Intent(CONFIRM_INSTALL).setPackage(INSTALLER)).putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)

        assertEquals(InstallMessage(SESSION, InstallStatus.Aborted), refused.installMessage())
    }

    @Test
    fun `Android can write into the status PendingIntent more than once, which is said from Android 12`() {
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT, statusFlags(sdk = 26))
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT, statusFlags(sdk = 30))
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE, statusFlags(sdk = 31))
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE, statusFlags(sdk = 37))
    }

    private fun message(status: Int): Intent = Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, SESSION).putExtra(PackageInstaller.EXTRA_STATUS, status)

    /** A message with [inner] in it and a session, and no status. */
    private fun hostile(inner: Intent?): Intent = Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, SESSION).putExtra(Intent.EXTRA_INTENT, inner)

    private fun asking(inner: Intent?): Intent = hostile(inner).putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)

    private fun aborted(message: String?, reason: Int? = null): InstallStatus? {
        val intent = message(PackageInstaller.STATUS_FAILURE_ABORTED)
        message?.let { text -> intent.putExtra(name = PackageInstaller.EXTRA_STATUS_MESSAGE, value = text) }
        reason?.let { code -> intent.putExtra(PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON, code) }
        return intent.installMessage()?.status
    }
}
