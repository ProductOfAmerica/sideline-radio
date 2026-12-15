package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class NullForErrorTest(private val env: KotlinEnvironmentContainer) {
    private val subject = NullForError(Config.empty)

    @Test
    fun `reports a catch whose value is null`() {
        val code = """
            fun parse(text: String): Int? = try {
                text.toInt()
            } catch (e: NumberFormatException) {
                null
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4)
    }

    @Test
    fun `reports a catch that ends in null after other statements`() {
        val code = """
            fun parse(text: String, log: (String) -> Unit): Int? = try {
                text.toInt()
            } catch (e: NumberFormatException) {
                log("bad number")
                null
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5)
    }

    @Test
    fun `reports return null inside a catch`() {
        val code = """
            fun parse(text: String): Int? {
                try {
                    return text.toInt()
                } catch (e: NumberFormatException) {
                    return null
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5)
    }

    @Test
    fun `reports a non-local return null, a null in one branch, and each null once in nested catches`() {
        val code = """
            fun parse(text: String): Int? {
                try {
                    return text.toInt()
                } catch (e: NumberFormatException) {
                    run { return null }
                }
            }

            fun parseLogged(text: String, log: (String) -> Unit): Int? {
                try {
                    return text.toInt()
                } catch (e: NumberFormatException) {
                    e.message?.let { message ->
                        log(message)
                        return null
                    }
                    throw e
                }
            }

            fun nested(text: String): Int? {
                try {
                    return text.toInt()
                } catch (e: NumberFormatException) {
                    try {
                        return text.trim().toInt()
                    } catch (f: NumberFormatException) {
                        return null
                    }
                }
            }

            fun retried(text: String, retry: Boolean): Int? = try {
                text.toInt()
            } catch (e: NumberFormatException) {
                if (retry) text.trim().toInt() else null
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 15, 28, 36)
    }

    @Test
    fun `reports getOrElse with its lambda in parentheses or named, and accepts a null an elvis replaces`() {
        val code = """
            fun a(result: Result<Int>): Int? = result.getOrElse({ null })

            fun b(result: Result<Int>): Int? = result.getOrElse(onFailure = { null })

            fun c(text: String): Int = try {
                text.toInt()
            } catch (e: NumberFormatException) {
                null
            } ?: 0
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3)
    }

    @Test
    fun `reports a null that an elvis returns anyway, and getOrElse with a labeled or annotated lambda`() {
        val code = """
            fun parse(text: String): Int? {
                val number = try {
                    text.toInt()
                } catch (e: NumberFormatException) {
                    null
                } ?: return null
                return number + 1
            }

            fun a(result: Result<Int>): Int? = result.getOrElse fallback@{ null }

            @Suppress("UNUSED_ANONYMOUS_PARAMETER")
            fun b(result: Result<Int>): Int? = result.getOrElse @Suppress("UNUSED_ANONYMOUS_PARAMETER") { error -> null }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 10, 13)
    }

    @Test
    fun `accepts a null that is never used as a value, and a return that leaves a getter`() {
        val code = """
            fun log(text: String, verbose: Boolean) {
                try {
                    text.toInt()
                } catch (e: NumberFormatException) {
                    if (verbose) println(e.message) else null
                }
            }

            fun describe(text: String): Any = try {
                text.toInt()
            } catch (e: NumberFormatException) {
                object {
                    val parsed: Int?
                        get() {
                            return null
                        }
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts catches that rethrow, wrap or fall back to a real value`() {
        val code = """
            class ParseFailure(cause: Throwable) : Exception(cause)

            fun strict(text: String): Int = try {
                text.toInt()
            } catch (e: NumberFormatException) {
                throw ParseFailure(e)
            }

            fun lenient(text: String): List<Int> = try {
                listOf(text.toInt())
            } catch (e: NumberFormatException) {
                emptyList()
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts return null inside a lambda in a catch`() {
        val code = """
            fun firstNumber(texts: List<String>): Int? = try {
                texts.first().toInt()
            } catch (e: NumberFormatException) {
                texts.firstNotNullOfOrNull { text -> if (text.isEmpty()) return@firstNotNullOfOrNull null else text.length }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports Result failures turned into null`() {
        val code = """
            fun a(text: String): Int? = runCatching { text.toInt() }.getOrNull()

            fun b(result: Result<Int>): Int? = result.getOrElse { null }

            fun c(result: Result<Int>): Int? = result.getOrDefault(null)
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3, 5)
    }

    @Test
    fun `accepts getOrNull on other types and Result fallbacks to real values`() {
        val code = """
            fun a(items: List<Int>): Int? = items.getOrNull(3)

            fun b(result: Result<Int>): Int = result.getOrElse { 0 }

            fun c(result: Result<Int>): Int = result.getOrDefault(-1)
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
