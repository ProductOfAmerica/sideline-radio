package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class SplitOverloadsTest(private val env: KotlinEnvironmentContainer) {
    private val subject = SplitOverloads(Config.empty)

    @Test
    fun `reports a class overload with another declaration between`() {
        val code = """
            class Library {
                fun playable(id: String): Int = id.length
                private fun other() = Unit
                private fun playable(row: Int): Int = row
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4)
    }

    @Test
    fun `accepts adjacent class overloads, with comments and annotations between`() {
        val code = """
            class Library {
                fun playable(id: String): Int = id.length

                /** The row's playable form. */
                @Suppress("unused")
                private fun playable(row: Int): Int = row

                private fun other() = Unit
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports each break when overloads are split more than once`() {
        val code = """
            object Formats {
                fun show(a: Int) = a
                val separator = ","
                fun show(a: Long) = a
                fun show(a: String) = a
                fun other() = Unit
                fun show(a: Double) = a
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 7)
    }

    @Test
    fun `checks nested classes on their own`() {
        val code = """
            class Outer {
                fun draw(a: Int) = a
                class Inner {
                    fun draw(a: Long) = a
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports split top-level overloads with the same receiver`() {
        val code = """
            fun Source.toSchool(): Int = 1
            val unrelated = 2
            fun Source.toSchool(held: List<Int>): Int = held.size

            class Source
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3)
    }

    @Test
    fun `accepts top-level functions with the same name on different receivers`() {
        val code = """
            fun ContentItem.streamUrl(): String? = null
            val unrelated = 2
            fun Alternate.streamUrl(): String? = null

            class ContentItem

            class Alternate
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `treats one receiver type written two ways as the same receiver`() {
        val code = """
            fun kotlin.String.shout() = uppercase()

            val separator = "-"

            fun String.shout(times: Int) = uppercase().repeat(times)

            fun Map<String,Int>.total() = values.sum()

            val zero = 0

            fun Map<String, Int>.total(extra: Int) = values.sum() + extra
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 11)
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
