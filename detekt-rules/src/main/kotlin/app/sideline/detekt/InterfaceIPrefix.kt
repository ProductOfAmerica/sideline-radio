package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtClass

/**
 * Reports an interface whose name is an `I` followed by a capital letter, such as `IAttachmentStorage`.
 *
 * No `I` prefix on interfaces; callers should not care whether a type is an interface or a class.
 */
class InterfaceIPrefix(config: Config) : Rule(config, "An interface should be named for what it does, without an I prefix.") {
    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        val name = klass.name ?: return
        if (klass.isInterface() && name.hasIPrefix()) {
            report(
                Finding(
                    entity = Entity.atName(klass),
                    message = "Interface '$name' starts with the prefix I. Name it for what it does, such as '${name.drop(1)}'.",
                ),
            )
        }
    }

    private fun String.hasIPrefix(): Boolean = startsWith('I') && getOrNull(1)?.isUpperCase() == true
}
