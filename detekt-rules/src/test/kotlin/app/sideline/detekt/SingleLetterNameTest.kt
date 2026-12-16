package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SingleLetterNameTest {
    @Test
    fun `reports one-letter catch parameters, loop variables and destructured names`() {
        val code = """
            fun parse(texts: List<String>, pairs: Map<String, Int>): Int {
                var total = 0
                for (t in texts) {
                    try {
                        total += t.toInt()
                    } catch (e: NumberFormatException) {
                        total -= 1
                    }
                }
                for ((k, v) in pairs) total += k.length + v
                val (a, b) = 1 to 2
                return total + a + b
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3, 6, 10, 10, 11, 11)
    }

    @Test
    fun `accepts words and underscores`() {
        val code = """
            fun parse(texts: List<String>, pairs: Map<String, Int>): Int {
                var total = 0
                for (text in texts) {
                    try {
                        total += text.toInt()
                    } catch (exception: NumberFormatException) {
                        total -= exception.hashCode()
                    }
                }
                for ((key, _) in pairs) total += key.length
                val (first, _) = 1 to 2
                return total + first
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `leaves function and lambda parameters, properties and locals to detekt's naming rules`() {
        val code = """
            val n = 1

            fun scale(x: Int, pairs: Map<String, Int>): Int {
                val y = x * n
                pairs.forEach { (k, v) -> println(k + v) }
                return listOf(y).sumOf { z -> z }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = SingleLetterName(Config.empty).lint(code).map { finding -> finding.entity.location.source.line }.sorted()
}
