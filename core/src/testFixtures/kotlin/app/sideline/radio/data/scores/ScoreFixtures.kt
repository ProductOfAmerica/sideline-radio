package app.sideline.radio.data.scores

import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

const val OK_STATE = "okstate:allaccess-Live-6922"

const val SCOREBOARD_TOPIC = "scoreboard-basketball-mens-college-basketball-50"

const val HOCKEY_TOPIC = "scoreboard-hockey-mens-college-hockey"

/** Every topic's recording. */
val RECORDINGS = listOf(
    Recording(topic = SCOREBOARD_TOPIC, name = "scoreboard"),
    Recording(topic = HOCKEY_TOPIC, name = "mhockey"),
    Recording(topic = "scoreboard-basketball-womens-college-basketball-50", name = "wbball"),
    Recording(topic = "scoreboard-football-college-football-80", name = "football-80"),
    Recording(topic = "scoreboard-football-college-football-81", name = "football-81"),
    Recording(topic = "scoreboard-hockey-womens-college-hockey", name = "whockey"),
)

const val KANSAS_FINAL = "s:40~l:41~e:401254034"

/** The key of the canceled game: Baylor's broadcast of its game with Gonzaga, 2020-12-05 at 18:00Z. */
val CANCELED_KEY = FeedKey(sport = "mbball", start = Instant.parse("2020-12-05T18:00:00Z"), home = "Baylor", away = "Gonzaga")

private val JSON = Json { ignoreUnknownKeys = true }

// Varsity Network's Live list fetched by tools/fastcast_capture.py at 17:38:29Z on 2026-12-12, with only the
// broadcasts the tests name.

fun liveList(): List<ContentItem> = JSON.decodeFromString(fixture("fastcast-live.json"))

/**
 * Oklahoma State's broadcast of its game with Oklahoma (19:30Z; the broadcast opens at 18:30Z, Oklahoma's, its one
 * crew, at 19:00Z) as made at [now], with Varsity Network's [result], or as a replay when not [live]: shown with
 * [board] and the playing game's [hold] (none unless given) and [scoresOn].
 */
fun okState(now: Instant, result: GameResult? = null, live: Boolean = true, board: Board = Board(), scoresOn: Boolean = true, hold: HeldGame? = null): Matchup = present(okStateFacts(result, live), now, TimeZone.currentSystemDefault(), board, scoresOn, hold)

/** The facts [okState] presents, its school's logo found in the whole list. */
fun okStateFacts(result: GameResult? = null, live: Boolean = true): BroadcastFacts = liveList().map { item -> if (item.contentUid == OK_STATE) item.copy(isLive = live, game = item.game?.copy(result = result)) else item }.facts().single { it.id == OK_STATE }

/**
 * Oklahoma State v Oklahoma before tip-off, as the scoreboard topic writes a game not started (both scores "0"),
 * made from its event at the end of the men's scoreboard recording (below), where it was in play.
 */
fun okStateGame(): FeedEvent = checkNotNull(okState(Instant.parse("2026-12-12T19:31:00Z")).feedKey?.matchIn(eventsOf(scoreboardEndCheckpoint()))).event
    .let { game -> game.copy(phase = Phase.Pre, shortDetail = "12/12 - 2:30 PM EST", teams = game.teams.map { team -> team.copy(score = "0") }) }

// Every team of the ESPN checkpoints and dated scoreboards below that keeps its id and location also keeps its
// shortDisplayName and abbreviation, put back on 2026-12-13 by research/slice-checks/scores4b/scripts/add_names.py as
// the whole recordings and scoreboards held them for that event and team.

// Recorded by tools/fastcast_capture.py --topic scoreboard-basketball-mens-college-basketball-50 --at-least 100, on
// 2026-12-12 from 20:23:47Z to 20:25:46Z, then cut by research/scripts/trim_scoreboard.py: every frame as it
// came; of the two checkpoints, the events the frames change and those the tests name, each with only its
// uid, date, status, teams' names and scores, and what the frames change or copy from (the frames still take
// the one to the other); and the Live list fetched at 20:25:48Z with only the broadcasts the tests name.

fun scoreboardArrivals(): List<Arrival> = arrivals("fastcast-scoreboard-frames.jsonl")

fun scoreboardCheckpoint(): String = fixture("fastcast-scoreboard-checkpoint.json")

fun scoreboardEndCheckpoint(): String = fixture("fastcast-scoreboard-checkpoint-end.json")

fun scoreboardLiveList(): List<ContentItem> = JSON.decodeFromString(fixture("fastcast-scoreboard-live.json"))

// Recorded the same way from 23:42:47Z to 23:46:55Z, with two games the picker topic left out in play, then
// cut: of the checkpoint at the end, those two games with their uid, date, status and teams, by
// research/slice-checks/scores4/scripts/trim_called_off.py; of the Live list fetched at 23:46:56Z, their three
// broadcasts, by research/scripts/trim_evening.py.

fun scoreboardEveningCheckpoint(): String = fixture("fastcast-scoreboard-evening-checkpoint.json")

fun scoreboardEveningLiveList(): List<ContentItem> = JSON.decodeFromString(fixture("fastcast-scoreboard-evening-live.json"))

// The scoreboard topic recorded on 2026-12-12 from 21:05:51Z (research/measure-tonight/mbb-long, connection 1),
// cut by research/slice-checks/scores3/scripts/move_fixture.py: its H checkpoint and every frame to its first I
// frame, replayed in Python, equalled the checkpoint kept at that I by value. The fixture starts at the message
// before the first move recorded (mid 41783591, 21:15:00.980Z, as Tulane's game against Rhode Island ended), with
// the feed of that moment, the frames from there to that I as they came, and that I's checkpoint, both cut to the
// events those frames change as trim_scoreboard.py cuts them.

fun moveArrivals(): List<Arrival> = arrivals("fastcast-move-frames.jsonl")

/** The feed as of the message before [moveArrivals]' first. */
fun moveCheckpoint(): String = fixture("fastcast-move-checkpoint.json")

fun moveEndCheckpoint(): String = fixture("fastcast-move-checkpoint-end.json")

// The men's hockey scoreboard topic recorded the same way with --at-least 600 on 2026-12-13 from 01:46:12Z to
// 01:56:32Z, nine of its 18 games in play at its H, then cut by research/slice-checks/scores4/scripts/trim_scoreboard.py
// (trim_scoreboard.py keeping each team's id, location and side too) with all 18 games named. Unlike the men's
// basketball recording it has B frames, and no R frames after its H.

fun hockeyArrivals(): List<Arrival> = arrivals("fastcast-mhockey-frames.jsonl")

fun hockeyCheckpoint(): String = fixture("fastcast-mhockey-checkpoint.json")

fun hockeyEndCheckpoint(): String = fixture("fastcast-mhockey-checkpoint-end.json")

/** The Live list fetched at the end of the hockey recording, 01:56:33Z, with its five men's hockey broadcasts. */
fun hockeyLiveList(): List<ContentItem> = JSON.decodeFromString(fixture("fastcast-mhockey-live.json"))

// Women's basketball, both football groups and women's hockey recorded the same way with --at-least 600 on
// 2026-12-13 from 01:46:12Z, each to its first I frame after ten minutes (02:01:08Z, 02:00:23Z, 01:58:44Z and
// 02:03:55Z), then cut by trim_scoreboard.py with every game named. Football's group 80 topic and women's hockey
// changed no game then (their games over or not started), so their recordings are of I and B frames only.

/** A scoreboard topic's recording: its [topic] and the fixtures named for it. */
class Recording(val topic: String, private val name: String) {
    fun arrivals(): List<Arrival> = arrivals("fastcast-$name-frames.jsonl")

    /** The checkpoint at its H. */
    fun checkpoint(): String = fixture("fastcast-$name-checkpoint.json")

    /** The checkpoint kept at its last I. */
    fun endCheckpoint(): String = fixture("fastcast-$name-checkpoint-end.json")
}

/**
 * A broadcast of each sport added with its recording, as Varsity Network listed it then, whole: from the Live list
 * fetched at the end of the women's basketball recording, Kansas State v Creighton (women's basketball), Army v Navy
 * and South Dakota v Tarleton State (football); from the replays read at 02:36:50Z, Minnesota v Minnesota State
 * (women's hockey).
 */
fun topicBroadcasts(): List<ContentItem> = JSON.decodeFromString(fixture("vn-topics.json"))

/** ESPN's dated men's hockey scoreboard of 2026-12-11, cut by trim_called_off.py to Minnesota's game at Michigan State. */
fun hockeyFriday(): String = fixture("espn-mhockey-friday.json")

// The evidence of Aliases.kt, and of three spellings basketball's short names and abbreviations took over from its
// rows: of ESPN's dated scoreboards of 2026-12-06 to 12 (fetched 2026-12-13 by
// research/slice-checks/scores4/scripts/fetch_week.py), the games its rows give, cut by trim_called_off.py; and
// those rows' broadcasts, whole, from the Varsity Network replays and Live lists read then.

fun aliasGames(): List<FeedEvent> = eventsOf(fixture("espn-aliases.json"))

fun aliasBroadcasts(): List<ContentItem> = JSON.decodeFromString(fixture("vn-aliases.json"))

// ESPN's dated men's basketball scoreboard of 2020-12-05, whose events have the scoreboard topic's shape, fetched
// 2026-12-13 (research/called-off/mbb-20201205.json), cut by research/slice-checks/scores4/scripts/trim_called_off.py
// to three games with what is read of them: Kansas v North Dakota State, final; Baylor v Gonzaga, canceled; Colorado v
// Washington State, postponed.

fun calledOffScoreboard(): String = fixture("espn-called-off.json")

/** [broadcast] given the key of the canceled game ([CANCELED_KEY]). */
fun canceledKey(broadcast: Matchup): Matchup = broadcast.copy(feedKey = CANCELED_KEY)

/** A feed after [frame], as the socket would take it: only its numbered messages change it. */
fun FeedStep.then(frame: Frame): FeedStep = when (this) {
    is FeedStep.Lost -> this
    is FeedStep.Moved -> if (frame is Frame.Numbered) topic.after(frame) else this
}

/** The games of [snapshot], a checkpoint's body. */
fun eventsOf(snapshot: String): List<FeedEvent> = ((feedOf(snapshot) as FeedRead.Read).feed.read() as EventsRead.Read).events

fun fixture(name: String): String = checkNotNull(Recorded::class.java.getResource("/$name")).readText()

data class Arrival(val at: Instant, val text: String)

/** Each event with its numbers by value: a checkpoint writes a clock as 909.0 where a change to it writes 909. */
fun Feed.byValue(): Map<String, JsonElement> = events.mapValues { (_, event) -> event.byValue() }

private fun arrivals(name: String): List<Arrival> = fixture(name).lines().filter(String::isNotEmpty).map { line -> JSON.decodeFromString<Recorded>(line).let { recorded -> Arrival(Instant.parse(recorded.at), recorded.text) } }

private fun JsonElement.byValue(): JsonElement = when (this) {
    is JsonObject -> JsonObject(mapValues { (_, value) -> value.byValue() })
    is JsonArray -> JsonArray(map { element -> element.byValue() })
    is JsonPrimitive -> content.toBigDecimalOrNull()?.takeUnless { isString }?.let { JsonPrimitive(it.stripTrailingZeros()) } ?: this
}

@Serializable
private data class Recorded(val at: String, val text: String)
