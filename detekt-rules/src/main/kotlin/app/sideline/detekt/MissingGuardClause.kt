package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNamedFunction

/**
 * Reports a function's block body, or a loop's body, whose only statement is an `if` without an `else` that wraps
 * [minStatements] statements or more: the case that leaves early sits at the bottom, and everything else one level in.
 *
 * Guard clauses come first; invert the condition and return early (`continue` inside a loop).
 */
class MissingGuardClause(config: Config) : Rule(config, "Invert an if that wraps a whole body into a guard clause that leaves early.") {
    @Configuration("The fewest statements an if wrapping a whole body must hold to be reported")
    private val minStatements: Int by config(3)

    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        function.bodyBlockExpression?.wrappingIf()?.let { wrapper -> report(wrapper, "the whole body of '${function.name}'", leave = "return") }
    }

    override fun visitLoopExpression(loopExpression: KtLoopExpression) {
        super.visitLoopExpression(loopExpression)
        (loopExpression.body as? KtBlockExpression)?.wrappingIf()?.let { wrapper -> report(wrapper, "the whole body of this loop", leave = "continue") }
    }

    // The block's only statement when it is an if without an else around enough statements.
    private fun KtBlockExpression.wrappingIf(): KtIfExpression? = (statements.singleOrNull() as? KtIfExpression)?.takeIf { wrapper ->
        wrapper.`else` == null && ((wrapper.then as? KtBlockExpression)?.statements?.size ?: 0) >= minStatements
    }

    private fun report(wrapper: KtExpression, wrapped: String, leave: String) {
        report(
            Finding(
                entity = Entity.from(wrapper),
                message = "This if wraps $wrapped. Invert it into a guard clause that leaves with $leave, and unindent the rest.",
            ),
        )
    }
}
