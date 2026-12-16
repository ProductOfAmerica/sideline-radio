package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Configuration
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtFile

/**
 * Reports a name from one of the packages in [forbidden], whether imported or written in full: classes the
 * JVM alone has, in code that is to run where it has not (the project's `:core`, see config/detekt/detekt.yml,
 * where the rule is limited to that module's sources). `kotlin.time`, kotlinx-datetime, `kotlin.io.encoding` and
 * coroutines are their counterparts.
 */
class ForbiddenJvmApi(config: Config) : Rule(config, "A JVM-only class where the code must not depend on the JVM.") {
    @Configuration("Packages, and the classes by their full names, not to be used, subpackages included: no wildcards")
    private val forbidden: List<String> by config(listOf("java.time", "java.util.concurrent", "java.util.zip", "java.util.Base64"))

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        for (written in file.writtenNames()) {
            val banned = forbidden.firstOrNull { api -> written.isIn(api) } ?: continue
            report(Finding(entity = Entity.from(written.element), message = "$banned is the JVM's. Use its Kotlin counterpart, so that this code does not depend on the JVM."))
        }
    }
}
