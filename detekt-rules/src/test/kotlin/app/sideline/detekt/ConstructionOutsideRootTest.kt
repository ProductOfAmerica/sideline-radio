package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class ConstructionOutsideRootTest(private val env: KotlinEnvironmentContainer) {
    // Stand-ins for the types the rule knows, in the same packages.
    private val wiring = listOf(
        """
            package kotlinx.coroutines

            interface CoroutineScope

            abstract class CoroutineDispatcher
        """.trimIndent(),
        """
            package android.content

            abstract class Context
        """.trimIndent(),
        """
            package app.sideline.radio.core

            fun interface Clock {
                fun now(): Long
            }
        """.trimIndent(),
    )

    private val code = """
        package app.sideline.radio.player

        import android.content.Context
        import app.sideline.radio.core.Clock
        import kotlinx.coroutines.CoroutineScope
        import java.io.File

        class Player(private val scope: CoroutineScope)

        class Cache(private val folder: File)

        class Ticker(private val label: String, private val clock: Clock = Clock { 0L })

        class Notifier(private val context: Context?)

        class Label(private val text: String)

        fun start(scope: CoroutineScope, folder: File, context: Context) {
            Player(scope)
            Cache(folder)
            Ticker("tick")
            Notifier(context)
            Label("label")
            File(folder, "name")
        }

        class Screen(private val viewModelScope: CoroutineScope) {
            private val player = Player(viewModelScope)
        }
    """.trimIndent()

    @Test
    fun `reports building a project class that takes a scope, a file, the clock or a context, unless it is passed its owner's own scope`() {
        assertThat(reportedLines(code)).containsExactly(19, 20, 21, 22)
    }

    @Test
    fun `says what the class takes`() {
        val messages = ConstructionOutsideRoot(Config.empty).lintWithContext(env, code, *wiring.toTypedArray()).map { finding -> finding.message }

        assertThat(messages.first()).isEqualTo(
            "This builds 'Player', which takes a CoroutineScope, outside the composition root. Build it where the app is wired, and pass it to the code that uses it.",
        )
    }

    @Test
    fun `follows the allowed files and arguments, the project packages and the wiring types in the configuration`() {
        assertThat(reportedLines(code, TestConfig("allowedFiles" to listOf("**/dummy.kt")))).isEmpty()
        assertThat(reportedLines(code, TestConfig("allowedArguments" to emptyList<String>()))).containsExactly(19, 20, 21, 22, 28)
        assertThat(reportedLines(code, TestConfig("projectPackages" to listOf("com.example")))).isEmpty()
        assertThat(reportedLines(code, TestConfig("wiringTypes" to listOf("java.io.File")))).containsExactly(20)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = ConstructionOutsideRoot(config).lintWithContext(env, code, *wiring.toTypedArray()).map { finding -> finding.entity.location.source.line }
}
