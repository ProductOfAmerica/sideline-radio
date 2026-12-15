package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class LateinitCandidateTest(private val env: KotlinEnvironmentContainer) {
    private val subject = LateinitCandidate(Config.empty)

    @Test
    fun `reports vars set before reading whose reads assert non-null`() {
        val code = """
            class Screen {
                private var title: String? = null

                fun start(text: String) {
                    title = text
                }

                fun show(): Int = title!!.length
            }

            fun read(lines: List<String>): Int {
                var first: String? = null
                first = lines.first()
                return checkNotNull(first).length
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2, 12)
    }

    @Test
    fun `accepts vars that may really be null, can't be lateinit, or are read elsewhere`() {
        val code = """
            interface Job {
                fun cancel()
            }

            class Screen {
                private var fetching: Job? = null
                private var reset: String? = null
                private var count: Int? = null
                var shared: String? = null

                fun fetch(next: Job) {
                    fetching?.cancel()
                    fetching = next
                }

                fun clear(): Int {
                    reset = "x"
                    val length = reset!!.length
                    reset = null
                    count = 1
                    return length + count!! + shared!!.length
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports uses written through this, and requireNotNull`() {
        val code = """
            class Session {
                fun play() {}
            }

            class Screen {
                private var binding: Session? = null
                private var other: Session? = null

                fun attach(binding: Session, other: Session) {
                    this.binding = binding
                    this.other = other
                }

                fun show() = this.binding!!.play()

                fun showOther() = requireNotNull(other).play()
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(6, 7)
    }

    @Test
    fun `accepts vars lateinit can't take, or that a nullable value is assigned to`() {
        val code = """
            @JvmInline
            value class Id(val raw: String)

            class Holder<T : Any> {
                private var item: T? = null

                fun put(next: T) {
                    item = next
                }

                fun get(): T = item!!
            }

            class Player {
                private var session: String? = null
                    set(value) {
                        field = value
                        println("session set")
                    }
                private var title: String? = null
                private var id: Id? = null

                fun attach(next: String, source: Map<String, String>, raw: String) {
                    session = next
                    title = source["title"]
                    id = Id(raw)
                }

                fun play(): Int = session!!.length + title!!.length + id!!.raw.length
            }

            fun first(lines: List<String>): Int {
                var first: String? = null
                first = lines.firstOrNull()
                return first!!.length
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
