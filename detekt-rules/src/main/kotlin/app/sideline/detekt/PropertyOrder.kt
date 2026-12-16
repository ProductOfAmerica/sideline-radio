package app.sideline.detekt

import com.intellij.psi.PsiElement
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.isPrivate

/**
 * Each non-private property in [properties] that follows a private one it could go before, paired with the first such
 * private property since the previous non-private one. A private property stays before a later non-private one whose
 * initializer or delegate reads it: directly, through earlier properties, or through the functions and getters among
 * [declarations] that it calls, since after it the private property would not yet be set.
 */
internal fun outOfOrderPropertyPairs(properties: List<KtProperty>, declarations: List<KtDeclaration>): List<Pair<KtProperty, KtProperty>> {
    val reachable = reachableEarlier(properties, declarations)
    val violations = mutableListOf<Pair<KtProperty, KtProperty>>()
    var firstUnchecked = 0
    for ((index, property) in properties.withIndex()) {
        if (property.isPrivate()) continue
        val misplaced = firstMisplaced(properties, reachable, gap = firstUnchecked until index)
        if (misplaced != null) violations += property to misplaced
        firstUnchecked = index + 1
    }
    return violations
}

// For each property, itself and the earlier properties it reads while it is set up: directly, through other earlier
// properties, or through the functions and getters among [declarations] that it calls.
private fun reachableEarlier(properties: List<KtProperty>, declarations: List<KtDeclaration>): List<Set<Int>> {
    val reads = Reads(helpers = declarations.filter { declaration -> declaration is KtNamedFunction || (declaration as? KtProperty)?.getter?.hasBody() == true })
    val reachable = ArrayList<Set<Int>>(properties.size)
    for ((index, property) in properties.withIndex()) {
        val read = listOfNotNull(property.initializer, property.delegateExpression).flatMapTo(HashSet()) { expression -> reads.of(expression) }
        reachable += (0 until index).filter { earlier -> properties[earlier] in read }.flatMapTo(hashSetOf(index)) { dependency -> reachable[dependency] }
    }
    return reachable
}

// The first private property in [gap] that no non-private property after the gap reads, so that it could follow them.
private fun firstMisplaced(properties: List<KtProperty>, reachable: List<Set<Int>>, gap: IntRange): KtProperty? {
    val laterNonPrivate = (gap.last + 1 until properties.size).filterNot { later -> properties[later].isPrivate() }
    return gap.firstOrNull { candidate -> laterNonPrivate.none { later -> candidate in reachable[later] } }?.let(properties::get)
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
