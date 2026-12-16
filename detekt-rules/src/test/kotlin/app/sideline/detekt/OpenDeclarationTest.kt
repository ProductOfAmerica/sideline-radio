package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class OpenDeclarationTest {
    @Test
    fun `reports open classes, functions and properties`() {
        val code = """
            open class Truck(open val wheels: Int) {
                open fun drive() = Unit

                open val load: Int = 0
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 1, 2, 4)
    }

    @Test
    fun `accepts overrides, abstract classes, interfaces and final classes`() {
        val code = """
            abstract class Vehicle {
                abstract fun drive()
            }

            interface Loaded {
                val load: Int
            }

            class Truck : Vehicle(), Loaded {
                override fun drive() = Unit

                override val load: Int = 0
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = OpenDeclaration(Config.empty).lint(code).map { finding -> finding.entity.location.source.line }
}
