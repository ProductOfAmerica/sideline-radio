package app.sideline.radio.data.api

import app.sideline.radio.core.ContentSource
import app.sideline.radio.core.FRESH_FOR
import app.sideline.radio.data.playoffs.EspnDays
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
import java.io.IOException
import java.net.HttpURLConnection
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** How the content API's answers, and the copies [SavedCopies] keeps of them, are read: a field this build does not know is left alone. */
internal val CONTENT_JSON = Json { ignoreUnknownKeys = true }

private val SOURCES_PATH = sourcesRequest.path.joinToString(separator = "/", prefix = "/")
private val SOURCES_MAX_AGE: Duration = 1.days
private val PODCAST_SHOWS_MAX_AGE: Duration = 6.hours
private val PODCAST_EPISODES_MAX_AGE: Duration = 30.minutes

/** Read-only client for the Varsity Network's content API: plain HTTPS and JSON, with no key, token or login. */
class ContentApi private constructor(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl,
    /** The answers kept on this device, such as the last podcast shows for [savedPodcastShows]. Null keeps none. */
    internal val savedCopies: SavedCopies?,
    private val shared: Shared,
    private val ioDispatcher: CoroutineDispatcher,
    private val defaultDispatcher: CoroutineDispatcher,
) : ContentSource {
    /** ESPN's schedule, by which the lists of games to come leave out the playoff rounds a school did not reach. */
    internal val espn: EspnDays get() = shared.espn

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
    // A copy of this API with one more interceptor, over the same dispatchers and copies: no new wiring choice is made.
    @Suppress("ConstructionOutsideRoot")
    override val revalidating: ContentApi by lazy {
        val revalidate = Interceptor { chain -> chain.proceed(chain.request().newBuilder().header(name = "Cache-Control", value = "max-age=0").build()) }
        ContentApi(client.newBuilder().addInterceptor(revalidate).build(), baseUrl, savedCopies, shared, ioDispatcher = ioDispatcher, defaultDispatcher = defaultDispatcher)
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
        /** Where the last podcast shows are kept for [savedPodcastShows]. Null keeps nothing. */
        savedCopies: SavedCopies? = null,
        /** ESPN's schedule. By default it answers nothing, and every playoff round stays listed. */
        espn: EspnDays = EspnDays { emptyMap() },
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(client, baseUrl, savedCopies, Shared(espn), ioDispatcher = ioDispatcher, defaultDispatcher = defaultDispatcher)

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

    /** The answer to [request], read as [serializer] says. */
    internal suspend fun <T> get(request: ContentRequest, serializer: KSerializer<T>): T {
        val url = urlOf(request)
        return decode(url, getText(url), serializer)
    }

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
            CONTENT_JSON.decodeFromString(serializer, text)
        } catch (failure: SerializationException) {
            // Their format changed. Screens show this like any other failed load.
            throw UnreadableResponse("GET ${url.encodedPath} returned a response this app cannot read", failure)
        }
    }

    // The same answer comes out of the HTTP cache all day. Decoding it again each time the list
    // of schools was first opened (then the Teams tab) left it empty for a moment.
    private suspend fun sourcesFrom(url: HttpUrl, text: String): List<Source> = decodedSources?.takeIf { it.text == text }?.sources
        ?: decode(url, text, serializer<List<Source>>()).distinctBy(Source::sourceUid).also { decodedSources = DecodedSources(text, it) }

    /**
     * The school list the HTTP cache holds, however old, or null when it holds none. Its URL never changes, so
     * the copy [sources] fetched last is there; the cache answers alone, so nothing reaches the network.
     */
    // Null when it cannot be read: as with a saved copy, the screens that need the list fetch it.
    @Suppress("NullForError")
    private suspend fun cachedSources(): List<Source>? {
        val url = urlOf(sourcesRequest)
        return try {
            cachedText(url)?.let { text -> sourcesFrom(url, text) }
        } catch (_: IOException) {
            // As with a saved copy (SavedCopies.read): a copy that cannot be read, or decoded (UnreadableResponse),
            // is no copy. Search's warm-up after launch, Search and a school page fetch the list.
            null
        }
    }

    /** The answer to [url] the HTTP cache holds, however old, or null when it holds none. Nothing reaches the network. */
    private suspend fun cachedText(url: HttpUrl): String? {
        val request = Request.Builder().url(url).header(name = "Accept", value = "application/json").cacheControl(CacheControl.FORCE_CACHE).build()
        return client.newCall(request).executeAsync().use { response ->
            // 504 when the cache holds none (FORCE_CACHE).
            if (response.isSuccessful) withContext(ioDispatcher) { response.body.string() } else null
        }
    }

    /** What this API shares with [revalidating]. */
    private data class Shared(
        val espn: EspnDays,
        /** The school list read last, by either: see [schoolList]. */
        val schoolLists: MutableStateFlow<List<Source>?> = MutableStateFlow(null),
    )

    private data class DecodedSources(val text: String, val sources: List<Source>)
}

/** The answer to [request], read as [T]. */
internal suspend inline fun <reified T> ContentApi.get(request: ContentRequest): T = get(request, serializer<T>())

/** The broadcasts, shows or episodes that answer [request], each once ([withoutRepeats]). */
internal suspend fun ContentApi.list(request: ContentRequest): List<ContentItem> = get<List<ContentItem>>(request).withoutRepeats()

/** One item by its contentUid. The endpoint answers with a single object, not a list. */
suspend fun ContentApi.item(contentUid: String): ContentItem = get(itemRequest(contentUid))

/**
 * Lets the HTTP cache serve content lists for [listMaxAge], by default as long as the catalog counts a list fresh
 * ([FRESH_FOR]), and the school list, which changes rarely, for a day.
 *
 * The API sends an ETag but no Cache-Control, so without this every screen visit would hit the
 * server. Scoped to successful responses from [apiHost] only: another of these, for ESPN's host, keeps the days of its
 * schedule ([ContentApi.espn]).
 */
class ApiFreshnessInterceptor(
    private val apiHost: String,
    private val listMaxAge: Duration = FRESH_FOR,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != HttpURLConnection.HTTP_OK || chain.request().url.host != apiHost) return response
        val url = chain.request().url
        // Lists that change a few times a day are not worth a download on every visit. A pull
        // to refresh still asks the server.
        val maxAge = when {
            url.encodedPath == SOURCES_PATH -> SOURCES_MAX_AGE
            url.queryParameter("type") == ContentType.Podcast.wire -> PODCAST_SHOWS_MAX_AGE
            url.queryParameter("type") == ContentType.PodcastEpisode.wire -> PODCAST_EPISODES_MAX_AGE
            else -> listMaxAge
        }
        return response.newBuilder().header(name = "Cache-Control", value = "max-age=${maxAge.inWholeSeconds}").build()
    }
}
