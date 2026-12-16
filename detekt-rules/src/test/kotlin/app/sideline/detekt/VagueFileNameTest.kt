package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import dev.detekt.test.utils.compileContentForTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class VagueFileNameTest {
    private val code = """
        package app.sample

        fun today(): String = "Today"
    """.trimIndent()

    @Test
    fun `reports a file named Utils, Util, Helper, Helpers, Manager or Support`() {
        val names = listOf("DateUtils.kt", "StringUtil.kt", "ViewHelper.kt", "TestHelpers.kt", "SessionManager.kt", "Support.kt", "BuildSupport.kts")

        assertThat(names.filter { name -> isReported(name) }).isEqualTo(names)
    }

    @Test
    fun `reports at the package directive`() {
        val findings = VagueFileName(Config.empty).lint(compileContentForTest(content = code, filename = "DateUtils.kt"))

        assertThat(findings.map { finding -> finding.entity.location.source.line }).containsExactly(1)
    }

    @Test
    fun `accepts a file named for its subject, or a suffix that only ends a word`() {
        val names = listOf("Dates.kt", "Paginator.kt", "Utilities.kt", "Supporters.kt", "Teleport.kt", "Commandmanager.kt")

        assertThat(names.filter { name -> isReported(name) }).isEmpty()
    }

    @Test
    fun `follows the suffixes in the configuration`() {
        assertThat(isReported("PlayerController.kt", TestConfig("suffixes" to listOf("Controller")))).isTrue()
        assertThat(isReported("DateUtils.kt", TestConfig("suffixes" to listOf("Controller")))).isFalse()
    }

    private fun isReported(fileName: String, config: Config = Config.empty): Boolean = VagueFileName(config).lint(compileContentForTest(content = code, filename = fileName)).isNotEmpty()
}
