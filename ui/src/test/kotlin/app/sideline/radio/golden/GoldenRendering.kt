package app.sideline.radio.golden

import app.sideline.radio.IntentBroadcastOutcome
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.ByStatus
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Crew
import app.sideline.radio.data.GameDetails
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.Side
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.lists.LatestEpisodes
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.canPlayAt
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import app.sideline.radio.ui.drive.DriveRow
import app.sideline.radio.ui.drive.OnAir
import app.sideline.radio.ui.live.Today
import app.sideline.radio.ui.live.Upcoming
import app.sideline.radio.ui.teams.SchoolPage
import kotlinx.datetime.toJavaZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.toJavaInstant

private val LOCAL: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM HH:mm:ss", Locale.US)

// The text of the expected files, from what the surfaces give: each row on one line with what changes with the clock,
// the board and the scores setting, and the rest of it once per file, under "Rows". Only values are written, in the
// order the surface gives them, so the text is the same on any machine.

/**
 * What the lines of a file leave out of each thing they name, once per file under [title]. A thing whose rest reads
 * otherwise in another case is written again, its label numbered from 2 in the order the cases meet it.
 */
internal class Book(private val title: String) {
    private val kept = LinkedHashMap<String, MutableList<String>>()

    /** What a line calls [id], whose rest is [rest]: the id, with "#2" and on for the second and later ways its rest reads. */
    fun label(id: String, rest: String): String {
        val ways = kept.getOrPut(id) { mutableListOf() }
        if (rest !in ways) ways += rest
        val way = ways.indexOf(rest) + 1
        return if (way == 1) id else "$id#$way"
    }

    fun written(): String = buildString {
        appendLine("== $title")
        for ((id, ways) in kept) {
            ways.forEachIndexed { index, rest ->
                appendLine(if (index == 0) id else "$id#${index + 1}")
                append(rest)
            }
        }
    }
}

/** The rest of each row, once per file. Scores off, for one, withholds a finished game's links, so its rest reads otherwise. */
internal class RowBook {
    private val book = Book("Rows: what the lines above do not say of each row")

    fun label(row: Matchup): String = book.label(id = row.id, rest = rest(row))

    fun written(): String = book.written()

    private fun rest(row: Matchup): String = buildString {
        appendLine("  title ${quoted(row.title)} | crew ${quoted(row.crew)} | sport ${quoted(row.sport)} | gendered ${row.genderedSport?.let { sport -> "${sport.key} ${quoted(sport.label)}" } ?: "none"} | conference ${row.conference?.let { conference -> "${conference.key} ${quoted(conference.name)}" } ?: "none"}")
        appendLine("  home ${side(row.home)} | away ${row.away?.let(::side) ?: "none"}")
        appendLine("  school ${school(row.school)} | sources ${row.sourceUids.joinToString(", ")}")
        appendLine("  stream ${row.streamUrl ?: "none"} | ${if (row.carriesGame) "carries its game" else "does not carry its game"} | key ${key(row.feedKey)}")
        appendLine("  game ${row.game?.let(::game) ?: "none"}")
        for (crew in row.crews) appendLine("  crew ${crew.id} ${quoted(crew.label)} | school ${school(crew.school)} | stream ${crew.streamUrl ?: "none"}")
    }

    private fun side(side: Side) = "${quoted(side.name)} logo ${side.logoUrl ?: "none"}"

    private fun game(game: GameDetails) = "site ${game.site ?: "none"} | city ${quoted(game.city)} | venue ${quoted(game.venue)} | tv ${quoted(game.tv)} | tournament ${quoted(game.tournament)} | live stats ${game.liveStatsUrl ?: "none"} | watch ${game.watchUrl ?: "none"} | box score ${game.boxScoreUrl ?: "none"}"
}

/** [row] on one line: its label in [book], then what changes with the clock, the board and the scores setting. */
internal fun line(row: Matchup, book: RowBook): String = buildString {
    append("${book.label(row)} | ${status(row.status)} | score ${score(row.home.score)}")
    row.away?.let { away -> append(" v ${score(away.score)}") }
    append(" | feed ${gameScore(row.gameScore)}")
    if (row.crews.isNotEmpty()) append(" | crews ${row.crews.joinToString("; ") { crew: Crew -> "${crew.id} ${status(crew.status)}" }}")
}

internal fun status(status: BroadcastStatus): String = when (status) {
    is BroadcastStatus.OnAir -> "OnAir ends ${instant(status.endsAt)}"
    is BroadcastStatus.Final -> "Final ends ${instant(status.endsAt)}"
    is BroadcastStatus.StartsAt -> "StartsAt ${status.time} opens ${status.opens} ends ${instant(status.endsAt)}"
    is BroadcastStatus.Pregame -> "Pregame ${status.time} ends ${instant(status.endsAt)}"
    is BroadcastStatus.UntimedNotOpen -> "UntimedNotOpen ${status.kind} ${status.day} opens ${status.opens} ends ${instant(status.endsAt)}"
    is BroadcastStatus.UntimedOpen -> "UntimedOpen ${status.kind} ${status.day} ends ${instant(status.endsAt)}"
    is BroadcastStatus.Replay -> "Replay ${status.date}"
}

/** A side's score as Varsity Network posted it. */
internal fun score(score: String?): String = score ?: "none"

internal fun gameScore(score: GameScore?): String = score?.let { shown ->
    val state = when (val state = shown.state) {
        is ScoreState.Current -> "Current ${quoted(state.detail)}"
        is ScoreState.AsOf -> "AsOf ${state.at}"
        ScoreState.Final -> "Final"
        is ScoreState.Held -> "Held ${quoted(state.detail)}"
    }
    "${shown.home} v ${shown.away} $state"
} ?: "none"

internal fun key(key: FeedKey?): String = key?.let { known -> "${known.sport} ${known.start} ${quoted(known.home)} v ${quoted(known.away)}" } ?: "none"

internal fun school(school: School?): String = school?.let { known -> "${known.id} ${quoted(known.name)} full ${quoted(known.fullName)} logo ${known.logoUrl ?: "none"} color ${color(known.color)}" } ?: "none"

internal fun color(color: ArgbColor?): String = color?.let { known -> String.format(Locale.US, "#%08X", known.argb) } ?: "none"

internal fun chip(chip: Chip?): String = when (chip) {
    null -> "none"
    is Chip.SportChip -> "sport ${chip.sport.key} ${quoted(chip.sport.label)}"
    is Chip.ConferenceChip -> "conference ${chip.conference.key} ${quoted(chip.conference.name)}"
}

/** Whether [load] has loaded, and how much. */
internal fun loaded(load: Load<List<*>>): String = when (load) {
    Load.Loading -> "loading"
    is Load.Loaded -> "loaded, ${load.value.size}, last refresh ${load.lastRefresh}"
    is Load.Failed -> "failed: ${load.reason}"
}

internal fun instant(instant: Instant?): String = instant?.toString() ?: "none"

internal fun quoted(text: String?): String = text?.let { known -> "\"$known\"" } ?: "none"

/** What a case of a day's list is: the moment, the board, the scores setting, the teams starred and the chip. */
internal fun header(case: DayCase): String = buildString {
    appendLine("== ${case.name}")
    appendLine("at ${case.at} (${LOCAL.format(case.at.toJavaInstant().atZone(ZONE.toJavaZoneId()))} in $ZONE)")
    appendLine("board ${case.board.name}")
    appendLine("scores ${if (case.scores) "on" else "off"} | starred ${starred(case.starred)} | chip ${chip(case.chip)}")
}

internal fun starred(starred: Set<String>): String = if (starred.isEmpty()) "none" else starred.sorted().joinToString(", ")

/** [rows] under [title], one line each; "none" for none. */
internal fun StringBuilder.rows(title: String, rows: List<Matchup>, book: RowBook) {
    if (rows.isEmpty()) {
        appendLine("$title: none")
    } else {
        appendLine("$title:")
        for (row in rows) appendLine("  ${line(row, book)}")
    }
}

/** Live's Today of each case. */
internal fun writtenToday(cases: List<Pair<DayCase, Today>>): String {
    val book = RowBook()
    val before = Before()
    val text = cases.joinToString("\n") { (case, today) ->
        buildString {
            append(header(case))
            before.list(this, "chips", today.chips.map(::chip))
            appendLine("chosen ${chip(today.chip)}")
            rows("mine", today.mine, book)
            rows("on air", today.onAir, book)
            rows("later", today.later, book)
            rows("finished", today.finished, book)
            appendLine("hero ${today.hero?.let(book::label) ?: "none"}")
            appendLine("starred ${starred(today.starred)}")
            appendLine(
                "latest ${when (val latest = today.latest) {
                    LatestEpisodes.SomethingOnAir -> "something on air"
                    is LatestEpisodes.NothingOnAir -> "nothing on air, episodes ${loaded(latest.episodes)}"
                }}",
            )
            before.list(this, "logos", today.logos)
        }
    }
    return "$text\n${book.written()}"
}

/** Live's Upcoming of each case. */
internal fun writtenUpcoming(cases: List<Pair<WeekCase, Upcoming>>): String {
    val book = RowBook()
    val before = Before()
    val text = cases.joinToString("\n") { (case, upcoming) ->
        buildString {
            append(header(case.day))
            appendLine("answer listed until ${instant(case.listedUntil)}")
            before.list(this, "chips", upcoming.chips.map(::chip))
            appendLine("chosen ${chip(upcoming.chip)}")
            rows("mine", upcoming.mine, book)
            if (upcoming.days.isEmpty()) appendLine("days: none")
            for (day in upcoming.days) rows("day ${day.date}", day.rows, book)
            appendLine("listed until ${instant(upcoming.listedUntil)}")
            appendLine("starred ${starred(upcoming.starred)}")
        }
    }
    return "$text\n${book.written()}"
}

/** Search's titles of each case. */
internal fun writtenTitles(cases: List<Pair<DayCase, List<Matchup>>>): String {
    val book = RowBook()
    val text = cases.joinToString("\n") { (case, titles) -> header(case) + buildString { rows("titles", titles, book) } }
    return "$text\n${book.written()}"
}

/** A school's page of each case. */
internal fun writtenTeamPages(cases: List<Pair<TeamCase, SchoolPage.Shown>>): String {
    val book = RowBook()
    val text = cases.joinToString("\n") { (case, page) ->
        buildString {
            append(header(case.day))
            appendLine("page ${case.school.sourceUid} | entries ${case.school.entries.sorted().joinToString(", ")} | today ${case.today} | replays ${case.replays}")
            appendLine("favorite ${page.favorite} | starred ${starred(page.starred)}")
            when (val today = page.today) {
                Load.Loading -> appendLine("today: loading")

                is Load.Failed -> appendLine("today: failed: ${today.reason}")

                is Load.Loaded -> {
                    val shown = today.value
                    appendLine("today: loaded, last refresh ${today.lastRefresh}")
                    appendLine("website ${shown.website ?: "none"}")
                    appendLine("chips ${if (shown.chips.isEmpty()) "none" else shown.chips.joinToString("; ", transform = ::chip)}")
                    byStatus("lists", shown.lists, book)
                    if (shown.day == shown.lists) appendLine("day: the lists' rows") else byStatus("day", shown.day, book)
                }
            }
            appendLine("chosen ${chip(page.chip)}")
            appendLine("replays: ${loaded(page.replays)}")
            (page.replays as? Load.Loaded)?.let { replays -> rows("replays", replays.value, book) }
            appendLine("last refresh ${page.lastRefresh}")
        }
    }
    return "$text\n${book.written()}"
}

/** The widget of each case, each row with whether it offers play. */
internal fun writtenWidget(cases: List<Pair<WidgetCase, WidgetContent>>): String {
    val book = RowBook()
    val text = cases.joinToString("\n") { (case, content) ->
        buildString {
            append(header(case.day))
            appendLine("schedule saved ${case.savedAt ?: "never"} | saved on ${case.savedOn}")
            appendLine("games kept ${case.drawnBefore?.let { before -> "from a draw at ${before.at} with the board ${before.board.name}, by a process since killed" } ?: "none"}")
            appendWidget(content, case, book)
        }
    }
    return "$text\n${book.written()}"
}

/** Drive mode's tiles of each case: each row, how far along it is, and what a tap on it plays. */
internal fun writtenDrive(cases: List<Pair<DayCase, OnAir>>): String {
    val rows = RowBook()
    val plays = Book("Plays: what the lines above do not say of what each row plays")
    val text = cases.joinToString("\n") { (case, onAir) ->
        buildString {
            append(header(case))
            tiles("mine", onAir.mine, rows, plays)
            tiles("others", onAir.others, rows, plays)
        }
    }
    return "$text\n${rows.written()}\n${plays.written()}"
}

/** What changes of [playable] with the clock and the board; its label in [plays] stands for the rest. */
internal fun playable(playable: Playable, plays: Book): String {
    val rest = buildString {
        appendLine("  stream ${playable.streamUrl} | title ${quoted(playable.title)} | subtitle ${quoted(playable.subtitle)} | artwork ${playable.artworkUrl ?: "none"} | color ${color(playable.color)}")
        appendLine("  key ${key(playable.feedKey)} | description ${playable.description ?: "none"}")
    }
    return "${plays.label(playable.id, rest)} | ${if (playable.isLive) "live" else "on demand"} | ends ${instant(playable.endsAt)} | starts ${instant(playable.startsAt)} | ${if (playable.gameOver) "game over" else "game not over"}"
}

/** What an intent for each broadcast does in each case. */
internal fun writtenIntents(cases: List<Pair<IntentCase, List<Pair<String, IntentBroadcastOutcome>>>>): String {
    val plays = Book("Plays: what the lines above do not say of what each intent plays")
    val text = cases.joinToString("\n") { (case, outcomes) ->
        buildString {
            append(header(case.day))
            appendLine("${if (case.online) "online: the record fetched" else "offline: no record fetched"} | schedule saved ${case.savedAt ?: "never"}")
            for ((contentUid, outcome) in outcomes) appendLine("$contentUid: ${done(outcome, plays)}")
        }
    }
    return "$text\n${plays.written()}"
}

/** The reminders of each case, in the order they are set. */
internal fun writtenReminders(cases: List<Pair<ReminderCase, List<Reminder>>>): String = cases.joinToString("\n") { (case, reminders) ->
    buildString {
        appendLine("== ${case.day.name}")
        appendLine("at ${case.day.at} (${LOCAL.format(case.day.at.toJavaInstant().atZone(ZONE.toJavaZoneId()))} in $ZONE)")
        appendLine("starred ${starred(case.day.starred)} | undelivered ${starred(case.undelivered)} | answers of the ${if (case.week) "week" else "day"}")
        appendLine(if (reminders.isEmpty()) "reminders: none" else "reminders:")
        for (reminder in reminders) {
            appendLine("  ${reminder.contentUid} | at ${reminder.at} | starts ${reminder.startsAt} | title ${quoted(reminder.title)} | sport ${quoted(reminder.sport)} | sources ${reminder.sourceUids.joinToString(", ")}")
        }
    }
}

/** Per change of the board in [replayed], how many of Live's rows read otherwise than the row of the same id in the list before, and which. */
internal fun writtenRowChanges(replayed: Replayed, starred: Set<String>): String = buildString {
    appendLine("== Live's rows at each change of the board over the recorded evening")
    appendLine("starred ${starred(starred)} | scores on | chip none")
    appendLine("before ${replayed.start}: ${replayed.before.size} rows, the board empty")
    var before = replayed.before
    var total = 0
    replayed.changes.forEachIndexed { index, change ->
        val changed = changed(before, change.rows)
        total += changed.size
        append("${index + 1} at ${change.at} by ${change.cause}: ${changed.size} of ${change.rows.size}")
        appendLine(if (changed.isEmpty()) "" else " | ${changed.joinToString(", ", transform = Matchup::id)}")
        before = change.rows
    }
    appendLine("total: $total rows read otherwise over ${replayed.changes.size} changes of the board")
}

/** Long lists that most cases repeat: each written in full only when it differs from the one the case before wrote under its title. */
internal class Before {
    private val written = HashMap<String, List<String>>()

    fun list(text: StringBuilder, title: String, lines: List<String>) {
        when {
            lines.isEmpty() -> text.appendLine("$title: none")

            written[title] == lines -> text.appendLine("$title: as in the case before")

            else -> {
                text.appendLine("$title:")
                for (line in lines) text.appendLine("  $line")
            }
        }
        written[title] = lines
    }
}

private fun StringBuilder.tiles(title: String, tiles: List<DriveRow>, rows: RowBook, plays: Book) {
    if (tiles.isEmpty()) {
        appendLine("$title: none")
        return
    }
    appendLine("$title:")
    for (tile in tiles) {
        appendLine("  ${line(tile.row, rows)} | airing ${tile.airing}")
        appendLine("    plays ${playable(tile.playable, plays)}")
    }
}

/** [lists] group by group under [title]. */
private fun StringBuilder.byStatus(title: String, lists: ByStatus, book: RowBook) {
    rows("$title, on air", lists.onAir, book)
    rows("$title, later", lists.later, book)
    rows("$title, finished", lists.finished, book)
    rows("$title, replays", lists.replays, book)
}

private fun StringBuilder.appendWidget(content: WidgetContent, case: WidgetCase, book: RowBook) {
    when (content) {
        WidgetContent.NothingSaved -> appendLine("widget: nothing saved")

        WidgetContent.OutOfDate -> appendLine("widget: out of date")

        WidgetContent.NothingOn -> appendLine("widget: nothing on")

        is WidgetContent.Rows -> {
            appendLine("widget:")
            for (row in content.rows) appendLine("  ${line(row, book)} | ${if (row.canPlayAt(case.day.at)) "plays" else "does not play"}")
        }
    }
}

private fun done(outcome: IntentBroadcastOutcome, plays: Book): String = when (outcome) {
    is IntentBroadcastOutcome.Play -> "plays ${playable(outcome.playable, plays)}"
    is IntentBroadcastOutcome.SayNotStarted -> "says ${quoted(outcome.notice)}"
    IntentBroadcastOutcome.OpenQuietly -> "opens quietly"
}
