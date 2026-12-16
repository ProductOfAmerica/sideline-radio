package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunctionType
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeReference
import java.nio.file.PathMatcher
import kotlin.io.path.Path

/**
 * Reports a parameter or receiver whose declared type is the composition root, [rootClass], or a subclass of it, in a
 * file outside [allowedFiles]: a function, constructor, lambda or function type that takes the whole graph, or an
 * extension on it. Past the files that wire the app, code takes the dependencies it needs, not the graph that holds them.
 *
 * Dependencies may have their own injected dependencies; the caller never sees the chain.
 */
class CompositionRootParameter(config: Config) :
    Rule(config, "Outside the composition root, code should take its dependencies, not the graph that holds them."),
    RequiresAnalysisApi {
    @Configuration("The composition root, by the full name of a top-level class")
    private val rootClass: ClassId by config("app.sideline.radio.AppGraph") { name -> ClassId.topLevel(FqName(name)) }

    @Configuration("Globs of the files that may take the composition root, matched against each file's absolute path")
    private val allowedFiles: List<PathMatcher> by config(listOf("**/*Entries.kt", "**/AppShell.kt")) { globs -> globs.map(::globMatcher) }

    override fun visitKtFile(file: KtFile) {
        val path = Path(file.virtualFilePath)
        if (allowedFiles.none { matcher -> matcher.matches(path) }) super.visitKtFile(file)
    }

    override fun visitParameter(parameter: KtParameter) {
        super.visitParameter(parameter)
        val role = parameter.name?.let { name -> "Parameter '$name' takes" } ?: "This parameter takes"
        parameter.typeReference?.let { type -> reportIfRoot(type, at = parameter, role = role) }
    }

    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        reportIfRootReceiver(function)
    }

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        reportIfRootReceiver(property)
    }

    override fun visitFunctionType(type: KtFunctionType) {
        super.visitFunctionType(type)
        type.receiverTypeReference?.let { receiver -> reportIfRoot(receiver, at = receiver, role = "This function type extends") }
    }

    private fun reportIfRootReceiver(declaration: KtCallableDeclaration) {
        declaration.receiverTypeReference?.let { receiver -> reportIfRoot(receiver, at = receiver, role = "'${declaration.name}' extends") }
    }

    private fun reportIfRoot(type: KtTypeReference, at: KtElement, role: String) {
        val isRoot = analyze(type) {
            val resolved = type.type
            !resolved.isNothingType && resolved.isSubtypeOf(rootClass)
        }
        if (isRoot) {
            report(
                Finding(
                    entity = Entity.from(at),
                    message = "$role ${type.text}, the composition root. Take the dependencies it holds instead, so that callers never see the graph.",
                ),
            )
        }
    }
}
