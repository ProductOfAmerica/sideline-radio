package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class SharedMutableStateTest(private val env: KotlinEnvironmentContainer) {
    // Stand-ins for kotlinx.coroutines, with the same names and packages.
    private val coroutines = listOf(
        """
            package kotlinx.coroutines

            interface CoroutineScope

            interface Job

            fun CoroutineScope.launch(block: suspend CoroutineScope.() -> Unit): Job = object : Job {}
        """.trimIndent(),
        """
            package kotlinx.coroutines.flow

            interface Flow<out T>

            suspend fun <T> Flow<T>.collect(action: suspend (T) -> Unit) = Unit

            fun <T> Flow<T>.onEach(action: suspend (T) -> Unit): Flow<T> = this
        """.trimIndent(),
        """
            package kotlinx.coroutines.sync

            class Mutex

            suspend fun <T> Mutex.withLock(action: () -> T): T = action()
        """.trimIndent(),
    )

    @Test
    fun `reports a var that two coroutine lambdas write`() {
        val code = """
            import kotlinx.coroutines.CoroutineScope
            import kotlinx.coroutines.flow.Flow
            import kotlinx.coroutines.flow.collect
            import kotlinx.coroutines.flow.onEach
            import kotlinx.coroutines.launch

            class Player(private val scope: CoroutineScope, ticks: Flow<Long>, seeks: Flow<Long>, var plays: Int) {
                private var position = 0L

                init {
                    scope.launch { ticks.collect { tick -> position = tick } }
                    scope.launch { seeks.collect { seek -> this@Player.position = seek } }
                    ticks.onEach { plays++ }
                    scope.launch { listOf(1).forEach { plays += it } }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(8, 7)
    }

    @Test
    fun `says how many coroutines write it`() {
        val code = """
            import kotlinx.coroutines.CoroutineScope
            import kotlinx.coroutines.launch

            class Counter(private val scope: CoroutineScope) {
                private var count = 0

                fun start() {
                    scope.launch { count = 1 }
                    scope.launch { count = 2 }
                }
            }
        """.trimIndent()
        val messages = SharedMutableState(Config.empty).lintWithContext(env, code, *coroutines.toTypedArray()).map { finding -> finding.message }

        assertThat(messages).containsExactly(
            "'count' is written inside 2 coroutines (launch, launch), which may run at the same time. " +
                "Keep it in one coroutine, or hold it in a MutableStateFlow and update it atomically.",
        )
    }

    @Test
    fun `accepts writes in one coroutine, under a lock, outside coroutines, and to a local of the same name`() {
        val code = """
            import kotlinx.coroutines.CoroutineScope
            import kotlinx.coroutines.launch
            import kotlinx.coroutines.sync.Mutex
            import kotlinx.coroutines.sync.withLock

            class Counter(private val scope: CoroutineScope, private val mutex: Mutex) {
                private var count = 0
                private var last = 0L
                private var label = ""

                fun start() {
                    scope.launch {
                        count = 1
                        count++
                    }
                    scope.launch { mutex.withLock { last = 1L } }
                    scope.launch { mutex.withLock { last = 2L } }
                    label = "a"
                    listOf(1).forEach { label = "b" }
                    scope.launch {
                        var label = "c"
                        label = "d"
                        println(label)
                    }
                    scope.launch { label = "e" }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the coroutine and guarding functions in the configuration`() {
        val code = """
            import kotlinx.coroutines.CoroutineScope
            import kotlinx.coroutines.launch
            import kotlinx.coroutines.sync.Mutex
            import kotlinx.coroutines.sync.withLock

            class Labels(private val scope: CoroutineScope, private val mutex: Mutex) {
                private var label = ""
                private var last = 0L

                fun start() {
                    listOf(1).forEach { label = "a" }
                    listOf(2).forEach { label = "b" }
                    scope.launch { mutex.withLock { last = 1L } }
                    scope.launch { mutex.withLock { last = 2L } }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
        assertThat(reportedLines(code, TestConfig("coroutineFunctions" to listOf("kotlin.collections.forEach")))).containsExactly(7)
        assertThat(reportedLines(code, TestConfig("guardingFunctions" to emptyList<String>()))).containsExactly(8)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = SharedMutableState(config).lintWithContext(env, code, *coroutines.toTypedArray()).map { finding -> finding.entity.location.source.line }
}
