package app.sideline.detekt

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

/** The source of a literal such as `null`, `""` or `-1`, without parentheses or spaces. */
internal fun KtExpression.literalText(): String? = KtPsiUtil.deparenthesize(this)?.text?.replace(oldValue = " ", newValue = "")

internal fun KtAnnotated.isComposable(): Boolean = annotationEntries.any { entry -> entry.shortName?.asString() == "Composable" }

/** The lambda in `{ }`, `label@{ }`, `@Annotation { }` or parentheses; null for anything else. */
internal fun KtExpression.unwrappedLambda(): KtLambdaExpression? {
    var wrapped: KtExpression? = this
    while (wrapped != null) {
        wrapped = when (wrapped) {
            is KtLambdaExpression -> return wrapped
            is KtLabeledExpression -> wrapped.baseExpression
            is KtAnnotatedExpression -> wrapped.baseExpression
            is KtParenthesizedExpression -> wrapped.expression
            else -> null
        }
    }
    return null
}

/** The outermost expression whose value is this one: through parentheses and the branches of `if` and `when`. */
internal fun KtExpression.resultCarrier(): KtExpression = generateSequence(this) { value -> value.carryingParent() }.last()

/** The lambda whose body is this block, when [value] is the block's result. */
internal fun KtBlockExpression.lambdaReturning(value: KtExpression): KtLambdaExpression? = ((parent as? KtFunctionLiteral)?.parent as? KtLambdaExpression)?.takeIf { statements.lastOrNull() == value }

/** Its own label (`name@{ }`), or the name of the call it is passed to. */
internal fun KtLambdaExpression.labelName(): String? = (parent as? KtLabeledExpression)?.getLabelName() ?: passedTo()?.calleeExpression?.text

/** The call this lambda is an argument of, trailing or in parentheses. */
internal fun KtLambdaExpression.passedTo(): KtCallExpression? {
    val argument = climbWhile { parent -> parent is KtLabeledExpression || parent is KtAnnotatedExpression || parent is KtParenthesizedExpression }
    return when (val holder = argument.parent) {
        is KtLambdaArgument -> holder.parent as? KtCallExpression
        is KtValueArgument -> holder.getStrictParentOfType<KtCallExpression>()
        else -> null
    }
}

/** This element, or the farthest parent reached by going up through parents that each pass [predicate]. */
internal fun PsiElement.climbWhile(predicate: (PsiElement) -> Boolean): PsiElement = generateSequence(this) { element -> element.parent?.takeIf(predicate) }.last()

internal fun KtProperty.isComputedGetter(): Boolean = !isVar && !hasInitializer() && !hasDelegate() && getter?.hasBody() == true

// The expression that takes this one's value as its own, or null when this is where the value ends up.
private fun KtExpression.carryingParent(): KtExpression? {
    val parent = parent
    val branch = (parent as? KtBlockExpression)?.takeIf { block ->
        block.statements.lastOrNull() == this && (block.parent is KtWhenEntry || block.parent is KtContainerNodeForControlStructureBody)
    }
    return when {
        parent is KtParenthesizedExpression -> parent
        parent is KtWhenEntry && parent.expression == this -> parent.parent as KtExpression
        parent is KtContainerNodeForControlStructureBody && parent.parent is KtIfExpression -> parent.parent as KtExpression
        else -> branch
    }
}
