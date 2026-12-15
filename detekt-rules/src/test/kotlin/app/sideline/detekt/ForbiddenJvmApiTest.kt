package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ForbiddenJvmApiTest {
    @Test
    fun `reports an import from java time, java util concurrent, java util zip and java util Base64`() {
        val code = """
            import java.time.Instant
            import java.time.format.DateTimeFormatter
            import java.util.concurrent.atomic.AtomicLong
            import java.util.concurrent.ConcurrentHashMap
            import java.util.zip.InflaterInputStream
            import java.util.Base64
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 2, 3, 4, 5, 6)
    }

    @Test
    fun `reports a star import and an import of an alias`() {
        val code = """
            import java.time.*
            import java.util.concurrent.atomic.*
            import java.time.LocalDate as Day
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 2, 3)
    }

    @Test
    fun `reports a name written in full, once, as a type or a call`() {
        val code = """
            fun now(): java.time.Instant = java.time.Instant.now()

            val counter = java.util.concurrent.atomic.AtomicLong()

            val wrapped: List<java.time.Duration> = emptyList()
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 1, 3, 5)
    }

    @Test
    fun `accepts the Kotlin counterparts and the JVM classes not listed`() {
        val code = """
            import java.io.IOException
            import java.net.UnknownHostException
            import java.util.Locale
            import java.util.WeakHashMap
            import kotlin.io.encoding.Base64
            import kotlin.time.Instant
            import kotlinx.datetime.LocalDate
            import kotlinx.coroutines.flow.MutableStateFlow

            val names = java.util.Collections.synchronizedMap(WeakHashMap<String, String>())
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `a package that only starts with the same letters is not forbidden`() {
        val code = """
            import java.timeline.Moment
            import java.util.concurrently.Thing
            import java.util.Base64Url
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the packages in the configuration`() {
        val code = """
            import java.time.Instant
            import java.util.Locale
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("forbidden" to listOf("java.util.Locale")))).containsExactly(2)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = ForbiddenJvmApi(config).lint(code).map { finding -> finding.entity.location.source.line }
}
