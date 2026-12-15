package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression

private val FALLBACK_PLACEHOLDERS = setOf("\"\"", "0", "0L", "0f", "0F", "0.0", "-1", "-1L")
private val DEFAULT_PLACEHOLDERS = setOf("\"\"", "-1", "-1L")
private val STRING = ClassId.topLevel(FqName("kotlin.String"))

/**
 * Reports missing data turned into a placeholder: an elvis to `""`, `0` or `-1` (or `String?.orEmpty()`) whose result
 * is stored in a property, passed to a constructor or to a call that keeps it, or returned; and `""` or `-1` as the
 * default of a property or a parameter. Text built for display is not reported: a string template, `+`, a call that
 * formats, appends, prints or logs, or a Composable function or lambda. Nor are the parameters of a Composable or of
 * an annotation, which can't be nullable.
 *
 * Unity Kotlin guide, "Don't model missing data with placeholder values": empty strings, 0 and -1 are real values; model
 * a genuinely optional field as nullable or as an explicit state
 * (https://unity-technologies.github.io/kotlin-guide/#safe-variable-declarations).
 */
class PlaceholderFallback(config: Config) :
    Rule(config, "Missing data should stay nullable, not become a placeholder value."),
    RequiresAnalysisApi {
    override fun visitBinaryExpression(expression: KtBinaryExpression) {
        super.visitBinaryExpression(expression)
        val fallback = expression.right?.literalText()
        if (expression.operationToken == KtTokens.ELVIS && fallback in FALLBACK_PLACEHOLDERS && expression.flowsIntoData()) {
            report(expression, "This turns missing data into $fallback, which callers can't tell from a real value.")
        }
    }

    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        val call = expression.selectorExpression as? KtCallExpression ?: return
        val isOrEmpty = call.calleeExpression?.text == "orEmpty" && call.valueArguments.isEmpty()
        if (isOrEmpty && expression.receiverExpression.isString() && expression.flowsIntoData()) {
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
        if (isDataParameter && default in DEFAULT_PLACEHOLDERS) report(parameter, "$default as a default stands in for missing data.")
    }

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        val initial = property.initializer?.literalText() ?: return
        if (!property.isLocal && initial in DEFAULT_PLACEHOLDERS) {
            report(property, "$initial as a starting value stands in for missing data.")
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
