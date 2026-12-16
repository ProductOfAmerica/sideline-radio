package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.valueOrNull
import org.jetbrains.kotlin.psi.KtFile
import java.nio.file.Path
import kotlin.io.path.Path

/**
 * Reports a name from a package that the file's module must not use. Each entry of [denylist] gives `paths`, globs
 * matched against each file's absolute path, so they start with `**`, and `forbidden`, the packages or classes by full
 * name, subpackages included, that the files it covers must not use. Imports count and so do names written in full, as
 * for ForbiddenJvmApi. The list is empty by default.
 *
 * Third-party libraries sit behind an interface the project owns, so that they can be injected and swapped.
 */
class ForbiddenPackage(config: Config) : Rule(config, "A module should reach this library through an interface the project owns.") {
    @Configuration("Entries, each a map of paths, globs of the files it covers, and forbidden, the packages or classes they must not use")
    private val denylist: List<Denial> = config.valueOrNull<List<*>>("denylist").orEmpty().map(::denialOf)

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val path = Path(file.virtualFilePath)
        val denials = denylist.filter { denial -> denial.covers(path) }
        if (denials.isEmpty()) return
        for (written in file.writtenNames()) {
            val denial = denials.firstOrNull { candidate -> candidate.forbids(written) } ?: continue
            report(
                Finding(
                    entity = Entity.from(written.element),
                    message = "${written.name} is off limits in ${denial.globs.joinToString()}. Reach it through an interface the project owns.",
                ),
            )
        }
    }
}

// One entry of the denylist: the files it covers, by glob, and the packages or classes they must not use.
private class Denial(val globs: List<String>, val forbidden: List<String>) {
    private val matchers = globs.map(::globMatcher)

    fun covers(path: Path): Boolean = matchers.any { matcher -> matcher.matches(path) }

    fun forbids(written: WrittenName): Boolean = forbidden.any { prefix -> written.isIn(prefix) }
}

private fun denialOf(entry: Any?): Denial {
    val fields = entry as? Map<*, *> ?: error("Each denylist entry of ForbiddenPackage is a map with the lists paths and forbidden.")
    return Denial(globs = fields.strings("paths"), forbidden = fields.strings("forbidden"))
}

private fun Map<*, *>.strings(key: String): List<String> {
    val values = get(key) as? List<*> ?: error("Each denylist entry of ForbiddenPackage needs a list of strings at '$key'.")
    return values.map { value -> value as? String ?: error("The list at '$key' in the denylist of ForbiddenPackage holds strings only.") }
}
