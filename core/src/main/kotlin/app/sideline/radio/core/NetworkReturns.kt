package app.sideline.radio.core

/**
 * Which reports of a default network watch are of a network that has come back. Registering the watch reports the network
 * that is up, [upAtStart] (null for none), at once: nothing failed for the lack of it. Every report after the first counts,
 * that network's too, as when the device goes back to it. For one thread at a time, as the reports come.
 */
class NetworkReturns<N : Any>(private var upAtStart: N?) {

    /** Whether [network], reported as available, has come back. */
    fun cameBack(network: N): Boolean {
        val back = network != upAtStart
        upAtStart = null
        return back
    }
}
