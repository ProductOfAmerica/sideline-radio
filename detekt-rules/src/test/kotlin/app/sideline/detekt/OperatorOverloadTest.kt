package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class OperatorOverloadTest {
    private val money = """
        package app.money

        class Money(val cents: Long) {
            operator fun plus(other: Money) = Money(cents + other.cents)

            operator fun get(index: Int) = cents

            operator fun compareTo(other: Money) = cents.compareTo(other.cents)

            operator fun unaryMinus() = Money(-cents)
        }
    """.trimIndent()

    @Test
    fun `reports arithmetic operators outside an allowed package`() {
        assertThat(reportedLines(money)).containsExactly(4, 10)
    }

    @Test
    fun `accepts them in an allowed package or its subpackages`() {
        assertThat(reportedLines(money, TestConfig("allowedPackages" to listOf("app.money")))).isEmpty()
        assertThat(reportedLines(money, TestConfig("allowedPackages" to listOf("app")))).isEmpty()
    }

    @Test
    fun `a package that only starts with the same letters is not allowed`() {
        assertThat(reportedLines(money, TestConfig("allowedPackages" to listOf("app.mon")))).containsExactly(4, 10)
    }

    @Test
    fun `accepts overrides of an operator another type declares`() {
        val code = """
            interface Addable<T> {
                operator fun plus(other: T): T
            }

            class Count(val n: Int) : Addable<Count> {
                override operator fun plus(other: Count) = Count(n + other.n)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = OperatorOverload(config).lint(code).map { finding -> finding.entity.location.source.line }
}
