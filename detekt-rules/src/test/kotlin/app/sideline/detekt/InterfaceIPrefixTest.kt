package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class InterfaceIPrefixTest {
    @Test
    fun `reports an interface named I and a capital`() {
        val code = """
            interface IAttachmentStorage

            fun interface IListener {
                fun heard()
            }

            sealed interface IState
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3, 7)
    }

    @Test
    fun `accepts other interfaces and classes named I and a capital`() {
        val code = """
            interface AttachmentStorage

            interface Icon

            interface Item

            class IRemote

            object IDs
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = InterfaceIPrefix(Config.empty).lint(code).map { finding -> finding.entity.location.source.line }
}
