package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtThrowExpression

/**
 * Reports `throw UnsupportedOperationException(...)`, the class written by its simple name or in full.
 *
 * No subclass overrides a function only to throw `UnsupportedOperationException`; a class that cannot do
 * what its parent promises shows that the parent bundles too much.
 */
class UnsupportedOperationThrow(config: Config) : Rule(config, "A class that cannot support an operation of its parent shows that the parent bundles too much.") {
    override fun visitThrowExpression(expression: KtThrowExpression) {
        super.visitThrowExpression(expression)
        val thrown = expression.thrownExpression?.let(KtPsiUtil::deparenthesize)
        val construction = (thrown as? KtQualifiedExpression)?.selectorExpression ?: thrown
        val name = ((construction as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        if (name == "UnsupportedOperationException") {
            report(
                Finding(
                    entity = Entity.from(expression),
                    message = "This throws UnsupportedOperationException. Split the parent's contract into smaller interfaces, " +
                        "so that each class implements only what it supports.",
                ),
            )
        }
    }
}
