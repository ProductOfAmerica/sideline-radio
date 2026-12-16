package app.sideline.detekt

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.psiUtil.allChildren
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

private val BRACES = setOf(KtTokens.LBRACE, KtTokens.RBRACE)

/** The lines that hold code in this expression: blank lines, comments and a block's own braces don't count. */
internal fun KtExpression.linesOfCode(): Int {
    val lines = HashSet<Int>()
    var line = 0
    for (leaf in leavesOf(this)) {
        val isOwnBrace = leaf.parent == this && leaf.node.elementType in BRACES
        val isCode = leaf !is PsiWhiteSpace && leaf !is PsiComment
        if (isCode && !isOwnBrace) lines += line
        line += leaf.text.count { character -> character == '\n' }
    }
    return lines.size
}

/**
 * Whether this code is a single call, however many lines its arguments take, with no `if`, `when`, loop or `try` in it
 * and no lambda of more than one statement: it hands the work off rather than doing it.
 */
internal fun KtExpression.isHandOff(): Boolean {
    val only = if (this is KtBlockExpression) statements.singleOrNull() else this
    val call = (only as? KtQualifiedExpression)?.selectorExpression ?: only
    return only != null && call is KtCallExpression && only.collectDescendantsOfType<KtExpression>().none { inner -> inner.doesWork() }
}

// The leaves under this element in order, each comment as one leaf.
private fun leavesOf(element: PsiElement): Sequence<PsiElement> = if (element.firstChild == null || element is PsiComment) {
    sequenceOf(element)
} else {
    element.allChildren.flatMap(::leavesOf)
}

private fun KtExpression.doesWork(): Boolean = when (this) {
    is KtIfExpression, is KtWhenExpression, is KtLoopExpression, is KtTryExpression -> true
    is KtLambdaExpression -> (bodyExpression?.statements?.size ?: 0) > 1
    else -> false
}
