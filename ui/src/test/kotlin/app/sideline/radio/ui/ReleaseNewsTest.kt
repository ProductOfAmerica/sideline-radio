package app.sideline.radio.ui

import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.ui.components.Notice
import app.sideline.radio.ui.components.Notices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The one notice of a newer release. */
class ReleaseNewsTest {
    private val release = NewerRelease("0.7.0", ApkFile(bytes = 1_000, sha256 = "aa"))
    private val notices = Notices()
    private val updated = mutableListOf<NewerRelease>()

    @Test
    fun `an update the app can install itself is named, with a button that starts it`() {
        notices.tellOf("0.7.0", release, updated::add)

        val notice = notices.current as Notice.Showing
        assertEquals("Version 0.7.0 is out." to "Update", notice.text to notice.action?.label)
        assertEquals("not before the tap", emptyList<NewerRelease>(), updated)
        notices.take(notice.serial)
        assertEquals(listOf(release), updated)
    }

    @Test
    fun `a release the app cannot install itself points to Settings, with no button`() {
        listOf(release.copy(apk = null), release.copy(version = "0.8.0"), null).forEach { newest ->
            notices.tellOf("0.7.0", newest, updated::add)

            val notice = notices.current as Notice.Showing
            assertEquals("Version 0.7.0 is out. See Settings.", notice.text)
            assertNull(notice.action)
        }
    }
}
