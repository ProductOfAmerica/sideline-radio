package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtWhenEntry

/**
 * Reports a loop's body, or a branch of a `when`, that holds more than [allowedLines] lines of code, not counting blank
 * lines, comments or its braces. The lambda of a call in [loopFunctions], such as `forEach {}`, is a loop's body too.
 * A body or branch that is a single call, however many lines its arguments take, already hands off and is left alone.
 *
 * The body of a loop, or a large branch of a `when`, is extracted into a named function.
 */
class LongLoopOrBranch(config: Config) : Rule(config, "A long loop body or when branch should be extracted into a named function.") {
    @Configuration("The most lines of code a loop's body or a when branch may hold")
    private val allowedLines: Int by config(10)

    @Configuration("Names of the functions whose lambda is the body of a loop")
    private val loopFunctions: List<String> by config(listOf("forEach", "forEachIndexed", "repeat"))

    override fun visitLoopExpression(loopExpression: KtLoopExpression) {
        super.visitLoopExpression(loopExpression)
        loopExpression.body?.let { body -> reportIfLong(body, at = loopExpression, part = "This loop's body") }
    }

    override fun visitLambdaExpression(lambdaExpression: KtLambdaExpression) {
        super.visitLambdaExpression(lambdaExpression)
        val call = lambdaExpression.passedTo()?.takeIf { call -> call.calleeExpression?.text in loopFunctions } ?: return
        lambdaExpression.bodyExpression?.let { body -> reportIfLong(body, at = lambdaExpression, part = "The body of this ${call.calleeExpression?.text}") }
    }

    override fun visitWhenEntry(jetWhenEntry: KtWhenEntry) {
        super.visitWhenEntry(jetWhenEntry)
        jetWhenEntry.expression?.let { branch -> reportIfLong(branch, at = jetWhenEntry, part = "This when branch") }
    }

    private fun reportIfLong(code: KtExpression, at: KtElement, part: String) {
        val lines = code.linesOfCode()
        if (lines > allowedLines && !code.isHandOff()) {
            report(
                Finding(
                    entity = Entity.from(at),
                    message = "$part holds $lines lines of code; the limit is $allowedLines. Extract it into a function named for what it does.",
                ),
            )
        }
    }
}
