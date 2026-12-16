package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ProtectedVarTest {
    @Test
    fun `reports protected vars, in the body or the constructor, and protected setters`() {
        val code = """
            abstract class Screen(protected var id: Int) {
                protected var count: Int = 0

                var shown: Boolean = false
                    protected set
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 2, 5)
    }

    @Test
    fun `accepts protected vals and functions, other vars and overrides`() {
        val code = """
            abstract class Screen(protected val id: Int) {
                protected val title: String = ""

                protected fun render() = Unit

                protected val listeners = mutableListOf<() -> Unit>()

                var shown: Boolean = false
                    private set

                internal var count: Int = 0
            }

            class Home : Screen(1) {
                protected override var depth: Int = 1
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = ProtectedVar(Config.empty).lint(code).map { finding -> finding.entity.location.source.line }
}
