package app.sideline.radio.playback

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Keeps connections open, in the pool [client] shares with the player, to the servers behind what a tap could start. A
 * start then asks for its audio at once: finding the server and shaking hands with it was about a third of the 2 s from a
 * tap to a live stream's sound (Galaxy A16 on Wi-Fi, 2026-12-23).
 *
 * Each server is asked something small that neither starts a stream nor counts as listening to one: a live stream's as
 * often as [askEvery] says. Only the connection its answer leaves open matters.
 */
class WarmConnections(private val client: OkHttpClient, private val askEvery: (server: HttpUrl) -> Duration = ::withinIdleLimit, private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {

    // OkHttp turns a redirected OPTIONS into a GET, which would start the stream.
    private val unredirected = client.newBuilder().followRedirects(false).build()

    /** How many times the device has changed networks. */
    private val networks = MutableStateFlow(0)

    /** Keeps connections to the servers of live streams, by the latest of their [addresses]. Returns only when cancelled. */
    // Not HEAD: img.leanstream.co opens a listener's session for one, as for a GET.
    suspend fun keepToLive(addresses: Flow<Set<String>>): Nothing = keepTo(addresses, askEvery) { stream -> ask("OPTIONS", stream) }

    /**
     * As [keepToLive] for replays and episodes, by [addresses] on the way to them. Their servers are often trackers', which
     * are not to learn what was looked at, or for how long, when nothing is started. So each is asked for its root alone,
     * and only once until there are no [addresses]. Servers that only a redirect or a playlist leads to are not asked.
     */
    suspend fun keepToOnDemand(addresses: Flow<Set<String>>): Nothing = keepTo(addresses, every = { Duration.INFINITE }) { address -> ask("HEAD", address.root) }

    /** The device now uses another network. A connection made over the last one may be dead, which a start would only find out by waiting, so each is made again. */
    fun networkChanged() {
        client.connectionPool.evictAll()
        networks.update { changes -> changes + 1 }
    }

    /** Runs [ask] with one of the latest [addresses] for each server they are at: at once for a server new among them, then as often as [every] says. */
    private suspend fun keepTo(addresses: Flow<Set<String>>, every: (server: HttpUrl) -> Duration, ask: suspend (HttpUrl) -> Unit): Nothing = networks.collectLatest {
        // Begun again on another network, where no server has been asked yet.
        coroutineScope {
            val due = mutableMapOf<HttpUrl, TimeMark>()
            addresses.map(::byServer).distinctUntilChanged().collectLatest { addressAt ->
                // Nothing is asked while none is listed, so the servers may have hung up by the time one is.
                if (addressAt.isEmpty()) due.clear()
                while (addressAt.isNotEmpty()) {
                    addressAt.filterKeys { server -> due[server]?.hasPassedNow() != false }.forEach { (server, address) ->
                        due[server] = TimeSource.Monotonic.markNow() + every(server)
                        // Outside this block, which the next change of the addresses cancels.
                        this@coroutineScope.launch { ask(address) }
                    }
                    delay(addressAt.keys.minOf { server -> due.getValue(server).timeLeft() })
                }
            }
        }
    }

    private suspend fun ask(method: String, address: HttpUrl) = withContext(ioDispatcher) {
        try {
            // The body is left unread: a live server that takes no notice of the method would send its stream without end.
            unredirected.newCall(Request.Builder().url(address).method(method, body = null).build()).executeAsync().close()
        } catch (_: IOException) {
            // A server that cannot be reached is asked again next time, and a start opens its own connection as it always did.
        }
    }
}

/**
 * How often [server] is asked: sooner than it closes an idle connection, which is after 65 s at img.leanstream.co, where
 * most live streams come from, 60 s at podtrac.com, which most episodes go through, 30 s at S3 and 5 s at art19 (measured
 * 2026-12-23).
 */
internal fun withinIdleLimit(server: HttpUrl): Duration = when {
    server.host.endsWith("art19.com") -> 4.seconds
    server.host.endsWith("amazonaws.com") -> 25.seconds
    else -> 45.seconds
}

/** One of [addresses] for each server they are at, by that server's root. */
private fun byServer(addresses: Set<String>): Map<HttpUrl, HttpUrl> = addresses.mapNotNull { address -> address.toHttpUrlOrNull() }.associateBy { url -> url.root }

private val HttpUrl.root: HttpUrl get() = newBuilder().encodedPath("/").query(null).fragment(null).build()

private fun TimeMark.timeLeft(): Duration = -elapsedNow()
