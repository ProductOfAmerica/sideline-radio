package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class ExposedMutableTypeTest(private val env: KotlinEnvironmentContainer) {
    @Test
    fun `reports mutable collections and holders in exposed properties, returns and parameters`() {
        val code = """
            import java.util.concurrent.atomic.AtomicInteger

            class Roster(val names: MutableList<String>) {
                val counts = HashMap<String, Int>()
                internal val seen: MutableSet<String> = mutableSetOf()
                val hits = AtomicInteger()
                val nested: List<MutableList<Int>> = emptyList()

                fun pending(): java.util.LinkedList<String> = java.util.LinkedList()

                fun add(into: MutableCollection<String>) = into.add("x")
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3, 4, 5, 6, 7, 9, 11)
    }

    @Test
    fun `reports a constructor parameter whose property is private`() {
        val code = """
            class Cache(private val entries: MutableMap<String, Int>)
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1)
    }

    @Test
    fun `reports what an override overrides, not the override, and accepts private and local declarations`() {
        val code = """
            interface Source {
                val items: MutableList<String>
            }

            class Feed : Source {
                private val _names = mutableListOf<String>()
                val names: List<String> get() = _names
                override val items: MutableList<String> = mutableListOf()

                private fun buffer(): MutableList<String> = mutableListOf()

                fun count(): Int {
                    val local = mutableListOf(1)
                    fun inner(values: MutableList<Int>) = values.size
                    return inner(local)
                }
            }

            private class Hidden(val values: MutableList<Int>) {
                fun all(): MutableList<Int> = values
            }

            class Shy private constructor(values: MutableList<Int>)

            val listener = object {
                val buffer = mutableListOf<Int>()
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2)
    }

    @Test
    fun `accepts a state holder outside the list, such as Compose's MutableState`() {
        val compose = """
            package androidx.compose.runtime

            interface MutableState<T> {
                var value: T
            }
        """.trimIndent()
        val code = """
            import androidx.compose.runtime.MutableState

            class Screen(val selected: MutableState<Int>) {
                fun current(): MutableState<Int> = selected
            }
        """.trimIndent()

        assertThat(ExposedMutableType(Config.empty).lintWithContext(env, code, compose)).isEmpty()
    }

    @Test
    fun `follows the types in the configuration`() {
        val code = """
            class Box(
                val items: MutableList<Int>,
                val builder: StringBuilder,
            )
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("mutableTypes" to listOf("java.lang.StringBuilder")))).containsExactly(3)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = ExposedMutableType(config).lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
