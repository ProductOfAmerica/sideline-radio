package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtWhenExpression

/**
 * Reports the `else` of an `if` statement whose `if` branch always ends in `return`, `throw`, `continue` or `break`:
 * the branch's last statement is one, or an `if` or a `when` with an `else` whose every branch ends in one. An `if`
 * whose value is used needs its `else` and is left alone.
 *
 * No `else` after a branch that returns or throws; the code after the `if` is the `else`.
 */
class ElseAfterJump(config: Config) :
    Rule(config, "After a branch that leaves with return, throw, continue or break, the else is the code that follows."),
    RequiresAnalysisApi {
    override fun visitIfExpression(expression: KtIfExpression) {
        super.visitIfExpression(expression)
        val elseKeyword = expression.elseKeyword ?: return
        val elseIsRedundant = expression.then?.alwaysJumps() == true && analyze(expression) { !expression.isUsedAsExpression }
        if (elseIsRedundant) {
            report(
                Finding(
                    entity = Entity.from(elseKeyword),
                    message = "This else follows a branch that always leaves with return, throw, continue or break. " +
                        "Drop the else and put its body after the if.",
                ),
            )
        }
    }
}

// Whether every path through this expression ends in return, throw, continue or break.
private fun KtExpression.alwaysJumps(): Boolean = when (val expression = KtPsiUtil.deparenthesize(this)) {
    is KtReturnExpression, is KtThrowExpression, is KtContinueExpression, is KtBreakExpression -> true
    is KtBlockExpression -> expression.statements.lastOrNull()?.alwaysJumps() == true
    is KtIfExpression -> expression.then?.alwaysJumps() == true && expression.`else`?.alwaysJumps() == true
    is KtWhenExpression -> expression.elseExpression != null && expression.entries.all { entry -> entry.expression?.alwaysJumps() == true }
    else -> false
}
