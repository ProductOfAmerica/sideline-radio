package app.sideline.radio.ui.settings

import app.sideline.radio.rules.Crash
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI
import kotlin.time.Instant

class ReportTest {

    @Test
    fun `a report opens a new issue with the question, the version, Android's and the phone's model, and nothing else`() {
        val url = URI(reportUrl(version = "0.5.0-3-gabc123-dirty", android = "16", model = "Pixel 9 Pro+ & co #1", crash = null))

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

    @Test
    fun `a report carries the last crash under the rest`() {
        val crash = Crash("0.5.0", Instant.parse("2026-12-21T23:05:09.123Z"), "java.lang.Error: a & b\n    at a.B.c(B.kt:1)")

        val query = URI(reportUrl(version = "0.6.0", android = "16", model = "Pixel 9", crash = crash)).query

        val end = """
            |Model: Pixel 9
            |
            |Last crash: Sideline Radio 0.5.0, 2026-12-21T23:05:09Z
            |```
            |java.lang.Error: a & b
            |    at a.B.c(B.kt:1)
            |```
        """.trimMargin()
        assertEquals(end, query.substring(query.indexOf("Model: ")))
    }
}
