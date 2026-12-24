package app.sideline.radio.core

import app.sideline.radio.data.api.Alternate
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.Phase
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SnapshotJsonTest {

    private val json = Json { ignoreUnknownKeys = true }

    /** Live, replays, search and a podcast as the content API answered them, and a broadcast of schools as the school list has them. */
    private val answered: List<ContentItem> = listOf("content-live-saved-1212.json", "content-replays-akron.json", "search-episodes.json")
        .flatMap { name -> json.decodeFromString<List<ContentItem>>(fixture(name)) } +
        json.decodeFromString<ContentItem>(fixture("content-item-podcast.json")) +
        ContentItem(contentUid = "schools", type = "av", publishDate = Instant.parse("2026-12-14T18:00:00Z"), sources = json.decodeFromString<List<Source>>(fixture("sources-tagged.json")))

    @Test
    fun `a list reads back as it was answered`() {
        // So that each field is shown to read back, and not left at its default by every item.
        val held = mapOf<String, (ContentItem) -> Boolean>(
            "parentContentUid" to { it.parentContentUid != null },
            "title" to { it.title != null },
            "expireDate" to { it.expireDate != null },
            "isLive" to { it.isLive },
            "playbackFormats" to { it.playbackFormats.isNotEmpty() },
            "description" to { it.description != null },
            "image" to { it.image?.url != null },
            "contexts" to { it.contexts.isNotEmpty() },
            "alternates' sources" to { item -> item.alternates.any { alternate -> alternate.sources.any { source -> source.colors != null } } },
            "totalEpisodes" to { it.totalEpisodes != null },
            "itunesPodcastId" to { it.itunesPodcastId != null },
            "spotifyPodcastLink" to { it.spotifyPodcastLink != null },
            "parentContent" to { it.parentContent?.image != null },
            "sources' tags, home pages and school ids" to { item -> item.sources.any { source -> source.tags != null && source.homePage != null && source.globalSchoolId != null } },
            "sources' sports" to { item -> item.sources.any { source -> source.sportGlobalShortnames.isNotEmpty() } },
            "game's teams" to { it.game?.opponent?.globalId != null },
            "game's result" to { it.game?.result?.status != null },
            "game's dates" to { item -> item.game?.dateInfo?.let { dates -> dates.startDate != null && dates.startDateTime != null } == true },
            "game's location, channel, tournament and links" to { item -> item.game?.let { game -> game.location != null && game.tv != null && game.tournament != null && game.links?.livestats != null } == true },
        )
        assertEquals("fields no item holds", emptyList<String>(), held.filterValues { holds -> answered.none(holds) }.keys.toList())
        val snapshot = Snapshot(KeptToday(answered, Instant.parse("2026-12-14T18:00:00.123456789Z")))
        assertEquals(snapshot, snapshotFrom(snapshotText(snapshot)))
    }

    @Test
    fun `a broadcast that an earlier build kept twice reads back once`() {
        val savedAt = Instant.parse("2026-12-14T18:00:00Z")
        val written = Snapshot(KeptToday(answered + answered.first(), savedAt))
        assertEquals(Snapshot(KeptToday(answered, savedAt)), snapshotFrom(snapshotText(written)))
    }

    @Test
    fun `the last scores read back as they were held, in every phase`() {
        val start = Instant.parse("2026-12-14T23:00:00Z")
        val games = Phase.entries.mapIndexed { index, phase ->
            FeedEvent(
                uid = "s:40~l:41~e:40$index",
                start = start.plus((index * 3600L).seconds),
                phase = phase,
                shortDetail = "2nd 4:1$index",
                teams = listOf(
                    FeedTeam(id = "2509", location = "Purdue", shortDisplayName = "Purdue", abbreviation = "PUR", score = "$index"),
                    FeedTeam(id = "84", location = "Indiana", shortDisplayName = "Indiana", abbreviation = "IU", score = "0"),
                ),
            )
        }
        val snapshot = Snapshot(scores = mapOf("scoreboard-basketball-mens-college-basketball-50" to LastSeen(games, start.plus(1.milliseconds)), "scoreboard-hockey-mens-college-hockey" to LastSeen(emptyList(), start)))
        assertEquals(snapshot, snapshotFrom(snapshotText(snapshot)))
    }

    @Test
    fun `the reminders' known broadcasts read back as they were answered`() {
        val snapshot = Snapshot(starred = answered)
        assertEquals(snapshot, snapshotFrom(snapshotText(snapshot)))
    }

    @Test
    fun `a game of the live scores that starts far off reads back as it was held`() {
        for (start in listOf("+200000-01-01T00:00:00Z", "+999999999-12-31T23:59:59Z", "-999999999-01-01T00:00:00Z").map(Instant::parse)) {
            val game = FeedEvent(uid = "far", start = start, phase = Phase.Pre, shortDetail = "", teams = emptyList())
            val seen = mapOf("scoreboard-hockey-mens-college-hockey" to LastSeen(listOf(game), Instant.parse("2026-12-14T18:00:00Z")))
            val snapshot = Snapshot(scores = seen, starred = answered, widget = KeptWidget(drawn = seen))
            assertEquals(snapshot, snapshotFrom(snapshotText(snapshot)))
        }
    }

    @Test
    fun `a snapshot an earlier build wrote with times no date can hold is read, with the nearest that one can`() {
        fun broadcastAt(time: Instant) = ContentItem(
            contentUid = "far",
            type = "av",
            publishDate = time,
            expireDate = time,
            game = Game(dateInfo = DateInfo(startDateTime = time)),
            alternates = listOf(Alternate(publishDate = time, expireDate = time)),
        )
        val written = Snapshot(starred = answered + broadcastAt(Instant.parse("+1000000000-01-01T00:00:00Z")))
        val read = Snapshot(starred = answered + broadcastAt(Instant.parse("+999999998-12-31T23:59:59Z")))
        assertEquals(read, snapshotFrom(snapshotText(written)))
    }

    @Test
    fun `none kept reads back as none kept`() {
        assertEquals(Snapshot(), snapshotFrom(snapshotText(Snapshot())))
    }

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
