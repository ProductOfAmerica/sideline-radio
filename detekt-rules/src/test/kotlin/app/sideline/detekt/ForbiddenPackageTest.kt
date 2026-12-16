package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import dev.detekt.test.utils.compileContentForTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ForbiddenPackageTest {
    private val code = """
        import okhttp3.OkHttpClient
        import androidx.room.Room
        import okhttp3x.Client

        val client = okhttp3.OkHttpClient()
    """.trimIndent()

    private val denylist = TestConfig(
        "denylist" to listOf(
            mapOf("paths" to listOf("**/ui/**", "**/Screen*.kt"), "forbidden" to listOf("okhttp3")),
            mapOf("paths" to listOf("**/*State.kt"), "forbidden" to listOf("androidx.room.Room")),
        ),
    )

    @Test
    fun `reports the imports and names in full that an entry covering the file forbids`() {
        assertThat(reportedLines("ScreenState.kt", denylist)).containsExactly(1, 2, 5)
        assertThat(reportedLines("ScreenFrame.kt", denylist)).containsExactly(1, 5)
        assertThat(reportedLines("PlayerState.kt", denylist)).containsExactly(2)
    }

    @Test
    fun `accepts a file that no entry covers`() {
        assertThat(reportedLines("Network.kt", denylist)).isEmpty()
    }

    @Test
    fun `reports nothing with the default, empty list`() {
        assertThat(reportedLines("ScreenState.kt", Config.empty)).isEmpty()
    }

    private fun reportedLines(fileName: String, config: Config): List<Int> = ForbiddenPackage(config).lint(compileContentForTest(content = code, filename = fileName)).map { finding -> finding.entity.location.source.line }
}
