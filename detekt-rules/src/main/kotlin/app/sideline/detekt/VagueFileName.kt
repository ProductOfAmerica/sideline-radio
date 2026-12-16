package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtFile

/**
 * Reports a file whose name, without its extension, ends in one of [suffixes], such as `DateUtils.kt` or
 * `SessionManager.kt`: a name for a bag of helpers rather than for a subject. Class names are ForbiddenClassName's.
 *
 * No `Utils` or `Helper` files; each function moves to the type it serves, a small class with a real
 * name, or a file named for its subject.
 */
class VagueFileName(config: Config) : Rule(config, "A file should be named for its subject, not as a place for helpers.") {
    @Configuration("Endings of a file name, without its extension, that name a place for helpers rather than a subject")
    private val suffixes: List<String> by config(listOf("Utils", "Util", "Helper", "Helpers", "Manager", "Support"))

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val name = file.name.substringBeforeLast('.')
        val suffix = suffixes.firstOrNull { candidate -> name.endsWith(candidate) }
        if (suffix != null) {
            report(
                Finding(
                    entity = Entity.atPackageOrFirstDecl(file),
                    message = "'${file.name}' ends in $suffix. Move each function to the type it serves, or name the file for its subject.",
                ),
            )
        }
    }
}
