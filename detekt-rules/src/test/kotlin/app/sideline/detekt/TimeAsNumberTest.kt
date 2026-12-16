package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class TimeAsNumberTest(private val env: KotlinEnvironmentContainer) {
    // As kotlinx.serialization declares it.
    private val serializable = """
        package kotlinx.serialization

        @Target(AnnotationTarget.CLASS)
        annotation class Serializable
    """.trimIndent()

    @Test
    fun `reports Int and Long properties and parameters named for a unit of time`() {
        val code = """
            class Player(val positionMs: Long, private var lengthMillis: Long?) {
                var pausedSeconds: Int = 0
                private val REFRESH_MS = 30_000L

                fun seek(toMs: Long, retryAfterSecs: Int) = Unit

                fun keep(days: Int, keptDays: Int, tookNanos: Long) = Unit
            }

            val waitMinutes get() = 5
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 1, 2, 3, 5, 5, 7, 7, 7, 10)
    }

    @Test
    fun `says how to carry the time`() {
        val messages = TimeAsNumber(Config.empty).lintWithContext(env, "fun wait(delayMs: Long) = Unit").map { finding -> finding.message }

        assertThat(messages).containsExactly(
            "'delayMs' holds a time as a raw Long, with its unit, Ms, in the name. " +
                "Carry it as a kotlin.time.Duration, or an Instant for a point in time, so that the type says the unit.",
        )
    }

    @Test
    fun `accepts Durations, other types and units, locals, lambdas, constants, overrides and serialized fields`() {
        val code = """
            import kotlinx.serialization.Serializable
            import kotlin.time.Duration

            interface Timed {
                val lengthMs: Long
                fun wait(delayMs: Long)
            }

            class Track(override val lengthMs: Long, val fade: Duration, val atMs: Double, val items: Int) : Timed {
                override fun wait(delayMs: Long) {
                    val startMs = 1L
                    listOf(1L).forEach { stepMs: Long -> println(startMs + stepMs) }
                }

                val onTick: (tickMs: Long) -> Unit = { }

                companion object {
                    const val TICK_MS = 500L
                }
            }

            @Serializable
            data class Listened(val lengthMs: Long?, val playedSeconds: Int) {
                val leftMs: Long get() = 0L
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 6)
    }

    @Test
    fun `follows the units, the serializable exception and the names in the configuration`() {
        val code = """
            import kotlinx.serialization.Serializable

            @Serializable
            class Listened(val lengthMs: Long)

            class Clip(val startMicros: Long, val endMs: Long, val nowMs: Long)
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("units" to listOf("Micros")))).containsExactly(6)
        assertThat(reportedLines(code, TestConfig("ignoreSerializable" to false))).containsExactly(4, 6, 6)
        assertThat(reportedLines(code, TestConfig("allowedNames" to listOf("nowMs")))).containsExactly(6)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = TimeAsNumber(config).lintWithContext(env, code, serializable).map { finding -> finding.entity.location.source.line }
}
