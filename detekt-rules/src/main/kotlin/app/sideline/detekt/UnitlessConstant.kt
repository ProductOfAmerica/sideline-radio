package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.StandardClassIds
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject

private val NUMBERS = setOf(StandardClassIds.Int, StandardClassIds.Long)
private val SCREAMING_CASE = Regex("[A-Z][A-Z0-9_]*")

/**
 * Reports a constant of type `Int` or `Long` whose name has a word from [quantityWords], which make it a size, a count
 * or a time, such as `BUFFER_SIZE` or `TIMEOUT`, but no word from [unitWords] and, unless [pluralsAreUnits] is off, no
 * plural word, which names what a count counts, as in `MAX_ENTRIES`. A constant is a `const val`, or a top-level or
 * object `val` named in SCREAMING_CASE.
 *
 * Where a raw number is unavoidable, the unit goes in the name, as in `delaySeconds` or `sizeBytes`.
 */
class UnitlessConstant(config: Config) :
    Rule(config, "A constant that holds a size, a count or a time should name its unit."),
    RequiresAnalysisApi {
    @Configuration("Words of a constant's name that make it a size, a count or a time, matched ignoring case")
    private val quantityWords: List<String> by config(listOf("BUFFER", "SIZE", "TIMEOUT", "WINDOW", "DELAY", "LIMIT", "KEPT", "MAX"))

    @Configuration("Words of a constant's name that give its unit, matched ignoring case")
    private val unitWords: List<String> by config(
        listOf(
            "MS", "MILLIS", "MICROS", "NANOS", "SECONDS", "SECS", "MINUTES", "HOURS", "DAYS", "WEEKS",
            "BYTES", "BITS", "KB", "MB", "GB", "KIB", "MIB", "GIB", "PX", "DP", "SP", "PERCENT", "CHILDREN",
        ),
    )

    @Configuration("Whether a plural word, such as ENTRIES, gives the unit: the things a count counts")
    private val pluralsAreUnits: Boolean by config(true)

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        val words = property.takeIf { constant -> constant.isConstant() }?.name?.words() ?: return
        val quantity = words.lastOrNull { word -> word.isQuantity() }?.takeIf { words.none { word -> word.isUnit() } } ?: return
        val isNumber = analyze(property) { property.returnType.let { type -> !type.isMarkedNullable && type.symbol?.classId in NUMBERS } }
        if (isNumber) {
            report(
                Finding(
                    entity = Entity.atName(property),
                    message = "'${property.name}' is a size, a count or a time, by its word $quantity, with no unit in its name. " +
                        "Name the unit, as in BUFFER_BYTES or MAX_ENTRIES.",
                ),
            )
        }
    }

    private fun KtProperty.isConstant(): Boolean {
        val owner = containingClassOrObject
        val named = !isVar && !isLocal && !hasDelegate() && getter == null && name?.let(SCREAMING_CASE::matches) == true && (owner == null || owner is KtObjectDeclaration)
        return hasModifier(KtTokens.CONST_KEYWORD) || named
    }

    private fun String.isQuantity(): Boolean = quantityWords.any { quantity -> quantity.equals(this, ignoreCase = true) }

    private fun String.isUnit(): Boolean {
        val plural = pluralsAreUnits && length >= 3 && endsWith('S', ignoreCase = true) && !endsWith("SS", ignoreCase = true)
        return unitWords.any { unit -> unit.equals(this, ignoreCase = true) } || (plural && !isQuantity())
    }
}
