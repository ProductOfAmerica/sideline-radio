package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.types.KaTypeParameterType
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.isPrivate

private val NON_NULL_CHECKS = setOf("checkNotNull", "requireNotNull")
private val PRIMITIVES = listOf("Int", "Long", "Short", "Byte", "Char", "Float", "Double", "Boolean")
    .map { name -> ClassId.topLevel(FqName("kotlin.$name")) }
    .toSet()

/**
 * Reports a nullable `var` (a local, or a private property) that starts as `null`, is never set back to `null`, and
 * whose every read insists it is not null (`!!`, `checkNotNull`, `requireNotNull`): it is a value assigned later, which
 * `lateinit` says without the null checks. Types `lateinit` can't take (primitives, value classes, type parameters)
 * are left alone.
 *
 * Unity Kotlin guide, "Safe variable declarations": a variable declared before it gets its value should be
 * `lateinit` rather than nullable (https://unity-technologies.github.io/kotlin-guide/#safe-variable-declarations).
 */
class LateinitCandidate(config: Config) :
    Rule(config, "A nullable var that is always set before it is read should be lateinit."),
    RequiresAnalysisApi {
    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        val startsNull = property.typeReference?.text?.endsWith("?") == true && property.initializer?.literalText() == "null"
        val readOnlyHere = property.isLocal || property.isPrivate()
        val nullableVar = property.isVar && !property.hasModifier(KtTokens.LATEINIT_KEYWORD) && startsNull
        // lateinit takes no getter or setter with a body.
        val plainAccessors = property.accessors.none { accessor -> accessor.hasBody() }
        val fitsLateinit = readOnlyHere && plainAccessors
        if (!nullableVar || !fitsLateinit) return
        val uses = property.referencesIn(if (property.isLocal) property.parent else property.containingKtFile)
        val readsAssertNonNull = uses.any { use -> use.assertsNonNull() } && uses.none { use -> !use.assertsNonNull() && !use.assignsNonNull() }
        if (readsAssertNonNull && property.allowsLateinit()) {
            report(
                Finding(
                    entity = Entity.atName(property),
                    message = "'${property.name}' is always set before it is read. Declare it lateinit instead of nullable.",
                ),
            )
        }
    }

    private fun KtNameReferenceExpression.assertsNonNull(): Boolean {
        val use = useSite()
        val asserted = (use.parent as? KtPostfixExpression)?.operationToken == KtTokens.EXCLEXCL
        val checkedCall = (use.parent as? KtValueArgument)?.getStrictParentOfType<KtCallExpression>()?.calleeExpression?.text
        return asserted || checkedCall in NON_NULL_CHECKS
    }

    // A value that can be null, a literal null among them, can't go into a lateinit var.
    private fun KtNameReferenceExpression.assignsNonNull(): Boolean {
        val use = useSite()
        val assignment = (use.parent as? KtBinaryExpression)?.takeIf { binary -> binary.operationToken == KtTokens.EQ && binary.left == use }
        val value = assignment?.right ?: return false
        return analyze(value) { value.expressionType?.isMarkedNullable == false }
    }

    /** The expression the property is used as: `this.name` when written so, else the name itself. */
    private fun KtNameReferenceExpression.useSite(): KtExpression {
        val qualified = parent as? KtDotQualifiedExpression ?: return this
        return if (qualified.selectorExpression == this && qualified.receiverExpression is KtThisExpression) qualified else this
    }

    private fun KtProperty.allowsLateinit(): Boolean = analyze(this) {
        val type = returnType
        val symbol = type.symbol
        type !is KaTypeParameterType && symbol?.classId !in PRIMITIVES && (symbol as? KaNamedClassSymbol)?.isInline != true
    }
}
