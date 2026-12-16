package app.sideline.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.resolution.symbol
import org.jetbrains.kotlin.analysis.api.symbols.KaLocalVariableSymbol
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.parents

private val AUTO_CLOSEABLE = ClassId.topLevel(FqName("java.lang.AutoCloseable"))
private val CLOSING = setOf("use", "close", "release", "recycle")
private val NO_OP_CLOSE = listOf(
    "java.io.ByteArrayInputStream",
    "java.io.ByteArrayOutputStream",
    "java.io.StringReader",
    "java.io.StringWriter",
    "java.io.CharArrayReader",
    "java.io.CharArrayWriter",
).map { name -> ClassId.topLevel(FqName(name)) }.toSet()

// Calls that give a resource the caller does not own. The default file system lives as long as the JVM and its close()
// throws: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/nio/file/FileSystems.html#getDefault()
private val SHARED = setOf(FqName("java.nio.file.FileSystems.getDefault"))

private val BASE_STREAM = ClassId.topLevel(FqName("java.util.stream.BaseStream"))

// The stream types of java.util.stream, by their names in that package.
private val STREAM_TYPES = listOf("Stream", "IntStream", "LongStream", "DoubleStream")

private const val STREAM = "stream"

private val RANDOM_STREAMS = setOf("ints", "longs", "doubles")

// Sources that keep a stream in memory, and so give it nothing to close.
private val IN_MEMORY_STREAMS = (
    STREAM_TYPES.flatMap { stream ->
        listOf("of", "empty", "iterate", "generate", "Builder.build").map { name -> "java.util.stream.$stream.$name" }
    } +
        listOf("IntStream", "LongStream").flatMap { stream -> listOf("range", "rangeClosed").map { name -> "java.util.stream.$stream.$name" } } +
        listOf(STREAM, "intStream", "longStream", "doubleStream").map { name -> "java.util.stream.StreamSupport.$name" } +
        listOf("Optional", "OptionalInt", "OptionalLong", "OptionalDouble").map { optional -> "java.util.$optional.stream" } +
        listOf(
            "java.util.stream.Stream.ofNullable",
            "java.util.Arrays.stream",
            "java.util.BitSet.stream",
            "java.util.regex.Pattern.splitAsStream",
            "java.util.regex.Matcher.results",
            "kotlin.streams.asStream",
        )
    ).map(::FqName).toSet()

// Streams made of others, which hold what those hold.
private val CONCATS = STREAM_TYPES.map { stream -> FqName("java.util.stream.$stream.concat") }.toSet()

// In-memory sources matched by name and receiver, since each resolves to the receiver's own type
// (kotlin/collections/List.stream, kotlin/String.chars).
private val IN_MEMORY_MEMBERS = listOf(
    setOf(STREAM, "parallelStream") to "kotlin.collections.Collection",
    setOf("chars", "codePoints") to "kotlin.CharSequence",
    RANDOM_STREAMS to "java.util.random.RandomGenerator",
    RANDOM_STREAMS to "java.util.Random",
    RANDOM_STREAMS to "java.util.SplittableRandom",
    // The stream's close does nothing: the reader, or the file, is what has to be closed.
    setOf("lines") to "java.io.BufferedReader",
    setOf(STREAM) to "java.util.zip.ZipFile",
    setOf("versionedStream") to "java.util.jar.JarFile",
).map { (names, owner) -> names to ClassId.topLevel(FqName(owner)) }

/**
 * Reports a resource ([AutoCloseable]) that a call opens and nothing closes: kept in a local that is never closed or
 * handed on, or used in place as in `File(path).inputStream().readBytes()`. Closing is `use {}`, `close()`, or the
 * `release()`/`recycle()` of Android types such as `TypedArray`, whose `use {}` needs a newer API level than the app's
 * minimum. Returning it, passing it on, storing it, capturing it in a lambda or wrapping it (`buffered()`) hands it
 * on. A step of a stream, such as `filter {}`, holds what the stream before it holds, so closing either closes both.
 * The default file system, which must never be closed, and types whose `close()` does nothing, such as
 * `ByteArrayOutputStream`, are left alone, as are streams from a collection, an array, a string, a generator or another
 * source in memory. A stream from anywhere else, such as another function, may hold a file, so it counts as a resource.
 *
 * Unity Kotlin guide, "Closeables", and jimh.xyz, "Releasing Resources": close resources with `use`
 * (https://unity-technologies.github.io/kotlin-guide/#closeables).
 */
class UnclosedCloseable(config: Config) :
    Rule(config, "A resource that is opened should be closed."),
    RequiresAnalysisApi {
    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        val scope = property.openedResourceScope() ?: return
        if (!property.closedOrHandedOn(scope)) report(property, "'${property.name}' is opened here and never closed.")
    }

    override fun visitQualifiedExpression(expression: KtQualifiedExpression) {
        super.visitQualifiedExpression(expression)
        val receiver = expression.receiverExpression
        if (expression.selectorName() in CLOSING || receiver.comesFromClosedResource()) return
        val usedInPlace = receiver.opensWhatItHolds() && receiver.holdsResource()
        if (usedInPlace && !expression.holdsResource()) {
            report(receiver, "This opens a resource, uses it in place and never closes it.")
        }
    }

    // The block a local lives in, when the local holds a resource its initializer opened.
    private fun KtProperty.openedResourceScope(): KtBlockExpression? {
        if (!isLocal) return null
        val value = initializer ?: return null
        val opening = value.openingCall()
        val opensResource = opening.opensWhatItHolds() && !opening.comesFromClosedResource()
        return (parent as? KtBlockExpression)?.takeIf { opensResource && value.holdsResource() }
    }

    // Taken from a resource that use {} closes, as in execute().use { response -> response.body.byteStream() }.
    private fun KtExpression.comesFromClosedResource(): Boolean {
        var root: KtExpression = this
        while (root is KtQualifiedExpression) root = root.receiverExpression
        val name = (root as? KtNameReferenceExpression)?.getReferencedName() ?: return false
        return parents.filterIsInstance<KtLambdaExpression>().any { lambda ->
            val call = (lambda.parent as? KtLambdaArgument)?.parent as? KtCallExpression
            val parameter = lambda.valueParameters.singleOrNull()?.name ?: "it".takeIf { lambda.valueParameters.isEmpty() }
            call?.calleeExpression?.text == "use" && parameter == name
        }
    }

    private fun KtExpression.holdsResource(): Boolean = analyze(this) {
        val type = expressionType ?: return@analyze false
        val closes = type.isSubtypeOf(AUTO_CLOSEABLE) && type.lowerBoundIfFlexible().symbol?.classId !in NO_OP_CLOSE
        closes && !(type.isSubtypeOf(BASE_STREAM) && holdsNothing(this@holdsResource))
    }

    // A call that opens what it holds, rather than a step of a stream that something else holds, as in lines.filter {},
    // or a call that shares a resource someone else owns.
    private fun KtExpression.opensWhatItHolds(): Boolean = isCall() &&
        analyze(this) {
            val start = pipeline(this@opensWhatItHolds).last()
            start.isCall() && start.resolveToCall()?.singleFunctionCallOrNull()?.symbol?.callableId?.asSingleFqName() !in SHARED
        }

    private fun KtProperty.closedOrHandedOn(scope: KtBlockExpression): Boolean = referencesIn(scope).any { use -> use.closesOrHandsOn(scope) }

    private fun KtExpression.closesOrHandsOn(scope: KtBlockExpression): Boolean {
        val qualified = (parent as? KtQualifiedExpression)?.takeIf { call -> call.receiverExpression == this }
        val local = (parent as? KtProperty)?.takeIf { property -> property.isLocal && property.initializer == this }
        return when {
            parents.takeWhile { parent -> parent != scope }.any { parent -> parent is KtLambdaExpression } -> true

            // Captured by a bound reference such as stream::close, as a lambda would capture it.
            parent is KtCallableReferenceExpression -> true

            qualified != null -> qualified.selectorName() in CLOSING || qualified.takesOver(scope)

            // Kept in another local, which has to close it or hand it on in turn.
            local != null -> local.closedOrHandedOn(local.parent as? KtBlockExpression ?: scope)

            else -> isHandedOn()
        }
    }

    // A resource made from this one: a wrapper, such as buffered(), closes it and is checked where it is made; a step of
    // a stream, such as filter {}, holds the same as the stream before it, so it has to be closed or handed on instead.
    private fun KtQualifiedExpression.takesOver(scope: KtBlockExpression): Boolean = when {
        !holdsResource() -> false
        analyze(this) { pipeline(this@takesOver).size > 1 } -> closesOrHandsOn(scope)
        else -> true
    }

    // Passed to a call, returned, stored, or the last value of its block.
    private fun KtExpression.isHandedOn(): Boolean = when (val parent = parent) {
        is KtValueArgument, is KtReturnExpression -> true
        is KtBinaryExpression -> (parent.operationToken == KtTokens.EQ || parent.operationToken in KtTokens.AUGMENTED_ASSIGNMENTS) && parent.right == this
        is KtBlockExpression -> parent.statements.lastOrNull() == this
        else -> false
    }

    private fun report(element: KtExpression, message: String) {
        report(
            Finding(
                entity = Entity.from(element),
                message = "$message Close it with use {} (or the type's release()/recycle()), or hand it to whoever closes it.",
            ),
        )
    }
}

// The call in `call() ?: fallback`, `call()!!` or parentheses, whose result the local holds.
private fun KtExpression.openingCall(): KtExpression = when {
    this is KtParenthesizedExpression -> expression?.openingCall() ?: this
    this is KtPostfixExpression && operationToken == KtTokens.EXCLEXCL -> baseExpression?.openingCall() ?: this
    this is KtBinaryExpression && operationToken == KtTokens.ELVIS -> left?.openingCall() ?: this
    else -> this
}

private fun KtExpression.isCall(): Boolean = this is KtCallExpression || (this as? KtQualifiedExpression)?.selectorExpression is KtCallExpression

private fun KtQualifiedExpression.selectorName(): String? = (selectorExpression as? KtCallExpression)?.calleeExpression?.text

private fun KaSession.isStream(expression: KtExpression): Boolean = expression.expressionType?.isSubtypeOf(BASE_STREAM) == true

// A stream's steps from this one back to where its pipeline starts: each step, such as filter {}, makes a stream of the
// one before it. Anything that isn't a step of a stream is a pipeline of its own.
private fun KaSession.pipeline(expression: KtExpression): List<KtExpression> = generateSequence(expression) { step ->
    (step as? KtQualifiedExpression)?.receiverExpression?.takeIf { before -> isStream(step) && isStream(before) }
}.toList()

// Whether a stream holds nothing to close: its pipeline starts in memory and no step adds a close handler. From
// anywhere else, a file or another function, it may: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/stream/BaseStream.html
private fun KaSession.holdsNothing(stream: KtExpression): Boolean {
    val steps = pipeline(stream)
    return steps.none { step -> (step as? KtQualifiedExpression)?.selectorName() == "onClose" } && startsInMemory(steps.last())
}

private fun KaSession.startsInMemory(start: KtExpression): Boolean = if (start is KtNameReferenceExpression) {
    // A local val holds what its initializer made.
    val value = localInitializer(start)
    value != null && holdsNothing(value)
} else {
    val call = start.resolveToCall()?.singleFunctionCallOrNull()
    val callableId = call?.symbol?.callableId
    val receiver = call?.dispatchReceiver?.type
    when {
        callableId == null -> false
        callableId.asSingleFqName() in IN_MEMORY_STREAMS -> true
        callableId.asSingleFqName() in CONCATS -> call.valueArgumentMapping.keys.all { argument -> holdsNothing(argument) }
        else -> IN_MEMORY_MEMBERS.any { (names, owner) -> callableId.callableName.asString() in names && receiver?.isSubtypeOf(owner) == true }
    }
}

@OptIn(KaExperimentalApi::class)
private fun KaSession.localInitializer(reference: KtNameReferenceExpression): KtExpression? {
    val local = (reference.resolveSymbol() as? KaLocalVariableSymbol)?.psi as? KtProperty
    return local?.takeUnless { property -> property.isVar }?.initializer
}
