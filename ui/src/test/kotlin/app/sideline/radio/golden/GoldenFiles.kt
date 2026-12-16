package app.sideline.radio.golden

import org.junit.Assert.fail
import java.io.File
import java.util.Locale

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

/** Runs [block] with the JVM's default locale set to US English, then puts it back. */
internal fun <T> inUsEnglish(block: () -> T): T {
    val locale = Locale.getDefault()
    Locale.setDefault(Locale.US)
    try {
        return block()
    } finally {
        Locale.setDefault(locale)
    }
}
