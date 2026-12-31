package app.sideline.radio.data.playoffs

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A list waits for the schedule no longer than this, however many days it asks for, and then shows as if ESPN had not been
 * asked. An answer took 0.8 to 1.2 s on a phone just started, over Wi-Fi (Galaxy A16, a debug build, 2026-12-31).
 */
private val LONGEST_WAIT: Duration = 3.seconds

private const val TAG = "Espn"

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
    /** Told why a day has no answer, which no list shows. */
    private val onNoAnswer: (EspnDay, Exception) -> Unit = { _, _ -> },
) : EspnDays {
    override suspend fun games(days: Set<EspnDay>): Map<EspnDay, List<EspnGame>> = withContext(ioDispatcher) {
        // Each day's time runs from here, also while OkHttp holds its request back for the others'.
        days.map { day -> async { gamesOf(day)?.let { games -> day to games } } }.awaitAll().filterNotNull().toMap()
    }

    // No answer is one of a day's answers (EspnDays.games), whatever the reason: the broadcasts it was asked about stay listed.
    @Suppress("NullForError")
    private suspend fun gamesOf(day: EspnDay): List<EspnGame>? = try {
        withTimeout(longestWait) {
            val json = scoreboard(day)
            withContext(defaultDispatcher) { espnGames(json) }
        }
    } catch (tooSlow: TimeoutCancellationException) {
        onNoAnswer(day, tooSlow)
        null
    } catch (failure: IOException) {
        onNoAnswer(day, failure)
        null
    } catch (unreadable: SerializationException) {
        onNoAnswer(day, unreadable)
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

/** Logs why ESPN gave no answer for [day]: [EspnSite]'s onNoAnswer. */
fun logNoAnswer(day: EspnDay, reason: Exception) {
    Log.w(TAG, "no answer for ${day.schedule} on ${day.date}: $reason")
}
