package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Reports a lambda that uses the implicit `it` while it contains, or sits inside, another lambda that has
 * parameters. Lambdas without parameters, such as Compose content, don't make a nest.
 *
 * Kotlin coding conventions, "Lambda parameters": in nested lambdas with parameters, always declare parameters
 * explicitly (https://kotlinlang.org/docs/coding-conventions.html#lambda-parameters). The Unity Kotlin guide, "Nested
 * lambdas", asks the same.
 */
class NestedLambdaIt(config: Config) :
    Rule(config, "Lambdas nested with other lambdas that take parameters should name their own."),
    RequiresAnalysisApi {
    override fun visitLambdaExpression(lambdaExpression: KtLambdaExpression) {
        super.visitLambdaExpression(lambdaExpression)
        if (!lambdaExpression.hasImplicitParameter() || !lambdaExpression.usesOwnIt()) return
        val inNest = lambdaExpression.enclosingLambdas().any { outer -> outer.hasParameters() } ||
            lambdaExpression.nestedLambdas().any { inner -> inner.hasParameters() }
        if (inNest) {
            report(
                Finding(
                    entity = Entity.from(lambdaExpression),
                    message = "This lambda uses the implicit `it` among nested lambdas that take parameters. Name its parameter.",
                ),
            )
        }
    }

    private fun KtLambdaExpression.hasImplicitParameter(): Boolean = valueParameters.isEmpty() && analyze(this) { functionLiteral.symbol.valueParameters.size == 1 }

    private fun KtLambdaExpression.hasParameters(): Boolean = valueParameters.isNotEmpty() || hasImplicitParameter()

    // Up to the function or class the lambda is written in: a lambda there is not nested with this one.
    private fun KtLambdaExpression.enclosingLambdas(): Sequence<KtLambdaExpression> = parents
        .takeWhile { parent -> parent !is KtNamedFunction && parent !is KtClassOrObject }
        .filterIsInstance<KtLambdaExpression>()

    private fun KtLambdaExpression.nestedLambdas(): List<KtLambdaExpression> = bodyExpression
        ?.collectDescendantsOfType<KtLambdaExpression> { inner -> inner.enclosingLambdas().contains(this) }
        .orEmpty()

    // An `it` that resolves to this lambda's implicit parameter, not to an inner lambda's or a parameter named `it`.
    @OptIn(KaExperimentalApi::class)
    private fun KtLambdaExpression.usesOwnIt(): Boolean = analyze(this) {
        val own = functionLiteral.symbol.valueParameters.singleOrNull() ?: return@analyze false
        bodyExpression
            ?.collectDescendantsOfType<KtNameReferenceExpression> { reference -> reference.getReferencedName() == "it" }
            ?.any { reference -> reference.resolveSymbol() == own } == true
    }
}
