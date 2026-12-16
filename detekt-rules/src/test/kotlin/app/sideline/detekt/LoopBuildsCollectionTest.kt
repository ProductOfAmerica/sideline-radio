package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class LoopBuildsCollectionTest {
    @Test
    fun `reports a for loop that only adds to the collection made just before it`() {
        val code = """
            class Row(val name: String?, val active: Boolean)

            fun names(rows: List<Row>): List<String> {
                val names = mutableListOf<String>()
                for (row in rows) {
                    if (!row.active) continue
                    val name = row.name ?: continue
                    names.add(name.trim())
                }
                return names
            }

            fun byName(rows: List<Row>): Map<String, Row> {
                val found = HashMap<String, Row>()
                for (row in rows) row.name?.let { name -> found[name] = row }
                return found
            }

            fun pairs(rows: List<Row>): Set<String> {
                val pairs = mutableSetOf<String>()
                for (first in rows) {
                    for (second in rows) {
                        when {
                            first == second -> break
                            else -> pairs += first.name + second.name
                        }
                    }
                }
                return pairs
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 15, 21)
    }

    @Test
    fun `says which collection to build with a pipeline`() {
        val code = """
            fun names(rows: List<String>): List<String> {
                val names = ArrayList<String>()
                for (row in rows) names += row.trim()
                return names
            }
        """.trimIndent()
        val messages = LoopBuildsCollection(Config.empty).lint(code).map { finding -> finding.message }

        assertThat(messages).containsExactly(
            "This loop only adds to 'names', which the line before it makes. Build 'names' with a pipeline instead, such as filter, map, sortedBy and take.",
        )
    }

    @Test
    fun `accepts a loop with another effect, apart from the collection, over it, reading it, adding nothing, or a while loop`() {
        val code = """
            fun printed(rows: List<String>): List<String> {
                val names = mutableListOf<String>()
                for (row in rows) {
                    println(row)
                    names.add(row)
                }
                return names
            }

            fun apart(rows: List<String>): List<String> {
                val names = mutableListOf<String>()
                println(rows.size)
                for (row in rows) names.add(row)
                return names
            }

            fun copied(rows: List<String>, start: List<String>): List<String> {
                val names = start.toMutableList()
                for (row in rows) names.add(row)
                return names
            }

            fun distinct(rows: List<String>): List<String> {
                val names = mutableListOf<String>()
                for (row in rows) if (row !in names) names.add(row)
                return names
            }

            fun skipped(rows: List<String>): List<String> {
                val names = mutableListOf<String>()
                for (row in rows) if (row.isEmpty()) continue
                return names
            }

            fun doubled() {
                val names = ArrayList<String>()
                for (row in names) names.add(row)
            }

            fun drained(rows: MutableList<String>): List<String> {
                val names = mutableListOf<String>()
                while (rows.isNotEmpty()) names.add(rows.removeAt(0))
                return names
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `follows the factories and adding functions in the configuration`() {
        val code = """
            class Box {
                val items = mutableListOf<String>()

                fun push(item: String) = items.add(item)
            }

            fun boxOf() = Box()

            fun built(rows: List<String>): List<String> {
                val names = boxOf()
                for (row in rows) names.push(row)
                return names.items
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
        assertThat(reportedLines(code, TestConfig("collectionFactories" to listOf("boxOf"), "addingFunctions" to listOf("push")))).containsExactly(11)
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = LoopBuildsCollection(config).lint(code).map { finding -> finding.entity.location.source.line }
}
