package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class DataClassBodyPropertyTest {
    private val subject = DataClassBodyProperty(Config.empty)

    @Test
    fun `reports stored and delegated properties in a data class body`() {
        val code = """
            data class Game(val id: String) {
                val fixed = "open"
                var score: Int = 0
                lateinit var note: String
                val deferred: Int
                val cached by lazy { id.length }
                val backed: Int = 1
                    get() = field + 1

                init {
                    deferred = id.length
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2, 3, 4, 5, 6, 7)
    }

    @Test
    fun `accepts primary constructor properties and computed getter vals`() {
        val code = """
            interface Tagged {
                val label: String
            }

            data class Game(val home: String, val away: String) : Tagged {
                override val label: String get() = "${'$'}home vs ${'$'}away"
                val hasBoth: Boolean
                    get() = home.isNotEmpty() && away.isNotEmpty()
                val String.prefixed: String get() = "${'$'}home-${'$'}this"
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `ignores companion object, nested classes, regular classes, and data objects`() {
        val code = """
            data class Game(val id: String) {
                class Nested {
                    val stored = 1
                }

                companion object {
                    val empty = Game("")
                }
            }

            class Regular(val id: String) {
                val stored = 1
                var mutable = 2
            }

            data object Singleton {
                val fixed = "ok"
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lint(code).map { finding -> finding.entity.location.source.line }
}
