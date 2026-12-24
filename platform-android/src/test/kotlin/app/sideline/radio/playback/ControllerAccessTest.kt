package app.sideline.radio.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val OWN = 10_200
private const val ANDROID = 1_000
private const val SYSTEM_UI = 10_050
private const val OTHER = 10_300

/** Which controllers the media session lets in, by the uid they run as and the package they name. */
class ControllerAccessTest {

    @Test
    fun `this app and Android connect whatever package they name`() {
        assertTrue(connects(uid = OWN, packageUid = OWN))
        assertTrue(connects(uid = ANDROID, packageUid = null))
    }

    @Test
    fun `another app connects only when it may control media`() {
        assertTrue(connects(uid = SYSTEM_UI, packageUid = SYSTEM_UI, controlsMedia = true))
        assertFalse(connects(uid = OTHER, packageUid = OTHER))
    }

    @Test
    fun `naming a package that may control media does not let another app in`() {
        assertFalse(connects(uid = OTHER, packageUid = SYSTEM_UI, controlsMedia = true))
        assertFalse(connects(uid = OTHER, packageUid = OWN, controlsMedia = true))
        // An isolated process, whose uid Media3 cannot check a name against.
        assertFalse(connects(uid = 99_001, packageUid = SYSTEM_UI, controlsMedia = true))
    }

    @Test
    fun `a package the phone does not know connects nobody`() {
        assertFalse(connects(uid = OTHER, packageUid = null, controlsMedia = true))
        assertFalse(connects(uid = -1, packageUid = null, controlsMedia = true))
    }

    @Test
    fun `System UI running as another user of the phone connects`() {
        assertTrue(connects(uid = SYSTEM_UI, ownUid = 1_010_200, packageUid = 1_010_050, controlsMedia = true))
    }

    @Test
    fun `with no uid, as on Android 8, the package named decides`() {
        assertTrue(connects(uid = -1, packageUid = ANDROID))
        assertTrue(connects(uid = -1, packageUid = SYSTEM_UI, controlsMedia = true))
        assertFalse(connects(uid = -1, packageUid = OTHER))
    }

    private fun connects(uid: Int, packageUid: Int?, ownUid: Int = OWN, controlsMedia: Boolean = false): Boolean = mayConnect(uid, ownUid, packageUid) { controlsMedia }
}
