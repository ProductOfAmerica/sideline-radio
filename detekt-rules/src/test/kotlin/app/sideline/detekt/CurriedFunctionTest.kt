package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class CurriedFunctionTest(private val env: KotlinEnvironmentContainer) {
    private val subject = CurriedFunction(Config.empty)

    @Test
    fun `reports a function whose body is a lambda that uses its parameters`() {
        val code = """
            fun add(first: Int): (Int) -> Int = { second -> first + second }

            fun greeter(greeting: String): (String) -> String {
                return { name -> greeting + name }
            }

            class Scale(private val base: Int) {
                fun by(factor: Int) = { value: Int -> value * factor * base }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 3, 8)
    }

    @Test
    fun `accepts lambdas that use no parameter, other bodies and other return types`() {
        val code = """
            fun ticker(): () -> Int = { 1 }

            fun constant(value: Int): () -> Int = { 42 }

            fun shadowed(value: Int): (Int) -> Int = { value -> value * 2 }

            fun sum(first: Int, second: Int): Int = first + second

            fun handler(name: String): (String) -> Unit {
                println(name)
                return { other -> println(other + name) }
            }

            fun apply(value: Int, transform: (Int) -> Int): Int = transform(value)

            fun wrapped(value: Int): Any = { value }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
