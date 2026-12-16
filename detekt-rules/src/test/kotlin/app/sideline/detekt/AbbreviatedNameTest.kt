package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class AbbreviatedNameTest {
    @Test
    fun `reports each kind of declaration whose name has an abbreviation as a word`() {
        val code = """
            class Prefs(val cacheDir: String)

            object PkgNames

            typealias BgColor = Int

            enum class Tone { BG_DARK }

            fun open(pkgName: String, dirPath: String) = pkgName + dirPath

            const val PREFS_NAME = "prefs"

            fun read(params: Map<String, String>) {
                val (dirName, _) = "a" to "b"
                params.forEach { (key, bgValue) -> println(key + bgValue + dirName) }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 1, 3, 5, 7, 9, 9, 11, 13, 14, 15)
    }

    @Test
    fun `says which word to write instead`() {
        val messages = AbbreviatedName(Config.empty).lint("val cacheDir = 1").map { finding -> finding.message }

        assertThat(messages).containsExactly("'cacheDir' shortens 'directory' to 'Dir'. Write the whole word.")
    }

    @Test
    fun `accepts whole words, words that only start like an abbreviation, overrides and sentence names`() {
        val code = """
            interface Store {
                val cacheDir: String
                fun read(params: List<String>)
            }

            class Disk(override val cacheDir: String) : Store {
                val direction = "north"
                val background = 0
                val parameters = emptyList<String>()
                val sources = emptyList<String>()

                override fun read(params: List<String>) = Unit

                fun `reads the prefs file`() = Unit
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(2, 3)
    }

    @Test
    fun `follows the abbreviations in the configuration`() {
        val code = """
            val txCount = 1
            val cacheDir = "cache"
        """.trimIndent()
        val config = TestConfig("abbreviations" to listOf(mapOf("value" to "tx", "reason" to "transaction"), "cnt"))

        assertThat(reportedLines(code, config)).containsExactly(1)
        assertThat(AbbreviatedName(config).lint("val cntOf = 1").map { finding -> finding.message })
            .containsExactly("'cntOf' has the abbreviation 'cnt'. Write the whole word.")
    }

    private fun reportedLines(code: String, config: Config = Config.empty): List<Int> = AbbreviatedName(config).lint(code).map { finding -> finding.entity.location.source.line }
}
