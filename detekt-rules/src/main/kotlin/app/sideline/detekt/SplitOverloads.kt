package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction

/**
 * Reports overloads with other declarations between them.
 *
 * Kotlin coding conventions, "Overload layout": always put overloads next to each other in a class
 * (https://kotlinlang.org/docs/coding-conventions.html#overload-layout). This project holds top-level functions with
 * the same name and receiver in one file to the same rule.
 */
class SplitOverloads(config: Config) :
    Rule(config, "Overloads should sit next to each other."),
    RequiresAnalysisApi {
    override fun visitClassBody(classBody: KtClassBody) {
        super.visitClassBody(classBody)
        reportSplits(classBody.declarations) { function -> listOf(function.name) }
    }

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        reportSplits(file.declarations) { function -> listOf(function.receiverKey(), function.name) }
    }

    private fun reportSplits(declarations: List<KtDeclaration>, overloadKey: (KtNamedFunction) -> List<String?>) {
        val functions = declarations.withIndex().mapNotNull { (index, declaration) ->
            (declaration as? KtNamedFunction)?.takeIf { function -> function.name != null }?.let { function ->
                IndexedValue(index, function)
            }
        }
        for (overloads in functions.groupBy { (_, function) -> overloadKey(function) }.values) {
            for ((previous, next) in overloads.zipWithNext()) {
                if (next.index != previous.index + 1) {
                    report(
                        Finding(
                            entity = Entity.atName(next.value),
                            message = "'${next.value.name}' is separated from its overload above by other " +
                                "declarations. Keep overloads next to each other.",
                            references = listOf(Entity.atName(previous.value)),
                        ),
                    )
                }
            }
        }
    }
}
