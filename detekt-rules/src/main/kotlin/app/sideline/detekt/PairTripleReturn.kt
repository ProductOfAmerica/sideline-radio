package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.isPrivate
import org.jetbrains.kotlin.psi.psiUtil.parents

private val PAIR_OR_TRIPLE = setOf(ClassId.topLevel(FqName("kotlin.Pair")), ClassId.topLevel(FqName("kotlin.Triple")))

/**
 * Reports a public or protected function or property whose declared or inferred type is [Pair] or [Triple].
 * Parameters, and private or internal declarations, are left alone.
 *
 * Unity Kotlin guide, "Return values": public functions should return a data class rather than Pair or Triple, whose
 * order you otherwise have to look up; internal ones may use them
 * (https://unity-technologies.github.io/kotlin-guide/#return-values).
 */
class PairTripleReturn(config: Config) :
    Rule(config, "Functions used beyond their module should return a named type, not Pair or Triple."),
    RequiresAnalysisApi {
    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        if (!function.isLocal) reportIfPairOrTriple(function)
    }

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        if (!property.isLocal) reportIfPairOrTriple(property)
    }

    private fun reportIfPairOrTriple(declaration: KtCallableDeclaration) {
        if (declaration.hasModifier(KtTokens.OVERRIDE_KEYWORD) || declaration.isHidden()) return
        val returnedClassId = analyze(declaration) { declaration.returnType.symbol?.classId }
        if (returnedClassId in PAIR_OR_TRIPLE) {
            report(
                Finding(
                    entity = Entity.atName(declaration),
                    message = "'${declaration.name}' returns ${returnedClassId?.shortClassName}. Return a data class that names its parts.",
                ),
            )
        }
    }

    // Private or internal itself, or inside a private, internal or local class or an object literal: nothing outside its
    // module can call it.
    private fun KtCallableDeclaration.isHidden(): Boolean = isPrivate() || hasModifier(KtTokens.INTERNAL_KEYWORD) ||
        parents.filterIsInstance<KtClassOrObject>().any { container ->
            container.isPrivate() || container.hasModifier(KtTokens.INTERNAL_KEYWORD) || container.isLocal ||
                (container as? KtObjectDeclaration)?.isObjectLiteral() == true
        }
}
