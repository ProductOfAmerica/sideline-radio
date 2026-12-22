package app.sideline.radio.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI

class ReportTest {

    @Test
    fun `a report opens a new issue with the question, the version, Android's and the phone's model, and nothing else`() {
        val url = URI(reportUrl(version = "0.5.0-3-gabc123-dirty", android = "16", model = "Pixel 9 Pro+ & co #1"))

        assertEquals("https://github.com/ProductOfAmerica/sideline-radio/issues/new", "${url.scheme}://${url.host}${url.path}")
        val text = """
            |body=What happened, and what did you expect?
            |
            |
            |
            |Sideline Radio 0.5.0-3-gabc123-dirty
            |Android 16
            |Model: Pixel 9 Pro+ & co #1
        """.trimMargin()
        assertEquals(text, url.query)
        // One parameter: the model's own "&" and "#" do not cut the text short.
        assertEquals(false, '&' in url.rawQuery)
        assertEquals(null, url.rawFragment)
    }
}
