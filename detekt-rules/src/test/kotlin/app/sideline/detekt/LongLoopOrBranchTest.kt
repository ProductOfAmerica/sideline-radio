package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class LongLoopOrBranchTest {
    private val config = TestConfig("allowedLines" to 3)

    @Test
    fun `reports a loop's body, a forEach's lambda and a when branch with more lines of code than allowed`() {
        val code = """
            fun scan(rows: List<Int>, mode: Int) {
                for (row in rows) {
                    println(row)
                    println(row + 1)
                    println(row + 2)
                    println(row + 3)
                }
                rows.forEach { row ->
                    println(row)
                    println(row + 1)
                    println(row + 2)
                    println(row + 3)
                }
                when (mode) {
                    1 -> {
                        println(1)
                        println(2)
                        println(3)
                        println(4)
                    }
                    else -> Unit
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2, 8, 15)
    }

    @Test
    fun `says how long the code is`() {
        val code = """
            fun drain(rows: MutableList<Int>) {
                while (rows.isNotEmpty()) {
                    println(rows.removeAt(0))
                    println(rows.size)
                    println(rows)
                    println(rows.isEmpty())
                }
            }
        """.trimIndent()
        val messages = LongLoopOrBranch(config).lint(code).map { finding -> finding.message }

        assertThat(messages).containsExactly("This loop's body holds 4 lines of code; the limit is 3. Extract it into a function named for what it does.")
    }

    @Test
    fun `counts neither blank lines nor comments nor braces, and leaves one call and other lambdas alone`() {
        val code = """
            fun scan(rows: List<Int>) {
                for (row in rows) {
                    // Each row three times.

                    println(row)
                    /* Then its double and triple. */
                    println(row * 2)
                    println(row * 3)
                }
                rows.map { row ->
                    println(row)
                    println(row + 1)
                    println(row + 2)
                    row
                }
                for (row in rows) {
                    listOf(
                        row,
                        row * 2,
                        row * 3,
                    ).forEach { value -> println(value) }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the line limit and the loop functions in the configuration`() {
        val code = """
            fun scan(rows: List<Int>) {
                rows.map { row ->
                    println(row)
                    println(row + 1)
                    row
                }
                for (row in rows) {
                    println(row)
                    println(row + 1)
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("allowedLines" to 1, "loopFunctions" to listOf("map")))).containsExactly(2, 7)
        assertThat(reportedLines(code, TestConfig("allowedLines" to 2))).isEmpty()
    }

    private fun reportedLines(code: String, config: Config = this.config): List<Int> = LongLoopOrBranch(config).lint(code).map { finding -> finding.entity.location.source.line }
}
