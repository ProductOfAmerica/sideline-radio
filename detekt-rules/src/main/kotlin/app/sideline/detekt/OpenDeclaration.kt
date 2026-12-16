package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtModifierList
import org.jetbrains.kotlin.psi.KtNamedDeclaration

/**
 * Reports the `open` modifier on a class or a member. An `override`, open unless marked `final`, is not an open
 * declaration of its own and is left alone; so are abstract classes and interfaces, which are meant to be extended.
 *
 * Classes stay final, Kotlin's default; `open` appears only on a class designed for extension.
 */
class OpenDeclaration(config: Config) : Rule(config, "Classes and members should stay final unless they are designed for extension.") {
    override fun visitModifierList(list: KtModifierList) {
        super.visitModifierList(list)
        val open = list.getModifier(KtTokens.OPEN_KEYWORD)?.takeUnless { list.hasModifier(KtTokens.OVERRIDE_KEYWORD) } ?: return
        val declaration = list.parent as? KtNamedDeclaration ?: return
        report(
            Finding(
                entity = Entity.from(open),
                message = "'${declaration.name}' is open. Keep it final unless it is designed for extension; to reuse it, pass it in rather than extend it.",
            ),
        )
    }
}
