package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class PlaceholderFallbackTest(private val env: KotlinEnvironmentContainer) {
    private val subject = PlaceholderFallback(Config.empty)

    // As Compose declares it.
    private val composable = """
        package androidx.compose.runtime

        @Retention(AnnotationRetention.BINARY)
        @Target(AnnotationTarget.FUNCTION, AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.PROPERTY_GETTER)
        annotation class Composable
    """.trimIndent()

    // Stand-ins for the Android calls the rule knows, with their parameters in the same places.
    private val android = listOf(
        """
            package android.content

            abstract class Context {
                fun getString(resId: Int, vararg formatArgs: Any?): String = ""
            }
        """.trimIndent(),
        """
            package android.content.res

            class Resources {
                fun getQuantityString(id: Int, quantity: Int, vararg formatArgs: Any?): String = ""
            }
        """.trimIndent(),
        """
            package android.util

            object Log {
                @JvmStatic
                fun d(tag: String?, msg: String): Int = 0
            }
        """.trimIndent(),
    )

    @Test
    fun `reports placeholders that are stored, passed on as data or returned`() {
        val code = """
            class Track(val position: Long)

            class Player(start: Long?) {
                var position: Long = start ?: 0L

                fun track(at: Long?): Track = Track(at ?: 0L)

                fun seek(to: Long?) = move(to ?: -1L)

                private fun move(to: Long) = to

                fun title(name: String?): String {
                    return name.orEmpty()
                }

                fun sizes(names: List<String?>): List<Int> = names.map { name -> name?.length ?: 0 }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 6, 8, 13, 16)
    }

    @Test
    fun `follows the value through when and if branches and property getters`() {
        val code = """
            class Link(val position: Long?)

            class Connection(private val link: Link?, private val open: Boolean) {
                val positionMs: Long
                    get() = when (val current = link) {
                        null -> 0
                        else -> current.position ?: 0
                    }

                fun shown(): Long = if (open) {
                    link?.position ?: 0L
                } else {
                    1L
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(7, 11)
    }

    @Test
    fun `accepts placeholders used only for display or kept in local variables`() {
        val code = """
            import androidx.compose.runtime.Composable

            @Composable
            fun Label(text: String) = Unit

            @Composable
            fun Row(name: String?, count: Int?) {
                Label(text = name.orEmpty())
                Label(text = "${'$'}{count ?: 0} plays")
            }

            fun describe(count: Int?): String {
                val shown = count ?: 0
                return "Played ${'$'}shown times"
            }

            fun isNewer(seen: Map<String, Int>, key: String, version: Int): Boolean = version > (seen[key] ?: 0)
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports placeholders given to a supertype or delegated constructor, an infix call, an assignment or +=, a labeled lambda return, and platform strings`() {
        val code = """
            import androidx.compose.runtime.Composable

            open class Named(val name: String)

            class Station(name: String?) : Named(name ?: "")

            class Show(val title: String, val number: Int) {
                constructor(title: String?) : this(title ?: "", 1)
            }

            fun entry(name: String?) = "name" to (name ?: "")

            fun collect(names: MutableList<String>, name: String?) {
                names += name ?: ""
            }

            @Composable
            fun indexes(saved: List<Int?>): List<Int> = saved.map { value -> return@map value ?: -1 }

            class Seeker {
                var position: Long = 1L
                val home: String = System.getenv("HOME").orEmpty()

                fun seek(at: Long?) {
                    position = at ?: 0L
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 8, 11, 14, 18, 22, 25)
    }

    @Test
    fun `accepts text built for display, Composable lambdas and getters, a lambda kept in a local, locals and annotation parameters`() {
        val code = """
            import androidx.compose.runtime.Composable

            annotation class Route(val path: String = "")

            @Composable
            fun Titled(name: String?, label: @Composable (String) -> Unit) {
                label(name ?: "")
            }

            class Header(private val name: String?) {
                val title: String
                    @Composable get() = name ?: ""
            }

            fun plays(count: Int?) {
                println(String.format("%d plays", count ?: 0))
            }

            fun label(name: String?): String = buildString { append(name ?: "") }

            fun log(items: List<String?>) = items.forEach { item ->
                val describe = { name: String? -> name ?: "" }
                println("Item: ${'$'}{describe(item)}")
            }

            fun shown(count: Int?): String {
                var shown = 1
                shown = count ?: 0
                return "Shown ${'$'}shown"
            }

            fun names(list: List<String>?): List<String> = list.orEmpty()
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports a placeholder a call keeps as data though it formats or logs others, one added to a local list, and one an annotated lambda returns`() {
        val code = """
            import android.content.Context
            import android.content.res.Resources
            import android.util.Log

            fun label(context: Context, id: Int?): String = context.getString(id ?: 0)

            fun plays(resources: Resources, count: Int?): String = resources.getQuantityString(1, count ?: 0)

            fun logged(tag: String?, message: String) = Log.d(tag ?: "", message)

            fun names(source: List<String?>): List<String> {
                val names = mutableListOf<String>()
                source.forEach { name -> names += name ?: "" }
                return names
            }

            fun lengths(names: List<String?>): List<String> = names.map @Suppress("UNUSED") { name -> name ?: "" }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(5, 7, 9, 13, 17)
    }

    @Test
    fun `accepts text a call formats, prints or logs, += on a number or a string, an infix call's receiver, and a Composable getter's return`() {
        val code = """
            import android.content.Context
            import android.content.res.Resources
            import android.util.Log
            import androidx.compose.runtime.Composable

            fun label(context: Context, name: String?): String = context.getString(1, name ?: "")

            fun plays(resources: Resources, count: Int, shown: Int?): String = resources.getQuantityString(1, count, shown ?: 0)

            fun logged(message: String?) = Log.d("Player", message ?: "")

            fun printed(name: String?) {
                println(name ?: "")
                print(name ?: "")
            }

            fun lines(name: String?): String = buildString { appendLine(name ?: "") }

            class Counter {
                var total = 1
                var log = "Log:"

                fun add(added: Int?, line: String?) {
                    total += added ?: 0
                    log += line ?: ""
                }
            }

            fun span(start: Int?, end: Int): Int {
                var sum = 1
                for (i in (start ?: 0) until end) sum += i
                return sum
            }

            fun matches(name: String?, pattern: Regex): Boolean = (name ?: "") matches pattern

            class Header(private val name: String?) {
                val title: String
                    @Composable get() {
                        return name ?: ""
                    }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports a placeholder that + or += adds to a list kept anywhere but a local, and one that to keeps as its receiver`() {
        val code = """
            import kotlin.properties.Delegates

            class Names {
                var names: List<String> = emptyList()
                var tags: Set<String> = emptySet()
                var observed: List<String> by Delegates.observable(emptyList()) { _, _, _ -> }

                fun add(name: String?) {
                    names += name ?: ""
                    tags += name ?: ""
                    observed += name ?: ""
                }
            }

            class Box(val items: MutableList<String>)

            fun fill(box: Box, name: String?) {
                box.items += name ?: ""
            }

            fun added(names: List<String>, name: String?): List<String> = names + (name ?: "")

            fun entry(name: String?, count: Int): Pair<String, Int> = (name ?: "") to count

            fun table(key: String?, value: Int): Map<String, Int> = mapOf((key ?: "") to value)

            fun dotted(name: String?, count: Int): Pair<String, Int> = (name ?: "").to(count)
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(9, 10, 11, 18, 21, 23, 25, 27)
    }

    @Test
    fun `accepts a format pattern, -= on a list, += on a local list or a nullable string`() {
        val code = """
            fun pattern(format: String?, count: Int): String = String.format(format ?: "", count)

            fun removed(name: String?): List<String> {
                val names = mutableListOf("a")
                names -= name ?: ""
                return names
            }

            fun counted(name: String?): Int {
                var names = listOf("a")
                names += name ?: ""
                return names.size
            }

            class Journal {
                var text: String? = null

                fun add(line: String?) {
                    text += line ?: ""
                }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports sentinel defaults on properties and parameters`() {
        val code = """
            class Episode(val title: String = "", val number: Int = -1)

            class Cursor {
                var index = -1
            }

            fun find(from: Int = -1) = from
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(1, 1, 4, 7)
    }

    @Test
    fun `accepts real defaults and Composable parameters`() {
        val code = """
            import androidx.compose.runtime.Composable

            class Counter(var count: Int = 0, val label: String = "Plays")

            @Composable
            fun SearchBox(query: String = "") = Unit
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code, composable, *android.toTypedArray())
        .map { finding -> finding.entity.location.source.line }
}
