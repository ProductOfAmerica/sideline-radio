package app.sideline.radio.core

// Where the live scores reach ESPN's Fastcast socket, as ScoreLink carries the core's steps out.

/**
 * The socket and its checkpoints. Called by [ScoreLink] only, each call in a coroutine of the try it is for, so any
 * number may run at once and each is cancelled when the core drops its try: an implementation stops what it is doing
 * and calls nothing on that try's listener after that returns. Each failure is an IOException whose message says why,
 * as the connection's end or the checkpoint's failure tells it; another exception is a bug, and is not caught.
 */
interface ScoreTransport {
    /**
     * Asks for a host and opens a socket to it, then tells [listener] what happens on it, from any thread. May return
     * before the socket is open: what follows is told through [listener]. Throws an IOException when no host is to be had.
     */
    suspend fun connect(listener: TransportListener)

    /** The checkpoint at [url]. Throws an IOException when it cannot be had. */
    suspend fun checkpoint(url: String): String
}

/** What happens on a socket [ScoreTransport.connect] opened. Called from the transport's threads, in the order things happen on the socket. */
interface TransportListener {
    /** It opened: [socket] is how it is sent to and let go. */
    fun opened(socket: TransportSocket)

    /** The server sent [text], one message. */
    fun message(text: String)

    /** It failed, or the server closed it, as [reason] says. Nothing comes after. */
    fun ended(reason: String)
}

/** A socket open to the server. Called from the [Core]'s loop through [ScoreLink], and safe to call from any thread. None of them throws. */
interface TransportSocket {
    /** Queues [text] to be sent. A socket that has ended drops it. */
    fun send(text: String)

    /** Closes it as the protocol asks, for a connection no longer wanted. */
    fun close()

    /** Lets it go at once, for a connection that failed or opened too late. */
    fun cancel()
}
