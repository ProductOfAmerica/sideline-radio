package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry

/**
 * Reports a class or object of the project, in one of [projectPackages], that extends a class of the project, whether
 * abstract, open or sealed, rather than implementing an interface. Extending a library's class, such as one of
 * Android's, is left alone, and so, unless [ignoreSealedParents] is off, is a case of a sealed class: a sealed hierarchy
 * lists the states of one type rather than sharing behavior.
 *
 * Reuse behavior by passing the object in, not by extending it.
 */
class ExtendsProjectClass(config: Config) :
    Rule(config, "Reuse a class of the project by passing it in or sharing an interface, not by extending it."),
    RequiresAnalysisApi {
    @Configuration("The project's packages, subpackages included: full names, no wildcards")
    private val projectPackages: List<String> by config(listOf("app.sideline"))

    @Configuration("Whether to leave alone a class that extends a sealed class of the project")
    private val ignoreSealedParents: Boolean by config(true)

    override fun visitClassOrObject(classOrObject: KtClassOrObject) {
        super.visitClassOrObject(classOrObject)
        if (classOrObject is KtEnumEntry || !classOrObject.containingKtFile.packageFqName.isInProject()) return
        val subject = classOrObject.name?.let { name -> "'$name'" } ?: "An object"
        for (entry in classOrObject.superTypeListEntries) {
            val parent = projectClassExtendedBy(entry) ?: continue
            report(
                Finding(
                    entity = Entity.from(entry),
                    message = "$subject extends ${parent.shortClassName}, a class of the project. " +
                        "Pass a ${parent.shortClassName} in, or share an interface, rather than inherit its behavior.",
                ),
            )
        }
    }

    // The project's class that this supertype is, or null for an interface, a class outside the project, or a sealed
    // class that [ignoreSealedParents] leaves alone.
    private fun projectClassExtendedBy(entry: KtSuperTypeListEntry): ClassId? {
        val reference = entry.typeReference ?: return null
        val parent = analyze(reference) {
            val symbol = (reference.type.symbol as? KaClassSymbol)?.takeIf { symbol -> symbol.classKind == KaClassKind.CLASS }
            symbol?.takeUnless { ignoreSealedParents && symbol.modality == KaSymbolModality.SEALED }?.classId
        }
        return parent?.takeIf { classId -> classId.packageFqName.isInProject() }
    }

    private fun FqName.isInProject(): Boolean {
        val name = asString()
        return projectPackages.any { project -> name == project || name.startsWith("$project.") }
    }
}
