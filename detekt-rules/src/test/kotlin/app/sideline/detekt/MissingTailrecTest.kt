package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class MissingTailrecTest(private val env: KotlinEnvironmentContainer) {
    private val subject = MissingTailrec(Config.empty)

    @Test
    fun `reports a function that calls itself only as its last step`() {
        val code = """
            fun gcd(first: Int, second: Int): Int = if (second == 0) first else gcd(second, first % second)

            fun countdown(from: Int) {
                if (from == 0) return
                println(from)
                countdown(from - 1)
            }

            fun find(values: List<Int>, index: Int, wanted: Int): Int {
                if (index >= values.size) return -1
                return when {
                    values[index] == wanted -> index
                    else -> find(values, index + 1, wanted)
                }
            }

            fun Int.digitSum(total: Int): Int = if (this == 0) total else (this / 10).digitSum(total + this % 10)

            fun allPositive(values: List<Int>, index: Int): Boolean = index >= values.size || values[index] > 0 && allPositive(values, index + 1)

            fun firstPositive(values: List<Int>, index: Int): Int? = values.getOrNull(index)?.takeIf { value -> value > 0 } ?: if (index < values.size) firstPositive(values, index + 1) else null

            class Counter {
                fun down(from: Int): Int = if (from <= 0) 0 else this.down(from - 1)

                private fun up(from: Int): Int = if (from >= 10) from else up(from + 1)
            }

            fun outer(start: Int): Int {
                fun inner(value: Int): Int = if (value <= 0) 0 else inner(value - 1)
                return inner(start)
            }

            abstract class Shape {
                abstract fun area(depth: Int): Int
            }

            class Square : Shape() {
                override fun area(depth: Int): Int = if (depth == 0) 1 else area(depth - 1)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3, 9, 17, 19, 21, 24, 26, 30, 39)
    }

    @Test
    fun `accepts recursion that is not the last step, tailrec, and functions that can be overridden`() {
        val code = """
            fun factorial(value: Int): Long = if (value <= 1) 1 else value * factorial(value - 1)

            fun walk(value: Int): Int {
                if (value > 100) return walk(value / 2) + 1
                return if (value <= 1) value else walk(value - 1)
            }

            tailrec fun gcd(first: Int, second: Int): Int = if (second == 0) first else gcd(second, first % second)

            open class Base {
                open fun down(from: Int): Int = if (from <= 0) 0 else down(from - 1)
            }

            interface Steps {
                fun down(from: Int): Int = if (from <= 0) 0 else down(from - 1)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts a call on another receiver, in a lambda or a try, or to another overload`() {
        val code = """
            class Node(val next: Node?) {
                fun tail(): Node = if (next == null) this else next.tail()
            }

            fun retry(times: Int): Int = run { if (times == 0) 0 else retry(times - 1) }

            fun attempt(times: Int): Int {
                try {
                    return if (times == 0) 0 else attempt(times - 1)
                } catch (error: IllegalStateException) {
                    return -1
                }
            }

            fun size(value: Long): Int = value.toInt()

            fun size(value: Int): Int = size(value.toLong())
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
