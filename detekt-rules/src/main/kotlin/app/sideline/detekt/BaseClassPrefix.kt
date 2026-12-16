package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtClassOrObject

/**
 * Reports a class, interface or object whose name is one of [prefixes] followed by a capital letter, such as
 * `BaseRepository` or `AbstractTruck`; `Baseball` passes.
 *
 * No `Base` or `Abstract` in class names; the parent takes the plain name and each child a specific one.
 */
// The rule is named for the prefix it reports, so its own name starts with Base.
@Suppress("BaseClassPrefix")
class BaseClassPrefix(config: Config) : Rule(config, "A class should be named for what it is, not for being a parent.") {
    @Configuration("Words that, followed by a capital letter, start the name of a class meant as a parent")
    private val prefixes: List<String> by config(listOf("Base", "Abstract"))

    override fun visitClassOrObject(classOrObject: KtClassOrObject) {
        super.visitClassOrObject(classOrObject)
        val name = classOrObject.name ?: return
        val prefix = prefixes.firstOrNull { candidate -> name.startsWith(candidate) && name.getOrNull(candidate.length)?.isUpperCase() == true }
        if (prefix != null) {
            report(
                Finding(
                    entity = Entity.atName(classOrObject),
                    message = "'$name' starts with $prefix. Give the parent the plain name, '${name.removePrefix(prefix)}', and each child a specific one.",
                ),
            )
        }
    }
}
