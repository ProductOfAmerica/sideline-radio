package app.sideline.radio.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which APK may take this copy's place. */
class UpdateChecksTest {
    private val installed = PackageFacts("app.sideline.radio", versionCode = 6_003, signers = setOf("releasekey"))
    private val archive = installed.copy(versionCode = 7_000)

    @Test
    fun `a newer release of this app, signed as this copy is, may`() {
        assertNull(refusal(archive))
    }

    @Test
    fun `an APK of another package may not, however it is signed`() {
        assertEquals(UpdateFailure.NotVerified, refusal(archive.copy(packageName = "app.sideline.radio.other")))
    }

    @Test
    fun `an APK of another signer, of one signer more or fewer, or of none may not`() {
        assertEquals(UpdateFailure.NotVerified, refusal(archive.copy(signers = setOf("otherkey"))))
        assertEquals(UpdateFailure.NotVerified, refusal(archive.copy(signers = setOf("releasekey", "otherkey"))))
        assertEquals(UpdateFailure.NotVerified, refusal(archive.copy(signers = emptySet())))
        assertEquals(UpdateFailure.NotVerified, refusal(archive, installed = installed.copy(signers = setOf("releasekey", "otherkey"))))
        // Two unknown signers are not the same signer.
        assertEquals(UpdateFailure.NotVerified, refusal(archive = archive.copy(signers = emptySet()), installed = installed.copy(signers = emptySet())))
    }

    @Test
    fun `an APK of another version than its release's may not, though it is newer than this copy`() {
        assertEquals("an older release put under a newer tag", UpdateFailure.NotVerified, refusal(archive.copy(versionCode = 6_009)))
        assertEquals("a later one", UpdateFailure.NotVerified, refusal(archive.copy(versionCode = 7_001)))
    }

    @Test
    fun `an APK of this copy's version, or an older one, may not, though it is its release's`() {
        assertEquals(UpdateFailure.NotVerified, refusal(archive, installed = installed.copy(versionCode = 7_000)))
        assertEquals(UpdateFailure.NotVerified, refusal(archive, installed = installed.copy(versionCode = 8_000)))
    }

    @Test
    fun `a file Android cannot read, though its digest was right, is not for this phone`() {
        assertEquals(UpdateFailure.NotForThisPhone, refusal(archive = null))
    }

    @Test
    fun `a check that refused the file never leads to installing it by hand`() {
        val refusals = listOf(archive.copy(packageName = "other"), archive.copy(signers = setOf("otherkey")), archive.copy(versionCode = 1)).map { refused -> checkNotNull(refusal(refused)) }

        assertEquals(listOf(false, false, false), refusals.map(UpdateFailure::leadsToReleasePage))
        assertEquals(listOf(UpdateFailure.Unreachable, UpdateFailure.Damaged, UpdateFailure.Unexplained), UpdateFailure.entries.filter(UpdateFailure::leadsToReleasePage))
    }

    private fun refusal(archive: PackageFacts?, installed: PackageFacts = this.installed): UpdateFailure? = refusalOf(archive, installed, version = "0.7.0")
}
