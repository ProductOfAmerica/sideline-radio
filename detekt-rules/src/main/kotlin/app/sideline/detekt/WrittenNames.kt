package app.sideline.detekt

import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.jetbrains.kotlin.psi.KtUserType

/** A name as the file writes it, such as `java.time.Instant`, and the element that writes it. */
internal data class WrittenName(val name: String, val element: KtElement) {
    /** Whether the name is [prefix], a package or a class, or a name inside it. */
    fun isIn(prefix: String): Boolean = name == prefix || name.startsWith("$prefix.")
}

/**
 * The names this file writes with their package: each import, and each type or expression written in full, such as
 * `java.time.Instant` or `java.time.Instant.now()`, once, from its outermost name.
 */
internal fun KtFile.writtenNames(): List<WrittenName> {
    val names = mutableListOf<WrittenName>()
    accept(
        object : KtTreeVisitorVoid() {
            override fun visitImportDirective(importDirective: KtImportDirective) {
                super.visitImportDirective(importDirective)
                importDirective.importedFqName?.let { name -> names += WrittenName(name.asString(), importDirective) }
            }

            override fun visitUserType(type: KtUserType) {
                super.visitUserType(type)
                if (type.isFullyQualified()) names += WrittenName(type.text.substringBefore('<'), type)
            }

            override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
                super.visitDotQualifiedExpression(expression)
                if (expression.parent !is KtDotQualifiedExpression && expression.parent !is KtImportDirective) names += WrittenName(expression.text, expression)
            }
        },
    )
    return names
}

// A type written in full, such as java.time.Instant, seen from its outermost name and outside an import.
private fun KtUserType.isFullyQualified(): Boolean = qualifier != null && parent !is KtUserType && parent?.parent !is KtImportDirective
