package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.ValuesWithReason
import dev.detekt.api.config
import dev.detekt.api.valuesWithReason
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtParameter

/**
 * Reports a declaration whose name has one of [abbreviations] as one of its camelCase or SCREAMING_CASE words, such as
 * `cacheDir` or `PREFS_NAME`: a class, object, function, property, parameter, type alias, enum entry or destructured
 * value. A word only matches whole, so `Direction` is not `dir`. Overrides, the parameters of an override, and names in
 * backticks written as a sentence, such as a test's, are left alone.
 *
 * No abbreviations; write the whole word.
 */
class AbbreviatedName(config: Config) : Rule(config, "A name should spell its words out, not abbreviate them.") {
    @Configuration("Abbreviations, each with the whole word it stands for as its reason, matched against the words of a name ignoring case")
    private val abbreviations: ValuesWithReason by config(
        valuesWithReason(
            "prefs" to "preferences",
            "dir" to "directory",
            "pkg" to "package",
            "bg" to "background",
            "params" to "parameters",
        ),
    )

    override fun visitNamedDeclaration(declaration: KtNamedDeclaration) {
        super.visitNamedDeclaration(declaration)
        // A constructor goes by its class's name, which is checked with the class.
        val name = declaration.takeUnless { named -> named is KtConstructor<*> || named.keepsInheritedName() }?.name?.takeUnless { name -> ' ' in name } ?: return
        val (word, abbreviation) = name.words().firstNotNullOfOrNull { word ->
            abbreviations.firstOrNull { abbreviation -> abbreviation.value.equals(word, ignoreCase = true) }?.let { abbreviation -> word to abbreviation }
        } ?: return
        val shortened = abbreviation.reason?.let { whole -> "shortens '$whole' to '$word'" } ?: "has the abbreviation '$word'"
        report(Finding(entity = Entity.atName(declaration), message = "'$name' $shortened. Write the whole word."))
    }

    private fun KtNamedDeclaration.keepsInheritedName(): Boolean = hasModifier(KtTokens.OVERRIDE_KEYWORD) || (this as? KtParameter)?.ownerFunction?.hasModifier(KtTokens.OVERRIDE_KEYWORD) == true
}
