package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtModifierList
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor

/**
 * Reports a `protected var`, whether a property or a constructor's parameter, and a `protected set` on a property: state
 * that subclasses can change directly. The stricter case of ProtectedMember: a protected API can be right for a parent,
 * protected state never is. An `override` is left alone.
 *
 * No `protected var`; subclasses get functions, not direct access to the parent's state.
 */
class ProtectedVar(config: Config) : Rule(config, "Subclasses should get functions, not the parent's state to change.") {
    override fun visitModifierList(list: KtModifierList) {
        super.visitModifierList(list)
        val protected = list.getModifier(KtTokens.PROTECTED_KEYWORD) ?: return
        val name = when (val owner = list.parent) {
            is KtProperty -> owner.name.takeIf { owner.isVar && !owner.hasModifier(KtTokens.OVERRIDE_KEYWORD) }
            is KtParameter -> owner.name.takeIf { owner.isMutable && !owner.hasModifier(KtTokens.OVERRIDE_KEYWORD) }
            is KtPropertyAccessor -> owner.property.name.takeIf { owner.isSetter && !owner.property.hasModifier(KtTokens.OVERRIDE_KEYWORD) }
            else -> null
        }
        if (name != null) {
            report(
                Finding(
                    entity = Entity.from(protected),
                    message = "'$name' lets subclasses change the parent's state. Stricter than ProtectedMember: even where a parent " +
                        "offers a protected API, give subclasses functions, never a protected var or setter.",
                ),
            )
        }
    }
}
