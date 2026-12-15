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
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.isPrivate

/**
 * Enforces top-down file layout:
 * 1. Top-level constants and stored or delegated properties sit at the top of the file, non-private before private
 *    (unless a non-private initializer depends on an earlier private property).
 * 2. Constants-only `private companion object`s are unpacked to top-of-file `private` properties.
 * 3. Top-level types, functions, and computed-getter properties put non-private declarations before private helpers,
 *    keeping mixed-visibility overloads side by side.
 */
class TopLevelOrder(config: Config) :
    Rule(config, "Top-level constants belong at the top of the file, and non-private declarations before private helpers."),
    RequiresAnalysisApi {
    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        if (file.isScript()) return
        val headerProperties = mutableListOf<KtProperty>()
        val bodyDeclarations = mutableListOf<KtDeclaration>()
        for (declaration in file.declarations) {
            if (declaration is KtProperty && !declaration.isComputedGetter()) {
                headerProperties += declaration
                val body = bodyDeclarations.firstOrNull()
                if (body != null) {
                    report(
                        Finding(
                            entity = Entity.atName(declaration),
                            message = "Top-level property '${declaration.name}' appears after '${body.name ?: "a declaration"}'. " +
                                "Put top-level constants and stored properties at the top of the file.",
                            references = listOf(body.entity()),
                        ),
                    )
                }
            } else {
                bodyDeclarations += declaration
            }
        }
        for ((nonPrivate, misplacedPrivate) in outOfOrderPropertyPairs(properties = headerProperties, declarations = file.declarations)) {
            report(
                Finding(
                    entity = Entity.atName(nonPrivate),
                    message = "'${nonPrivate.name}' appears after private '${misplacedPrivate.name}'. " +
                        "Put non-private top-level properties before private ones.",
                    references = listOf(Entity.atName(misplacedPrivate)),
                ),
            )
        }
        reportBodyOrder(bodyDeclarations)
    }

    override fun visitObjectDeclaration(declaration: KtObjectDeclaration) {
        super.visitObjectDeclaration(declaration)
        val enclosing = declaration.getStrictParentOfType<KtClassOrObject>()
        if (enclosing != null && declaration.holdsOnlyConstants() && !declaration.referencesEnclosingInternals(enclosing)) {
            report(
                Finding(
                    entity = Entity.from(declaration.modifierList?.getModifier(KtTokens.COMPANION_KEYWORD) ?: declaration),
                    message = "This private companion object holds only constants. " +
                        "Declare them as private top-level properties at the top of the file.",
                ),
            )
        }
    }

    // One finding for each run of private declarations that a non-private one follows. A private overload of a
    // non-private function above it sits with that function, among the non-private declarations.
    private fun reportBodyOrder(declarations: List<KtDeclaration>) {
        val nonPrivateOverloads = HashSet<Pair<String?, String>>()
        val privateOverloads = HashMap<Pair<String?, String>, KtNamedFunction>()
        var gapPrivate: KtDeclaration? = null
        for (declaration in declarations) {
            val function = declaration as? KtNamedFunction
            val key = function?.name?.let { name -> function.receiverKey() to name }
            if (declaration.isPrivate()) {
                if (function != null && key != null) privateOverloads.putIfAbsent(key, function)
                if (gapPrivate == null && (key == null || key !in nonPrivateOverloads)) gapPrivate = declaration
                continue
            }
            if (key != null) nonPrivateOverloads += key
            val privateOverload = key?.let(privateOverloads::get)
            val misplaced = gapPrivate
            if (privateOverload != null) {
                report(
                    Finding(
                        entity = declaration.entity(),
                        message = "'${declaration.name}' appears after its private overload. Put non-private overloads before private ones.",
                        references = listOf(Entity.atName(privateOverload)),
                    ),
                )
            } else if (misplaced != null) {
                report(
                    Finding(
                        entity = declaration.entity(),
                        message = "'${declaration.name}' appears after private '${misplaced.name}'. " +
                            "Put non-private top-level declarations before private helpers.",
                        references = listOf(misplaced.entity()),
                    ),
                )
            }
            gapPrivate = null
        }
    }

    // A private companion object of vals alone, with no supertypes and no annotations on it or its vals.
    private fun KtObjectDeclaration.holdsOnlyConstants(): Boolean {
        val members = body?.declarations.orEmpty()
        return isCompanion() && isPrivate() && superTypeListEntries.isEmpty() && annotationEntries.isEmpty() && members.isNotEmpty() &&
            members.all { member -> member is KtProperty && !member.isVar && !member.isComputedGetter() && member.annotationEntries.isEmpty() }
    }

    @OptIn(KaExperimentalApi::class)
    private fun KtObjectDeclaration.referencesEnclosingInternals(enclosing: KtClassOrObject): Boolean = analyze(this) {
        collectDescendantsOfType<KtNameReferenceExpression>().any { reference ->
            val targetPsi = symbolOf(reference)?.psi ?: return@any false
            PsiTreeUtil.isAncestor(enclosing, targetPsi, true) && !PsiTreeUtil.isAncestor(this@referencesEnclosingInternals, targetPsi, false)
        }
    }

    private fun KtDeclaration.entity(): Entity = (this as? KtNamedDeclaration)?.let { named -> Entity.atName(named) } ?: Entity.from(this)
}
