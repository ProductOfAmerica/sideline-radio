package app.sideline.radio.rules

import java.net.URLEncoder
import kotlin.time.Instant

/**
 * The most of a link a crash's trace takes, encoded. GitHub refuses an address of about 8 KB, and one opened while signed
 * out is carried on inside the sign-in page's address, encoded a second time.
 */
private const val TRACE_IN_LINK = 4000

/** A frame's line is far shorter; an exception's message can be any length. */
private const val MOST_OF_A_LINE = 300

/** More frames of one throwable than [TRACE_IN_LINK] could carry. */
private const val MOST_FRAMES = 60

/** What goes from the end at a time of a trace whose first lines alone do not fit. */
private const val CUT_AT_ONCE = 100

private const val CAUSE = "Caused by: "

/** The app's last crash, kept on the device until it is reported: the build's version name, when, and the stack trace. */
data class Crash(val version: String, val at: Instant, val trace: String)

/** [text] as a part of a link's query. */
// URLEncoder writes a form's "+" for a space; "%20" is a space in any address.
fun linkEncoded(text: String): String = URLEncoder.encode(text, "UTF-8").replace(oldValue = "+", newValue = "%20")

/**
 * [trace], as Throwable prints it, cut to what a link can carry: each throwable's own line, the causes' too, and as many
 * of the first frames of each as fit.
 */
fun cutForLink(trace: String): String {
    val throwables = byThrowable(trace.trimEnd().lines().map { line -> line.take(MOST_OF_A_LINE) })
    var frames = MOST_FRAMES
    var cut = firstFrames(throwables, frames)
    while (frames > 0 && linkEncoded(cut).length > TRACE_IN_LINK) {
        frames--
        cut = firstFrames(throwables, frames)
    }
    // Causes without end: what does not fit goes from the end.
    while (linkEncoded(cut).length > TRACE_IN_LINK) cut = cut.dropLast(CUT_AT_ONCE)
    return cut
}

/** As a file keeps it: the version, the time and then the trace. */
fun Crash.written(): String = "$version\n${at.toEpochMilliseconds()}\n$trace"

/** The crash [written] wrote, or null for a text it did not, as one cut short as the process died. */
// Null for a file that holds no crash, which is as none kept.
@Suppress("NullForError")
fun readCrash(text: String): Crash? {
    val parts = text.split('\n', limit = 3)
    val at = parts.getOrNull(1)?.toLongOrNull() ?: return null
    val trace = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return null
    return Crash(parts.first(), Instant.fromEpochMilliseconds(at), trace)
}

/** The lines of each throwable: the one thrown, then each cause. */
private fun byThrowable(lines: List<String>): List<List<String>> {
    val starts = listOf(0) + lines.indices.filter { index -> index > 0 && lines[index].startsWith(CAUSE) }
    return starts.zip(starts.drop(1) + lines.size) { from, to -> lines.subList(fromIndex = from, toIndex = to) }
}

private fun firstFrames(throwables: List<List<String>>, frames: Int): String = throwables.flatMap { lines -> lines.take(frames + 1) }.joinToString("\n")
