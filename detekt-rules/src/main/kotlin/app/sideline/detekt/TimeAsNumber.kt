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
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPrimaryConstructor
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject

private val NUMBERS = setOf(StandardClassIds.Int, StandardClassIds.Long)

/**
 * Reports a property, or a parameter of a function or constructor, whose type is `Int` or `Long`, nullable or not, and
 * whose name ends in a unit of time from [units], such as `delayMs: Long`: the unit lives in the name rather than the
 * type. Left alone are local variables and the parameters of lambdas, which stay in one place; a `const val`, which
 * can't hold a Duration; overrides and the parameters of an override; the properties of a `@Serializable` class,
 * stored fields such as a saved length in milliseconds, unless [ignoreSerializable] is off; and [allowedNames].
 *
 * Units live in the type; take `delay: Duration` and call it with `5.seconds`.
 */
class TimeAsNumber(config: Config) :
    Rule(config, "A time should carry its unit in its type, as a Duration, not in the name of a number."),
    RequiresAnalysisApi {
    @Configuration("Last words of a name that make it a unit of time, matched ignoring case")
    private val units: List<String> by config(listOf("Ms", "Millis", "Seconds", "Secs", "Minutes", "Hours", "Days", "Nanos"))

    @Configuration("Whether to leave alone the properties of a class marked @Serializable, which are stored as they are")
    private val ignoreSerializable: Boolean by config(true)

    @Configuration("Names that may hold a time as a number")
    private val allowedNames: List<String> by config(emptyList())

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        val exempt = property.isLocal || property.hasModifier(KtTokens.CONST_KEYWORD) || property.containingClassOrObject.isIgnoredSerializable()
        if (!exempt) reportIfTimeAsNumber(property)
    }

    override fun visitParameter(parameter: KtParameter) {
        super.visitParameter(parameter)
        val owner = parameter.ownerFunction ?: return
        val serializableProperty = owner is KtPrimaryConstructor && parameter.hasValOrVar() && owner.getContainingClassOrObject().isIgnoredSerializable()
        val inherited = owner is KtFunctionLiteral || owner.hasModifier(KtTokens.OVERRIDE_KEYWORD)
        if (!inherited && !serializableProperty) reportIfTimeAsNumber(parameter)
    }

    private fun reportIfTimeAsNumber(declaration: KtCallableDeclaration) {
        val name = declaration.name?.takeUnless { name -> name in allowedNames || declaration.hasModifier(KtTokens.OVERRIDE_KEYWORD) } ?: return
        val unit = name.words().lastOrNull()?.takeIf { last -> units.any { unit -> unit.equals(last, ignoreCase = true) } }
        val type = unit?.let { analyze(declaration) { declaration.returnType.symbol?.classId?.takeIf { classId -> classId in NUMBERS } } }
        if (unit != null && type != null) {
            report(
                Finding(
                    entity = Entity.atName(declaration),
                    message = "'$name' holds a time as a raw ${type.shortClassName}, with its unit, $unit, in the name. " +
                        "Carry it as a kotlin.time.Duration, or an Instant for a point in time, so that the type says the unit.",
                ),
            )
        }
    }

    private fun KtClassOrObject?.isIgnoredSerializable(): Boolean = ignoreSerializable && this?.annotationEntries?.any { entry -> entry.shortName?.asString() == "Serializable" } == true
}
