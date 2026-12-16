package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class DeepNestingTest {
    // Stand-ins for Compose layouts: calls that take the content as a lambda.
    private val layouts = """
        fun Column(content: () -> Unit) = content()

        fun Row(content: () -> Unit) = content()

        fun Text(text: String) = println(text)
    """.trimIndent()

    @Test
    fun `reports code four levels deep, counting the body as the first`() {
        val code = """
            fun scan(rows: List<List<Int>>) {
                for (row in rows) {
                    if (row.isNotEmpty()) {
                        when (row.size) {
                            1 -> println(row)
                            else -> Unit
                        }
                    }
                }
            }

            fun read(lines: List<String>) {
                try {
                    lines.forEach { line ->
                        do {
                            println(line)
                        } while (line.isEmpty())
                    }
                } catch (error: IllegalStateException) {
                    println(error)
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 12)
    }

    @Test
    fun `counts a lambda whose own body holds an if, when, loop or try`() {
        val code = """
            fun tally(groups: List<List<Int>>) {
                groups.forEach { group ->
                    if (group.isNotEmpty()) {
                        group.forEach { value ->
                            if (value > 0) {
                                println(value)
                            }
                        }
                    }
                }
            }
        """.trimIndent()
        val messages = DeepNesting(Config.empty).lint(code).map { finding -> finding.message }

        assertThat(messages).containsExactly(
            "'tally' nests 5 levels deep, counting its body as the first; the limit is 3. " +
                "Extract the inner levels into functions, or leave early with guard clauses.",
        )
    }

    @Test
    fun `accepts three levels, else if chains, one-line ifs, layout lambdas that only call others, an expression body's lambda, and local functions on their own`() {
        val code = """
            $layouts

            fun screen(items: List<String>, loading: Boolean) {
                Column {
                    Row {
                        Column {
                            if (loading) {
                                Text("Loading")
                            } else if (items.isEmpty()) {
                                Text("Empty")
                            } else {
                                Text(items.first())
                            }
                        }
                    }
                }
            }

            fun outer(rows: List<Int>) {
                for (row in rows) {
                    fun check(value: Int) {
                        if (value > 0) {
                            while (value > 10) {
                                println(value)
                            }
                        }
                    }
                    check(row)
                }
            }

            fun label(rows: List<List<Int>>) {
                for (row in rows) {
                    when (row.size) {
                        0 -> println(if (row.isEmpty()) "none" else "some")
                        else -> Unit
                    }
                }
            }

            fun letters(value: String): String = buildString {
                for (char in value) {
                    if (char.isLetter()) {
                        append(char)
                    }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the depth in the configuration`() {
        val code = """
            fun scan(rows: List<Int>) {
                for (row in rows) {
                    if (row > 0) {
                        println(row)
                    }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
        assertThat(reportedLines(code, TestConfig("allowedDepth" to 2))).containsExactly(1)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = DeepNesting(config).lint(code).map { finding -> finding.entity.location.source.line }
}
