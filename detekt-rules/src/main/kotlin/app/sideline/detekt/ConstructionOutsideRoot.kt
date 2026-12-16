package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtPsiUtil
import java.nio.file.PathMatcher
import kotlin.io.path.Path

/**
 * Reports a call of a constructor of a class in one of [projectPackages] that takes one of [wiringTypes], or a subtype
 * of one: what decides how the app runs, such as a coroutine scope, a dispatcher, the clock, an Android Context or a
 * file. The class is built where that choice is known, in the composition root, and handed to the code that uses it;
 * so the files that [allowedFiles] matches, the root's and the tests', may build it. A call that passes one of
 * [allowedArguments] for a wiring type, such as a ViewModel's own `viewModelScope`, which only its owner has, may too.
 *
 * All wiring is in one composition root.
 */
class ConstructionOutsideRoot(config: Config) :
    Rule(config, "A class that takes the app's scope, dispatcher, clock, context or files should be built in the composition root."),
    RequiresAnalysisApi {
    @Configuration("Types by the full names of top-level classes, subtypes included, that only the composition root chooses")
    private val wiringTypes: List<ClassId> by config(
        listOf("kotlinx.coroutines.CoroutineScope", "kotlinx.coroutines.CoroutineDispatcher", "app.sideline.radio.core.Clock", "android.content.Context", "java.io.File"),
    ) { names -> names.map { name -> ClassId.topLevel(FqName(name)) } }

    @Configuration("The project's packages, subpackages included: full names, no wildcards")
    private val projectPackages: List<String> by config(listOf("app.sideline"))

    @Configuration("Globs of the files that may build such classes, matched against each file's absolute path")
    private val allowedFiles: List<PathMatcher> by config(
        listOf(
            "**/SidelineApp.kt", "**/CoreWiring.kt", "**/*Entries.kt", "**/AppShell.kt",
            "**/test/**", "**/androidTest/**", "**/commonTest/**", "**/jvmTest/**", "**/testFixtures/**",
        ),
    ) { globs -> globs.map(::globMatcher) }

    @Configuration("Names of the values that only their owner has, such as its own scope, which it may pass for a wiring type itself")
    private val allowedArguments: List<String> by config(listOf("viewModelScope", "lifecycleScope"))

    override fun visitKtFile(file: KtFile) {
        val path = Path(file.virtualFilePath)
        if (allowedFiles.none { matcher -> matcher.matches(path) }) super.visitKtFile(file)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val built = analyze(expression) {
            val call = expression.resolveToCall()?.singleFunctionCallOrNull() ?: return@analyze null
            val constructor = call.symbol as? KaConstructorSymbol
            val owner = constructor?.containingClassId?.takeIf { classId -> classId.packageFqName.isInProject() } ?: return@analyze null
            val passedOwn = call.valueArgumentMapping.filterKeys { argument -> KtPsiUtil.deparenthesize(argument)?.text in allowedArguments }
                .values.map { signature -> signature.symbol.name }
            val taken = constructor.valueParameters.filter { parameter -> parameter.name !in passedOwn }.firstNotNullOfOrNull { parameter ->
                val type = parameter.returnType.withNullability(false)
                wiringTypes.firstOrNull { wiring -> type.isSubtypeOf(wiring) }
            }
            taken?.let { wiring -> owner.shortClassName.asString() to wiring.shortClassName.asString() }
        } ?: return
        val (owner, wiring) = built
        report(
            Finding(
                entity = Entity.from(expression),
                message = "This builds '$owner', which takes a $wiring, outside the composition root. " +
                    "Build it where the app is wired, and pass it to the code that uses it.",
            ),
        )
    }

    private fun FqName.isInProject(): Boolean {
        val name = asString()
        return projectPackages.any { project -> name == project || name.startsWith("$project.") }
    }
}
