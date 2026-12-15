package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class PairTripleReturnTest(private val env: KotlinEnvironmentContainer) {
    private val subject = PairTripleReturn(Config.empty)

    @Test
    fun `reports declared and inferred Pair and Triple types visible beyond the file`() {
        val code = """
            fun today(): Pair<String, Boolean> = "Today" to true

            fun bounds(values: List<Int>) = values.min() to values.max()

            class Clock {
                val parts = Triple(1, 2, 3)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3, 6)
    }

    @Test
    fun `accepts private and local uses, parameters and overrides`() {
        val code = """
            interface Splits {
                fun split(): Pair<Int, Int>
            }

            private fun today(): Pair<String, Boolean> = "Today" to true

            private class Hidden {
                fun parts() = 1 to 2
            }

            fun links(links: List<Pair<String, String>>): Int {
                val local = 1 to 2
                return links.size + local.first
            }

            class Half : Splits {
                override fun split() = 1 to 1
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2)
    }

    @Test
    fun `reports protected declarations and nullable pairs, and accepts internal ones`() {
        val code = """
            internal fun today(): Pair<String, Boolean> = "Today" to true

            open class Clock {
                protected fun parts(): Triple<Int, Int, Int> = Triple(1, 2, 3)

                fun maybe(): Pair<Int, Int>? = null
            }

            internal class Hidden {
                fun parts() = 1 to 2
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 6)
    }

    @Test
    fun `accepts members of local classes and object literals`() {
        val code = """
            fun outer(): Int {
                class Local {
                    fun parts() = 1 to 2
                }
                return Local().parts().first
            }

            private val listener = object {
                fun parts() = 1 to 2
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
