package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.psi.KtWhenEntry
import org.jetbrains.kotlin.psi.KtWhenExpression

/**
 * Reports a branch of a `when` over a sealed or enum type that holds more than [allowedLines] lines of code, not
 * counting blank lines, comments or its braces: the code for that state, which belongs in a function of its own. A
 * branch that is a single call, however many lines its arguments take, already hands off and is left alone.
 *
 * States are an enum class or a sealed type, and each `when` branch hands off to one function per state.
 */
class LongStateBranch(config: Config) :
    Rule(config, "Each branch of a when over states should hand off to one function for its state."),
    RequiresAnalysisApi {
    @Configuration("The most lines of code a branch of a when over a sealed or enum type may hold")
    private val allowedLines: Int by config(6)

    override fun visitWhenExpression(expression: KtWhenExpression) {
        super.visitWhenExpression(expression)
        val states = expression.statesName() ?: return
        for (entry in expression.entries) {
            val lines = entry.expression?.takeUnless { branch -> branch.isHandOff() }?.linesOfCode() ?: continue
            if (lines > allowedLines) report(entry, states, lines)
        }
    }

    // The name of the sealed or enum type that this when's subject has, or null for a when over anything else.
    private fun KtWhenExpression.statesName(): String? {
        val subject = subjectVariable ?: subjectExpression ?: return null
        return analyze(subject) {
            val type = subjectVariable?.returnType ?: subjectExpression?.expressionType
            val symbol = type?.lowerBoundIfFlexible()?.symbol as? KaClassSymbol
            symbol?.takeIf { states -> states.classKind == KaClassKind.ENUM_CLASS || states.modality == KaSymbolModality.SEALED }?.name?.asString()
        }
    }

    private fun report(entry: KtWhenEntry, states: String, lines: Int) {
        report(
            Finding(
                entity = Entity.from(entry),
                message = "This branch of a when over $states holds $lines lines of code; the limit is $allowedLines. " +
                    "Hand it off to a function for its state, one function per state.",
            ),
        )
    }
}
