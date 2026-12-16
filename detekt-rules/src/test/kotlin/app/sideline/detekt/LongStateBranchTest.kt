package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class LongStateBranchTest(private val env: KotlinEnvironmentContainer) {
    private val config = TestConfig("allowedLines" to 3)

    private val states = """
        sealed interface Load {
            data object Waiting : Load

            data class Loaded(val names: List<String>) : Load
        }

        enum class Mode { DAY, NIGHT }
    """.trimIndent()

    @Test
    fun `reports a long branch of a when over a sealed or an enum type`() {
        val code = """
            fun show(load: Load?, mode: Mode) {
                when (load) {
                    Load.Waiting -> println("Waiting")
                    is Load.Loaded -> {
                        println(load.names.size)
                        load.names.forEach { name -> println(name) }
                        println(load.names.isEmpty())
                        println("Done")
                    }
                    null -> Unit
                }
                when (val current = mode) {
                    Mode.DAY -> {
                        println(current)
                        println(1)
                        println(2)
                        println(3)
                    }
                    Mode.NIGHT -> println(current)
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 13)
    }

    @Test
    fun `says which states the when is over`() {
        val code = """
            fun show(mode: Mode) = when (mode) {
                Mode.DAY -> {
                    println(1)
                    println(2)
                    println(3)
                    println(4)
                }
                Mode.NIGHT -> Unit
            }
        """.trimIndent()
        val messages = LongStateBranch(config).lintWithContext(env, code, states).map { finding -> finding.message }

        assertThat(messages).containsExactly(
            "This branch of a when over Mode holds 4 lines of code; the limit is 3. Hand it off to a function for its state, one function per state.",
        )
    }

    @Test
    fun `accepts short branches, a branch that is one call, and long branches of a when over anything else`() {
        val code = """
            fun show(load: Load, count: Int, flag: Boolean) {
                when (load) {
                    Load.Waiting -> println("Waiting")
                    is Load.Loaded -> showNames(
                        load.names,
                        size = load.names.size,
                        first = load.names.firstOrNull(),
                        onShown = { println("Shown") },
                    )
                }
                when (count) {
                    0 -> {
                        println(1)
                        println(2)
                        println(3)
                        println(4)
                    }
                    else -> Unit
                }
                when {
                    flag -> {
                        println(1)
                        println(2)
                        println(3)
                        println(4)
                    }
                }
            }

            fun showNames(names: List<String>, size: Int, first: String?, onShown: () -> Unit) = println(names + size + first + onShown)
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the line limit in the configuration, six lines unless it says`() {
        val code = """
            fun show(mode: Mode) = when (mode) {
                Mode.DAY -> {
                    println(1)
                    println(2)
                    println(3)
                    println(4)
                    println(5)
                    println(6)
                }
                Mode.NIGHT -> {
                    println(1)
                    println(2)
                    println(3)
                    println(4)
                    println(5)
                    println(6)
                    println(7)
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code, Config.empty)).containsExactly(10)
        assertThat(reportedLines(code, TestConfig("allowedLines" to 7))).isEmpty()
    }

    private fun reportedLines(code: String, config: Config = this.config): List<Int> = LongStateBranch(config).lintWithContext(env, code, states).map { finding -> finding.entity.location.source.line }
}
