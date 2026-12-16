package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtModifierList
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtPropertyAccessor

/**
 * Reports the `protected` modifier on a member: a function, property, constructor, nested class or accessor. An
 * `override` keeps the visibility of what it overrides and is left alone.
 *
 * Where inheritance is used, the parent offers an explicit `protected` API to override, and everything
 * else is `private` or final; each protected member is that API or should not be protected.
 */
class ProtectedMember(config: Config) : Rule(config, "A protected member should be part of an API meant for subclasses, or private.") {
    override fun visitModifierList(list: KtModifierList) {
        super.visitModifierList(list)
        val protected = list.getModifier(KtTokens.PROTECTED_KEYWORD)?.takeUnless { list.hasModifier(KtTokens.OVERRIDE_KEYWORD) } ?: return
        val owner = list.parent
        val name = (owner as? KtPropertyAccessor)?.property?.name ?: (owner as? KtNamedDeclaration)?.name ?: return
        report(
            Finding(
                entity = Entity.from(protected),
                message = "'$name' is protected. Keep it private unless it belongs to the API that subclasses are meant to override.",
            ),
        )
    }
}
