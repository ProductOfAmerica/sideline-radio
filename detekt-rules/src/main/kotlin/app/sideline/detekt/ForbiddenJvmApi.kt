package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtUserType

/**
 * Reports a name from one of the packages in [forbidden], whether imported or written in full: classes the
 * JVM alone has, in code that is to run where it has not (the project's `:core`, see config/detekt/detekt.yml,
 * where the rule is limited to that module's sources). `kotlin.time`, kotlinx-datetime, `kotlin.io.encoding` and
 * coroutines are their counterparts.
 */
class ForbiddenJvmApi(config: Config) : Rule(config, "A JVM-only class where the code must not depend on the JVM.") {
    @Configuration("Packages, and the classes by their full names, not to be used, subpackages included: no wildcards")
    private val forbidden: List<String> by config(listOf("java.time", "java.util.concurrent", "java.util.zip", "java.util.Base64"))

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val name = importDirective.importedFqName?.asString() ?: return
        reportIfForbidden(name, importDirective)
    }

    override fun visitUserType(type: KtUserType) {
        super.visitUserType(type)
        // Only a type written in full, java.time.Instant, and only from its outermost name.
        if (type.qualifier != null && type.parent !is KtUserType && type.parent?.parent !is KtImportDirective) reportIfForbidden(type.text.substringBefore('<'), type)
    }

    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)
        if (expression.parent !is KtDotQualifiedExpression && expression.parent !is KtImportDirective) reportIfForbidden(expression.text, expression)
    }

    private fun reportIfForbidden(name: String, element: KtElement) {
        val banned = forbidden.firstOrNull { api -> name == api || name.startsWith("$api.") } ?: return
        report(Finding(entity = Entity.from(element), message = "$banned is the JVM's. Use its Kotlin counterpart, so that this code does not depend on the JVM."))
    }
}
