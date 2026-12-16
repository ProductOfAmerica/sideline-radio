package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

// The test is named for the rule it checks, so its own name starts with Base.
@Suppress("BaseClassPrefix")
class BaseClassPrefixTest {
    @Test
    fun `reports classes, interfaces and objects named Base or Abstract and a capital`() {
        val code = """
            abstract class BaseRepository

            abstract class AbstractTruck

            interface BaseView

            object BaseUrls
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3, 5, 7)
    }

    @Test
    fun `accepts a prefix that runs on into a word, and the prefix alone`() {
        val code = """
            class Baseball

            class Abstraction

            class Base

            abstract class Truck

            class TrailerTruck : Truck()
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the prefixes in the configuration`() {
        val code = """
            abstract class BaseRepository

            open class CommonRepository
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("prefixes" to listOf("Common")))).containsExactly(3)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = BaseClassPrefix(config).lint(code).map { finding -> finding.entity.location.source.line }
}
