package app.sideline.radio.golden

import app.sideline.radio.data.Chip
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.conferenceOf
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.RECORDINGS
import app.sideline.radio.data.scores.Recording
import app.sideline.radio.data.scores.SCOREBOARD_TOPIC
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.eventsOf
import app.sideline.radio.data.scores.fixture
import app.sideline.radio.data.scores.scoreboardCheckpoint
import app.sideline.radio.data.scores.scoreboardEndCheckpoint
import app.sideline.radio.data.scores.scoreboardEveningCheckpoint
import app.sideline.radio.data.sportOf
import app.sideline.radio.lists.SavedOn
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlin.time.Instant

// What the golden rows are made from: recorded fixtures (each named where it is read), the moments, the boards and the
// cases. Nothing here says what a surface shows; GoldenSurfaces.kt asks each surface and GoldenRendering.kt writes it.

// First: the lists below read with it as this file's properties are made, in order.
private val JSON = Json { ignoreUnknownKeys = true }

/** The listener's zone in every case, also set as the JVM's default while the cases run ([inGoldenZone]). */
internal val ZONE: TimeZone = TimeZone.of("America/Chicago")

/**
 * Live's list for Saturday 12 December 2026, put together from the recordings of that day: the ten broadcasts of Live's
 * saved list of 21:28Z; South Dakota State's and Idaho's broadcasts of one game with no time; Army's two tailgate shows
 * and its game with Navy; from the men's scoreboard recordings, Milwaukee v UIC and the two calls of Mississippi State at
 * Marquette; Oklahoma's call of its game with Oklahoma State; Kansas State v Creighton (women's basketball) and South
 * Dakota v Tarleton State (football).
 */
internal val DAY: List<ContentItem> = asListed(
    items("content-live-saved-1212.json"),
    items("content-upcoming-unlinked.json"),
    items("content-upcoming-shows.json", "goarmy:allaccess-Live-3447", "goarmy:allaccess-Live-3437", "goarmy:allaccess-Live-3438"),
    items("fastcast-scoreboard-live.json", "uwmilwaukee:allaccess-Live-165", "msstate:allaccess-Live-8011", "marquette:allaccess-Live-451"),
    items("fastcast-live.json", "oklahoma:allaccess-Live-2585"),
    items("vn-topics.json", "kstate:allaccess-Live-6312", "usd:allaccess-Live-2092"),
)

/**
 * The week from Sunday 6 to Saturday 12 December as Upcoming fetched it on Saturday the 5th, put together from the
 * recorded week answers: Oklahoma State's all-day wrestling and its game at South Carolina; Duke's countdown show and
 * its game; Missouri's day (Stanford v Pacific, Mizzou v Kansas, Kansas v Missouri, Tulsa at Missouri State); South
 * Dakota State's and Idaho's game with no time; Army's tailgate shows and its game; Kansas at UConn, both calls.
 */
internal val WEEK: List<ContentItem> = asListed(
    items("content-upcoming-all-day.json"),
    items("content-upcoming-shows.json"),
    items("content-upcoming-missouri.json"),
    items("content-upcoming-unlinked.json"),
    items("content-upcoming-kansas-uconn.json"),
)

/** Live's list as this device saved it at 21:28Z on 12 December, ten of its broadcasts: what Search and a team page find a missing logo in. */
internal val SAVED: List<ContentItem> = items("content-live-saved-1212.json")

/** What a search found, as Search is handed it: [DAY]'s broadcasts, and Louisville's search (a coaches show and four replays) with Minnesota's replay. */
internal val FOUND: List<ContentItem> = asListed(DAY, items("search-louisville.json"), items("vn-topics.json", "minnesota:allaccess-Archive-13959"))

/** Oklahoma State, Toledo and Rhode Island, the teams starred in most cases. */
internal val STARRED: Set<String> = setOf("oas-1024", "oas-1041", "oas-1856")

internal val EMPTY = NamedBoard("empty", Board())

/** The men's scoreboard topic current with its checkpoint of 20:23:47Z, 12 December: games in play, over and not started. */
internal val MENS_AT_2023 = NamedBoard("men's basketball current, its checkpoint of 20:23:47Z", Board(mapOf(SCOREBOARD_TOPIC to TopicState.Current(eventsOf(scoreboardCheckpoint())))))

/** The men's scoreboard topic stale, as last current at its last recorded message (20:25:45.115Z). */
internal val MENS_STALE = NamedBoard(
    "men's basketball stale, as last current at 20:25:45.115Z",
    Board(mapOf(SCOREBOARD_TOPIC to TopicState.Stale(LastSeen(eventsOf(scoreboardEndCheckpoint()), at = Instant.parse("2026-12-12T20:25:45.115Z"))))),
)

/** The men's scoreboard current at 20:25:46Z, with Oklahoma v Oklahoma State held as it was at 20:23:47Z. */
internal val MENS_HELD = NamedBoard(
    "men's basketball current at 20:25:46Z, Oklahoma v Oklahoma State held as at 20:23:47Z",
    Board(topics = mapOf(SCOREBOARD_TOPIC to TopicState.Current(eventsOf(scoreboardEndCheckpoint())))),
    hold = HeldGame(sport = "mbball", event = eventsOf(scoreboardCheckpoint()).single { event -> event.uid == BEDLAM }),
)

/** The men's scoreboard topic current with the evening checkpoint of 23:46Z: Mississippi State at Marquette, Saint Louis v DePaul, in play. */
internal val MENS_EVENING = NamedBoard("men's basketball current, its evening checkpoint of 23:46Z", Board(mapOf(SCOREBOARD_TOPIC to TopicState.Current(eventsOf(scoreboardEveningCheckpoint())))))

/** Every other topic recorded from 01:46:12Z on 13 December, current with its first checkpoint: games over, in play and not started. */
internal val NIGHT = NamedBoard(
    "women's basketball, both football groups and both hockeys current, their checkpoints of 01:46:12Z on the 13th",
    Board(RECORDINGS.filter { recording -> recording.topic != SCOREBOARD_TOPIC }.associate { recording -> recording.topic to TopicState.Current(eventsOf(recording.checkpoint())) }),
)

/**
 * [DAY] on each side of each change of status, and with each kind of board. The anchor is Oklahoma State v Oklahoma:
 * its window opens 18:30Z, the game starts 19:30Z, the window ends 00:00Z.
 */
internal val DAY_CASES: List<DayCase> = listOf(
    DayCase("before every window", at("2026-12-12T08:59:59Z"), EMPTY),
    DayCase("South Dakota State's window, of a game with no time, opens", at("2026-12-12T09:00:00Z"), EMPTY),
    DayCase("South Dakota State's window has ended; Idaho's opens", at("2026-12-12T11:00:00Z"), EMPTY),
    DayCase("the second before Oklahoma State's window opens", at("2026-12-12T18:29:59Z"), EMPTY),
    DayCase("Oklahoma State's window opens", at("2026-12-12T18:30:00Z"), EMPTY),
    DayCase("the second before Oklahoma State's game starts", at("2026-12-12T19:29:59Z"), EMPTY),
    DayCase("the second before Oklahoma State's game starts, the feed with it in play", at("2026-12-12T19:29:59Z"), MENS_AT_2023),
    DayCase("Oklahoma State's game starts", at("2026-12-12T19:30:00Z"), EMPTY),
    DayCase("games on air, no board", at("2026-12-12T20:25:00Z"), EMPTY),
    DayCase("games on air, the feed current", at("2026-12-12T20:25:00Z"), MENS_AT_2023),
    DayCase("games on air, the feed current, scores off", at("2026-12-12T20:25:00Z"), MENS_AT_2023, scores = false),
    DayCase("games on air, the feed current, no team starred", at("2026-12-12T20:25:00Z"), MENS_AT_2023, starred = emptySet()),
    DayCase("games on air, the feed stale", at("2026-12-12T20:30:00Z"), MENS_STALE),
    DayCase("games on air, Oklahoma State's game held", at("2026-12-12T20:25:46Z"), MENS_HELD),
    DayCase("the second before Oklahoma State's wrestling, whose window opens at its start", at("2026-12-12T22:59:59Z"), EMPTY),
    DayCase("Oklahoma State's wrestling starts", at("2026-12-12T23:00:00Z"), EMPTY),
    DayCase("Mississippi State at Marquette starts by Varsity Network, the feed not yet", at("2026-12-12T23:30:00Z"), MENS_AT_2023),
    DayCase("the evening's games in play", at("2026-12-12T23:46:56Z"), MENS_EVENING),
    DayCase("night: games over by the feed", at("2026-12-13T01:50:00Z"), NIGHT),
    DayCase("night: games over by the feed, scores off", at("2026-12-13T01:50:00Z"), NIGHT, scores = false),
    DayCase("after every window", at("2026-12-13T05:30:00Z"), EMPTY),
)

/** Live's chips: one kept by the list, a conference, and one the list no longer has. */
internal val CHIP_CASES: List<DayCase> = listOf(
    DayCase("games on air, the feed current, women's basketball chosen", at("2026-12-12T20:25:00Z"), MENS_AT_2023, chip = sportChip("wbball")),
    DayCase("games on air, the feed current, the Big 12 chosen", at("2026-12-12T20:25:00Z"), MENS_AT_2023, chip = Chip.ConferenceChip(checkNotNull(conferenceOf("big_12")))),
    DayCase("games on air, the feed current, men's hockey chosen, which the list has none of", at("2026-12-12T20:25:00Z"), MENS_AT_2023, chip = sportChip("mhockey")),
)

/** Oklahoma State and Kansas, the teams starred in most cases of the week. */
internal val WEEK_STARRED: Set<String> = setOf("oas-1024", "oas-2566")

/** [WEEK] as fetched, then as the clock moves its rows, and with the boards of the 12th's games. */
internal val WEEK_CASES: List<WeekCase> = listOf(
    WeekCase(DayCase("as fetched on Saturday the 5th", at("2026-12-05T18:00:00Z"), EMPTY, starred = WEEK_STARRED)),
    WeekCase(DayCase("as fetched on Saturday the 5th, no team starred", at("2026-12-05T18:00:00Z"), EMPTY, starred = emptySet())),
    WeekCase(DayCase("as fetched on Saturday the 5th, the answer cut", at("2026-12-05T18:00:00Z"), EMPTY, starred = WEEK_STARRED), listedUntil = at("2026-12-11T06:00:00Z")),
    WeekCase(DayCase("as fetched on Saturday the 5th, men's basketball chosen", at("2026-12-05T18:00:00Z"), EMPTY, starred = WEEK_STARRED, chip = sportChip("mbball"))),
    WeekCase(DayCase("the second before Oklahoma State's all-day window opens", at("2026-12-06T08:59:59Z"), EMPTY, starred = WEEK_STARRED)),
    WeekCase(DayCase("Oklahoma State's all-day window opens", at("2026-12-06T09:00:00Z"), EMPTY, starred = WEEK_STARRED)),
    WeekCase(DayCase("Duke's countdown show opens", at("2026-12-06T17:45:00Z"), EMPTY, starred = WEEK_STARRED)),
    WeekCase(DayCase("Duke's game starts", at("2026-12-06T19:00:00Z"), EMPTY, starred = WEEK_STARRED)),
    WeekCase(DayCase("past midnight in Chicago, Tulsa at Missouri State still on air", at("2026-12-07T06:00:00Z"), EMPTY, starred = WEEK_STARRED)),
    WeekCase(DayCase("Kansas at UConn starts by Varsity Network, the feed not yet", at("2026-12-13T01:00:00Z"), MENS_AT_2023, starred = WEEK_STARRED)),
    WeekCase(DayCase("Kansas at UConn starts by Varsity Network, the feed stale", at("2026-12-13T01:00:00Z"), MENS_STALE, starred = WEEK_STARRED)),
    WeekCase(DayCase("night: Army v Navy over by the feed", at("2026-12-13T01:50:00Z"), NIGHT, starred = WEEK_STARRED)),
    WeekCase(DayCase("night: Army v Navy over by the feed, scores off", at("2026-12-13T01:50:00Z"), NIGHT, scores = false, starred = WEEK_STARRED)),
)

/** The school list as recorded: Kansas's two entries are on it; Oklahoma State, Toledo and South Dakota State are not. */
internal val SCHOOL_LIST: List<Source> = JSON.decodeFromString(fixture("sources-same-school.json"))

/** Oklahoma State: its men's basketball game with Oklahoma and its wrestling, no replays. */
internal val OKLAHOMA_STATE = SchoolOpened("oas-1024", setOf("oas-1024"), today = ofSchool(DAY, "oas-1024"), replays = emptyList())

/** Toledo: its men's game at Western Michigan and its women's at Northern Iowa; its football replay of the 5th. */
internal val TOLEDO = SchoolOpened("oas-1041", setOf("oas-1041"), today = ofSchool(DAY, "oas-1041"), replays = ofSchool(items("content-replays-0203z.json"), "oas-1041"))

/** Kansas, opened at its first entry, both on the school list: Kansas at UConn, and its men's basketball replay. */
internal val KANSAS = SchoolOpened(
    "oas-2566",
    setOf("oas-2566", "oas-2053"),
    today = ofSchool(items("content-upcoming-kansas-uconn.json"), "oas-2566", "oas-2053"),
    replays = ofSchool(items("content-replays-two-sources.json"), "oas-2566", "oas-2053"),
)

/** South Dakota State: its game with Idaho, which has no time. */
internal val SOUTH_DAKOTA_STATE = SchoolOpened("oas-1156", setOf("oas-1156"), today = ofSchool(DAY, "oas-1156"), replays = emptyList())

/** Each school's page on each side of its broadcasts' changes of status, with each kind of board and each state of its requests. */
internal val TEAM_CASES: List<TeamCase> = listOf(
    TeamCase(DayCase("the second before Oklahoma State's window opens", at("2026-12-12T18:29:59Z"), EMPTY), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's window opens", at("2026-12-12T18:30:00Z"), EMPTY), OKLAHOMA_STATE),
    TeamCase(DayCase("the second before Oklahoma State's game starts, the feed with it in play", at("2026-12-12T19:29:59Z"), MENS_AT_2023), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's game starts", at("2026-12-12T19:30:00Z"), EMPTY), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's game on air, the feed current", at("2026-12-12T20:25:00Z"), MENS_AT_2023), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's game on air, the feed current, scores off", at("2026-12-12T20:25:00Z"), MENS_AT_2023, scores = false), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's game on air, the feed current, no team starred", at("2026-12-12T20:25:00Z"), MENS_AT_2023, starred = emptySet()), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's game on air, the feed stale", at("2026-12-12T20:30:00Z"), MENS_STALE), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's game held", at("2026-12-12T20:25:46Z"), MENS_HELD), OKLAHOMA_STATE),
    TeamCase(DayCase("the second before Oklahoma State's wrestling, whose window opens at its start", at("2026-12-12T22:59:59Z"), EMPTY), OKLAHOMA_STATE),
    TeamCase(DayCase("Oklahoma State's wrestling starts", at("2026-12-12T23:00:00Z"), EMPTY), OKLAHOMA_STATE),
    TeamCase(DayCase("after every window", at("2026-12-13T05:30:00Z"), EMPTY), OKLAHOMA_STATE),
    TeamCase(DayCase("Toledo's men's game starts, its women's window not open", at("2026-12-12T19:00:00Z"), EMPTY), TOLEDO),
    TeamCase(DayCase("night: Toledo's women's game over by the feed", at("2026-12-13T01:50:00Z"), NIGHT), TOLEDO),
    TeamCase(DayCase("night: Toledo's women's game over by the feed, scores off", at("2026-12-13T01:50:00Z"), NIGHT, scores = false), TOLEDO),
    TeamCase(DayCase("Toledo's games on air, men's basketball chosen, which the school list gives it none of", at("2026-12-12T20:25:00Z"), MENS_AT_2023, chip = sportChip("mbball")), TOLEDO, replays = Fetched.Loading),
    TeamCase(DayCase("Toledo's games on air, neither request answered", at("2026-12-12T20:25:00Z"), MENS_AT_2023), TOLEDO, today = Fetched.Loading, replays = Fetched.Loading),
    TeamCase(DayCase("Toledo's games on air, both requests failed", at("2026-12-12T20:25:00Z"), MENS_AT_2023), TOLEDO, today = Fetched.Failed, replays = Fetched.Failed),
    TeamCase(
        DayCase("Toledo's games on air, today's request failed with Live's saved list standing in, a refresh of the replays failed", at("2026-12-12T20:25:00Z"), MENS_AT_2023),
        TOLEDO,
        today = Fetched.SavedThenFailed,
        replays = Fetched.AnsweredThenRefreshFailed,
    ),
    TeamCase(DayCase("the second before Kansas at UConn's window opens", at("2026-12-13T00:29:59Z"), EMPTY, starred = WEEK_STARRED), KANSAS),
    TeamCase(DayCase("Kansas at UConn's window opens", at("2026-12-13T00:30:00Z"), EMPTY, starred = WEEK_STARRED), KANSAS),
    TeamCase(DayCase("Kansas at UConn starts by Varsity Network, the feed not yet", at("2026-12-13T01:00:00Z"), MENS_AT_2023, starred = WEEK_STARRED), KANSAS),
    TeamCase(DayCase("Kansas at UConn starts by Varsity Network, the feed stale", at("2026-12-13T01:00:00Z"), MENS_STALE, starred = WEEK_STARRED), KANSAS),
    TeamCase(DayCase("Kansas at UConn on air, men's basketball chosen, its one replay of the sport", at("2026-12-13T01:00:00Z"), EMPTY, starred = WEEK_STARRED, chip = sportChip("mbball")), KANSAS),
    TeamCase(DayCase("the second before South Dakota State's window, of a game with no time, opens", at("2026-12-12T08:59:59Z"), EMPTY), SOUTH_DAKOTA_STATE),
    TeamCase(DayCase("South Dakota State's window opens", at("2026-12-12T09:00:00Z"), EMPTY), SOUTH_DAKOTA_STATE),
)

/** [DAY] saved at each day case's moment, then each other way the widget can find the schedule, and a process started again. */
internal val WIDGET_CASES: List<WidgetCase> = DAY_CASES.map { day -> WidgetCase(day, savedAt = day.at, savedOn = SavedOn.Today) } + listOf(
    WidgetCase(DayCase("games on air, no schedule ever saved", at("2026-12-12T20:25:00Z"), MENS_AT_2023), savedAt = null, savedOn = SavedOn.Never),
    WidgetCase(DayCase("games on air, the schedule saved today, over twelve hours before", at("2026-12-12T20:25:00Z"), MENS_AT_2023), savedAt = at("2026-12-12T08:24:59Z"), savedOn = SavedOn.Today),
    WidgetCase(DayCase("games on air, the schedule saved the day before", at("2026-12-12T20:25:00Z"), MENS_AT_2023), savedAt = at("2026-12-11T20:00:00Z"), savedOn = SavedOn.EarlierDay),
    WidgetCase(DayCase("past midnight in Chicago, the schedule saved the evening before with every window ended", at("2026-12-13T06:30:00Z"), EMPTY), savedAt = at("2026-12-13T05:30:00Z"), savedOn = SavedOn.EarlierDay),
    WidgetCase(
        DayCase("games on air, nothing heard yet by a process started again since a draw", at("2026-12-12T20:40:00Z"), EMPTY),
        savedAt = at("2026-12-12T20:25:00Z"),
        savedOn = SavedOn.Today,
        drawnBefore = DayCase("the draw before", at("2026-12-12T20:25:00Z"), MENS_AT_2023),
    ),
)

/**
 * The broadcasts a widget row's or a reminder's intent names in each intent case: Oklahoma State v Oklahoma by each
 * school, Oklahoma State's wrestling, South Dakota State's game with no time, North Carolina at Georgetown (over by
 * Varsity Network), Army's tailgate show, Mississippi State's call at Marquette, Kansas State v Creighton, and an id no
 * recording holds, as of a broadcast since taken down.
 */
internal val INTENT_IDS: List<String> = listOf(
    "okstate:allaccess-Live-6922",
    "oklahoma:allaccess-Live-2585",
    "okstate:allaccess-Live-7007",
    "sdstate:allaccess-Live-6108",
    "unc:allaccess-Live-5825",
    "goarmy:allaccess-Live-3447",
    "msstate:allaccess-Live-8011",
    "kstate:allaccess-Live-6312",
    "none:allaccess-Live-0",
)

/** [INTENT_IDS] on each side of each change of status, with each kind of board, then offline. */
internal val INTENT_CASES: List<IntentCase> = listOf(
    IntentCase(DayCase("before every window", at("2026-12-12T08:59:59Z"), EMPTY)),
    IntentCase(DayCase("South Dakota State's window, of a game with no time, opens", at("2026-12-12T09:00:00Z"), EMPTY)),
    IntentCase(DayCase("the second before Oklahoma State's window opens", at("2026-12-12T18:29:59Z"), EMPTY)),
    IntentCase(DayCase("Oklahoma State's window opens", at("2026-12-12T18:30:00Z"), EMPTY)),
    IntentCase(DayCase("the second before Oklahoma State's game starts, the feed with it in play", at("2026-12-12T19:29:59Z"), MENS_AT_2023)),
    IntentCase(DayCase("Oklahoma State's game starts", at("2026-12-12T19:30:00Z"), EMPTY)),
    IntentCase(DayCase("games on air, the feed current", at("2026-12-12T20:25:00Z"), MENS_AT_2023)),
    IntentCase(DayCase("games on air, the feed current, scores off", at("2026-12-12T20:25:00Z"), MENS_AT_2023, scores = false)),
    IntentCase(DayCase("games on air, the feed stale", at("2026-12-12T20:30:00Z"), MENS_STALE)),
    IntentCase(DayCase("games on air, Oklahoma State's game held", at("2026-12-12T20:25:46Z"), MENS_HELD)),
    IntentCase(DayCase("the second before Oklahoma State's wrestling, whose window opens at its start", at("2026-12-12T22:59:59Z"), EMPTY)),
    IntentCase(DayCase("Oklahoma State's wrestling starts", at("2026-12-12T23:00:00Z"), EMPTY)),
    IntentCase(DayCase("Mississippi State at Marquette starts by Varsity Network, the feed not yet", at("2026-12-12T23:30:00Z"), MENS_AT_2023)),
    IntentCase(DayCase("night: games over by the feed", at("2026-12-13T01:50:00Z"), NIGHT)),
    IntentCase(DayCase("after every window", at("2026-12-13T05:30:00Z"), EMPTY)),
    IntentCase(DayCase("games on air, the feed current, offline", at("2026-12-12T20:25:00Z"), MENS_AT_2023), online = false),
    IntentCase(DayCase("games on air, the feed current, offline with no schedule saved", at("2026-12-12T20:25:00Z"), MENS_AT_2023), online = false, savedAt = null),
    IntentCase(DayCase("after every window, offline", at("2026-12-13T05:30:00Z"), EMPTY), online = false),
)

/**
 * The day's reminders on each side of each one going off and of each start, an alarm not delivered, other stars, and
 * the week. Toledo's men's game and Rhode Island's start at 19:00Z, Oklahoma State v Oklahoma at 19:30Z, Toledo's
 * women's game at 20:00Z, Oklahoma State's wrestling at 23:00Z; each reminder goes off ten minutes before.
 */
internal val REMINDER_CASES: List<ReminderCase> = listOf(
    ReminderCase(DayCase("before every window", at("2026-12-12T08:59:59Z"), EMPTY)),
    ReminderCase(DayCase("the second before Oklahoma State's window opens", at("2026-12-12T18:29:59Z"), EMPTY)),
    ReminderCase(DayCase("the second before the reminders of the games at 19:00Z go off", at("2026-12-12T18:49:59Z"), EMPTY)),
    ReminderCase(DayCase("the reminders of the games at 19:00Z go off", at("2026-12-12T18:50:00Z"), EMPTY)),
    ReminderCase(DayCase("Toledo's reminder of 18:50Z not delivered", at("2026-12-12T18:55:00Z"), EMPTY), undelivered = setOf(TOLEDO_AT_WESTERN_MICHIGAN)),
    ReminderCase(DayCase("Toledo's men's game starts, its reminder still not delivered", at("2026-12-12T19:00:00Z"), EMPTY), undelivered = setOf(TOLEDO_AT_WESTERN_MICHIGAN)),
    ReminderCase(DayCase("the second before Oklahoma State's game starts", at("2026-12-12T19:29:59Z"), EMPTY)),
    ReminderCase(DayCase("Oklahoma State's game starts", at("2026-12-12T19:30:00Z"), EMPTY)),
    ReminderCase(DayCase("the second before the wrestling's reminder goes off", at("2026-12-12T22:49:59Z"), EMPTY)),
    ReminderCase(DayCase("the wrestling's reminder goes off", at("2026-12-12T22:50:00Z"), EMPTY)),
    ReminderCase(DayCase("Oklahoma State's wrestling starts", at("2026-12-12T23:00:00Z"), EMPTY)),
    ReminderCase(DayCase("after every window", at("2026-12-13T05:30:00Z"), EMPTY)),
    ReminderCase(DayCase("the second before Oklahoma State's window opens, no team starred", at("2026-12-12T18:29:59Z"), EMPTY, starred = emptySet())),
    ReminderCase(DayCase("the second before Oklahoma State's window opens, both Oklahoma schools starred", at("2026-12-12T18:29:59Z"), EMPTY, starred = setOf("oas-1024", "oas-1680"))),
    ReminderCase(DayCase("the week as fetched on Saturday the 5th", at("2026-12-05T18:00:00Z"), EMPTY, starred = WEEK_STARRED), week = true),
    ReminderCase(DayCase("the week, Oklahoma State's all-day window open", at("2026-12-06T09:00:00Z"), EMPTY, starred = WEEK_STARRED), week = true),
)

/** Live's list that evening: [DAY], and the men's hockey broadcasts of the Live list fetched at 01:56:33Z on the 13th. */
internal val EVENING: List<ContentItem> = asListed(DAY, items("fastcast-mhockey-live.json"))

/** The topics recorded together from 01:46:12Z on the 13th, each on a connection of its own: every recording but the men's basketball afternoon's. */
internal val EVENING_RECORDINGS: List<Recording> = RECORDINGS.filter { recording -> recording.topic != SCOREBOARD_TOPIC }

/** Toledo's call of its men's game at Western Michigan. */
private const val TOLEDO_AT_WESTERN_MICHIGAN = "utrockets:allaccess-Live-1223"

/** Oklahoma v Oklahoma State on the men's scoreboard topic. */
private const val BEDLAM = "s:40~l:41~e:401906811"

/** The broadcasts of [file], a recorded content API answer. */
internal fun items(file: String): List<ContentItem> = JSON.decodeFromString(fixture(file))

/** Of [file], the broadcasts with these ids, in the file's order. */
internal fun items(file: String, vararg ids: String): List<ContentItem> = items(file).filter { item -> item.contentUid in ids }.also { found -> check(found.size == ids.size) { "$file lacks some of ${ids.toList()}" } }

/** [lists] as the content API orders a list, by when each window opens; the first copy of a broadcast listed twice is kept. */
internal fun asListed(vararg lists: List<ContentItem>): List<ContentItem> = lists.asSequence().flatten().distinctBy(ContentItem::contentUid).sortedBy(ContentItem::publishDate).toList()

/** A board as a case names it, with the playing game's [hold] as the core keeps it beside the board. */
internal data class NamedBoard(val name: String, val board: Board, val hold: HeldGame? = null)

/** One case of a list of a day: the moment, the board, the scores setting and the teams starred; [chip] for the surfaces that offer one. */
internal data class DayCase(val name: String, val at: Instant, val board: NamedBoard, val scores: Boolean = true, val starred: Set<String> = STARRED, val chip: Chip? = null)

/** One case of the week: [day]'s moment, board, scores, stars and chip, and when the answer was cut, if it was. */
internal data class WeekCase(val day: DayCase, val listedUntil: Instant? = null)

/** A school's page as a case opens it: the entry opened, all of the school's entries, and what its two requests answer. */
internal data class SchoolOpened(val sourceUid: String, val entries: Set<String>, val today: List<ContentItem>, val replays: List<ContentItem>)

/** How far one of a page's requests has gone at a case's moment. */
internal enum class Fetched {
    Loading,
    Answered,
    Failed,

    /** It answered, then a refresh failed. */
    AnsweredThenRefreshFailed,

    /** Today's only: it failed with nothing shown, Live's saved list standing in. */
    SavedThenFailed,
}

/** One case of a school's page: [day]'s moment, board, scores, stars and chip, the school, and how far each request has gone. */
internal data class TeamCase(val day: DayCase, val school: SchoolOpened, val today: Fetched = Fetched.Answered, val replays: Fetched = Fetched.Answered)

/**
 * One case of the widget: [day]'s moment, board, scores and stars; when today's list kept in the snapshot was answered
 * (null: never), which the expected text calls the schedule saved, and the local day that was; and, for a process
 * started again, the draw whose games it kept ([drawnBefore]).
 */
internal data class WidgetCase(val day: DayCase, val savedAt: Instant?, val savedOn: SavedOn, val drawnBefore: DayCase? = null)

/**
 * One moment at which an intent is resolved: [day]'s moment, board and scores setting; whether the broadcast's record
 * can be fetched ([online]: the API answers with [DAY]'s copy); and when today's list kept in the snapshot was answered
 * (null: never), which the expected text calls the schedule saved.
 */
internal data class IntentCase(val day: DayCase, val online: Boolean = true, val savedAt: Instant? = day.at)

/**
 * One case of the reminders: [day]'s moment and stars (its board and scores have no part in them), the reminders set
 * whose alarm has not gone off ([undelivered]), and whether the answers are of the week ([WEEK]) or the day ([DAY]).
 */
internal data class ReminderCase(val day: DayCase, val undelivered: Set<String> = emptySet(), val week: Boolean = false)

/** Of [items], the broadcasts of any of [entries], as the service answers a page's request for them. */
internal fun ofSchool(items: List<ContentItem>, vararg entries: String): List<ContentItem> = items.filter { item -> item.sources.any { source -> source.sourceUid in entries } }

internal fun at(instant: String): Instant = Instant.parse(instant)

internal fun sportChip(key: String): Chip = Chip.SportChip(checkNotNull(sportOf(key)))
