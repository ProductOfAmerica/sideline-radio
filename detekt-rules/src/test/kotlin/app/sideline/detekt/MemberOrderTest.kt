package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class MemberOrderTest(private val env: KotlinEnvironmentContainer) {
    private val subject = MemberOrder(Config.empty)

    @Test
    fun `reports a non-private property after a private one it does not read`() {
        val code = """
            class Player(start: Long) {
                private val cache = HashMap<String, Int>()
                val position = start
                private val listeners = mutableListOf<String>()
                val size = listeners.size
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3)
    }

    @Test
    fun `accepts a private property that a later non-private one reads, directly, through another property or through a method or getter`() {
        val code = """
            class Player(start: Long) {
                private val base = start
                private val doubled = base * 2
                val shown = doubled + 1
                private val names = listOf("a")
                val count = countNames()
                private val parts = listOf(1, 2)
                val total = partCount
                private val partCount: Int get() = parts.size

                private fun countNames(): Int = names.size
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports a non-private secondary constructor after a private one`() {
        val code = """
            class Span(val start: Int, val end: Int) {
                private constructor(single: Int) : this(single, single)
                constructor(text: String) : this(text.toInt())
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3)
    }

    @Test
    fun `orders methods from override to non-private to private`() {
        val code = """
            abstract class Base {
                abstract fun start()
                abstract fun stop()
            }

            class Player : Base() {
                fun play() = Unit
                override fun start() = Unit
                private fun reset() = Unit
                fun pause() = Unit
                private fun log() = Unit
                override fun stop() = Unit
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(8, 10, 12)
    }

    @Test
    fun `keeps overloads of mixed tiers together, and reports an overload after a lower tier once`() {
        val code = """
            class Player {
                fun play(id: String) = id.length
                private fun play(row: Int) = row
                fun stop() = Unit
                private fun seek(to: Long) = to
                fun seek(to: Int) = to
            }

            enum class Mode(val label: String) {
                Auto("auto"),
                Manual("manual"),
                ;

                override fun toString() = label

                fun next() = entries[(ordinal + 1) % entries.size]
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(6)
    }

    @Test
    fun `places nested types after the state, private ones after the methods, and non-private ones before private ones`() {
        val code = """
            class Player {
                val name = "radio"

                class Early

                val volume = 3

                fun play() = Track(name)

                private class Hidden

                fun stop() = Unit

                class Track(val name: String)

                private class Cache

                class Mode
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 10, 18)
    }

    @Test
    fun `reports a nested type the class does not use before the companion object, except in a sealed class`() {
        val code = """
            class Player {
                fun state(): State = State.Idle

                enum class State { Idle, Playing }

                data class Event(val at: Long)

                companion object {
                    fun create() = Player()
                }

                class Builder
            }

            sealed class Command {
                data object Play : Command()

                companion object {
                    val all = listOf(Play)
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(6)
    }

    @Test
    fun `counts a nested type the class names only in types as used`() {
        val code = """
            class Tracker {
                private var picked: Pick? = null

                data class Pick(val id: String)

                fun pick(pick: Pick?) {
                    picked = pick
                }

                fun all(): List<Pick> = listOfNotNull(picked)

                companion object {
                    fun create() = Tracker()
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports a misplaced nested type once`() {
        val code = """
            class Player {
                fun play() = Unit

                private class Hidden

                class Unused

                companion object
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(6)
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
