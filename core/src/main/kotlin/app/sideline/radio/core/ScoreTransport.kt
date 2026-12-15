package app.sideline.radio.core

// Where the live scores reach ESPN's Fastcast socket, as ScoreLink carries the core's steps out.

/** The socket and its checkpoints. Each failure is an IOException whose message says why, as the connection's end or the checkpoint's failure tells it. */
interface ScoreTransport {
    /** Asks for a host and opens a socket to it, then tells [listener] what happens on it, from any thread. Throws when no host is to be had. */
    suspend fun connect(listener: TransportListener)

    /** The checkpoint at [url]. Throws when it cannot be had. */
    suspend fun checkpoint(url: String): String
}

/** What happens on a socket [ScoreTransport.connect] opened. */
interface TransportListener {
    /** It opened: [socket] is how it is sent to and let go. */
    fun opened(socket: TransportSocket)

    fun message(text: String)

    /** It failed, or the server closed it, as [reason] says. Nothing comes after. */
    fun ended(reason: String)
}

/** A socket open to the server. */
interface TransportSocket {
    fun send(text: String)

    /** Closes it as the protocol asks, for a connection no longer wanted. */
    fun close()

    /** Lets it go at once, for a connection that failed or opened too late. */
    fun cancel()
}
