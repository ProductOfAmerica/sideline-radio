package app.sideline.radio.playback

import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.KeptToday
import app.sideline.radio.core.Snapshot
import app.sideline.radio.core.Switches
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

private val JSON = Json { ignoreUnknownKeys = true }

/** What a car's play by id plays when the item's record cannot be fetched. */
class LibraryPlayableTest {

    @get:Rule
    val folder = TemporaryFolder()

    // Library reads the system clock, so the broadcast is made open around it: Liberty's, from content-live-two.json.
    private val now = kotlin.time.Clock.System.now()
    private val onAir: ContentItem = JSON
        .decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-two.json")).readText())
        .first()
        .copy(publishDate = now - 1.hours, expireDate = now + 2.hours)

    /** No server answers: the address of one stopped, as a phone with no network finds none. */
    private val offline: ContentApi = ContentApi(OkHttpClient(), MockWebServer().use { server -> server.start().let { server.url("/") } })

    @Test
    fun `a broadcast in today's list plays from the catalog's copy when its record cannot be fetched`() = runTest {
        val core = Core(Clock { kotlin.time.Clock.System.now() }, backgroundScope) {}
        core.readIn()

        val picked = checkNotNull(library(core).playable(onAir.contentUid))

        assertEquals(onAir.contentUid, picked.item.id)
        assertEquals(onAir.facts(), picked.facts)
    }

    @Test
    fun `an id today's list does not hold fails as the fetch did`() = runTest {
        val core = Core(Clock { kotlin.time.Clock.System.now() }, backgroundScope) {}
        core.readIn()

        val failure = runCatching { library(core).playable("not:in-today") }.exceptionOrNull()

        assertTrue("$failure", failure is IOException)
    }

    private fun library(core: Core) = Library(offline, core, ArtworkAddresses(folder.root.resolve("artwork.key")))

    private fun Core.readIn() {
        post(CoreEvent.SnapshotRead(Snapshot(today = KeptToday(listOf(onAir), savedAt = now - 1.minutes))))
        post(CoreEvent.StarsRead(emptySet()))
        post(CoreEvent.SwitchesRead(Switches(scores = false, tipOffReminders = true)))
    }
}
