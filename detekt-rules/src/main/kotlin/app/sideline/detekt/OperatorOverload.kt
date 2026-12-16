package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtNamedFunction

private val RESERVED = setOf(
    "plus", "minus", "times", "div", "rem", "mod", "rangeTo", "rangeUntil",
    "unaryPlus", "unaryMinus", "not", "inc", "dec",
    "plusAssign", "minusAssign", "timesAssign", "divAssign", "remAssign", "modAssign",
)

/**
 * Reports an arithmetic or logic `operator fun` (`plus`, `minus`, `not`, `inc`, the `*Assign` forms and the like)
 * outside the packages listed in [allowedPackages]. Overrides and conventions such as `get`, `invoke`, `contains`,
 * `compareTo` and `componentN` are left alone.
 *
 * Unity Kotlin guide, "Do not abuse operator overloading": `+` already means something in regular code, so use
 * operator overloading only inside your own DSL (https://unity-technologies.github.io/kotlin-guide/#operator-overloading).
 */
class OperatorOverload(config: Config) : Rule(config, "Arithmetic and logic operators belong to a DSL, not regular code.") {
    @Configuration("Packages (and their subpackages) of a DSL, where these operators are allowed: full names, no wildcards")
    private val allowedPackages: List<String> by config(emptyList())

    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        val isOverload = function.hasModifier(KtTokens.OPERATOR_KEYWORD) && !function.hasModifier(KtTokens.OVERRIDE_KEYWORD)
        if (!isOverload || function.name !in RESERVED) return
        val packageName = function.containingKtFile.packageFqName.asString()
        if (allowedPackages.none { allowed -> packageName == allowed || packageName.startsWith("$allowed.") }) {
            report(
                Finding(
                    entity = Entity.atName(function),
                    message = "operator fun ${function.name} gives an operator another meaning outside a DSL. Name the function instead.",
                ),
            )
        }
    }
}
