package app.sideline.detekt

import com.intellij.psi.PsiElement
import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

private val INCREMENTS = setOf(KtTokens.PLUSPLUS, KtTokens.MINUSMINUS)

/**
 * Reports a `var` property of a class or object that is written inside two or more different coroutine lambdas, which
 * may run at the same time: lambdas passed to one of [coroutineFunctions], or to a function in a package listed there,
 * such as `launch {}`, `async {}`, or a flow's `collect {}` and `onEach {}`. Each write, an assignment, an augmented
 * assignment such as `+=`, or `++` and `--`, counts for the innermost such lambda around it. A write inside the lambda
 * of one of [guardingFunctions], such as `mutex.withLock {}`, is guarded and doesn't count.
 *
 * Concurrent and coroutine code avoids shared mutable state.
 */
class SharedMutableState(config: Config) :
    Rule(config, "Coroutines should not share a mutable property; keep it in one coroutine or behind a safe holder."),
    RequiresAnalysisApi {
    @Configuration("Functions by full name, or packages of them with their subpackages, whose lambdas run as coroutines or flow steps")
    private val coroutineFunctions: List<String> by config(listOf("kotlinx.coroutines", "androidx.compose.runtime.LaunchedEffect"))

    @Configuration("Names of the functions whose lambda runs under a lock")
    private val guardingFunctions: List<String> by config(listOf("withLock", "synchronized"))

    override fun visitClassOrObject(classOrObject: KtClassOrObject) {
        super.visitClassOrObject(classOrObject)
        val vars: List<KtCallableDeclaration> = classOrObject.declarations.filterIsInstance<KtProperty>().filter { property -> property.isVar } +
            classOrObject.primaryConstructorParameters.filter { parameter -> parameter.isMutable }
        val names = vars.mapNotNullTo(HashSet()) { declaration -> declaration.name }
        if (names.isEmpty()) return
        val writers = classOrObject.writeTargets().filter { reference -> reference.getReferencedName() in names }
            .mapNotNull { target -> target.writeInCoroutine(classOrObject, vars) }
            .groupBy(keySelector = { (written, _) -> written }, valueTransform = { (_, coroutine) -> coroutine })
        for ((written, writes) in writers) {
            val coroutines = writes.distinct()
            if (coroutines.size >= 2) report(written as KtCallableDeclaration, coroutines)
        }
    }

    // The variable this write sets, with the coroutine it sets it in; null when it is not one of [vars] or in no coroutine.
    private fun KtNameReferenceExpression.writeInCoroutine(owner: KtClassOrObject, vars: List<KtCallableDeclaration>): Pair<PsiElement, KtLambdaExpression>? {
        val written = resolvedDeclaration()?.takeIf { declaration -> declaration in vars } ?: return null
        val coroutine = coroutineAround(owner) ?: return null
        return written to coroutine
    }

    // The innermost coroutine lambda around this write inside [owner], unless a guarding function's lambda is closer.
    private fun KtExpression.coroutineAround(owner: KtClassOrObject): KtLambdaExpression? {
        val closest = parents.takeWhile { parent -> parent != owner }.filterIsInstance<KtLambdaExpression>()
            .mapNotNull { lambda -> lambda.passedTo()?.let { call -> lambda to call } }
            .firstOrNull { (_, call) -> call.isGuarding() || call.runsAsCoroutine() }
        return closest?.takeUnless { (_, call) -> call.isGuarding() }?.first
    }

    private fun KtCallExpression.isGuarding(): Boolean = calleeExpression?.text in guardingFunctions

    private fun KtCallExpression.runsAsCoroutine(): Boolean {
        val callee = analyze(this) { resolveToCall()?.singleFunctionCallOrNull()?.symbol?.callableId?.asSingleFqName()?.asString() }
        return callee != null && coroutineFunctions.any { prefix -> callee == prefix || callee.startsWith("$prefix.") }
    }

    private fun report(declaration: KtCallableDeclaration, coroutines: List<KtLambdaExpression>) {
        val calls = coroutines.joinToString { lambda -> lambda.passedTo()?.calleeExpression?.text ?: "a lambda" }
        report(
            Finding(
                entity = Entity.atName(declaration),
                message = "'${declaration.name}' is written inside ${coroutines.size} coroutines ($calls), which may run at the same time. " +
                    "Keep it in one coroutine, or hold it in a MutableStateFlow and update it atomically.",
            ),
        )
    }
}

// The names that assignments, augmented assignments, ++ and -- inside this class write: `x` in `x = 1` or `this.x++`.
private fun KtClassOrObject.writeTargets(): List<KtNameReferenceExpression> = collectDescendantsOfType<KtExpression> { expression ->
    when (expression) {
        is KtBinaryExpression -> expression.operationToken == KtTokens.EQ || expression.operationToken in KtTokens.AUGMENTED_ASSIGNMENTS
        is KtUnaryExpression -> expression.operationToken in INCREMENTS
        else -> false
    }
}.mapNotNull { write ->
    val target = KtPsiUtil.deparenthesize(if (write is KtBinaryExpression) write.left else (write as KtUnaryExpression).baseExpression)
    (target as? KtQualifiedExpression)?.selectorExpression as? KtNameReferenceExpression ?: target as? KtNameReferenceExpression
}

@OptIn(KaExperimentalApi::class)
private fun KtNameReferenceExpression.resolvedDeclaration(): PsiElement? = analyze(this) { resolveSymbol()?.psi }
