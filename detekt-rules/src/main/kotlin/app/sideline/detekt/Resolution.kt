package app.sideline.detekt

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.renderer.types.impl.KaTypeRendererForSource
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.types.Variance

/** The references in [scope] to this property, by what they resolve to: a parameter or local of the same name is not one. */
@OptIn(KaExperimentalApi::class)
internal fun KtProperty.referencesIn(scope: PsiElement): List<KtNameReferenceExpression> = analyze(this) {
    val target = symbol
    scope.collectDescendantsOfType<KtNameReferenceExpression> { reference ->
        reference.getReferencedName() == name && reference.resolveSymbol() == target
    }
}

/** The receiver as its resolved type, so that `kotlin.String` and `String` count as one receiver. */
@OptIn(KaExperimentalApi::class)
internal fun KtNamedFunction.receiverKey(): String? = receiverTypeReference?.let { reference ->
    analyze(reference) { reference.type.render(KaTypeRendererForSource.WITH_QUALIFIED_NAMES, Variance.INVARIANT) }
}

/** What [reference] names. resolveSymbol gives nothing for a name in a type, such as a parameter's, so that resolves through the type. */
@OptIn(KaExperimentalApi::class)
internal fun KaSession.symbolOf(reference: KtNameReferenceExpression): KaSymbol? = reference.resolveSymbol()
    ?: (reference.parent as? KtUserType)?.let { type -> PsiTreeUtil.getParentOfType(type, KtTypeReference::class.java) }?.type?.symbol
