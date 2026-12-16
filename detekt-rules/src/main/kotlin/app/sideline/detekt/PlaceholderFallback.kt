package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.StandardClassIds
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtUnaryExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

private val FALLBACK_PLACEHOLDERS = setOf("\"\"", "0", "0L", "0f", "0F", "0.0", "-1", "-1L")
private val DEFAULT_PLACEHOLDERS = setOf("\"\"", "-1", "-1L")
private val ZERO_DEFAULTS = setOf("0", "0L")
private val STRING = ClassId.topLevel(FqName("kotlin.String"))
private val NUMBERS = setOf(StandardClassIds.Int, StandardClassIds.Long)

// How a comparison reads with its operands swapped, as `0 < count` reads `count > 0`.
private val SWAPPED = mapOf(">" to "<", "<" to ">", ">=" to "<=", "<=" to ">=", "==" to "==", "!=" to "!=")

// What changes a counter, whose 0 is a real count rather than none.
private val COUNTING = setOf(KtTokens.PLUSPLUS, KtTokens.MINUSMINUS, KtTokens.PLUSEQ, KtTokens.MINUSEQ)

/**
 * Reports missing data turned into a placeholder: an elvis to `""`, `0` or `-1`, or a `String?.orEmpty()`, also as the
 * fallback of an elvis, whose result is stored in a property, passed to a constructor or to a call that keeps it, or
 * returned; and `""` or `-1` as the default of a property or a parameter. Text built for display is not reported: a
 * string template, `+`, a call that formats, appends, prints or logs, or a Composable function or lambda. Nor are the
 * parameters of a Composable or of an annotation, which can't be nullable.
 *
 * Also reports an `Int` or `Long` property or parameter that defaults to `0` and that its file compares as if `0` meant
 * none, by one of [noneChecks], such as `count > 0`. A property its file counts with `++`, `--`, `+=` or `-=` holds a
 * real count and is left alone, as are a `const val` and a default of `-1`, which the rule reports anyway.
 *
 * Unity Kotlin guide, "Don't model missing data with placeholder values": empty strings, 0 and -1 are real values; model
 * a genuinely optional field as nullable or as an explicit state
 * (https://unity-technologies.github.io/kotlin-guide/#safe-variable-declarations). A missing value is a
 * nullable type, not a sentinel.
 */
class PlaceholderFallback(config: Config) :
    Rule(config, "Missing data should stay nullable, not become a placeholder value."),
    RequiresAnalysisApi {
    @Configuration("Comparisons with a literal that treat a number as none, each an operator and the literal, such as '> 0'")
    private val noneChecks: List<NoneCheck> by config(listOf("> 0", "<= 0", "== -1", "< 0")) { checks -> checks.map(::noneCheckOf) }

    override fun visitBinaryExpression(expression: KtBinaryExpression) {
        super.visitBinaryExpression(expression)
        val fallback = expression.right?.literalText()
        val elvisToPlaceholder = expression.operationToken == KtTokens.ELVIS && fallback in FALLBACK_PLACEHOLDERS
        if (elvisToPlaceholder && expression.flowsIntoData()) {
            report(expression, "This turns missing data into $fallback, which callers can't tell from a real value.")
        }
    }

    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        val call = expression.selectorExpression as? KtCallExpression ?: return
        val isOrEmpty = call.calleeExpression?.text == "orEmpty" && call.valueArguments.isEmpty()
        val orEmptyOfString = isOrEmpty && expression.receiverExpression.isString()
        if (orEmptyOfString && expression.elvisResult().flowsIntoData()) {
            report(expression, "This turns a missing string into \"\", which callers can't tell from a real one.")
        }
    }

    override fun visitParameter(parameter: KtParameter) {
        super.visitParameter(parameter)
        val default = parameter.defaultValue?.literalText() ?: return
        val owner = parameter.ownerFunction ?: return
        val composable = (owner as? KtNamedFunction)?.isComposable() == true
        val annotation = (owner as? KtPrimaryConstructor)?.getContainingClassOrObject()?.let { holder -> holder is KtClass && holder.isAnnotation() } == true
        val isDataParameter = owner !is KtFunctionLiteral && !composable && !annotation
        when {
            !isDataParameter -> Unit
            default in DEFAULT_PLACEHOLDERS -> report(parameter, "$default as a default stands in for missing data.")
            default in ZERO_DEFAULTS -> reportIfComparedAsNone(parameter, default)
        }
    }

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        val initial = property.initializer?.literalText() ?: return
        when {
            property.isLocal -> Unit
            initial in DEFAULT_PLACEHOLDERS -> report(property, "$initial as a starting value stands in for missing data.")
            initial in ZERO_DEFAULTS && !property.hasModifier(KtTokens.CONST_KEYWORD) -> reportIfComparedAsNone(property, initial)
        }
    }

    // Reports a non-null Int or Long that defaults to 0 when its file compares it by one of the none checks.
    @OptIn(KaExperimentalApi::class)
    private fun reportIfComparedAsNone(declaration: KtCallableDeclaration, default: String) {
        val file = declaration.containingKtFile
        val uses = analyze(declaration) {
            val type = declaration.returnType
            if (type.isMarkedNullable || type.symbol?.classId !in NUMBERS) return@analyze emptyList()
            file.collectDescendantsOfType<KtNameReferenceExpression> { reference ->
                reference.getReferencedName() == declaration.name && reference.resolveSymbol()?.psi == declaration
            }.map { reference -> reference.operand() }
        }
        if (uses.any { use -> use.isCounted() }) return
        val check = uses.firstNotNullOfOrNull { use -> use.noneCheck() } ?: return
        report(
            Finding(
                entity = Entity.atName(declaration),
                message = "'${declaration.name}' defaults to $default, and this file compares it as $check as if $default meant none. " +
                    "Make it nullable, so that none is null.",
            ),
        )
    }

    // The none check that this use is compared by, written with the use on the left, as in `count > 0`.
    private fun KtExpression.noneCheck(): String? {
        val comparison = parent as? KtBinaryExpression ?: return null
        val operator = comparison.operationReference.text
        val (other, asWritten) = if (comparison.left == this) comparison.right to operator else comparison.left to SWAPPED[operator]
        val literal = other?.literalText()?.removeSuffix("L")
        return noneChecks.firstOrNull { check -> check.operator == asWritten && check.literal == literal }?.let { check -> "$text $check" }
    }

    // A string's orEmpty() gives the value of an elvis it is the fallback of, as in `name ?: other.orEmpty()`.
    private fun KtExpression.elvisResult(): KtExpression {
        var value = this
        while (true) {
            val elvis = (value.parent as? KtBinaryExpression)?.takeIf { binary -> binary.operationToken == KtTokens.ELVIS }
            if (elvis == null || elvis.right != value) return value
            value = elvis
        }
    }

    // A Java String comes as a platform type, String!, whose lower bound is String.
    private fun KtExpression.isString(): Boolean = analyze(this) { expressionType?.lowerBoundIfFlexible()?.symbol?.classId == STRING }

    private fun report(element: KtExpression, message: String) {
        report(
            Finding(
                entity = Entity.from(element),
                message = "$message Keep it nullable, or model the missing case explicitly.",
            ),
        )
    }
}

/** A comparison with a literal that treats a number as none, such as `> 0`. */
private data class NoneCheck(val operator: String, val literal: String) {
    override fun toString(): String = "$operator $literal"
}

private fun noneCheckOf(written: String): NoneCheck {
    val parts = written.trim().split(Regex("\\s+"))
    require(parts.size == 2 && parts[0] in SWAPPED) { "Each none check of PlaceholderFallback is an operator and a literal, such as '> 0': '$written' is not." }
    return NoneCheck(operator = parts[0], literal = parts[1].removeSuffix("L"))
}

// A use of a property or parameter, with the object it is read from: `count` or `state.count`.
private fun KtNameReferenceExpression.operand(): KtExpression = (parent as? KtQualifiedExpression)?.takeIf { qualified -> qualified.selectorExpression == this } ?: this

// Counted with ++, --, += or -=.
private fun KtExpression.isCounted(): Boolean = when (val parent = parent) {
    is KtUnaryExpression -> parent.operationToken in COUNTING
    is KtBinaryExpression -> parent.operationToken in COUNTING && parent.left == this
    else -> false
}
