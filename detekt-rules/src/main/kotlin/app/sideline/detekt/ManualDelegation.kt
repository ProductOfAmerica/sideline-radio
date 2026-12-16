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
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtThisExpression

/**
 * Reports a class where [minForwarding] overrides or more, and more than half of all its functions, only forward to the
 * same property, whose type implements an interface the class implements: each override's body is a call of the
 * member of the same name on that property, passing the function's own parameters in order, and nothing else.
 * Implementing that interface `by` the property writes them for you. An adapter, whose property has another type,
 * can't delegate and is left alone.
 *
 * Forwarding boilerplate is removed with class delegation, as in
 * `class CachedStorage(private val inner: Storage) : Storage by inner`.
 */
class ManualDelegation(config: Config) :
    Rule(config, "Functions that only forward to a property should give way to delegation with by."),
    RequiresAnalysisApi {
    @Configuration("The fewest overrides that forward to one property for the class to be reported")
    private val minForwarding: Int by config(2)

    override fun visitClassOrObject(classOrObject: KtClassOrObject) {
        super.visitClassOrObject(classOrObject)
        val properties: List<KtCallableDeclaration> = classOrObject.declarations.filterIsInstance<KtProperty>() +
            classOrObject.primaryConstructorParameters.filter { parameter -> parameter.hasValOrVar() }
        val functions = classOrObject.declarations.filterIsInstance<KtNamedFunction>()
        val (property, forwarding) = functions.filter { function -> function.hasModifier(KtTokens.OVERRIDE_KEYWORD) }
            .mapNotNull { function -> properties.firstOrNull { property -> property.name == function.forwardedTo() }?.let { property -> property to function } }
            .groupBy(keySelector = { (property, _) -> property }, valueTransform = { (_, function) -> function })
            .maxByOrNull { (_, forwarding) -> forwarding.size } ?: return
        val delegable = classOrObject.takeIf { forwarding.size >= minForwarding && forwarding.size * 2 > functions.size }?.interfaceOf(property)
        if (delegable != null) {
            report(
                Finding(
                    entity = Entity.atName(classOrObject),
                    message = "${forwarding.size} of the ${functions.size} functions of '${classOrObject.name}' only forward to '${property.name}'. " +
                        "Delegate $delegable to it, as in ': $delegable by ${property.name}', and keep only the functions that do more.",
                ),
            )
        }
    }

    // The name of an interface this class implements and [property]'s type implements too, which `by` can delegate.
    private fun KtClassOrObject.interfaceOf(property: KtCallableDeclaration): String? = analyze(this) {
        val type = property.returnType
        superTypeListEntries.mapNotNull { entry -> entry.typeReference?.type }.firstOrNull { supertype ->
            (supertype.symbol as? KaClassSymbol)?.classKind == KaClassKind.INTERFACE && type.isSubtypeOf(supertype)
        }?.symbol?.name?.asString()
    }
}

// The name of what this function only forwards to: its body is `name.sameFunction(its parameters)` or the same on
// `this.name`, alone or returned.
private fun KtNamedFunction.forwardedTo(): String? {
    val body = bodyExpression
    val only = if (body is KtBlockExpression) body.statements.singleOrNull()?.let { statement -> (statement as? KtReturnExpression)?.returnedExpression ?: statement } else body
    val call = only as? KtDotQualifiedExpression
    val selector = call?.selectorExpression as? KtCallExpression
    val passed = selector?.valueArguments?.map { argument -> (argument.getArgumentExpression() as? KtNameReferenceExpression)?.getReferencedName() }
    val forwardsAll = selector?.calleeExpression?.text == name && passed == valueParameters.map { parameter -> parameter.name }
    return call?.receiverExpression?.propertyName()?.takeIf { forwardsAll }
}

// `name` or `this.name`.
private fun KtExpression.propertyName(): String? = when (this) {
    is KtNameReferenceExpression -> getReferencedName()
    is KtDotQualifiedExpression -> (selectorExpression as? KtNameReferenceExpression)?.takeIf { receiverExpression is KtThisExpression }?.getReferencedName()
    else -> null
}
