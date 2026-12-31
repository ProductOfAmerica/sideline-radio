package app.sideline.radio.data.playoffs

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A list waits for the schedule no longer than this, however many days it asks for, and then shows as if ESPN had not been asked. */
private val LONGEST_WAIT: Duration = 2.seconds

/**
 * [EspnDays] from the dated scoreboards ESPN's site reads, under [baseUrl], over [client], whose HTTP cache keeps a day as
 * long as its interceptor for ESPN says (SidelineApp).
 */
class EspnSite(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val longestWait: Duration = LONGEST_WAIT,
) : EspnDays {
    override suspend fun games(days: Set<EspnDay>): Map<EspnDay, List<EspnGame>> = withContext(ioDispatcher) {
        // Each day's time runs from here, also while OkHttp holds its request back for the others'.
        days.map { day -> async { withTimeoutOrNull(longestWait) { gamesOf(day) }?.let { games -> day to games } } }.awaitAll().filterNotNull().toMap()
    }

    // No answer is one of a day's answers (EspnDays.games), whatever the reason: the broadcasts it was asked about stay listed.
    @Suppress("NullForError", "SwallowedException")
    private suspend fun gamesOf(day: EspnDay): List<EspnGame>? = try {
        val json = scoreboard(day)
        withContext(defaultDispatcher) { espnGames(json) }
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    private suspend fun scoreboard(day: EspnDay): String {
        val url = baseUrl.newBuilder()
            .addPathSegments("${day.schedule.path}/scoreboard")
            .addQueryParameter("dates", LocalDate.Formats.ISO_BASIC.format(day.date))
            .addQueryParameter("groups", day.schedule.group.toString())
            .build()
        return client.newCall(Request.Builder().url(url).build()).executeAsync().use { response ->
            if (!response.isSuccessful) throw IOException("GET ${url.encodedPath} returned ${response.code}")
            response.body.string()
        }
    }
}
