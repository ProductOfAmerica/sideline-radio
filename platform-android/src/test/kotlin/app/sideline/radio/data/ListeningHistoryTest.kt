package app.sideline.radio.data

import androidx.datastore.core.CorruptionException
import app.sideline.radio.core.Resumable
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.playback.loaded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The listening history's rules: what is kept, how much, where an item resumes, what the card lists, and the stored file. */
class ListeningHistoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2026-12-06T21:30:00Z")

    private val replay = ListenedItem.Replay(
        home = ReplayTeam(name = "Texas Tech", logoUrl = "https://example.com/ttu.png"),
        away = ReplayTeam(name = "Utah", logoUrl = "https://example.com/utah.png"),
        title = "Texas Tech vs. Utah",
        sport = "Football",
    )

    private val episode = ListenedItem.Episode(title = "Defend the Block 421 - Louisville Recap", show = "Defend the Block", artworkUrl = "https://example.com/dtb.png")

    /** A three-hour replay, ten minutes in, ready. */
    private val playing = PlayerSnapshot(
        id = "replay",
        isLive = false,
        item = replay,
        seekable = true,
        position = 10.minutes,
        length = 3.hours,
        phase = ItemPhase.Open,
    )

    @Test
    fun `what is kept of the player at a moment`() {
        val cases = listOf(
            Case("a replay ten minutes in", playing, kept(Progress.Unfinished(600_000))),
            Case("an episode", playing.copy(id = "episode", item = episode), kept(Progress.Unfinished(600_000), item = episode, id = "episode")),
            Case("a live broadcast, whatever else is true", playing.copy(isLive = true), null),
            Case("an item that cannot seek, so could not resume", playing.copy(seekable = false), null),
            Case("an on-demand item played with no description", playing.copy(item = null), null),
            Case("an item not ready since it was set: its zero is not the listener's", playing.copy(phase = ItemPhase.Opening, position = Duration.ZERO), null),
            Case("an item the listener sought back to its start", playing.copy(position = Duration.ZERO), kept(Progress.Unfinished(0))),
            Case("half a minute left", playing.copy(position = 10_770_000.milliseconds), kept(Progress.Unfinished(10_770_000))),
            Case("less than half a minute left", playing.copy(position = 10_770_001.milliseconds), kept(Progress.Finished)),
            Case("played to its end", playing.copy(phase = ItemPhase.Ended, position = 3.hours), kept(Progress.Finished)),
            Case("a length the player does not know", playing.copy(length = null), kept(Progress.Unfinished(600_000), length = null)),
        )
        for (case in cases) assertEquals(case.name, case.expected, listenedFrom(case.snapshot, now))
    }

    @Test
    fun `an item is opening until it is ready, and a seek takes an ended item back in`() {
        val cases = listOf(
            Triple(ItemPhase.Opening, PhaseEvent.Ready, ItemPhase.Open),
            Triple(ItemPhase.Opening, PhaseEvent.Sought, ItemPhase.Opening),
            Triple(ItemPhase.Opening, PhaseEvent.Ended, ItemPhase.Ended),
            Triple(ItemPhase.Open, PhaseEvent.Ready, ItemPhase.Open),
            Triple(ItemPhase.Open, PhaseEvent.Sought, ItemPhase.Open),
            Triple(ItemPhase.Open, PhaseEvent.Ended, ItemPhase.Ended),
            Triple(ItemPhase.Ended, PhaseEvent.Sought, ItemPhase.Open),
            Triple(ItemPhase.Ended, PhaseEvent.Ready, ItemPhase.Open),
            Triple(ItemPhase.Ended, PhaseEvent.Ended, ItemPhase.Ended),
        )
        for ((before, event, after) in cases) assertEquals("$before then $event", after, before.after(event))
    }

    @Test
    fun `a seek plays an item again only when it had ended and the player is still told to play`() {
        assertTrue(seekPlaysAgain(ItemPhase.Ended, playWhenReady = true))
        assertFalse("paused: a press of play follows, and is heard", seekPlaysAgain(ItemPhase.Ended, playWhenReady = false))
        assertFalse(seekPlaysAgain(ItemPhase.Open, playWhenReady = true))
        assertFalse(seekPlaysAgain(ItemPhase.Opening, playWhenReady = true))
    }

    @Test
    fun `the newest entry comes first, an item has one entry, and past thirty the oldest goes`() {
        var history = History()
        for (number in 1..30) history = history.with(kept(Progress.Unfinished(number * 1_000L), id = "item$number"))
        assertEquals(30, history.entries.size)
        assertEquals("item30", history.entries.first().id)
        assertEquals("item1", history.entries.last().id)

        history = history.with(kept(Progress.Unfinished(1_000), id = "item31"))
        assertEquals(30, history.entries.size)
        assertEquals(listOf("item31", "item30"), history.entries.take(2).map { it.id })
        assertEquals("item2", history.entries.last().id)

        // Played again: moved to the front with its new position, and nothing else goes.
        history = history.with(kept(Progress.Unfinished(99_000), id = "item10"))
        assertEquals(30, history.entries.size)
        assertEquals(kept(Progress.Unfinished(99_000), id = "item10"), history.entries.first())
        assertEquals(1, history.entries.count { it.id == "item10" })
        assertEquals("item2", history.entries.last().id)
    }

    @Test
    fun `a write keeps an unacknowledged reset`() {
        val history = History(reset = Reset.Unacknowledged).with(kept(Progress.Finished))
        assertEquals(Reset.Unacknowledged, history.reset)
    }

    @Test
    fun `where an item starts when it is played`() {
        assertNull("no entry: its own start", resumeAt(isLive = false, entry = null))
        assertNull("finished: from its start again", resumeAt(isLive = false, entry = kept(Progress.Finished)))
        assertEquals("five seconds before where the listener stopped", 595.seconds, resumeAt(isLive = false, entry = kept(Progress.Unfinished(600_000))))
        assertEquals("never before the start", Duration.ZERO, resumeAt(isLive = false, entry = kept(Progress.Unfinished(3_000))))
        assertNull("a live broadcast never resumes", resumeAt(isLive = true, entry = kept(Progress.Unfinished(600_000))))
    }

    @Test
    fun `the card lists the three unfinished entries played last, the most recently played first`() {
        val newest = kept(Progress.Unfinished(1_000), id = "newest")
        val finished = kept(Progress.Finished, id = "finished")
        val oldest = kept(Progress.Unfinished(2_000), id = "oldest", item = episode)

        assertEquals(listOf(InProgress(newest, 1.seconds), InProgress(oldest, 2.seconds)), inProgress(listOf(newest, finished, oldest)))
        assertTrue(inProgress(listOf(finished)).isEmpty())

        // Five unfinished and one finished, written as the service writes them: the store keeps all six.
        var history = History()
        for (number in 1..5) history = history.with(kept(Progress.Unfinished(number * 1_000L), id = "item$number"))
        history = history.with(kept(Progress.Finished, id = "done"))
        assertEquals(6, history.entries.size)
        assertEquals(listOf("item5", "item4", "item3"), inProgress(history.entries).map { it.entry.id })

        // item4 played to its end: the next unfinished one, kept all along, takes its place.
        history = history.with(kept(Progress.Finished, id = "item4"))
        assertEquals(6, history.entries.size)
        assertEquals(listOf("item5", "item3", "item2"), inProgress(history.entries).map { it.entry.id })
    }

    @Test
    fun `what the rows say was heard of each item kept`() {
        val entries = listOf(
            kept(Progress.Unfinished(2.hours.inWholeMilliseconds), id = "part"),
            kept(Progress.Finished, id = "whole", length = null),
            kept(Progress.Unfinished(1_000), id = "length unknown", length = null),
        )
        assertEquals(mapOf("part" to HeardSoFar.Part(fraction = 2f / 3f, left = 1.hours), "whole" to HeardSoFar.Whole), heardOf(entries))
    }

    @Test
    fun `a live broadcast is kept once ready, until a replay or an episode is recorded, and survives the file`() {
        val item = loaded("live", isLive = true, title = "Iowa v Liberty", subtitle = "Men's basketball").copy(endsAt = now + 2.hours)
        val live = LastLive(id = "live", title = "Iowa v Liberty", subtitle = "Men's basketball", artworkUrl = null, endsAt = now + 2.hours)
        assertEquals(live, liveHeard(item, ItemPhase.Open))
        assertEquals(live, liveHeard(item, ItemPhase.Ended))
        assertNull(liveHeard(item, ItemPhase.Opening))
        assertNull(liveHeard(item.copy(isLive = false), ItemPhase.Open))
        assertNull(liveHeard(null, ItemPhase.Open))

        val stored = History(live = live)
        assertEquals(stored, decodeHistory(encodeHistory(stored)))
        assertNull(stored.with(kept(Progress.Unfinished(1_000))).live)
    }

    @Test
    fun `a removed item is listed no more and keeps its place and position until put back`() {
        val history = History(entries = listOf(kept(Progress.Unfinished(1_000), id = "first"), kept(Progress.Unfinished(2_000), id = "second")))

        val removed = history.listing("second", removed = true)
        assertEquals(listOf("first"), inProgress(removed.entries).map { it.entry.id })
        assertEquals(listOf("first", "second"), removed.entries.map { it.id })
        assertEquals("not marked heard", history.entries[1].progress, removed.entries[1].progress)
        assertEquals(history, removed.listing("second", removed = false))

        // The service writes where it plays: it stays removed.
        val written = removed.with(kept(Progress.Unfinished(9_000), id = "second"))
        assertEquals(listOf("first"), inProgress(written.entries).map { it.entry.id })
        assertEquals(Progress.Unfinished(9_000), written.entries.first().progress)

        assertEquals("an item with no entry changes nothing", history, history.listing("third", removed = true))
    }

    @Test
    fun `a removed entry survives the file, and one not removed is stored without the key`() {
        val stored = History(entries = listOf(kept(Progress.Unfinished(1_000))))
        val removed = stored.listing("replay", removed = true)
        assertEquals(removed, decodeHistory(encodeHistory(removed)))
        assertTrue("\"removed\":true" in encodeHistory(removed).decodeToString())
        assertTrue("removed" !in encodeHistory(stored).decodeToString())
    }

    @Test
    fun `clearing forgets the live broadcast too`() = runTest {
        val store = testDataStore(HistorySerializer, folder.newFile("listening_history.json").apply { delete() }, scope = backgroundScope)
        val history = ListeningHistory(store, backgroundScope)
        store.updateData { History(entries = listOf(kept(Progress.Unfinished(1_000))), live = LastLive("live")) }

        val undo = history.clear()

        assertEquals(Resumable(live = null, onDemand = null), history.resumable())
        undo()
        assertEquals(Resumable(LastLive("live"), kept(Progress.Unfinished(1_000))), history.entries.first { it.isNotEmpty() }.let { history.resumable() })
    }

    @Test
    fun `undoing a clearing puts back what it took, beside what was recorded since`() {
        val cleared = History(entries = listOf(kept(Progress.Unfinished(1_000), id = "a"), kept(Progress.Finished, id = "b")), live = LastLive("live"))
        assertEquals(cleared, History().restoring(cleared))

        val since = History().with(kept(Progress.Unfinished(9_000), id = "b"))
        val restored = since.restoring(cleared)
        assertEquals(listOf("b", "a"), restored.entries.map { it.id })
        assertEquals("the newer position stays", Progress.Unfinished(9_000), restored.entries.first().progress)
        assertNull("the live broadcast was not played last", restored.live)

        val written = since.restoring(cleared.listing("b", removed = true))
        assertEquals("one removed before the clearing stays removed", listOf(true, false), written.entries.map { it.removed })
        assertEquals(Progress.Unfinished(9_000), written.entries.first().progress)

        val full = History(entries = (1..MAX_ENTRIES).map { kept(Progress.Finished, id = "old$it") })
        assertEquals(listOf("b", "old1"), since.restoring(full).entries.take(2).map { it.id })
        assertEquals(MAX_ENTRIES, since.restoring(full).entries.size)
    }

    @Test
    fun `the stored file, byte for byte`() {
        val stored = History(entries = listOf(kept(Progress.Unfinished(2_460_000)), kept(Progress.Finished, length = null, item = episode, id = "episode")))
        val expected = """{"format":1,"entries":[""" +
            """{"id":"replay","item":{"type":"replay","home":{"name":"Texas Tech","logoUrl":"https://example.com/ttu.png"},""" +
            """"away":{"name":"Utah","logoUrl":"https://example.com/utah.png"},"title":"Texas Tech vs. Utah","sport":"Football","color":null},""" +
            """"progress":{"type":"unfinished","positionMs":2460000},"lengthMs":10800000,"lastPlayed":"2026-12-06T21:30:00Z"},""" +
            """{"id":"episode","item":{"type":"episode","title":"Defend the Block 421 - Louisville Recap","show":"Defend the Block",""" +
            """"artworkUrl":"https://example.com/dtb.png","color":null},"progress":{"type":"finished"},"lengthMs":null,"lastPlayed":"2026-12-06T21:30:00Z"}],""" +
            """"reset":"None"}"""
        assertEquals(expected, encodeHistory(stored).decodeToString())
        assertEquals(stored, decodeHistory(encodeHistory(stored)))
    }

    @Test
    fun `a file without the keys that have defaults, or with keys this build does not know, is read`() {
        val bare = """{"entries":[{"id":"episode","item":{"type":"episode","title":"T","show":null,"artworkUrl":null},""" +
            """"progress":{"type":"unfinished","positionMs":5000},"lengthMs":60000,"lastPlayed":"2026-12-06T21:30:00Z"}]}"""
        val read = decodeHistory(bare.encodeToByteArray())
        assertEquals(FORMAT, read.format)
        assertEquals(Reset.None, read.reset)
        assertEquals(Progress.Unfinished(5_000), read.entries.single().progress)

        val later = """{"format":1,"entries":[],"reset":"Unacknowledged","device":"phone"}"""
        assertEquals(History(entries = emptyList(), reset = Reset.Unacknowledged), decodeHistory(later.encodeToByteArray()))
    }

    @Test
    fun `a record kept before items had a color is read with none, and a color survives the file`() {
        // As a build before the color wrote it: no color key in either kind of item.
        val before = """{"format":1,"entries":[""" +
            """{"id":"replay","item":{"type":"replay","home":{"name":"Texas Tech","logoUrl":null},"away":null,"title":"Texas Tech","sport":null},""" +
            """"progress":{"type":"unfinished","positionMs":5000},"lengthMs":60000,"lastPlayed":"2026-12-06T21:30:00Z"},""" +
            """{"id":"episode","item":{"type":"episode","title":"T","show":null,"artworkUrl":null},""" +
            """"progress":{"type":"unfinished","positionMs":5000},"lengthMs":60000,"lastPlayed":"2026-12-06T21:30:00Z"}],"reset":"None"}"""
        val read = decodeHistory(before.encodeToByteArray())
        assertEquals(listOf("replay", "episode"), read.entries.map { it.id })
        assertTrue(read.entries.all { it.item.color == null })

        val red = ArgbColor(0xFFCC0000.toInt())
        for (colored in listOf(replay.copy(color = red), episode.copy(color = red))) {
            val stored = History(entries = listOf(kept(Progress.Unfinished(5_000), item = colored)))
            // The whole item, as the extras' round trip checked it before ecf6c0b removed that codec.
            assertEquals(colored, decodeHistory(encodeHistory(stored)).entries.single().item)
            assertTrue("kept as the int a build before ArgbColor wrote", "\"color\":${red.argb}" in encodeHistory(stored).decodeToString())
        }
    }

    @Test
    fun `a replay that names no school is kept with no home name, and one an earlier build kept with an empty name is read as it was`() {
        // As builds before the name could be null kept a replay of a broadcast that named no school.
        val before = """{"format":1,"entries":[""" +
            """{"id":"replay","item":{"type":"replay","home":{"name":"","logoUrl":null},"away":{"name":"Utah","logoUrl":null},"title":"Texas Tech vs. Utah","sport":"Football","color":null},""" +
            """"progress":{"type":"unfinished","positionMs":5000},"lengthMs":60000,"lastPlayed":"2026-12-06T21:30:00Z"}],"reset":"None"}"""
        val earlier = ListenedItem.Replay(home = ReplayTeam(name = "", logoUrl = null), away = ReplayTeam(name = "Utah", logoUrl = null), title = "Texas Tech vs. Utah", sport = "Football")
        assertEquals(earlier, decodeHistory(before.encodeToByteArray()).entries.single().item)

        val noSchool = replay.copy(home = ReplayTeam(name = null, logoUrl = null))
        val stored = History(entries = listOf(kept(Progress.Unfinished(5_000), item = noSchool)))
        assertTrue("""{"type":"replay","home":{"name":null,"logoUrl":null},""" in encodeHistory(stored).decodeToString())
        assertEquals(noSchool, decodeHistory(encodeHistory(stored)).entries.single().item)
    }

    @Test
    fun `a damaged file cannot be read`() {
        val damaged = listOf(
            "" to "empty",
            """{"format":1,"entries":[{"id":"x"""" to "cut short",
            "\u0000\u0001garbage" to "not JSON",
            """{"entries":[{"item":{"type":"episode","title":"T","show":null,"artworkUrl":null},"progress":{"type":"finished"},"lengthMs":null,"lastPlayed":"2026-12-06T21:30:00Z"}]}""" to "an entry without its id",
            """{"entries":[{"id":"x","item":{"type":"video","title":"T"},"progress":{"type":"finished"},"lengthMs":null,"lastPlayed":"2026-12-06T21:30:00Z"}]}""" to "a kind this build does not know",
            """{"entries":[{"id":"x","item":{"type":"episode","title":"T","show":null,"artworkUrl":null},"progress":{"type":"finished"},"lengthMs":null,"lastPlayed":"Saturday"}]}""" to "a time that is not a time",
        )
        for ((text, name) in damaged) assertThrows(name, CorruptionException::class.java) { decodeHistory(text.encodeToByteArray()) }
    }

    @Test
    fun `an unreadable file is replaced by an empty history marked as reset, and the mark is saved`() = runTest {
        val file = folder.newFile("listening_history.json")
        file.writeText("{\"entries\":[")

        val opened = Job()
        val store = testDataStore(HistorySerializer, file, scope = CoroutineScope(Dispatchers.IO + opened), corruptionHandler = clearedWhenUnreadable())
        assertEquals(History(entries = emptyList(), reset = Reset.Unacknowledged), store.data.first())
        opened.cancelAndJoin()

        // As the app finds it after being closed. No handler: a file still unreadable would throw.
        val reopened = testDataStore(HistorySerializer, file, scope = backgroundScope)
        assertEquals(Reset.Unacknowledged, reopened.data.first().reset)
    }

    @Test
    fun `what is kept travels with the item, a replay its teams, logos and sport but not its score, an episode its show, a live broadcast nothing`() {
        val json = Json { ignoreUnknownKeys = true }
        // Miami (OH) lost 1 to 3 to Western Michigan, saved 2026-12-05.
        val hockey = json.decodeFromString<List<ContentItem>>(fixture("content-replays-page1.json")).first()
        assertEquals(
            ListenedItem.Replay(
                home = ReplayTeam(name = "Miami University (OH)", logoUrl = "https://clients.sidearmsports.com/sidearm_files/logos/mid-americ/Miami-OH.png", color = ArgbColor(0xFFB61E2E.toInt()), schoolId = 206),
                away = ReplayTeam(
                    name = "Western Michigan",
                    logoUrl = "https://miamiredhawks.com/services/logo_handler.ashx?image_path=/images/logos/spirit mark-full color (1).png&thumb_prefix=rp_sched",
                    schoolId = 213,
                ),
                title = "vs. Western Michigan",
                sport = "Men's hockey",
                // Miami's red, #B61E2E, as the API gives the school.
                color = ArgbColor(0xFFB61E2E.toInt()),
            ),
            checkNotNull(hockey.rowAt(now).toPlayable()).description,
        )

        val defendTheBlock = json.decodeFromString<List<ContentItem>>(fixture("episodes-latest.json")).first().toPodcastEpisode()
        val show = PodcastShow(id = "umichigan:podcast-754ef3bbc640e991885d6d47e45666d5", title = "Defend the Block", school = "University of Michigan", artworkUrl = null, episodeCount = null, appleLink = null, spotifyLink = null)
        val episode = ListenedItem.Episode(
            title = "Defend the Block 421 - Louisville Recap",
            show = "Defend the Block",
            artworkUrl = "https://admin.mgoblue.com/images/2021/10/26/Defend_the_Block_logo_VARSITY.png?ftype=jpg",
            // The episode's own source color, #01274C, as the API gives it.
            color = ArgbColor(0xFF01274C.toInt()),
        )
        assertEquals(episode, checkNotNull(defendTheBlock.toPlayable(show)).description)

        // Liberty's broadcast, open on 2026-12-04 at 21:30.
        val liberty = json.decodeFromString<List<ContentItem>>(fixture("content-live-two.json")).first()
        val onAir = Instant.parse("2026-12-04T22:00:00Z")
        assertNull(checkNotNull(liberty.rowAt(onAir).playableAt(onAir)).description)
    }

    @Test
    fun `a show or episode the API sends no title for keeps none, in what plays it and in the stored file`() {
        val json = Json { ignoreUnknownKeys = true }
        val show = json.decodeFromString<ContentItem>(fixture("content-item-podcast.json")).copy(title = null).toPodcastShow()
        val untitled = json.decodeFromString<List<ContentItem>>(fixture("episodes-latest.json")).first().copy(title = null).toPodcastEpisode()
        assertNull(show.title)
        assertNull(untitled.title)

        val playable = checkNotNull(untitled.toPlayable(show))
        assertNull(playable.title)
        assertNull(playable.subtitle)
        val listened = ListenedItem.Episode(title = null, show = null, artworkUrl = untitled.artworkUrl, color = untitled.color)
        assertEquals(listened, playable.description)

        val stored = History(entries = listOf(kept(Progress.Finished, length = null, item = listened, id = "episode")))
        assertEquals(stored, decodeHistory(encodeHistory(stored)))
    }

    private fun kept(progress: Progress, length: Duration? = 3.hours, item: ListenedItem = replay, id: String = "replay") = Listened(id, item, progress, length?.inWholeMilliseconds, now)

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()

    private data class Case(val name: String, val snapshot: PlayerSnapshot, val expected: Listened?)
}
