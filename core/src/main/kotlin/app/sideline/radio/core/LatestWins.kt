package app.sideline.radio.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Runs fetches in [scope], at most one at a time for each key: a fetch for a key cancels the one under way for it, so
 * only the latest fetch for a key shows what it brought, and an older answer cannot land after a newer one. Fetches
 * for different keys leave each other alone. Called from one thread only: a view model's main thread, or the [Core]'s
 * loop.
 */
class LatestWins<K>(private val scope: CoroutineScope) {
    private val running = mutableMapOf<K, Job>()

    /**
     * Cancels the fetch under way for [key], then runs [fetch] in its place and [show]s what it brings, unless a newer
     * fetch for [key] or [cancel] cancelled it first. Returns the run, which ends once [show] has.
     */
    fun <T> run(key: K, fetch: suspend () -> T, show: suspend (T) -> Unit): Job {
        cancel(key)
        return scope.launch {
            val answer = fetch()
            // A fetch can finish without suspending again after it was cancelled (one that ignores cancellation, or a
            // scope on more than one thread): its answer is dropped all the same.
            ensureActive()
            show(answer)
        }.also { running[key] = it }
    }

    /** Cancels the fetch under way for [key], if there is one. */
    fun cancel(key: K) {
        running.remove(key)?.cancel()
    }
}
