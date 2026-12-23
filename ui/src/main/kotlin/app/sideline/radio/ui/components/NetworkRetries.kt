package app.sideline.radio.ui.components

import app.sideline.radio.core.CoreState
import app.sideline.radio.rules.owedRetry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * One more try, once the network has come back, for each of a screen's own lists that could not load or refresh. The
 * core's catalog counts the returns ([core]); its own lists get theirs from [app.sideline.radio.core.refreshAsNetworkReturns].
 */
internal class NetworkRetries<K>(private val core: StateFlow<CoreState>) {
    private val askedAt = mutableMapOf<K, Int>()

    /** [list] is being asked for. */
    fun asked(list: K) {
        askedAt[list] = core.value.catalog.returns
    }

    /** Whether [list] is owed another try, having [missed] its answer. */
    fun owes(list: K, missed: Boolean): Boolean = askedAt[list]?.let { at -> owedRetry(missed, askedAt = at, returns = core.value.catalog.returns) } == true

    /**
     * For as long as a screen is shown: calls [retry] with what it [shows] now, and again each time that changes or the
     * network comes back, one call at a time. Returns only when cancelled.
     */
    suspend fun <T> whileShown(shows: Flow<T>, retry: suspend (T) -> Unit) {
        combine(shows, core.map { it.catalog.returns }.distinctUntilChanged()) { shown, _ -> shown }.collect { retry(it) }
    }
}
