package app.sideline.detekt

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaLocalVariableSymbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall
import org.jetbrains.kotlin.psi.KtDeclarationWithBody
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

private val COMPOSABLE = ClassId.topLevel(FqName("androidx.compose.runtime.Composable"))
private val STRING = ClassId.topLevel(FqName("kotlin.String"))

// What `+` joins into one value rather than keeping its parts: numbers, characters and strings.
private val JOINED = listOf("kotlin.Number", "kotlin.Char", "kotlin.String").map { name -> ClassId.topLevel(FqName(name)) }
private val TO = FqName("kotlin.to")

// Calls that make some of their arguments into text for people to read: a formatter its pattern (a String) and its
// format arguments (the vararg), a writer every argument, a log call its message (the second). Their other arguments,
// such as a resource id or a quantity, are data.
private val FORMATTERS = listOf(
    "kotlin.text.format",
    "android.content.Context.getString",
    "android.content.res.Resources.getString",
    "android.content.res.Resources.getQuantityString",
).map(::FqName).toSet()
private val WRITERS = listOf("kotlin.text.appendLine", "java.lang.StringBuilder.append", "kotlin.io.print", "kotlin.io.println").map(::FqName).toSet()
private val LOGS = listOf("v", "d", "i", "w", "e", "wtf").map { level -> FqName("android.util.Log.$level") }.toSet()

/**
 * Whether this value ends up as data: stored in a property, passed to a constructor or to a call that keeps it, or
 * returned. Text built for display (a string template, `+` on a string, the text arguments of a formatter, writer or
 * log call, or a Composable function or lambda) and local variables don't count. Needs a type-aware rule.
 */
internal fun KtExpression.flowsIntoData(): Boolean {
    val value = resultCarrier()
    return when (val parent = value.parent) {
        is KtProperty -> !parent.isLocal && parent.initializer == value
        is KtNamedFunction, is KtPropertyAccessor -> (parent as KtDeclarationWithBody).returnsExpressionBody(value)
        is KtBinaryExpression -> parent.storesOrPasses(value)
        is KtQualifiedExpression -> parent.receiverExpression == value && parent.callsTo()
        is KtReturnExpression -> parent.returnsData()
        is KtValueArgument -> parent.callTakesData()
        is KtBlockExpression -> parent.lambdaReturning(value)?.resultIsData() == true
        else -> false
    }
}

private fun KtDeclarationWithBody.returnsExpressionBody(value: KtExpression): Boolean = (this !is KtPropertyAccessor || isGetter) && bodyExpression == value && !isComposable()

// An infix call passes its argument on, as a dot call does, and `to` its receiver too, which it keeps in its Pair. An
// assignment to anything but a local variable stores the value. `+` and `+=` keep what they add to a list or any other
// value that isn't joined into one, as numbers and strings are; `+=` on a local variable only as the list's own
// plusAssign, since x = x + v keeps it in the local. `-`, `-=` and the other operators keep nothing.
private fun KtBinaryExpression.storesOrPasses(value: KtExpression): Boolean = when (operationToken) {
    KtTokens.IDENTIFIER -> (right == value || callsTo()) && takesData()
    KtTokens.EQ -> right == value && !assignsLocal()
    KtTokens.PLUS -> right == value && keepsWhatIsAdded()
    KtTokens.PLUSEQ -> right == value && keepsWhatIsAdded(plusAssignOnly = assignsLocal())
    else -> false
}

private fun KtElement.callsTo(): Boolean = analyze(this) { resolveToCall()?.singleFunctionCallOrNull()?.symbol?.callableId?.asSingleFqName() == TO }

private fun KtBinaryExpression.keepsWhatIsAdded(plusAssignOnly: Boolean = false): Boolean = analyze(this) {
    val type = left?.expressionType?.withNullability(false) ?: return@analyze false
    val keepsParts = JOINED.none { joined -> type.isSubtypeOf(joined) }
    val isPlusAssign = resolveToCall()?.singleFunctionCallOrNull()?.symbol?.callableId?.callableName?.asString() == "plusAssign"
    keepsParts && (!plusAssignOnly || isPlusAssign)
}

@OptIn(KaExperimentalApi::class)
private fun KtBinaryExpression.assignsLocal(): Boolean {
    val target = left as? KtNameReferenceExpression ?: return false
    return analyze(target) { target.resolveSymbol() is KaLocalVariableSymbol }
}

// A labeled return gives the lambda it names its result; any other return leaves the function or property accessor
// it is written in.
private fun KtReturnExpression.returnsData(): Boolean {
    val label = getLabelName()
    val lambda = label?.let { name -> parents.filterIsInstance<KtLambdaExpression>().firstOrNull { lambda -> lambda.labelName() == name } }
    val function = parents.firstOrNull { parent -> parent is KtNamedFunction || parent is KtPropertyAccessor } as? KtAnnotated
    return lambda?.resultIsData() ?: (function?.isComposable() != true)
}

// An argument of a call that keeps data, of a supertype's constructor, or of this(...) or super(...).
private fun KtValueArgument.callTakesData(): Boolean = when (val call = getStrictParentOfType<KtCallElement>()) {
    is KtSuperTypeCallEntry, is KtConstructorDelegationCall -> true
    is KtCallExpression -> call.takesData(getArgumentExpression())
    else -> false
}

// A constructor keeps [argument]; so does any other function that is neither Composable nor a Composable lambda's
// invoke, unless it makes [argument] into text.
private fun KtElement.takesData(argument: KtExpression? = null): Boolean = analyze(this) {
    val call = resolveToCall()?.singleFunctionCallOrNull() ?: return@analyze false
    val callee = call.symbol
    val composable = (call.dispatchReceiver?.type?.annotations.orEmpty() + callee.annotations).any { annotation -> annotation.classId == COMPOSABLE }
    val parameter = argument?.let { expression -> call.valueArgumentMapping[expression]?.symbol }
    val text = when (callee.callableId?.asSingleFqName()) {
        in FORMATTERS -> parameter != null && (parameter.isVararg || parameter.returnType.isSubtypeOf(STRING))
        in WRITERS -> true
        in LOGS -> parameter != null && callee.valueParameters.indexOf(parameter) == 1
        else -> false
    }
    callee is KaConstructorSymbol || (!composable && !text)
}

// A lambda's result is data when the lambda is passed to a call that keeps data, such as map. One kept in a local
// gives its result to whoever calls it, which is not followed.
private fun KtLambdaExpression.resultIsData(): Boolean = passedTo()?.takesData() == true
