package app.sideline.detekt

import com.intellij.psi.PsiElement
import com.intellij.psi.tree.IElementType
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import org.jetbrains.kotlin.psi.psiUtil.isPrivate
import org.jetbrains.kotlin.psi.psiUtil.parents

// Operators whose right side is evaluated last, so that its value is the whole expression's.
private val LAST_OPERAND: Set<IElementType> = setOf(KtTokens.ELVIS, KtTokens.ANDAND, KtTokens.OROR)

/**
 * Reports a function, not marked `tailrec`, that calls itself and does so only as its last step. Each call that
 * resolves to the function itself must be its result: what one of its returns gives, its expression body or the last
 * statement of its block body, followed through `if`, `when`, blocks, parentheses, elvis, `&&` and `||`, and outside
 * lambdas, local functions and `try`. The call must also run on the function's own receiver. A function that can be
 * overridden, where `tailrec` is not allowed, is left alone.
 *
 * Remaining recursion is marked `tailrec` where it qualifies.
 */
class MissingTailrec(config: Config) :
    Rule(config, "A function that calls itself only as its last step should be marked tailrec."),
    RequiresAnalysisApi {
    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        if (function.hasModifier(KtTokens.TAILREC_KEYWORD)) return
        val calls = selfCalls(function)
        val callsOnlyLast = calls.isNotEmpty() && areLastSteps(calls, function)
        if (callsOnlyLast && canBeTailrec(function)) {
            report(
                Finding(
                    entity = Entity.atName(function),
                    message = "'${function.name}' calls itself only as its last step. Mark it tailrec so that it runs as a loop, " +
                        "unless a standard library operator can replace the recursion.",
                    references = calls.map { call -> Entity.from(call) },
                ),
            )
        }
    }
}

// The calls in the function's body that resolve to the function itself.
private fun selfCalls(function: KtNamedFunction): List<KtCallExpression> {
    val name = function.name
    val body = function.bodyExpression
    if (name == null || body == null) return emptyList()
    return analyze(function) {
        val self = function.symbol
        body.collectDescendantsOfType<KtCallExpression> { call ->
            (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == name && call.resolveToCall()?.singleFunctionCallOrNull()?.symbol == self
        }
    }
}

// Whether each call is the function's last step: its result, on the function's own receiver.
private fun areLastSteps(calls: List<KtCallExpression>, function: KtNamedFunction): Boolean {
    val results = function.results()
    return calls.all { call -> call.withReceiver().let { site -> site in results && site.onOwnReceiver(function) } }
}

// The expressions whose value the function returns as it is: its body, and what each of its own returns gives.
private fun KtNamedFunction.results(): Set<KtExpression> {
    val body = bodyExpression ?: return emptySet()
    val returned = body.collectDescendantsOfType<KtReturnExpression> { exit -> exit.isDirectlyIn(this@results) }.mapNotNull { exit -> exit.returnedExpression }
    return (returned + body).flatMapTo(HashSet()) { expression -> expression.resultsOf() }
}

// This expression, or the expressions that give its value when it is a block, an if, a when, parentheses or an operator
// whose right side comes last.
private fun KtExpression.resultsOf(): List<KtExpression> = when (this) {
    is KtParenthesizedExpression -> expression?.resultsOf().orEmpty()
    is KtBlockExpression -> statements.lastOrNull()?.resultsOf().orEmpty()
    is KtIfExpression -> listOfNotNull(then, `else`).flatMap { branch -> branch.resultsOf() }
    is KtWhenExpression -> entries.mapNotNull { entry -> entry.expression }.flatMap { branch -> branch.resultsOf() }
    is KtBinaryExpression -> if (operationToken in LAST_OPERAND) right?.resultsOf().orEmpty() else listOf(this)
    else -> listOf(this)
}

// Whether no lambda, local function, class or try stands between this element and the function, any of which would
// keep a call here from being the function's last step.
private fun PsiElement.isDirectlyIn(function: KtNamedFunction): Boolean = parents.takeWhile { parent -> parent != function }.none { parent ->
    parent is KtFunctionLiteral || parent is KtNamedFunction || parent is KtClassOrObject || parent is KtTryExpression
}

// The call together with its receiver, when it has one written.
private fun KtCallExpression.withReceiver(): KtExpression = (parent as? KtQualifiedExpression)?.takeIf { qualified -> qualified.selectorExpression == this } ?: this

// Whether this call runs on the function's own receiver: none written, or `this`. Any receiver will do for an
// extension, a function outside a class, or a member of an object, since none of them can dispatch elsewhere.
private fun KtExpression.onOwnReceiver(function: KtNamedFunction): Boolean = when ((this as? KtQualifiedExpression)?.receiverExpression) {
    null, is KtThisExpression -> true
    else -> function.receiverTypeReference != null || function.containingClassOrObject.let { owner -> owner == null || owner is KtObjectDeclaration }
}

// Whether tailrec is allowed: the function is private, or neither it nor its class, unless that is an enum class, is open.
private fun canBeTailrec(function: KtNamedFunction): Boolean = function.isPrivate() ||
    analyze(function) {
        val symbol = function.symbol
        val owner = symbol.containingDeclaration as? KaClassSymbol
        val ownerIsFinal = owner != null && owner.modality == KaSymbolModality.FINAL && owner.classKind != KaClassKind.ENUM_CLASS
        symbol.modality == KaSymbolModality.FINAL || ownerIsFinal
    }
