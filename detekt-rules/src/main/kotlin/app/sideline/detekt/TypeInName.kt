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
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Reports a property, parameter or destructured value whose name repeats the kind of its declared or inferred type,
 * such as `schoolList: List<School>` or `nameString: String`: one of the name's words is the last word of the type's
 * class name, for the classes in [typeNames]. A type outside that list, such as the project's own, is what the value
 * is, so `school: School` and `homeScore: Score` pass. Overrides, and the parameters of an override, keep the names
 * they override.
 *
 * No types in names; the declared type already says it.
 */
class TypeInName(config: Config) :
    Rule(config, "A name should say what a value holds, not repeat what its type says."),
    RequiresAnalysisApi {
    @Configuration("Simple names of the classes whose kind, the last word of the class name, a name should not repeat")
    private val typeNames: List<String> by config(
        listOf(
            "String", "CharSequence", "Char", "Boolean", "Byte", "Short", "Int", "Long", "Float", "Double", "Number",
            "Array", "BooleanArray", "ByteArray", "CharArray", "ShortArray", "IntArray", "LongArray", "FloatArray", "DoubleArray",
            "Iterable", "MutableIterable", "Collection", "MutableCollection", "List", "MutableList", "ArrayList",
            "Set", "MutableSet", "HashSet", "LinkedHashSet", "Map", "MutableMap", "HashMap", "LinkedHashMap",
            "Sequence", "Flow", "StateFlow", "MutableStateFlow", "SharedFlow", "MutableSharedFlow",
        ),
    )

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        if (!property.hasModifier(KtTokens.OVERRIDE_KEYWORD)) reportIfRepeatingType(property)
    }

    override fun visitParameter(parameter: KtParameter) {
        super.visitParameter(parameter)
        val overrides = parameter.hasModifier(KtTokens.OVERRIDE_KEYWORD) || parameter.ownerFunction?.hasModifier(KtTokens.OVERRIDE_KEYWORD) == true
        if (!overrides && !parameter.isFunctionTypeParameter) reportIfRepeatingType(parameter)
    }

    override fun visitDestructuringDeclarationEntry(multiDeclarationEntry: KtDestructuringDeclarationEntry) {
        super.visitDestructuringDeclarationEntry(multiDeclarationEntry)
        reportIfRepeatingType(multiDeclarationEntry)
    }

    private fun reportIfRepeatingType(declaration: KtCallableDeclaration) {
        val name = declaration.name ?: return
        val typeName = analyze(declaration) { declaration.returnType.symbol?.classId?.shortClassName?.asString() }
        val kind = typeName?.takeIf { simpleName -> simpleName in typeNames }?.words()?.lastOrNull()
        if (kind != null && name.words().any { word -> word.equals(kind, ignoreCase = true) }) {
            report(
                Finding(
                    entity = Entity.atName(declaration),
                    message = "'$name' repeats '$kind' from its type, $typeName. Name it for what it holds; the type says the rest.",
                ),
            )
        }
    }
}
