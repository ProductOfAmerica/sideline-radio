package app.sideline.detekt

import com.intellij.psi.PsiElement
import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.allChildren

/**
 * Reports a function whose code nests deeper than [allowedDepth] levels, counting its body as the first. Each `if`,
 * `when`, `for`, `while`, `do` and `try` adds a level, but an `else if` does not, nor an `if` or `when` written on one
 * line, such as `if (on) a else b`, which indents nothing. A lambda adds one only when its own body holds one of those,
 * as a `forEach {}` with an `if` in it does; a Compose layout lambda that only calls others adds none. In a body that is
 * an expression, such as `= buildString { }`, the lambdas of the calls that make it up are the body. A local function,
 * a local class and an object's functions are measured on their own. detekt's NestedBlockDepth skips most lambdas,
 * which is why this rule exists.
 *
 * The maximum depth is three levels, the function body counting as one; a fourth level means refactor.
 */
class DeepNesting(config: Config) : Rule(config, "Code should nest no deeper than a few levels; a deeper level means refactor.") {
    @Configuration("The most levels code may nest, counting the function body as the first")
    private val allowedDepth: Int by config(3)

    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        val body = function.bodyExpression ?: return
        val depth = body.deepest(depth = 1, flat = if (function.hasBlockBody()) emptySet() else body.bodyLambdas())
        if (depth > allowedDepth) {
            report(
                Finding(
                    entity = Entity.atName(function),
                    message = "'${function.name}' nests $depth levels deep, counting its body as the first; the limit is $allowedDepth. " +
                        "Extract the inner levels into functions, or leave early with guard clauses.",
                ),
            )
        }
    }
}

// The deepest level that the code inside this element reaches, when the element sits at [depth]. The lambdas in [flat]
// add no level.
private fun PsiElement.deepest(depth: Int, flat: Set<KtLambdaExpression>): Int = allChildren.maxOfOrNull { child -> child.reach(depth, flat) } ?: depth

// The deepest level that this element and the code inside it reach, when it sits at [depth].
private fun PsiElement.reach(depth: Int, flat: Set<KtLambdaExpression>): Int = when {
    this is KtNamedFunction || this is KtClassOrObject -> depth
    this !in flat && (isNesting() || (this is KtLambdaExpression && holdsNesting())) -> deepest(depth + 1, flat)
    else -> deepest(depth, flat)
}

private fun PsiElement.isNesting(): Boolean = when (this) {
    is KtIfExpression -> '\n' in text && (parent?.parent as? KtIfExpression)?.`else` != this
    is KtWhenExpression -> '\n' in text
    is KtLoopExpression, is KtTryExpression -> true
    else -> false
}

// Whether this lambda's own body, outside any lambda, function or class inside it, holds an if, when, loop or try.
private fun KtLambdaExpression.holdsNesting(): Boolean = bodyExpression?.holdsNesting() == true

private fun PsiElement.holdsNesting(): Boolean = allChildren.any { child ->
    when {
        child is KtLambdaExpression || child is KtNamedFunction || child is KtClassOrObject -> false
        child.isNesting() -> true
        else -> child.holdsNesting()
    }
}

// The lambdas of the calls that make up this expression, a body such as `buildString { }` or `items.map { }.sorted()`.
private fun KtExpression.bodyLambdas(): Set<KtLambdaExpression> = generateSequence(this) { expression -> (expression as? KtQualifiedExpression)?.receiverExpression }
    .map { expression -> (expression as? KtQualifiedExpression)?.selectorExpression ?: expression }
    .filterIsInstance<KtCallExpression>()
    .flatMap { call -> call.lambdaArguments.mapNotNull { argument -> argument.getLambdaExpression() } }
    .toSet()
