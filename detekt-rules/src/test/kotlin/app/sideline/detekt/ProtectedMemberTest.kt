package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ProtectedMemberTest {
    @Test
    fun `reports protected constructors, functions, properties, setters and nested classes`() {
        val code = """
            open class Screen protected constructor(protected val id: Int) {
                protected open fun render() = Unit

                protected val title: String = ""

                protected var count: Int = 0

                var shown: Boolean = false
                    protected set

                protected class Part
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 1, 2, 4, 6, 9, 11)
    }

    @Test
    fun `accepts overrides and other visibilities`() {
        val code = """
            class Home : Screen() {
                protected override fun render() = Unit

                override val title: String = ""

                private var count = 0

                internal fun show() = Unit
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = ProtectedMember(Config.empty).lint(code).map { finding -> finding.entity.location.source.line }
}
