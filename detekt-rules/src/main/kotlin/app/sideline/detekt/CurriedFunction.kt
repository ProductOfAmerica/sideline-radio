package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.types.KaFunctionType
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * Reports a curried function: one whose declared or inferred return type is a function type and whose body is a lambda,
 * as its expression body or as the one statement `return { ... }`, that uses the function's parameters.
 *
 * Lambdas capture the context they need; no hand-written currying.
 */
class CurriedFunction(config: Config) :
    Rule(config, "A function should take its arguments at once, not return a lambda that waits for the rest."),
    RequiresAnalysisApi {
    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        val lambda = function.lambdaBody()?.takeIf { function.valueParameters.isNotEmpty() }
        if (lambda != null && returnsCapturingLambda(function, lambda)) {
            report(
                Finding(
                    entity = Entity.atName(function),
                    message = "'${function.name}' returns a lambda that captures its parameters. " +
                        "Take every argument at once, or let the caller's lambda capture what it needs.",
                ),
            )
        }
    }
}

// The lambda that is this function's body: its expression body, or what the only statement of its block body returns.
private fun KtNamedFunction.lambdaBody(): KtLambdaExpression? {
    val body = bodyExpression
    val value = if (body is KtBlockExpression) (body.statements.singleOrNull() as? KtReturnExpression)?.returnedExpression else body
    return value?.unwrappedLambda()
}

// Whether the function's return type is a function type and the lambda reads one of the function's parameters.
@OptIn(KaExperimentalApi::class)
private fun returnsCapturingLambda(function: KtNamedFunction, lambda: KtLambdaExpression): Boolean = analyze(function) {
    val parameters: Set<KaSymbol> = function.valueParameters.mapTo(HashSet()) { parameter -> parameter.symbol }
    val names = function.valueParameters.mapNotNullTo(HashSet()) { parameter -> parameter.name }
    function.returnType is KaFunctionType &&
        lambda.collectDescendantsOfType<KtNameReferenceExpression> { reference -> reference.getReferencedName() in names }
            .mapNotNull { reference -> reference.resolveSymbol() }
            .any { symbol -> symbol in parameters }
}
