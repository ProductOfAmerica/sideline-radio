package app.sideline.radio.golden

import kotlinx.datetime.toJavaZoneId
import org.junit.Assert.fail
import java.io.File
import java.util.Locale
import java.util.TimeZone

/**
 * Fails unless [actual] is the expected file [name] under ui/src/test/resources/golden/, line endings aside. On a
 * difference, or with no expected file, the text this run gave is written to ui/build/golden-actual/[name] to be
 * compared by hand; nothing ever writes the expected files, which change only by a commit that names the change.
 */
internal fun assertGolden(name: String, actual: String) {
    val expected = RowBook::class.java.getResource("/golden/$name")?.readText()?.replace(oldValue = "\r\n", newValue = "\n")
    if (expected == actual) return
    val written = File("build/golden-actual/$name").absoluteFile
    checkNotNull(written.parentFile).mkdirs()
    written.writeText(actual)
    if (expected == null) fail("No expected file golden/$name. This run's text: $written")
    val expectedLines = checkNotNull(expected).lines()
    val actualLines = actual.lines()
    val first = expectedLines.indices.firstOrNull { index -> expectedLines[index] != actualLines.getOrNull(index) } ?: expectedLines.size
    fail(
        """
        golden/$name differs from line ${first + 1}:
        expected: ${expectedLines.getOrNull(first)}
        actual:   ${actualLines.getOrNull(first)}
        This run's text: $written
        """.trimIndent(),
    )
}

/**
 * Runs [block] with the JVM's default zone set to [ZONE] and its default locale to US English, as some functions the
 * surfaces call read the defaults (todayRows, the notice of a broadcast not open yet), then puts both back.
 */
internal fun <T> inGoldenZone(block: () -> T): T {
    val zone = TimeZone.getDefault()
    val locale = Locale.getDefault()
    TimeZone.setDefault(TimeZone.getTimeZone(ZONE.toJavaZoneId()))
    Locale.setDefault(Locale.US)
    try {
        return block()
    } finally {
        TimeZone.setDefault(zone)
        Locale.setDefault(locale)
    }
}
