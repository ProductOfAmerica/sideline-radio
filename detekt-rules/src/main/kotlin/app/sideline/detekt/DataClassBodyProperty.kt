package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtClass

/**
 * Reports stored or delegated properties declared in the body of a `data class`.
 *
 * Kotlin generates `equals`, `hashCode`, `toString`, `copy`, and `componentN` only from primary constructor
 * properties; anything stored in the body is silently excluded. Pure computed getter `val`s (`val x get() = ...`),
 * extension properties, and properties in a `companion object` or nested class are allowed.
 */
class DataClassBodyProperty(config: Config) : Rule(config, "Stored properties in a data class belong in its primary constructor.") {
    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        if (!klass.isData()) return
        for (property in klass.body?.properties.orEmpty()) {
            if (property.receiverTypeReference != null || property.isComputedGetter()) continue
            report(
                Finding(
                    entity = Entity.atName(property),
                    message = "'${property.name}' is declared in the body of data class '${klass.name}', so Kotlin " +
                        "leaves it out of equals, hashCode, toString, and copy. Move it to the primary constructor " +
                        "or write a computed getter.",
                ),
            )
        }
    }
}
