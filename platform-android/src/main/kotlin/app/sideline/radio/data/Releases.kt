package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.sideline.radio.core.Clock
import app.sideline.radio.rules.newerRelease
import app.sideline.radio.rules.releaseAskDue
import app.sideline.radio.rules.releaseTag
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.IOException
import kotlin.time.Instant

// One instance per process, as DataStore requires.
private val Context.releasesStore: DataStore<Preferences> by listenerPreferences("releases")

private val ASKED_AT = longPreferencesKey("asked_at")
private val NEWEST_TAG = stringPreferencesKey("newest_tag")

/** The version the listener was last told of. */
private val TOLD = stringPreferencesKey("told")

/**
 * Whether a release newer than this build is out: GitHub's answer at [newest], asked at most once a day and kept in
 * [store]. Nothing about the listener is sent. [installed] gives this build's version name. A failed request, an odd
 * answer and storage that fails all say nothing. From any coroutine.
 */
class Releases internal constructor(
    store: DataStore<Preferences>,
    private val client: OkHttpClient,
    private val newest: HttpUrl,
    private val installed: () -> String,
    private val clock: Clock,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private val document = store.asDocument()

    /** The newer release's version, as "0.7.0", or null while there is none. */
    val newer: Flow<String?> = document.data.map(::newerIn).catch { failure -> if (failure is IOException) emit(null) else throw failure }

    constructor(context: Context, client: OkHttpClient, newest: HttpUrl, installed: () -> String, clock: Clock, ioDispatcher: CoroutineDispatcher) :
        this(context.releasesStore, client, newest, installed, clock, ioDispatcher)

    /** Asks GitHub for the newest release, unless it answered within the last day. */
    // Nothing to say and nothing to do: the next time on screen asks again.
    @Suppress("SwallowedException")
    suspend fun askIfDue() {
        try {
            val now = clock.now()
            val askedAt = document.data.first()[ASKED_AT]?.let(Instant::fromEpochMilliseconds)
            if (!releaseAskDue(askedAt, now)) return
            val answer = answered()
            document.edit { preferences ->
                preferences[ASKED_AT] = now.toEpochMilliseconds()
                // An odd answer keeps what was heard before.
                releaseTag(answer)?.let { tag -> preferences[NEWEST_TAG] = tag }
            }
        } catch (unanswered: IOException) {
            return
        }
    }

    /** The newer release the listener has not been told of, which counts as telling them; null when there is none. */
    // Null on failing storage, which says nothing.
    @Suppress("NullForError", "SwallowedException")
    suspend fun claimNews(): String? {
        var news: String? = null
        return try {
            document.edit { preferences ->
                news = newerIn(preferences)?.takeIf { version -> version != preferences[TOLD] }
                news?.let { version -> preferences[TOLD] = version }
            }
            news
        } catch (unwritten: IOException) {
            null
        }
    }

    private fun newerIn(preferences: Preferences): String? = newerRelease(tag = preferences[NEWEST_TAG], installed = installed())

    /** The body GitHub answered with, whatever its status: a refusal too is an answer, which names no release. */
    private suspend fun answered(): String {
        val request = Request.Builder().url(newest).header(name = "Accept", value = "application/vnd.github+json").build()
        return client.newCall(request).executeAsync().use { response -> withContext(ioDispatcher) { response.body.string() } }
    }
}
