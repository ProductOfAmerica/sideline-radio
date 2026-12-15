package app.sideline.detekt

import com.intellij.psi.PsiElement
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
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

private val RESULT = ClassId.topLevel(FqName("kotlin.Result"))

/**
 * Reports errors turned into `null`: a `catch` whose value is `null` or that returns `null`, and `getOrNull()`,
 * `getOrElse { null }` or `getOrDefault(null)` on a [Result].
 *
 * Unity Kotlin guide, "Return values": null should never be used to denote an error state; throw, or return a sealed
 * class that says what went wrong (https://unity-technologies.github.io/kotlin-guide/#return-values).
 */
class NullForError(config: Config) :
    Rule(config, "Errors should not be turned into null."),
    RequiresAnalysisApi {
    override fun visitCatchSection(catchClause: KtCatchClause) {
        super.visitCatchSection(catchClause)
        val body = catchClause.catchBody ?: return
        val lastStatement = (body as? KtBlockExpression)?.statements?.lastOrNull() ?: body
        // The catch's last value is the try's only when the try is used as a value.
        if (catchClause.valueIsUsed() && !catchClause.isReplacedByElvis()) {
            lastStatement.nullValues().forEach { value -> report(value, "This catch turns the error into null.") }
        }
        // A nested catch reports its own returns.
        body.collectDescendantsOfType<KtReturnExpression>()
            .filter { returned -> returned.returnedExpression?.isNullLiteral() == true && returned.getStrictParentOfType<KtCatchClause>() == catchClause }
            .filter { returned -> returned.returnsFromFunctionOf(body) }
            .forEach { returned -> report(returned, "This catch returns null for the error.") }
    }

    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        val call = expression.selectorExpression as? KtCallExpression ?: return
        val discardsError = when (call.calleeExpression?.text) {
            "getOrNull" -> true

            // The lambda as the trailing one, in parentheses, or named, labeled or annotated.
            "getOrElse" -> call.valueArguments.singleOrNull()?.getArgumentExpression()?.unwrappedLambda()?.bodyExpression?.statements
                ?.lastOrNull()?.isNullLiteral() == true

            "getOrDefault" -> call.valueArguments.singleOrNull()?.getArgumentExpression()?.isNullLiteral() == true

            else -> false
        }
        if (discardsError && expression.receiverExpression.isResult()) {
            report(call, "This turns the Result's failure into null.")
        }
    }

    private fun KtExpression.isResult(): Boolean = analyze(this) { expressionType?.symbol?.classId == RESULT }

    private fun KtExpression.isNullLiteral(): Boolean = literalText() == "null"

    // The null literals the expression can end in: itself, or the last value of a branch of an if or when.
    private fun KtExpression.nullValues(): List<KtExpression> = when (val value = KtPsiUtil.deparenthesize(this)) {
        is KtIfExpression -> listOfNotNull(value.then, value.`else`).flatMap { branch -> branch.nullValues() }
        is KtWhenExpression -> value.entries.mapNotNull { entry -> entry.expression }.flatMap { branch -> branch.nullValues() }
        is KtBlockExpression -> value.statements.lastOrNull()?.nullValues().orEmpty()
        null -> emptyList()
        else -> listOf(value).filter { expression -> expression.isNullLiteral() }
    }

    private fun KtCatchClause.valueIsUsed(): Boolean {
        val tryExpression = parent as? KtTryExpression ?: return false
        return analyze(tryExpression) { tryExpression.isUsedAsExpression }
    }

    // An elvis after the try that falls back to a value or a throw replaces the null; `?: null` and `?: return null` don't.
    private fun KtCatchClause.isReplacedByElvis(): Boolean {
        var value: PsiElement = parent
        while (value.parent is KtParenthesizedExpression) value = value.parent
        val elvis = (value.parent as? KtBinaryExpression)?.takeIf { binary -> binary.operationToken == KtTokens.ELVIS && binary.left == value }
        val fallback = elvis?.right?.let(KtPsiUtil::deparenthesize) ?: return false
        return !fallback.isNullLiteral() && (fallback as? KtReturnExpression)?.returnedExpression?.isNullLiteral() != true
    }

    // A return in a local function or a property accessor, or in a lambda its label names, leaves that function,
    // accessor or lambda. An unlabeled return in a lambda can only be a non-local one, which leaves the catch's own function.
    private fun KtReturnExpression.returnsFromFunctionOf(body: KtExpression): Boolean {
        val between = parents.takeWhile { parent -> parent != body }.toList()
        val leavesFunction = between.any { parent -> parent is KtNamedFunction || parent is KtPropertyAccessor }
        val label = getLabelName() ?: return !leavesFunction
        val leavesLambda = between.any { parent -> parent is KtLambdaExpression } && label != body.getStrictParentOfType<KtNamedFunction>()?.name
        return !leavesFunction && !leavesLambda
    }

    private fun report(element: KtElement, message: String) {
        report(
            Finding(
                entity = Entity.from(element),
                message = "$message Throw, or return a type that says what failed, so callers can tell failure from absence.",
            ),
        )
    }
}
