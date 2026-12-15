package app.sideline.detekt

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.renderer.types.impl.KaTypeRendererForSource
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.isPrivate
import org.jetbrains.kotlin.types.Variance

internal fun KtProperty.isComputedGetter(): Boolean = !isVar && !hasInitializer() && !hasDelegate() && getter?.hasBody() == true

/** The receiver as its resolved type, so that `kotlin.String` and `String` count as one receiver. */
@OptIn(KaExperimentalApi::class)
internal fun KtNamedFunction.receiverKey(): String? = receiverTypeReference?.let { reference ->
    analyze(reference) { reference.type.render(KaTypeRendererForSource.WITH_QUALIFIED_NAMES, Variance.INVARIANT) }
}

/** What [reference] names. resolveSymbol gives nothing for a name in a type, such as a parameter's, so that resolves through the type. */
@OptIn(KaExperimentalApi::class)
internal fun KaSession.symbolOf(reference: KtNameReferenceExpression): KaSymbol? = reference.resolveSymbol()
    ?: (reference.parent as? KtUserType)?.let { type -> PsiTreeUtil.getParentOfType(type, KtTypeReference::class.java) }?.type?.symbol

/**
 * Each non-private property in [properties] that follows a private one it could go before, paired with the first such
 * private property since the previous non-private one. A private property stays before a later non-private one whose
 * initializer or delegate reads it: directly, through earlier properties, or through the functions and getters among
 * [declarations] that it calls, since after it the private property would not yet be set.
 */
internal fun outOfOrderPropertyPairs(properties: List<KtProperty>, declarations: List<KtDeclaration>): List<Pair<KtProperty, KtProperty>> {
    val reads = Reads(helpers = declarations.filter { declaration -> declaration is KtNamedFunction || (declaration as? KtProperty)?.getter?.hasBody() == true })
    val directEarlier = properties.mapIndexed { index, property ->
        val read = listOfNotNull(property.initializer, property.delegateExpression).flatMapTo(HashSet()) { expression -> reads.of(expression) }
        (0 until index).filter { earlier -> properties[earlier] in read }
    }
    val reachable = Array(properties.size) { HashSet<Int>() }
    for (index in properties.indices) {
        reachable[index].add(index)
        for (dependency in directEarlier[index]) {
            reachable[index].addAll(reachable[dependency])
        }
    }
    val violations = mutableListOf<Pair<KtProperty, KtProperty>>()
    var previousNonPrivate = -1
    for (index in properties.indices) {
        if (properties[index].isPrivate()) continue
        val misplaced = ((previousNonPrivate + 1) until index).firstOrNull { candidate ->
            (index until properties.size).none { later ->
                !properties[later].isPrivate() && candidate in reachable[later]
            }
        }
        if (misplaced != null) {
            violations += properties[index] to properties[misplaced]
        }
        previousNonPrivate = index
    }
    return violations
}

// What code reads as it runs: the declarations it names, and what the helpers among those read in turn.
private class Reads(helpers: List<KtDeclaration>) {
    private val helpers: Set<PsiElement> = helpers.toSet()
    private val named = HashMap<KtElement, Set<PsiElement>>()

    fun of(code: KtElement): Set<PsiElement> {
        val read = HashSet<PsiElement>()
        val pending = ArrayDeque(namedIn(code))
        while (pending.isNotEmpty()) {
            val declaration = pending.removeFirst()
            if (read.add(declaration) && declaration in helpers) pending += namedIn(declaration as KtElement)
        }
        return read
    }

    @OptIn(KaExperimentalApi::class)
    private fun namedIn(code: KtElement): Set<PsiElement> = named.getOrPut(code) {
        analyze(code) {
            code.collectDescendantsOfType<KtNameReferenceExpression>().mapNotNullTo(HashSet()) { reference -> reference.resolveSymbol()?.psi }
        }
    }
}
