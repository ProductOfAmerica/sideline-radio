package app.sideline.radio.ui.components

import androidx.compose.ui.platform.UriHandler
import org.junit.Assert.assertEquals
import org.junit.Test

class NoticingUriHandlerTest {

    private val notices = Notices()

    @Test
    fun `a link nothing can open is said in a notice`() {
        // As AndroidUriHandler throws with no activity for the link.
        val handler = object : UriHandler {
            override fun openUri(uri: String) = throw IllegalArgumentException(uri)
        }

        NoticingUriHandler(handler, notices).openUri("https://example.com")

        assertEquals("Nothing on this phone can open that link", (notices.current as? Notice.Showing)?.text)
    }
}
