package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtParameter

/**
 * Reports a name of one letter, other than `_`, given to a catch parameter, a for loop's variable or an entry of a
 * destructuring declaration: the names that detekt's VariableMinLength, which looks at properties and local variables
 * only, leaves alone. The destructured parameters of a lambda are parameters, left to LambdaParameterNaming.
 *
 * No single-letter variable names.
 */
class SingleLetterName(config: Config) : Rule(config, "A catch parameter, loop variable or destructured value should have a name, not a letter.") {
    override fun visitCatchSection(catchClause: KtCatchClause) {
        super.visitCatchSection(catchClause)
        catchClause.catchParameter?.let(::reportIfSingleLetter)
    }

    override fun visitForExpression(expression: KtForExpression) {
        super.visitForExpression(expression)
        expression.loopParameter?.takeIf { parameter -> parameter.destructuringDeclaration == null }?.let(::reportIfSingleLetter)
    }

    override fun visitDestructuringDeclarationEntry(multiDeclarationEntry: KtDestructuringDeclarationEntry) {
        super.visitDestructuringDeclarationEntry(multiDeclarationEntry)
        val destructuredParameter = multiDeclarationEntry.parent?.parent as? KtParameter
        if (destructuredParameter == null || destructuredParameter.isLoopParameter) reportIfSingleLetter(multiDeclarationEntry)
    }

    private fun reportIfSingleLetter(declaration: KtNamedDeclaration) {
        val name = declaration.name ?: return
        if (name.length == 1 && name != "_") {
            report(Finding(entity = Entity.atName(declaration), message = "'$name' is a single letter. Name it for what it holds."))
        }
    }
}
