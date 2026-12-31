package app.sideline.radio.updates

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import app.sideline.radio.rules.InstallMessage
import app.sideline.radio.rules.InstallStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SESSION = 41

/** What is read of a message to UpdateReceiver, and the PendingIntent it comes through. */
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
        assertEquals("every status is one of Android's", InstallStatus.entries.toSet(), statuses.values.toSet())
    }

    @Test
    fun `a message with no status, or of no session, says nothing`() {
        assertNull(Intent().installMessage())
        assertNull("no status, as Signal's receiver was sent", Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, SESSION).installMessage())
        assertNull("no session", Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).installMessage())
    }

    @Test
    fun `a status or a session that is not a number is not read as a question of session -1`() {
        val odd = Intent().putExtra(name = PackageInstaller.EXTRA_SESSION_ID, value = "41").putExtra(name = PackageInstaller.EXTRA_STATUS, value = "-1").installMessage()

        assertEquals(InstallMessage(Int.MIN_VALUE, InstallStatus.Failed), odd)
    }

    @Test
    fun `Android can write into the status PendingIntent more than once, which is said from Android 12`() {
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT, statusFlags(sdk = 26))
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT, statusFlags(sdk = 30))
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE, statusFlags(sdk = 31))
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE, statusFlags(sdk = 37))
    }

    private fun message(status: Int): Intent = Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, SESSION).putExtra(PackageInstaller.EXTRA_STATUS, status)
}
