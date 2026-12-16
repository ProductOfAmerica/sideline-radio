package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class TypeInNameTest(private val env: KotlinEnvironmentContainer) {
    @Test
    fun `reports a name that repeats the kind of its declared or inferred type`() {
        val code = """
            class School(val name: String)

            class Roster(val schoolList: List<School>) {
                val nameString = "Central"
                var countInt: Int = 0
                val idArray = intArrayOf(1, 2)
                val NAME_SET: Set<String> = emptySet()
                val titleString: String? = null

                fun schoolsBy(namesMap: Map<String, School>): Int {
                    val (firstString, _) = "a" to 1
                    for (labelString in listOf("b")) countInt += labelString.length
                    return namesMap.size + firstString.length
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(3, 4, 5, 6, 7, 8, 10, 11, 12)
    }

    @Test
    fun `accepts names that say what a value holds, and types outside the list`() {
        val code = """
            class Score(val points: Int)

            class Board(val schools: List<String>, val homeScore: Score) {
                val interval = 5
                val listener: Runnable = Runnable { }
                val stringency: Double = 0.5
                val score: Score = homeScore
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `leaves overrides, their parameters and the parameters of function types alone`() {
        val code = """
            interface Named {
                val nameString: String
                fun rename(newString: String)
            }

            class Team(override val nameString: String) : Named {
                override fun rename(newString: String) = Unit
            }

            val onLabel: (labelString: String) -> Unit = { }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2, 3)
    }

    @Test
    fun `follows the type names in the configuration`() {
        val code = """
            class Score(val points: Int)

            val homeScore = Score(1)
            val nameString = "Central"
        """.trimIndent()

        assertThat(reportedLines(code, TestConfig("typeNames" to listOf("Score")))).containsExactly(3)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = TypeInName(config).lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
