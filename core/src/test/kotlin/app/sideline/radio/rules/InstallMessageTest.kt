package app.sideline.radio.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SESSION = 41
private const val INSTALLER = "com.google.android.packageinstaller"
private const val OWN = "app.sideline.radio"
private const val CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL"

/** What Android's word on a session means for the update in it. */
class InstallMessageTest {
    @Test
    fun `each of Android's own questions is opened, by its action and its package`() {
        listOf(CONFIRM_INSTALL, "android.content.pm.action.CONFIRM_PERMISSIONS", "android.content.pm.action.CONFIRM_DEVELOPER_VERIFICATION").forEach { action ->
            assertEquals(UpdateEvent.Asked(SESSION, ConfirmScreen(action, INSTALLER)), event(asks(action = action)))
        }
    }

    @Test
    fun `a question that is not Android's own is a failure that leads to the release page`() {
        val refused = UpdateEvent.Refused(SESSION, UpdateFailure.Unexplained)

        assertEquals("another action", refused, event(asks(action = "android.intent.action.VIEW")))
        assertEquals("a question the app never asks for", refused, event(asks(action = "android.content.pm.action.CONFIRM_PRE_APPROVAL")))
        assertEquals("an app the listener installed", refused, event(asks(packageName = "com.attacker")))
        assertEquals("this app's own screens, though it came with the phone", refused, event(asks(packageName = OWN)))
        assertEquals("no screen at all", refused, event(InstallMessage(SESSION, InstallStatus.AsksListener)))
        assertEquals("whichever app answers", refused, event(InstallMessage(SESSION, InstallStatus.AsksListener, action = CONFIRM_INSTALL)))
        assertEquals("a package's front door", refused, event(InstallMessage(SESSION, InstallStatus.AsksListener, packageName = INSTALLER)))
        assertTrue(UpdateFailure.Unexplained.leadsToReleasePage())
    }

    @Test
    fun `each failure is told apart`() {
        val failures = InstallStatus.entries.associateWith { status -> (event(InstallMessage(SESSION, status)) as? UpdateEvent.Refused)?.failure }

        assertEquals(
            mapOf(
                InstallStatus.AsksListener to UpdateFailure.Unexplained,
                InstallStatus.Installed to null,
                InstallStatus.Failed to UpdateFailure.Unexplained,
                InstallStatus.Blocked to UpdateFailure.Blocked,
                InstallStatus.Aborted to null,
                InstallStatus.RefusedByCheck to UpdateFailure.Blocked,
                InstallStatus.DeveloperUnregistered to UpdateFailure.DeveloperUnregistered,
                InstallStatus.DeveloperUnchecked to UpdateFailure.Unexplained,
                InstallStatus.Invalid to UpdateFailure.NotVerified,
                InstallStatus.Conflict to UpdateFailure.AnotherKey,
                InstallStatus.NoRoom to UpdateFailure.NoRoom,
                InstallStatus.Incompatible to UpdateFailure.NotForThisPhone,
                InstallStatus.TimedOut to UpdateFailure.Unexplained,
            ),
            failures,
        )
    }

    @Test
    fun `the listener's no is no failure, and an install proves itself`() {
        assertEquals(UpdateEvent.Declined(SESSION), event(InstallMessage(SESSION, InstallStatus.Aborted)))
        assertEquals(null, event(InstallMessage(SESSION, InstallStatus.Installed)))
    }

    @Test
    fun `no try is offered where it cannot help, and no release page where the same file would be installed by hand`() {
        val hopeless = setOf(UpdateFailure.NotVerified, UpdateFailure.NotForThisPhone, UpdateFailure.DeveloperUnregistered, UpdateFailure.AnotherKey)

        assertEquals(hopeless, UpdateFailure.entries.filterNot(UpdateFailure::mayPassNextTime).toSet())
        hopeless.forEach { failure -> assertFalse("$failure", failure.leadsToReleasePage()) }
        assertEquals("each says something else", UpdateFailure.entries.size, UpdateFailure.entries.map(UpdateFailure::words).toSet().size)
    }

    @Test
    fun `a block names what can be behind it on any phone, and Auto Blocker as a Samsung's`() {
        val words = UpdateFailure.Blocked.words()

        assertTrue(words, listOf("such as Play Protect", "On a Samsung phone, Auto Blocker").all { named -> named in words })
    }

    private fun asks(action: String = CONFIRM_INSTALL, packageName: String = INSTALLER) = InstallMessage(SESSION, InstallStatus.AsksListener, action, packageName)

    private fun event(message: InstallMessage): UpdateEvent? = message.event(OWN) { packageName -> packageName == INSTALLER || packageName == OWN }
}
