package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class NestedLambdaItTest(private val env: KotlinEnvironmentContainer) {
    private val subject = NestedLambdaIt(Config.empty)

    @Test
    fun `reports an inner lambda's it inside an outer lambda with a named parameter`() {
        val code = """
            fun live(items: List<List<Int>>, starred: Set<Int>) = items.filter { item ->
                item.any { it in starred }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2)
    }

    @Test
    fun `reports an outer lambda's it when an inner lambda has parameters`() {
        val code = """
            fun sizes(rows: List<List<String>>) = rows.map {
                it.count { cell -> cell.isNotEmpty() }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1)
    }

    @Test
    fun `reports both lambdas when both rely on it`() {
        val code = """
            fun print(rows: List<List<String>>) = rows.forEach {
                it.forEach { println(it) }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactlyInAnyOrder(1, 2)
    }

    @Test
    fun `accepts it inside a lambda without parameters and a lone lambda`() {
        val code = """
            fun doubled(numbers: List<Int>) = run { numbers.map { it * 2 } }

            fun lengths(words: List<String>) = words.map { it.length }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `credits an it declared by name to its own lambda, and stops at a local function`() {
        val code = """
            fun total(rows: List<List<Int>>) = rows.sumOf {
                rows.count { it: List<Int> -> it.isEmpty() }
            }

            fun outer(groups: List<List<Int>>) = groups.map { group ->
                fun inner(values: List<Int>) = values.map { it + 1 }
                inner(group)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts nested lambdas that name their parameters`() {
        val code = """
            fun live(items: List<List<Int>>, starred: Set<Int>) = items.filter { item ->
                item.any { number -> number in starred }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
