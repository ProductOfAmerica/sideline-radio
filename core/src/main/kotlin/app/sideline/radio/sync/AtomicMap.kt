package app.sideline.radio.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/** A number that goes up by one at each [next], from any thread, and is never given twice. */
internal class Counter {
    /** How many numbers have been given. */
    val count: Long get() = last.value

    private val last = MutableStateFlow(0L)

    fun next(): Long = last.updateAndGet { it + 1 }
}

/**
 * A map to read and change from any thread: each change is one compare-and-set of a copy, so it suits the few entries
 * (sockets, topics, sports) these hold. Built on [MutableStateFlow], so that :core needs no JVM class for it.
 */
internal class AtomicMap<K : Any, V : Any> {
    private val entries = MutableStateFlow<Map<K, V>>(emptyMap())

    operator fun get(key: K): V? = entries.value[key]

    operator fun set(key: K, value: V) = entries.update { it + (key to value) }

    /** The value [key] had, which is no longer there. */
    fun remove(key: K): V? {
        var removed: V? = null
        entries.update { current ->
            removed = current[key]
            current - key
        }
        return removed
    }

    /** The value of [key], made by [make] and kept if there was none. [make] may run more than once, when two threads ask at once; the value kept is one of them. */
    fun getOrPut(key: K, make: () -> V): V {
        get(key)?.let { return it }
        val made = make()
        return entries.updateAndGet { current -> if (key in current) current else current + (key to made) }.getValue(key)
    }
}
