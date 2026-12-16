package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.isPrivate
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Reports a property, a function's return type or a parameter of a function or constructor, visible outside its file or
 * class, whose declared or inferred type is mutable, or has a mutable type among its type arguments: one of
 * [mutableTypes] or a subtype of one, such as `MutableList`, `HashMap` or `AtomicInteger`. Left alone are private and
 * local declarations, those inside a private, local or anonymous class, and overrides, which take the type they
 * override; so a private `_items` behind a read-only `items` passes. A constructor's parameter counts with the
 * constructor's visibility, even when the property it declares is private. Compose's `MutableState` is not in the list.
 *
 * Signatures and properties use read-only collection types; mutable ones stay local and private.
 */
class ExposedMutableType(config: Config) :
    Rule(config, "Signatures and properties should use read-only types; mutable ones stay local and private."),
    RequiresAnalysisApi {
    @Configuration("Mutable types, by the full names of top-level classes, their subtypes included; a name ending in .* stands for each class of that package")
    private val mutableTypes: List<String> by config(listOf("kotlin.collections.MutableCollection", "kotlin.collections.MutableMap", "java.util.concurrent.atomic.*"))

    private val mutableClasses by lazy { mutableTypes.filterNot { name -> name.endsWith(".*") }.map { name -> ClassId.topLevel(FqName(name)) } }

    private val mutablePackages by lazy { mutableTypes.filter { name -> name.endsWith(".*") }.mapTo(HashSet()) { name -> FqName(name.removeSuffix(".*")) } }

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        val declaredHere = !property.isLocal && !property.hasModifier(KtTokens.OVERRIDE_KEYWORD)
        if (declaredHere && property.isExposed()) {
            reportIfMutable(property, role = "'${property.name}' exposes")
        }
    }

    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        if (function.isExposedFunction()) reportIfMutable(function, role = "'${function.name}' returns")
    }

    override fun visitParameter(parameter: KtParameter) {
        super.visitParameter(parameter)
        val exposed = when (val owner = parameter.ownerFunction) {
            is KtNamedFunction -> owner.isExposedFunction()
            is KtConstructor<*> -> !parameter.hasModifier(KtTokens.OVERRIDE_KEYWORD) && owner.isExposed()
            else -> false
        }
        if (exposed) reportIfMutable(parameter, role = "Parameter '${parameter.name}' takes")
    }

    private fun reportIfMutable(declaration: KtCallableDeclaration, role: String) {
        val mutable = analyze(declaration) { mutablePart(declaration.returnType) } ?: return
        report(
            Finding(
                entity = Entity.atName(declaration),
                message = "$role $mutable, a mutable type. Use a read-only type here, and keep the mutable one private or local.",
            ),
        )
    }

    // The simple name of the first mutable class in this type: the type itself, or one of its type arguments. A platform
    // type, which may or may not be mutable, counts as its read-only bound.
    private fun KaSession.mutablePart(type: KaType): String? {
        val classType = type.upperBoundIfFlexible() as? KaClassType ?: return null
        val isMutable = mutableClasses.any { classId -> classType.isSubtypeOf(classId) } || classType.classId.packageFqName in mutablePackages
        return if (isMutable) {
            classType.classId.shortClassName.asString()
        } else {
            classType.typeArguments.firstNotNullOfOrNull { argument -> argument.type?.let { argumentType -> mutablePart(argumentType) } }
        }
    }
}

private fun KtNamedFunction.isExposedFunction(): Boolean = !isLocal && !hasModifier(KtTokens.OVERRIDE_KEYWORD) && isExposed()

// Visible outside its file or class: neither private itself nor inside a private, local or anonymous class.
private fun KtDeclaration.isExposed(): Boolean = !isPrivate() &&
    parents.filterIsInstance<KtClassOrObject>().none { owner ->
        owner.isPrivate() || owner.isLocal || (owner as? KtObjectDeclaration)?.isObjectLiteral() == true
    }
