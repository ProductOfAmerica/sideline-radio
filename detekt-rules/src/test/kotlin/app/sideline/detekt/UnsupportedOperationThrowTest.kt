package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class UnsupportedOperationThrowTest {
    @Test
    fun `reports a throw of UnsupportedOperationException, by its simple or full name`() {
        val code = """
            class ReadOnlyList : Storage {
                override fun save(value: String): Unit = throw UnsupportedOperationException("Read only")

                override fun clear() {
                    throw java.lang.UnsupportedOperationException()
                }

                override fun remove(value: String): Unit = throw (UnsupportedOperationException())
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2, 5, 8)
    }

    @Test
    fun `accepts other exceptions and an UnsupportedOperationException that is not thrown`() {
        val code = """
            fun check(value: Int, failure: Exception) {
                if (value < 0) throw IllegalArgumentException("Negative")
                if (value > 9) throw failure
                val unused = UnsupportedOperationException("Kept")
                println(unused)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = UnsupportedOperationThrow(Config.empty).lint(code).map { finding -> finding.entity.location.source.line }
}
