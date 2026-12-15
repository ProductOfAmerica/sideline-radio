package app.sideline.radio.data.api

import app.sideline.radio.core.ContentSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

private val SOURCES_PATH = sourcesRequest.path.joinToString(separator = "/", prefix = "/")
private const val ONE_DAY_SECONDS = 24 * 60 * 60
private const val PODCAST_SHOWS_SECONDS = 6 * 60 * 60
private const val PODCAST_EPISODES_SECONDS = 30 * 60

/** Read-only client for the Varsity Network's content API: plain HTTPS and JSON, with no key, token or login. */
// The client's own requests and saved copies, and the core's ContentSource, whose lists an interface can only take as members.
@Suppress("TooManyFunctions")
class ContentApi private constructor(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl,
    /** Where the last podcast shows are kept for [savedPodcastShows]. Null keeps nothing. */
    private val savedDir: File?,
    private val shared: Shared,
    private val ioDispatcher: CoroutineDispatcher,
    private val defaultDispatcher: CoroutineDispatcher,
) : ContentSource {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var decodedSources: DecodedSources? = null

    // Pull to refresh, and the listener's week for the reminders.

    /**
     * This API with each request checked with the server, for a pull to refresh. A list the HTTP
     * cache holds goes back with its ETag and the server answers 304 when it has not changed.
     *
     * This is `max-age=0`, not `no-cache`: OkHttp sends a `no-cache` request without the ETag
     * and takes the whole list again (see "Force a Network Response" on [okhttp3.Cache]).
     */
    override val revalidating: ContentApi by lazy {
        val revalidate = Interceptor { chain -> chain.proceed(chain.request().newBuilder().header(name = "Cache-Control", value = "max-age=0").build()) }
        ContentApi(client.newBuilder().addInterceptor(revalidate).build(), baseUrl, savedDir, shared, ioDispatcher = ioDispatcher, defaultDispatcher = defaultDispatcher)
    }

    // Schools listed twice (2026-12-06): which entries are one school is read from the school list, on
    // this device only. The stars need it from the first frame on only while no copy is kept (see Favorites).

    private val lookingInCache = Mutex()
    private var lookedInCache = false

    /**
     * The school list as this process has it: before any is fetched, the copy the HTTP cache holds, looked
     * for once and read with no request ([cachedSources]), or null when there is none; then each list
     * [sources] reads, here or in [revalidating]. Collected from this API, not [revalidating], which would
     * send the look to the server.
     */
    val schoolList: Flow<List<Source>?> = flow {
        lookingInCache.withLock {
            // A list fetched before or while this looks is newer than the cached copy.
            if (!lookedInCache && shared.schoolLists.value == null) cachedSources()?.let { shared.schoolLists.compareAndSet(null, it) }
            lookedInCache = true
        }
        emitAll(shared.schoolLists)
    }

    constructor(
        client: OkHttpClient,
        baseUrl: HttpUrl,
        savedDir: File? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(client, baseUrl, savedDir, Shared(), ioDispatcher = ioDispatcher, defaultDispatcher = defaultDispatcher)

    // The core's catalog.

    override suspend fun today(now: Instant, zone: TimeZone): List<ContentItem> = liveAndUpcoming(now, zone)

    override suspend fun week(now: Instant, zone: TimeZone): Scheduled = upcomingWeek(now, zone)

    // As the reminders have asked for it since 0.3, so that the request and its cached answer stay the same.
    override suspend fun starredWeek(now: Instant, zone: TimeZone, teams: List<String>): Scheduled = upcoming(now, zone, teams.map { team -> ContextFilter(sourceUids = listOf(team)) })

    // Teams and favorites.

    /**
     * Every school and network that broadcasts, in no particular order. The URL never changes, so
     * [ApiFreshnessInterceptor] keeps it for a day and then revalidates it with its ETag.
     */
    override suspend fun sources(): List<Source> {
        val url = urlOf(sourcesRequest)
        val text = getText(url)
        return sourcesFrom(url, text).also { shared.schoolLists.value = it }
    }

    // Null when it cannot be read: a saved copy only stands in until the real request answers.
    @Suppress("NullForError")
    internal suspend fun saved(name: String, maxAgeHours: Int, now: Instant): List<ContentItem>? = withContext(ioDispatcher) {
        val file = savedFile(name)?.takeIf { it.exists() } ?: return@withContext null
        if (now.toEpochMilliseconds() - file.lastModified() > maxAgeHours.toLong().hours.inWholeMilliseconds) return@withContext null
        try {
            json.decodeFromString<List<ContentItem>>(file.readText())
        } catch (_: SerializationException) {
            // Written by an older build with other fields. The real request replaces it.
            null
        } catch (_: IOException) {
            // Gone since it was looked for (the system clears caches when storage runs low)
            // or unreadable. A saved copy only stands in until the real request answers, so
            // one that cannot be read is no copy, and no caller has to handle this.
            null
        }
    }

    /**
     * Keeps [items] as the saved copy [name], and says whether it did. A copy left short reads
     * back as none, in [saved].
     */
    internal suspend fun save(name: String, items: List<ContentItem>): Boolean = withContext(ioDispatcher) {
        val file = savedFile(name) ?: return@withContext false
        try {
            file.writeText(json.encodeToString(items))
            true
        } catch (_: IOException) {
            // As with reading: a copy that cannot be kept (the storage is full) must not cost
            // the listener the answer that just arrived.
            false
        }
    }

    /** The answer to [request], read as [serializer] says. */
    internal suspend fun <T> get(request: ContentRequest, serializer: KSerializer<T>): T {
        val url = urlOf(request)
        return decode(url, getText(url), serializer)
    }

    private fun savedFile(name: String): File? = savedDir?.let { File(it.apply { mkdirs() }, name) }

    /** Where [request] is sent: its path under [baseUrl], then its query, each part encoded here and only here. */
    private fun urlOf(request: ContentRequest): HttpUrl = baseUrl.newBuilder().apply {
        request.path.forEach { segment -> addPathSegment(segment) }
        request.query.forEach { (name, value) -> addQueryParameter(name, value) }
    }.build()

    private suspend fun getText(url: HttpUrl): String {
        val request = Request.Builder().url(url).header(name = "Accept", value = "application/json").build()
        return client.newCall(request).executeAsync().use { response ->
            if (!response.isSuccessful) throw IOException("GET ${url.encodedPath} returned ${response.code}")
            withContext(ioDispatcher) { response.body.string() }
        }
    }

    private suspend fun <T> decode(url: HttpUrl, text: String, serializer: KSerializer<T>): T = withContext(defaultDispatcher) {
        try {
            json.decodeFromString(serializer, text)
        } catch (e: SerializationException) {
            // Their format changed. Screens show this like any other failed load.
            throw UnreadableResponse("GET ${url.encodedPath} returned a response this app cannot read", e)
        }
    }

    // The same answer comes out of the HTTP cache all day. Decoding it again each time the list
    // of schools was first opened (then the Teams tab) left it empty for a moment.
    private suspend fun sourcesFrom(url: HttpUrl, text: String): List<Source> = decodedSources?.takeIf { it.text == text }?.sources
        ?: decode(url, text, serializer<List<Source>>()).also { decodedSources = DecodedSources(text, it) }

    /**
     * The school list the HTTP cache holds, however old, or null when it holds none. Its URL never changes, so
     * the copy [sources] fetched last is there; the cache answers alone, so nothing reaches the network.
     */
    // Null when it cannot be read: as with a saved copy, the screens that need the list fetch it.
    @Suppress("NullForError")
    private suspend fun cachedSources(): List<Source>? {
        val url = urlOf(sourcesRequest)
        val request = Request.Builder().url(url).header(name = "Accept", value = "application/json").cacheControl(CacheControl.FORCE_CACHE).build()
        return try {
            val text = client.newCall(request).executeAsync().use { response ->
                // 504 when the cache holds none (FORCE_CACHE).
                if (!response.isSuccessful) return null
                withContext(ioDispatcher) { response.body.string() }
            }
            sourcesFrom(url, text)
        } catch (_: IOException) {
            // As with a saved copy (saved): a copy that cannot be read, or decoded (UnreadableResponse),
            // is no copy. Search's warm-up after launch, Search and a school page fetch the list.
            null
        }
    }

    /** What this API shares with [revalidating]. */
    private class Shared {
        /** The school list read last, by either: see [schoolList]. */
        val schoolLists = MutableStateFlow<List<Source>?>(null)
    }

    private data class DecodedSources(val text: String, val sources: List<Source>)
}

/** The answer to [request], read as [T]. */
internal suspend inline fun <reified T> ContentApi.get(request: ContentRequest): T = get(request, serializer<T>())

/** One item by its contentUid. The endpoint answers with a single object, not a list. */
suspend fun ContentApi.item(contentUid: String): ContentItem = get(itemRequest(contentUid))

/**
 * Lets the HTTP cache serve content lists for [seconds], and the school list, which changes
 * rarely, for a day.
 *
 * The API sends an ETag but no Cache-Control, so without this every screen visit would hit the
 * server. Scoped to successful responses from [apiHost] only.
 */
class ApiFreshnessInterceptor(
    private val apiHost: String,
    private val seconds: Int = 60,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != HttpURLConnection.HTTP_OK || chain.request().url.host != apiHost) return response
        val url = chain.request().url
        // Lists that change a few times a day are not worth a download on every visit. A pull
        // to refresh still asks the server.
        val maxAge = when {
            url.encodedPath == SOURCES_PATH -> ONE_DAY_SECONDS
            url.queryParameter("type") == "podcast" -> PODCAST_SHOWS_SECONDS
            url.queryParameter("type") == "podcast-episode" -> PODCAST_EPISODES_SECONDS
            else -> seconds
        }
        return response.newBuilder().header(name = "Cache-Control", value = "max-age=$maxAge").build()
    }
}
