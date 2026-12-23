package app.sideline.radio.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

class CrashTest {

    @Test
    fun `a short trace is kept whole`() {
        val trace = """
            |java.lang.IllegalStateException: no
            |    at app.One.two(One.kt:3)
            |Caused by: java.io.IOException
            |    at app.Three.four(Three.kt:5)
        """.trimMargin()

        assertEquals(trace, cutForLink("$trace\n"))
    }

    @Test
    fun `a long trace keeps every cause and the first frames of each`() {
        val frames = (1..200).joinToString("\n") { "  at app.sideline.radio.Frame.step(Frame.kt:$it)" }
        val trace = listOf("java.lang.RuntimeException: outer", frames, "Caused by: java.io.IOException: inner", frames).joinToString("\n")

        val cut = cutForLink(trace)

        assertTrue(linkEncoded(cut).length <= 4000)
        val lines = cut.lines()
        assertEquals("java.lang.RuntimeException: outer", lines.first())
        val cause = lines.indexOf("Caused by: java.io.IOException: inner")
        assertEquals("  at app.sideline.radio.Frame.step(Frame.kt:1)", lines[1])
        assertEquals("  at app.sideline.radio.Frame.step(Frame.kt:1)", lines[cause + 1])
        // As many of each.
        assertEquals(cause - 1, lines.size - cause - 1)
    }

    @Test
    fun `a message without end, or causes without end, are cut too`() {
        val message = "java.lang.Error: " + "x".repeat(100_000)
        val causes = (1..500).joinToString("\n") { "Caused by: java.lang.Error: number $it" }

        assertEquals(300, cutForLink(message).length)
        assertTrue(linkEncoded(cutForLink("$message\n$causes")).length <= 4000)
    }

    @Test
    fun `a crash reads back as written, and what is not one as none`() {
        val crash = Crash("0.6.0-3-gabc123", Instant.fromEpochMilliseconds(1_800_000_000_123), "java.lang.Error\n\tat a.B.c(B.kt:1)")

        assertEquals(crash, readCrash(crash.written()))
        assertNull(readCrash(""))
        assertNull(readCrash("0.6.0\n"))
        assertNull(readCrash("0.6.0\n1800000000123\n"))
        assertNull(readCrash("0.6.0\nsoon\njava.lang.Error"))
    }
}
