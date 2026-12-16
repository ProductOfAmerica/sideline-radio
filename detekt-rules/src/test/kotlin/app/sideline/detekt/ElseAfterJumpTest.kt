package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class ElseAfterJumpTest(private val env: KotlinEnvironmentContainer) {
    private val subject = ElseAfterJump(Config.empty)

    @Test
    fun `reports the else after a branch that returns, throws, continues or breaks`() {
        val code = """
            fun check(values: List<Int>): Int {
                if (values.isEmpty()) {
                    return 0
                } else {
                    println("some")
                }
                if (values.size > 9) throw IllegalStateException("Too many") else println("fits")
                for (value in values) {
                    if (value < 0) continue else println(value)
                    if (value > 5) {
                        println("big")
                        break
                    } else {
                        println("small")
                    }
                }
                return values.size
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 7, 9, 13)
    }

    @Test
    fun `reports a branch that ends in an if or a when whose every branch leaves`() {
        val code = """
            fun sign(value: Int, strict: Boolean): Int {
                if (strict) {
                    if (value < 0) return -1 else return 1
                } else {
                    println("lenient")
                }
                if (value == 0) {
                    when (value) {
                        1 -> return 1
                        else -> throw IllegalStateException("Zero")
                    }
                } else {
                    println("nonzero")
                }
                return 0
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3, 4, 12)
    }

    @Test
    fun `reports only the else that follows the branch that leaves in a chain`() {
        val code = """
            fun grade(score: Int): String {
                var grade = "C"
                if (score > 90) {
                    return "A"
                } else if (score > 80) {
                    grade = "B"
                } else {
                    grade = "C"
                }
                return grade
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5)
    }

    @Test
    fun `accepts a branch that can fall through, and an if whose value is used`() {
        val code = """
            fun pick(values: List<Int>): Int {
                if (values.isEmpty()) {
                    println("none")
                } else {
                    println("some")
                }
                if (values.size > 9) {
                    if (values.size > 99) return 2
                } else {
                    println("fits")
                }
                val first = if (values.isEmpty()) return 0 else values.first()
                return if (first > 0) throw IllegalStateException("Positive") else first
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
