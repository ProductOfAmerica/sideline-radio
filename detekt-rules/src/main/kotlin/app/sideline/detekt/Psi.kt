package app.sideline.detekt

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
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
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

/** The source of a literal such as `null`, `""` or `-1`, without parentheses or spaces. */
internal fun KtExpression.literalText(): String? = KtPsiUtil.deparenthesize(this)?.text?.replace(oldValue = " ", newValue = "")

internal fun KtAnnotated.isComposable(): Boolean = annotationEntries.any { entry -> entry.shortName?.asString() == "Composable" }

/** The lambda in `{ }`, `label@{ }`, `@Annotation { }` or parentheses; null for anything else. */
internal fun KtExpression.unwrappedLambda(): KtLambdaExpression? = when (this) {
    is KtLambdaExpression -> this
    is KtLabeledExpression -> baseExpression?.unwrappedLambda()
    is KtAnnotatedExpression -> baseExpression?.unwrappedLambda()
    is KtParenthesizedExpression -> expression?.unwrappedLambda()
    else -> null
}

/** The outermost expression whose value is this one: through parentheses and the branches of `if` and `when`. */
internal fun KtExpression.resultCarrier(): KtExpression {
    var value = this
    while (true) {
        val parent = value.parent
        val branch = (parent as? KtBlockExpression)?.takeIf { block ->
            block.statements.lastOrNull() == value && (block.parent is KtWhenEntry || block.parent is KtContainerNodeForControlStructureBody)
        }
        value = when {
            parent is KtParenthesizedExpression -> parent
            parent is KtWhenEntry && parent.expression == value -> parent.parent as KtExpression
            parent is KtContainerNodeForControlStructureBody && parent.parent is KtIfExpression -> parent.parent as KtExpression
            branch != null -> branch
            else -> return value
        }
    }
}

/** The lambda whose body is this block, when [value] is the block's result. */
internal fun KtBlockExpression.lambdaReturning(value: KtExpression): KtLambdaExpression? = ((parent as? KtFunctionLiteral)?.parent as? KtLambdaExpression)?.takeIf { statements.lastOrNull() == value }

/** Its own label (`name@{ }`), or the name of the call it is passed to. */
internal fun KtLambdaExpression.labelName(): String? = (parent as? KtLabeledExpression)?.getLabelName() ?: passedTo()?.calleeExpression?.text

/** The call this lambda is an argument of, trailing or in parentheses. */
internal fun KtLambdaExpression.passedTo(): KtCallExpression? {
    var argument: PsiElement = this
    while (argument.parent is KtLabeledExpression || argument.parent is KtAnnotatedExpression || argument.parent is KtParenthesizedExpression) {
        argument = argument.parent
    }
    return when (val holder = argument.parent) {
        is KtLambdaArgument -> holder.parent as? KtCallExpression
        is KtValueArgument -> holder.getStrictParentOfType<KtCallExpression>()
        else -> null
    }
}

/** The references in [scope] to this property, by what they resolve to: a parameter or local of the same name is not one. */
@OptIn(KaExperimentalApi::class)
internal fun KtProperty.referencesIn(scope: PsiElement): List<KtNameReferenceExpression> = analyze(this) {
    val target = symbol
    scope.collectDescendantsOfType<KtNameReferenceExpression> { reference ->
        reference.getReferencedName() == name && reference.resolveSymbol() == target
    }
}
