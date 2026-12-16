package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Rule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

// A key and how far it is indented, from a line of YAML that opens a key rather than a list entry.
private val KEY = Regex("""( *)(\w+):.*""")

class DefaultConfigTest {
    @Test
    fun `lists each rule of the set with active and each property the rule reads, and nothing else`() {
        val expected = SidelineRuleSetProvider().instance().rules.entries.associate { (name, create) ->
            name.value to setOf("active") + configurationNames(create(Config.empty))
        }

        assertThat(listedKeys()).isEqualTo(expected)
    }

    // The keys of each rule under sideline: in the plugin's config.yml, which nests each level two spaces in.
    private fun listedKeys(): Map<String, Set<String>> {
        val keys = linkedMapOf<String, MutableSet<String>>()
        val yaml = requireNotNull(javaClass.getResource("/config/config.yml")).readText()
        for (line in yaml.lines()) {
            val (indent, key) = KEY.matchEntire(line)?.destructured ?: continue
            if (indent.length == 2 && key != "active") {
                keys[key] = mutableSetOf()
            } else if (indent.length == 4) {
                keys.values.last() += key
            }
        }
        return keys
    }

    // Kotlin keeps a property's annotations on a synthetic method named for its getter, such as getAllowedFiles$annotations.
    private fun configurationNames(rule: Rule): Set<String> = rule.javaClass.declaredMethods
        .filter { method -> method.isAnnotationPresent(Configuration::class.java) }
        .mapTo(HashSet()) { method -> method.name.removePrefix("get").removeSuffix("\$annotations").replaceFirstChar(Char::lowercaseChar) }
}
