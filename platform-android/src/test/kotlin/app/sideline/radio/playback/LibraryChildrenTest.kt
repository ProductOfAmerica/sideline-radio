package app.sideline.radio.playback

import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.data.api.ContentApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Instant

private const val SHOW = """{"contentUid":"oas:show","type":"podcast","title":"The show","publishDate":"2026-12-01T00:00:00Z"}"""

/** What a browser of the library is given for a folder. */
class LibraryChildrenTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val clock = Clock { Instant.parse("2026-12-04T22:00:00Z") }

    @Test
    fun `an episode with an empty id is left out and the others stay`() = runTest {
        val episodes = "[${episode(id = "")},${episode(id = "oas:episode")}]"
        // Answered before any connection: the show by its path, and its episodes by their query.
        val answers = Interceptor { chain ->
            val url = chain.request().url
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body((if (url.encodedPath.endsWith("oas:show")) SHOW else episodes).toResponseBody())
                .build()
        }
        val api = ContentApi(OkHttpClient.Builder().addInterceptor(answers).build(), "http://127.0.0.1/".toHttpUrl())
        val library = Library(api, Core(clock, backgroundScope) {}, history = flowOf(emptyList()), artwork = ArtworkAddresses(folder.root.resolve("artwork.key")), clock = clock)

        assertEquals(listOf("oas:episode"), library.children("show/oas:show").map { item -> item.mediaId })
    }

    private fun episode(id: String): String = """{"contentUid":"$id","type":"podcast-episode","title":"An episode","publishDate":"2026-12-02T00:00:00Z","playbackFormats":{"mp3":"http://127.0.0.1/audio.mp3"}}"""
}
