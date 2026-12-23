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
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// Enough of a playlist to reach the first address in it: JW Player's are 274 bytes.
private const val PLAYLIST_BYTES = 16L * 1024

/**
 * Keeps connections open, in the pool [client] shares with the player, to the servers behind what a tap could start. A
 * start then asks for its audio at once: finding the server and shaking hands with it was about a third of the 2 s from a
 * tap to a live stream's sound (Galaxy A16 on Wi-Fi, 2026-12-23).
 *
 * Each server is asked, as often as [askEvery] says, something small that neither starts a stream nor counts as listening
 * to one. Only the connection its answer leaves open matters.
 */
class WarmConnections(private val client: OkHttpClient, private val askEvery: (server: HttpUrl) -> Duration = ::withinIdleLimit, private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {

    // OkHttp turns a redirected OPTIONS into a GET, which would start the stream.
    private val unredirected = client.newBuilder().followRedirects(false).build()

    /** How many times the device has changed networks. */
    private val networks = MutableStateFlow(0)

    /** Keeps connections to the servers of live streams, by the latest of their [addresses]. Returns only when cancelled. */
    // Not HEAD: img.leanstream.co opens a listener's session for one, as for a GET.
    suspend fun keepToLive(addresses: Flow<Set<String>>): Nothing = keepTo(addresses) { stream -> unredirected.ask("OPTIONS", stream) }

    /**
     * As [keepToLive] for replays and episodes, by [addresses] on the way to them, and to the servers that their playlists
     * and redirects lead on to. Those are found by following one address of each server, and asked as often as it is.
     */
    suspend fun keepToOnDemand(addresses: Flow<Set<String>>): Nothing = keepTo(addresses) { address ->
        val audio = if (address.isPlaylist) firstNamedIn(address) else address
        if (audio != null) client.ask("HEAD", audio)
    }

    /** The device now uses another network. A connection made over the last one may be dead, which a start would only find out by waiting, so each is made again. */
    fun networkChanged() {
        client.connectionPool.evictAll()
        networks.update { changes -> changes + 1 }
    }

    /** Runs [ask] with one of the latest [addresses] for each server they are at: at once for a server new among them, then as often as [askEvery] says. */
    private suspend fun keepTo(addresses: Flow<Set<String>>, ask: suspend (HttpUrl) -> Unit): Nothing = networks.collectLatest {
        // Begun again on another network, where no server has been asked yet.
        coroutineScope {
            val due = mutableMapOf<HttpUrl, TimeMark>()
            addresses.map(::byServer).distinctUntilChanged().collectLatest { addressAt ->
                // Nothing is asked while none is listed, so the servers may have hung up by the time one is.
                if (addressAt.isEmpty()) due.clear()
                while (addressAt.isNotEmpty()) {
                    addressAt.filterKeys { server -> due[server]?.hasPassedNow() != false }.forEach { (server, address) ->
                        due[server] = TimeSource.Monotonic.markNow() + askEvery(server)
                        // Outside this block, which the next change of the addresses cancels.
                        this@coroutineScope.launch { ask(address) }
                    }
                    delay(addressAt.keys.minOf { server -> due.getValue(server).timeLeft() })
                }
            }
        }
    }

    /** The first address in the [playlist], where its audio is. Null when it names none or cannot be had. */
    private suspend fun firstNamedIn(playlist: HttpUrl): HttpUrl? = client.answerTo("GET", playlist) { response ->
        val first = response.peekBody(PLAYLIST_BYTES).use { body -> body.string() }.lineSequence().firstOrNull { line -> line.isNotBlank() && !line.startsWith("#") }
        // Against where the playlist came from in the end, as the player reads it.
        first?.let(response.request.url::resolve)
    }

    private suspend fun OkHttpClient.ask(method: String, address: HttpUrl) {
        // The body is left unread: a live server that takes no notice of the method would send its stream without end.
        answerTo(method, address) { }
    }

    /** What [read] makes of a good answer to [method] at [address]. Null for any other answer, and for none. */
    // A server that cannot be reached is asked again next time, and a start opens its own connection as it always did.
    @Suppress("NullForError", "SwallowedException")
    private suspend fun <T> OkHttpClient.answerTo(method: String, address: HttpUrl, read: (Response) -> T): T? = withContext(ioDispatcher) {
        try {
            newCall(Request.Builder().url(address).method(method, body = null).build()).executeAsync().use { response -> if (response.isSuccessful) read(response) else null }
        } catch (unreachable: IOException) {
            null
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

private val HttpUrl.isPlaylist: Boolean get() = encodedPath.endsWith(".m3u8", ignoreCase = true)

private fun TimeMark.timeLeft(): Duration = -elapsedNow()
