package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class CompositionRootParameterTest(private val env: KotlinEnvironmentContainer) {
    private val graph = """
        package app.sideline.radio

        abstract class AppGraph {
            val core: String = "core"
        }

        class SidelineApp : AppGraph()
    """.trimIndent()

    @Test
    fun `reports parameters and receivers of the composition root or a subclass`() {
        val code = """
            import app.sideline.radio.AppGraph
            import app.sideline.radio.SidelineApp

            fun warm(app: AppGraph) = app.core

            fun AppGraph.warmTabs() = core

            class Player(private val app: SidelineApp?)

            val onReady: (AppGraph) -> Unit = { graph: AppGraph -> println(graph.core) }

            val AppGraph.label: String get() = core

            fun runWith(block: AppGraph.() -> Unit) = Unit
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 6, 8, 10, 10, 12, 14)
    }

    @Test
    fun `accepts other types, including a function type that returns the graph`() {
        val code = """
            import app.sideline.radio.AppGraph

            fun warm(core: String, factory: () -> AppGraph) = core + factory().core

            fun fail(reason: Nothing): Nothing = reason
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts the files that the configuration allows, and follows the root it names`() {
        val code = """
            import app.sideline.radio.AppGraph
            import app.sideline.radio.SidelineApp

            fun warm(app: AppGraph) = app.core

            fun start(app: SidelineApp) = app.core
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("allowedFiles" to listOf("**/dummy.kt")))).isEmpty()
        assertThat(reportedLines(code, TestConfig("allowedFiles" to listOf("**/Other.kt")))).containsExactly(4, 6)
        assertThat(reportedLines(code, TestConfig("rootClass" to "app.sideline.radio.SidelineApp"))).containsExactly(6)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = CompositionRootParameter(config).lintWithContext(env, code, graph).map { finding -> finding.entity.location.source.line }
}
