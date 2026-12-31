package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NewestRelease
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.apkFile
import app.sideline.radio.rules.newerRelease
import app.sideline.radio.rules.releaseApk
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
import java.net.HttpURLConnection.HTTP_OK
import kotlin.time.Instant

/** GitHub's answer for a release is 6.5 KB (2026-12-31). */
private const val MOST_ANSWER_BYTES = 1024L * 1024

// One instance per process, as DataStore requires.
private val Context.releasesStore: DataStore<Preferences> by listenerPreferences("releases")

private val ASKED_AT = longPreferencesKey("asked_at")
private val NEWEST_TAG = stringPreferencesKey("newest_tag")

// What the same answer said of the release's APK, with the tag it is of: an older build of the app writes the tag alone.
private val APK_TAG = stringPreferencesKey("apk_tag")
private val APK_BYTES = longPreferencesKey("apk_bytes")
private val APK_SHA256 = stringPreferencesKey("apk_sha256")

/** The version the listener was last told of. */
private val TOLD = stringPreferencesKey("told")

/**
 * Whether a release newer than this build is out, and what its APK is: GitHub's answer at [newest], asked at most once a
 * day, but for a listener who updates ([askAgain]), and kept in [store]. Nothing about the listener is sent. [installed]
 * gives this build's version name. A failed request, an odd answer and storage that fails all say nothing. From any coroutine.
 */
class Releases internal constructor(
    store: DataStore<Preferences>,
    client: OkHttpClient,
    private val newest: HttpUrl,
    private val installed: () -> String,
    private val clock: Clock,
    private val ioDispatcher: CoroutineDispatcher,
) : NewestRelease {
    private val document = store.asDocument()

    override val newerPublished: Flow<NewerRelease?> = document.data.map(::newerIn).catch { failure -> if (failure is IOException) emit(null) else throw failure }

    private val client = client.stayingOnHttps()

    constructor(context: Context, client: OkHttpClient, newest: HttpUrl, installed: () -> String, clock: Clock, ioDispatcher: CoroutineDispatcher) :
        this(context.releasesStore, client, newest, installed, clock, ioDispatcher)

    override suspend fun askAgain(): NewerRelease? {
        ask()
        return newerPublished.first()
    }

    /** Asks GitHub for the newest release, unless it answered within the last day. */
    // Nothing to say and nothing to do: the next time on screen asks again.
    @Suppress("SwallowedException")
    suspend fun askIfDue() {
        try {
            val askedAt = document.data.first()[ASKED_AT]?.let(Instant::fromEpochMilliseconds)
            if (releaseAskDue(askedAt, clock.now())) ask()
        } catch (unanswered: IOException) {
            return
        }
    }

    /** The version of the newer release the listener has not been told of, which counts as telling them; null when there is none. */
    // Null on failing storage, which says nothing.
    @Suppress("NullForError", "SwallowedException")
    suspend fun claimNews(): String? {
        var news: String? = null
        return try {
            document.edit { preferences ->
                news = newerIn(preferences)?.version?.takeIf { version -> version != preferences[TOLD] }
                news?.let { version -> preferences[TOLD] = version }
            }
            news
        } catch (unwritten: IOException) {
            null
        }
    }

    /** Keeps what GitHub answers now. */
    private suspend fun ask() {
        val now = clock.now()
        val answer = answered()
        document.edit { preferences ->
            preferences[ASKED_AT] = now.toEpochMilliseconds()
            // A refusal and an odd answer keep what was heard before.
            answer?.let(::releaseTag)?.let { tag -> preferences.keep(tag, releaseApk(answer)) }
        }
    }

    private fun newerIn(preferences: Preferences): NewerRelease? {
        val tag = preferences[NEWEST_TAG]
        val apk = if (preferences[APK_TAG] == tag) apkFile(preferences[APK_BYTES], preferences[APK_SHA256]) else null
        return newerRelease(tag, installed = installed())?.let { version -> NewerRelease(version, apk) }
    }

    /** The body GitHub answered with; null for any status but 200: a refusal too is an answer, which names no release. */
    private suspend fun answered(): String? {
        val request = Request.Builder().url(newest).header(name = "Accept", value = "application/vnd.github+json").build()
        return client.newCall(request).executeAsync().use { response ->
            withContext(ioDispatcher) { if (response.code == HTTP_OK) response.body.upTo(MOST_ANSWER_BYTES).string() else null }
        }
    }
}

/** This client, with a redirect from HTTPS to HTTP handed back as the answer, where OkHttp on its own follows it. */
internal fun OkHttpClient.stayingOnHttps(): OkHttpClient = newBuilder().followSslRedirects(false).build()

/** Keeps [tag] as the newest, and [apk] as what the same answer says of its APK, or that it says nothing the app can go by. */
private fun MutablePreferences.keep(tag: String, apk: ApkFile?) {
    this[NEWEST_TAG] = tag
    if (apk == null) {
        listOf(APK_TAG, APK_BYTES, APK_SHA256).forEach { key -> remove(key) }
    } else {
        this[APK_TAG] = tag
        this[APK_BYTES] = apk.bytes
        this[APK_SHA256] = apk.sha256
    }
}
