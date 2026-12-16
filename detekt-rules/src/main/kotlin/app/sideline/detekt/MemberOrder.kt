package app.sideline.detekt

import com.intellij.psi.util.PsiTreeUtil
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.KtTypeAlias
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.isPrivate
import java.util.EnumMap

/**
 * Complements detekt's `ClassOrdering` inside class and object bodies:
 * 1. Non-private properties precede private properties (unless an initializer depends on an earlier private property).
 * 2. Non-private secondary constructors precede private ones.
 * 3. Methods go `override` -> other non-private -> `private`, keeping mixed-tier overload groups together.
 * 4. Nested types sit after properties, `init` blocks, and constructors; `private` nested types sit after methods;
 *    external nested types on non-sealed classes sit at the end, after `companion object`.
 */
class MemberOrder(config: Config) :
    Rule(config, "Class members should keep overrides and non-private declarations ahead of private helpers."),
    RequiresAnalysisApi {
    override fun visitClassBody(classBody: KtClassBody) {
        super.visitClassBody(classBody)
        val declarations = classBody.declarations.filter { declaration -> declaration !is KtEnumEntry }
        reportPropertyOrder(classBody.properties, declarations)
        reportConstructorOrder(declarations.filterIsInstance<KtSecondaryConstructor>())
        reportMethodOrder(declarations.filterIsInstance<KtNamedFunction>())
        reportNestedTypeOrder(BodyLayout(classBody, declarations), declarations.mapNotNull { declaration -> declaration.asNestedType() })
    }

    private fun reportPropertyOrder(properties: List<KtProperty>, declarations: List<KtDeclaration>) {
        for ((nonPrivate, misplacedPrivate) in outOfOrderPropertyPairs(properties, declarations)) {
            report(
                Finding(
                    entity = Entity.atName(nonPrivate),
                    message = "'${nonPrivate.name}' appears after private '${misplacedPrivate.name}'. " +
                        "Put non-private properties before private ones.",
                    references = listOf(Entity.atName(misplacedPrivate)),
                ),
            )
        }
    }

    private fun reportConstructorOrder(constructors: List<KtSecondaryConstructor>) {
        var gapPrivate: KtSecondaryConstructor? = null
        for (constructor in constructors) {
            if (constructor.isPrivate()) {
                gapPrivate = gapPrivate ?: constructor
                continue
            }
            gapPrivate?.let { misplaced -> report(constructorAfterPrivateFinding(constructor, misplaced)) }
            gapPrivate = null
        }
    }

    // One finding for each function that follows one of a lower tier, and none for a function its overloads reported.
    private fun reportMethodOrder(functions: List<KtNamedFunction>) {
        val reported = reportOverloadOrder(functions)
        val groupTiers = HashMap<String, Tier>()
        val firstByTier = EnumMap<Tier, KtNamedFunction>(Tier::class.java)
        var lastTier = Tier.OVERRIDE
        for (function in functions) {
            // An overload counts in the lowest tier of its group so far, so that a group of mixed tiers stays together.
            val name = function.name
            val tier = minOf(function.tier(), name?.let(groupTiers::get) ?: function.tier())
            if (name != null) groupTiers[name] = tier
            if (tier < lastTier) reportTierDrop(function, tier, firstByTier, reported)
            lastTier = tier
            firstByTier.putIfAbsent(tier, function)
        }
    }

    // A function that follows one of a lower tier, unless its overloads reported it; forgets the tiers it now precedes.
    private fun reportTierDrop(function: KtNamedFunction, tier: Tier, firstByTier: MutableMap<Tier, KtNamedFunction>, reported: Set<KtNamedFunction>) {
        val higher = Tier.entries.filter { other -> other > tier }
        val earlier = higher.firstNotNullOf { other -> firstByTier[other] }
        if (function !in reported) report(tierFinding(function, tier, earlier))
        higher.forEach { other -> firstByTier.remove(other) }
    }

    // Overloads from override to non-private to private. Returns the functions reported.
    private fun reportOverloadOrder(functions: List<KtNamedFunction>): Set<KtNamedFunction> {
        val misplaced = functions.filter { function -> function.name != null }
            .groupBy { function -> function.name }
            .values
            .flatMap { overloads -> overloads.zipWithNext() }
            .filter { (previous, next) -> next.tier() < previous.tier() }
        misplaced.forEach { (previous, next) ->
            report(
                Finding(
                    entity = Entity.atName(next),
                    message = "'${next.name}' (${next.tier().label}) appears after its ${previous.tier().label} overload. " +
                        "Order overloads from override to non-private to private.",
                    references = listOf(Entity.atName(previous)),
                ),
            )
        }
        return misplaced.mapTo(HashSet()) { (_, next) -> next }
    }

    // At most one finding for each nested type: where it sits among the members first, then its place among the
    // nested types after the methods, non-private before private.
    private fun reportNestedTypeOrder(layout: BodyLayout, types: List<KtNamedDeclaration>) {
        var gapPrivate: KtNamedDeclaration? = null
        for (type in types) {
            val afterPrivate = gapPrivate?.takeUnless { type.isPrivate() }?.let { misplaced -> afterPrivateFinding(type = type, misplaced = misplaced) }
            val finding = layout.misplaced(type) ?: afterPrivate
            if (finding != null) report(finding)
            if (layout.isAfterMethods(type)) gapPrivate = gapAfter(type, gapPrivate)
        }
    }
}

// The first private nested type of the run that [type] ends or extends.
private fun gapAfter(type: KtNamedDeclaration, gapPrivate: KtNamedDeclaration?): KtNamedDeclaration? = if (type.isPrivate()) gapPrivate ?: type else null

private fun constructorAfterPrivateFinding(constructor: KtSecondaryConstructor, misplaced: KtSecondaryConstructor): Finding = Finding(
    entity = Entity.from(constructor.getConstructorKeyword()),
    message = "Non-private secondary constructor appears after a private one. Put non-private constructors before private ones.",
    references = listOf(Entity.from(misplaced.getConstructorKeyword())),
)

// Where the state, the methods and the companion object of a class body end, which its nested types are placed by.
private class BodyLayout(classBody: KtClassBody, declarations: List<KtDeclaration>) {
    private val lastState = declarations.lastOrNull { declaration ->
        declaration is KtProperty || declaration is KtAnonymousInitializer || declaration is KtSecondaryConstructor
    }
    private val lastMethod = declarations.filterIsInstance<KtNamedFunction>().lastOrNull()
    private val companion = declarations.filterIsInstance<KtObjectDeclaration>().firstOrNull { declaration -> declaration.isCompanion() }

    // Types used only from outside go after the companion object, but not in a sealed class, whose subtypes they are.
    private val owner = (classBody.parent as? KtClassOrObject)?.takeUnless { owner -> owner is KtClass && owner.isSealed() }

    fun isAfterMethods(type: KtNamedDeclaration): Boolean = lastMethod == null || lastMethod.isBefore(type)

    fun misplaced(type: KtNamedDeclaration): Finding? = when {
        lastState != null && type.isBefore(lastState) -> beforeStateFinding(type, lastState)
        lastMethod != null && type.isPrivateBefore(lastMethod) -> privateBeforeMethodFinding(type, lastMethod)
        else -> externalBeforeCompanion(type)
    }

    // A non-private nested type ahead of the companion object, when nothing inside the class uses it.
    private fun externalBeforeCompanion(type: KtNamedDeclaration): Finding? {
        if (companion == null || owner == null) return null
        if (type.isPrivate()) return null
        val usedOnlyOutside = type.isBefore(companion) && !type.isReferencedInside(owner)
        return if (usedOnlyOutside) externalBeforeCompanionFinding(type, owner, companion) else null
    }

    private fun KtNamedDeclaration.isPrivateBefore(method: KtNamedFunction): Boolean = isPrivate() && isBefore(method)
}

// Where a method goes among the methods, first to last.
private enum class Tier(val label: String) {
    OVERRIDE("override"),
    NON_PRIVATE("non-private"),
    PRIVATE("private"),
}

private fun KtNamedFunction.tier(): Tier = when {
    hasModifier(KtTokens.OVERRIDE_KEYWORD) -> Tier.OVERRIDE
    !isPrivate() -> Tier.NON_PRIVATE
    else -> Tier.PRIVATE
}

private fun KtDeclaration.asNestedType(): KtNamedDeclaration? = when {
    this is KtObjectDeclaration && isCompanion() -> null
    this is KtClassOrObject -> this
    this is KtTypeAlias -> this
    else -> null
}

private fun KtDeclaration.isBefore(other: KtDeclaration): Boolean = textRange.startOffset < other.textRange.startOffset

@OptIn(KaExperimentalApi::class)
private fun KtNamedDeclaration.isReferencedInside(owner: KtClassOrObject): Boolean = analyze(this) {
    val target = symbol
    owner.collectDescendantsOfType<KtNameReferenceExpression> { reference ->
        !PsiTreeUtil.isAncestor(this@isReferencedInside, reference, false) && reference.getReferencedName() == name
    }.any { reference ->
        val resolved = symbolOf(reference)
        resolved == target || resolved?.psi?.let { psi -> PsiTreeUtil.isAncestor(this@isReferencedInside, psi, false) } == true
    }
}

private fun tierFinding(function: KtNamedFunction, tier: Tier, earlier: KtNamedFunction): Finding {
    val message = if (tier == Tier.OVERRIDE) {
        "Override '${function.name}' appears after ${earlier.tier().label} '${earlier.name}'. " +
            "Put override methods at the top of the methods section."
    } else {
        "'${function.name}' appears after private '${earlier.name}'. Put non-private methods before private helpers."
    }
    return Finding(entity = Entity.atName(function), message = message, references = listOf(Entity.atName(earlier)))
}

private fun beforeStateFinding(type: KtNamedDeclaration, later: KtDeclaration): Finding {
    val what = when (later) {
        is KtProperty -> "property '${later.name}'"
        is KtAnonymousInitializer -> "an init block"
        else -> "a secondary constructor"
    }
    return Finding(
        entity = Entity.atName(type),
        message = "Nested type '${type.name}' appears before $what. Declare properties, init blocks, and constructors before nested types.",
        references = listOf(Entity.from(later)),
    )
}

private fun privateBeforeMethodFinding(type: KtNamedDeclaration, later: KtNamedFunction): Finding = Finding(
    entity = Entity.atName(type),
    message = "Private nested type '${type.name}' appears before method '${later.name}'. Put private nested types after methods.",
    references = listOf(Entity.atName(later)),
)

private fun externalBeforeCompanionFinding(type: KtNamedDeclaration, owner: KtClassOrObject, companion: KtObjectDeclaration): Finding = Finding(
    entity = Entity.atName(type),
    message = "Nested type '${type.name}' is not used inside '${owner.name}'. " +
        "Put external nested types at the end of the class, after the companion object.",
    references = listOf(Entity.from(companion.modifierList?.getModifier(KtTokens.COMPANION_KEYWORD) ?: companion)),
)

private fun afterPrivateFinding(type: KtNamedDeclaration, misplaced: KtNamedDeclaration): Finding = Finding(
    entity = Entity.atName(type),
    message = "Nested type '${type.name}' appears after private '${misplaced.name}'. Put non-private nested types before private ones.",
    references = listOf(Entity.atName(misplaced)),
)
