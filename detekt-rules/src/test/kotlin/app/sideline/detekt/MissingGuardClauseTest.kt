package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MissingGuardClauseTest {
    @Test
    fun `reports an if without an else that wraps the whole body of a function or a loop`() {
        val code = """
            fun save(items: List<String>, enabled: Boolean) {
                if (enabled) {
                    val first = items.first()
                    println(first)
                    println(items.size)
                }
            }

            fun scan(rows: List<Int>) {
                for (row in rows) {
                    if (row > 0) {
                        println(row)
                        println(row * 2)
                        println(row * 3)
                    }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2, 11)
    }

    @Test
    fun `says how to leave early`() {
        val code = """
            fun drain(rows: MutableList<Int>) {
                while (rows.isNotEmpty()) {
                    if (rows.size > 1) {
                        println(rows.removeAt(0))
                        println(rows.size)
                        println(rows)
                    }
                }
            }
        """.trimIndent()
        val messages = MissingGuardClause(Config.empty).lint(code).map { finding -> finding.message }

        assertThat(messages).containsExactly("This if wraps the whole body of this loop. Invert it into a guard clause that leaves with continue, and unindent the rest.")
    }

    @Test
    fun `accepts an if with an else, one around fewer statements, a guard that is already there and an expression body`() {
        val code = """
            fun few(on: Boolean) {
                if (on) {
                    println(1)
                    println(2)
                }
            }

            fun both(on: Boolean) {
                if (on) {
                    println(1)
                    println(2)
                    println(3)
                } else {
                    println(0)
                }
            }

            fun guarded(on: Boolean) {
                if (!on) return
                println(1)
                println(2)
                println(3)
            }

            fun expression(on: Boolean) = if (on) println(1) else Unit

            fun loop(rows: List<Int>) {
                for (row in rows) {
                    println(row)
                    if (row > 1) {
                        println(1)
                        println(2)
                        println(3)
                    }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the statement count in the configuration`() {
        val code = """
            fun few(on: Boolean) {
                if (on) {
                    println(1)
                    println(2)
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("minStatements" to 2))).containsExactly(2)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = MissingGuardClause(config).lint(code).map { finding -> finding.entity.location.source.line }
}
