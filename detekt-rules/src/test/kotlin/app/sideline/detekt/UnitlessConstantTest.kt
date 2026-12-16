package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class UnitlessConstantTest(private val env: KotlinEnvironmentContainer) {
    @Test
    fun `reports Int and Long constants named for a size, count or time without a unit`() {
        val code = """
            const val BUFFER_SIZE = 8192

            private const val TIMEOUT = 30_000L

            object Limits {
                const val HISTORY_LIMIT = 50
                val MAX = 3
            }

            class Cache {
                companion object {
                    private const val KEPT = 30
                    private val RETRY_DELAY = 2_000L
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3, 6, 7, 12, 13)
    }

    @Test
    fun `says which word makes it a quantity`() {
        val messages = UnitlessConstant(Config.empty).lintWithContext(env, "const val BUFFER_SIZE = 8192").map { finding -> finding.message }

        assertThat(messages).containsExactly("'BUFFER_SIZE' is a size, a count or a time, by its word SIZE, with no unit in its name. Name the unit, as in BUFFER_BYTES or MAX_ENTRIES.")
    }

    @Test
    fun `accepts constants with a unit or a plural, other types, other words and values that are not constants`() {
        val code = """
            import kotlin.time.Duration
            import kotlin.time.Duration.Companion.seconds

            const val BUFFER_BYTES = 8192
            const val TIMEOUT_MS = 30_000L
            const val MAX_ENTRIES = 100
            const val ROWS_KEPT = 20
            const val MAX_WIDTH_DP = 600
            const val MAX_SCALE = 1.5f
            const val TITLE = "Max"
            val START_WINDOW: Duration = 1.seconds
            const val SPACING = 8

            class Player {
                val maxSize = 10
                private val delay = 3

                fun play() {
                    val TIMEOUT = 10
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the words and the plural setting in the configuration`() {
        val code = """
            const val PAGE_COUNT = 10
            const val MAX_ROWS = 20
            const val BUFFER_SIZE = 8192
            const val TIMEOUT_MS = 100L
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("quantityWords" to listOf("COUNT")))).containsExactly(1)
        assertThat(reportedLines(code, TestConfig("pluralsAreUnits" to false))).containsExactly(2, 3)
        assertThat(reportedLines(code, TestConfig("unitWords" to listOf("ROWS")))).containsExactly(3, 4)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = UnitlessConstant(config).lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
