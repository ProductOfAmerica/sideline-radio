package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.test.junit.KotlinCoreEnvironmentTest
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.KotlinEnvironmentContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@KotlinCoreEnvironmentTest
class UnclosedCloseableTest(private val env: KotlinEnvironmentContainer) {
    private val subject = UnclosedCloseable(Config.empty)

    @Test
    fun `reports resources kept in a local or used in place without closing`() {
        val code = """
            import java.io.File

            fun firstByte(path: String): Int {
                val stream = File(path).inputStream()
                return stream.read()
            }

            fun bytes(path: String) = File(path).inputStream().readBytes()
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4, 8)
    }

    @Test
    fun `accepts resources that are closed, handed on or wrapped`() {
        val code = """
            import java.io.File
            import java.io.InputStream

            fun consume(stream: InputStream) = stream.close()

            fun used(path: String) = File(path).inputStream().use { stream -> stream.readBytes() }

            fun closed(path: String) {
                val stream = File(path).inputStream()
                stream.close()
            }

            fun opened(path: String) = File(path).inputStream()

            fun passed(path: String) {
                val stream = File(path).inputStream()
                consume(stream)
            }

            fun wrapped(path: String) = File(path).inputStream().buffered().use { stream -> stream.read() }

            fun captured(path: String): () -> Int {
                val stream = File(path).inputStream()
                return { stream.read() }
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts what is taken from a resource that use closes`() {
        val code = """
            import java.io.File
            import java.util.zip.ZipFile

            fun firstEntry(path: String, out: java.io.OutputStream) = ZipFile(File(path)).use { zip ->
                zip.getInputStream(zip.entries().nextElement()).copyTo(out)
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts types whose close does nothing`() {
        val code = """
            import java.io.ByteArrayOutputStream
            import java.io.CharArrayWriter

            fun empty(): ByteArray = ByteArrayOutputStream().toByteArray()

            fun text(): String = CharArrayWriter().append("x").toString()

            fun nonEmpty(names: List<String>): Long = names.stream().filter { name -> name.isNotEmpty() }.count()
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts the default file system, which is never to be closed, used in place or kept in a local`() {
        val code = """
            import java.nio.file.FileSystems
            import java.nio.file.PathMatcher

            fun matcher(glob: String): PathMatcher = FileSystems.getDefault().getPathMatcher("glob:${'$'}glob")

            fun separator(): String {
                val files = FileSystems.getDefault()
                return files.separator
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports another file system that is opened and never closed`() {
        val code = """
            import java.nio.file.FileSystems
            import java.nio.file.Path

            fun root(zip: Path): String = FileSystems.newFileSystem(zip).rootDirectories.first().toString()
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4)
    }

    @Test
    fun `reports resources behind an elvis or !!, under a shadowing lambda parameter, or from what let leaves open`() {
        val code = """
            import java.io.File
            import java.io.InputStream
            import java.util.zip.ZipFile

            fun openOrNull(path: String): InputStream? = File(path).takeIf { file -> file.exists() }?.inputStream()

            fun first(path: String): Int {
                val stream = openOrNull(path) ?: return 0
                return stream.read()
            }

            fun second(path: String): Int {
                val stream = openOrNull(path)!!
                return stream.read()
            }

            fun copy(path: String, target: File) {
                val stream = File(path).inputStream()
                target.outputStream().use { stream -> stream.write(1) }
            }

            fun entry(path: String) = ZipFile(File(path)).let { zip -> zip.getInputStream(zip.entries().nextElement()).readBytes() }
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(8, 13, 18, 22, 22)
    }

    @Test
    fun `reports a file's stream that comes from another function or is merged with another`() {
        val code = """
            import java.nio.file.Files
            import java.nio.file.Path
            import java.util.stream.Stream

            fun readLines(path: Path): Stream<String> = Files.lines(path)

            fun count(path: Path): Long = readLines(path).count()

            fun kept(path: Path): Long {
                val lines = readLines(path)
                return lines.count()
            }

            fun both(a: Path, b: Path): Long = Stream.concat(Files.lines(a), Files.lines(b)).count()
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(7, 10, 14)
    }

    @Test
    fun `accepts a file's stream narrowed and then closed, and a close handed on by reference`() {
        val code = """
            import java.io.File
            import java.nio.file.Files
            import java.nio.file.Path

            fun nonEmpty(path: Path): Long {
                val lines = Files.lines(path)
                val narrowed = lines.filter { line -> line.isNotEmpty() }
                return narrowed.use { stream -> stream.count() }
            }

            fun later(path: String, hooks: MutableList<() -> Unit>): Int {
                val stream = File(path).inputStream()
                hooks.add(stream::close)
                return stream.read()
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `accepts a step of a stream that a local closes, or that starts at a parameter, a property or a stream in memory`() {
        val code = """
            import java.nio.file.Files
            import java.nio.file.Path
            import java.util.stream.IntStream
            import java.util.stream.Stream

            fun closedAfter(path: Path): Long {
                val lines = Files.lines(path)
                val count = lines.filter { line -> line.isNotEmpty() }.count()
                lines.close()
                return count
            }

            fun closedFinally(path: Path): Long {
                val lines = Files.lines(path)
                try {
                    return lines.filter { line -> line.isNotEmpty() }.count()
                } finally {
                    lines.close()
                }
            }

            fun returned(path: Path): Stream<String> {
                val lines = Files.lines(path)
                return lines.filter { line -> line.isNotEmpty() }
            }

            fun doubled(): Int {
                val range = IntStream.range(0, 5)
                val doubled = range.map { value -> value * 2 }
                return doubled.sum()
            }

            fun positiveItems(list: List<Int>): Long {
                val stream = list.stream()
                return stream.filter { value -> value > 0 }.count()
            }

            fun positives(numbers: Stream<Int>): Long = numbers.filter { value -> value > 0 }.count()

            class Holder(private val numbers: Stream<Int>) {
                fun positives(): Long = numbers.filter { value -> value > 0 }.count()
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports a resource a local keeps that only a step of its stream or the reader's lines use, and a stream with a close handler`() {
        val code = """
            import java.io.File
            import java.io.Writer
            import java.nio.file.Files
            import java.nio.file.Path

            fun leaked(path: Path): Long {
                val lines = Files.lines(path)
                return lines.filter { line -> line.isNotEmpty() }.count()
            }

            fun leakedThroughLocal(path: Path): Long {
                val lines = Files.lines(path)
                val narrowed = lines.filter { line -> line.isNotEmpty() }
                return narrowed.count()
            }

            fun leakedReader(path: String): Long {
                val reader = File(path).bufferedReader()
                return reader.lines().use { lines -> lines.count() }
            }

            fun handled(names: List<String>, log: Writer): Long = names.stream().onClose { log.close() }.count()
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(7, 12, 18, 22)
    }

    @Test
    fun `accepts streams from strings, generators, optionals, patterns, randoms, readers, builders and merged streams in memory`() {
        val code = """
            import java.io.BufferedReader
            import java.util.BitSet
            import java.util.Optional
            import java.util.Random
            import java.util.SplittableRandom
            import java.util.concurrent.ThreadLocalRandom
            import java.util.regex.Pattern
            import java.util.stream.DoubleStream
            import java.util.stream.IntStream
            import java.util.stream.LongStream
            import java.util.stream.Stream

            fun letters(text: String): Long = text.chars().filter { char -> Character.isLetter(char) }.count()

            fun points(text: CharSequence): Long = text.codePoints().count()

            fun counted(): Long = IntStream.iterate(0) { value -> value + 1 }.limit(3).count()

            fun ones(): Long = DoubleStream.generate { 1.0 }.limit(3).count()

            fun none(): Long = LongStream.empty().count()

            fun steps(): Long = LongStream.iterate(0L) { value -> value + 1 }.limit(3).count()

            fun present(name: Optional<String>): Long = name.stream().count()

            fun parts(text: String): Long = Pattern.compile(",").splitAsStream(text).count()

            fun seeded(): Long = Random(1).ints(5).count()

            fun shared(): Long = ThreadLocalRandom.current().ints(5).count()

            fun split(): Long = SplittableRandom(1).longs(5).count()

            fun maybe(name: String?): Long = Stream.ofNullable(name).count()

            fun merged(first: List<Int>, second: List<Int>): Long = Stream.concat(first.stream(), second.stream()).count()

            fun mergedLocals(first: List<Int>, second: List<Int>): Long {
                val one = first.stream()
                val other = second.stream()
                return Stream.concat(one, other).count()
            }

            fun lines(reader: BufferedReader): Long = reader.lines().count()

            fun built(): Long = Stream.builder<String>().add("a").build().count()

            fun bits(set: BitSet): Long = set.stream().count()
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    @Test
    fun `reports a stream over a file's lines`() {
        val code = """
            import java.nio.file.Files
            import java.nio.file.Path

            fun count(path: Path): Long = Files.lines(path).filter { line -> line.isNotEmpty() }.count()
        """.trimIndent()

        assertThat(reportedLines(code)).containsExactly(4)
    }

    @Test
    fun `accepts resources stored with = or +=, returned, recycled or released`() {
        val code = """
            import java.io.File
            import java.io.InputStream

            class Resource : AutoCloseable {
                override fun close() {}

                fun recycle() {}

                fun release() {}
            }

            class Pool {
                private val opened = mutableListOf<InputStream>()
                private var last: InputStream? = null

                fun open(path: String) {
                    val stream = File(path).inputStream()
                    opened += stream
                }

                fun keep(path: String) {
                    val stream = File(path).inputStream()
                    last = stream
                }
            }

            fun returned(path: String): InputStream {
                val stream = File(path).inputStream()
                return stream
            }

            fun recycled() {
                val resource = Resource()
                resource.recycle()
            }

            fun released() {
                val resource = Resource()
                resource.release()
            }
        """.trimIndent()

        assertThat(reportedLines(code)).isEmpty()
    }

    private fun reportedLines(code: String): List<Int> = subject.lintWithContext(env, code).map { finding -> finding.entity.location.source.line }
}
