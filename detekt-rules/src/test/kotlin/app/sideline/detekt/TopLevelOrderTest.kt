package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class TopLevelOrderTest(private val env: KotlinEnvironmentContainer) {
    private val subject = TopLevelOrder(Config.empty)

    @Test
    fun `reports a stored, delegated or constant property after a function or a type`() {
        val code = """
            const val LIMIT = 3

            fun limit() = LIMIT

            const val TAG = "radio"
            val names by lazy { listOf("a") }

            class Station

            val stations = listOf(Station())
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 6, 10)
    }

    @Test
    fun `accepts computed properties among the functions and types`() {
        val code = """
            val first = 1

            fun twice() = first * 2

            val String.shout: String get() = uppercase()

            val doubled: Int
                get() = first * 2
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports a non-private property after a private one it does not read`() {
        val code = """
            private const val TAG = "radio"
            const val LIMIT = 3
            private val cache = HashMap<String, Int>()
            val size = cache.size
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2)
    }

    @Test
    fun `accepts a private property that a later non-private one reads, directly, through another property or through a function or getter`() {
        val code = """
            private val base = 2
            private val doubled = base * 2
            val shown = doubled + 1
            private val names = listOf("a")
            val count = countNames()
            private val parts = listOf(1, 2)
            val total = partCount

            fun countNames(): Int = names.size

            private val partCount: Int get() = parts.size
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports the first non-private declaration after each run of private ones`() {
        val code = """
            fun open() = Unit
            private fun helper() = Unit
            class Station
            fun close() = Unit
            private fun other() = Unit
            typealias Stations = List<Station>
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3, 6)
    }

    @Test
    fun `keeps a private overload with the non-private one above it, and reports a non-private overload after a private one once`() {
        val code = """
            fun play(id: String) = id.length
            private fun play(row: Int) = row
            fun stop() = Unit
            private fun seek(to: Long) = to
            fun seek(to: Int) = to
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5)
    }

    @Test
    fun `reports a private companion object that holds only constants`() {
        val code = """
            class Station {
                fun tag() = TAG + DEFAULTS.size

                private companion object {
                    const val TAG = "station"
                    val DEFAULTS = listOf(1, 2)
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4)
    }

    @Test
    fun `accepts companion objects that are not private, or hold more than constants, or need the class`() {
        val code = """
            interface Named

            class Public {
                companion object {
                    const val TAG = "public"
                }
            }

            class WithFunction {
                private companion object {
                    const val TAG = "function"

                    fun make() = WithFunction()
                }
            }

            class WithVar {
                private companion object {
                    var count = 0
                }
            }

            class WithJvmField {
                private companion object {
                    @JvmField
                    val TAG = "field"
                }
            }

            class WithSupertype {
                private companion object : Named {
                    const val TAG = "named"
                }
            }

            class UsesNested {
                fun seed() = SEED.value

                private class Seed(val value: Int)

                private companion object {
                    val SEED = Seed(1)
                }
            }

            class TypesNested {
                fun rows() = NONE

                private class Row(val id: String)

                private companion object {
                    val NONE: List<Row> = emptyList()
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
