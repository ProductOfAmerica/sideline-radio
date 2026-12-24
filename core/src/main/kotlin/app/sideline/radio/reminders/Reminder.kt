package app.sideline.radio.reminders

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crests
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.crests
import app.sideline.radio.data.facts
import app.sideline.radio.data.headline
import app.sideline.radio.data.isGame
import app.sideline.radio.data.linkedAsRows
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.shownStart
import app.sideline.radio.rules.startTime
import kotlinx.datetime.TimeZone
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** How long before a broadcast starts its reminder goes off. */
val LEAD: Duration = 10.minutes

/**
 * The most reminders set at once. Android refuses an app more than 500 alarms (AlarmManagerService's
 * MAX_ALARMS_PER_UID), and the widget sets some too. Every school's broadcasts of a busy week are about this many
 * (WEEK_TAKE), and the ones left out are set by a later plan, once sooner ones have gone off.
 */
internal const val REMINDERS_MAX = 400

/** The most characters a reminder may hold: several times what a real one does, and far less than Android lets an intent carry (1 MB). */
internal const val REMINDER_CHARS_MAX = 10_000

/** What Settings and Android's channel say the reminders are. */
val REMINDER_EXPLANATION: String = "A notification ${LEAD.inWholeMinutes} minutes before your teams' games and shows start"

// The word each sport's reporting uses for its start. The others have none everyone knows: women's lacrosse starts with
// a draw, not a faceoff.
private val START_WORDS: Map<String, String> = mapOf(
    "kickoff" to listOf("Football", "Men's soccer", "Women's soccer"),
    "tip-off" to listOf("Men's basketball", "Women's basketball"),
    "first pitch" to listOf("Baseball", "Softball"),
    "puck drop" to listOf("Men's hockey", "Women's hockey"),
    "faceoff" to listOf("Men's lacrosse"),
    "first serve" to listOf("Men's volleyball", "Women's volleyball"),
).flatMap { (word, sports) -> sports.map { sport -> sport to word } }.toMap()

/** A notification to post at [at], [LEAD] before the broadcast [contentUid] starts ([shownStart]: its game's start, when it has one). */
data class Reminder(
    val contentUid: String,
    val at: Instant,
    val startsAt: Instant,
    /** "Iowa v Liberty", or the broadcast's title when it has no opponent. */
    val title: String,
    /** "Men's basketball", as the rows name it. */
    val sport: String?,
    /** What favorites match on. Checked again when the reminder goes off. */
    val sourceUids: List<String>,
    /** The teams of its picture, as the player draws them. */
    val crests: Crests? = null,
)

/** The line under the title: "Men's basketball, tip-off at 7:00 pm", or "Wrestling, 7:00 pm", the start in [zone]. */
fun Reminder.line(zone: TimeZone): String {
    val time = startTime(startsAt, zone)
    val start = START_WORDS[sport]?.let { word -> "$word at $time" } ?: time
    return listOfNotNull(sport, start).joinToString(", ")
}

/**
 * The reminders to set for [items]: one for each live broadcast of a [starred] team whose
 * reminder is still to come at [now], the soonest first, at most [REMINDERS_MAX]. Of two copies of a broadcast, the first wins.
 * Broadcasts linked as one game are one reminder, for the one its row stands for ([linkedAsRows]).
 * [zone] is the listener's, as [present] takes it.
 *
 * [undelivered] are the broadcasts whose alarm was set and has not gone off, for instance because
 * the phone was off at the time. Theirs are kept, already due, until the broadcast starts, though
 * it may have opened for its pregame.
 */
fun reminders(items: List<ContentItem>, starred: Set<String>, now: Instant, zone: TimeZone, undelivered: Set<String>): List<Reminder> {
    val live = items.filter { item -> item.isLive && item.isOf(starred) }.distinctBy { it.contentUid }
    // Two starred schools' crews of one game, a school's two calls of it, or a show linked to it.
    val standing = live.map { it.rowAt(now, zone) }.linkedAsRows(starred).mapTo(HashSet()) { it.id }
    return live.asSequence()
        .filter { it.contentUid in standing }
        .mapNotNull { it.toReminder(now, zone) }
        // Any other whose time has passed was posted, or came to light too late to be of use.
        .filter { it.isStillToCome(now, undelivered) }
        .sortedBy { it.at }
        .take(REMINDERS_MAX)
        .toList()
}

/**
 * Of the live [items], what to keep for the refreshes that ask the server nothing (after a restart)
 * or only about later days (the daily job): each broadcast of a [starred] team whose start is after
 * [now], once. Not only those still to open: a game can start five hours after.
 */
fun keptForLater(items: List<ContentItem>, starred: Set<String>, now: Instant, zone: TimeZone): List<ContentItem> = items.filter { item -> item.isOf(starred) && item.toReminder(now, zone).startsAfter(now) }
    .distinctBy { it.contentUid }

/**
 * The reminders of the [scheduled] broadcasts, made from the [known] copies they were set from as
 * [reminders] made them, so each reads as its alarm carries it. None for a game started by [now]:
 * its reminder is past.
 */
fun scheduledReminders(known: List<ContentItem>, scheduled: Set<String>, now: Instant, zone: TimeZone): List<Reminder> = known.filter { it.contentUid in scheduled }.mapNotNull { it.toReminder(now, zone) }

/**
 * Null for a broadcast whose game has started, which leaves nothing to remind of, and for one with
 * no clock time (to be decided, or all day): a later answer that gives it a time brings its reminder.
 * Null too for one with more text than an alarm should carry ([fitsAlarm]).
 */
private fun ContentItem.toReminder(now: Instant, zone: TimeZone): Reminder? {
    val row = rowAt(now, zone)
    val start = when (val status = row.status) {
        is BroadcastStatus.NotStarted -> shownStart(status)

        // A game over has started too, so an undelivered reminder is not kept for it either. A
        // replay is not live: the callers take live items only.
        is BroadcastStatus.Untimed, is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> return null
    }
    return Reminder(
        contentUid = contentUid,
        at = start.minus(LEAD),
        startsAt = start,
        // As the player titles a broadcast.
        title = row.headline,
        // A show's contexts name a sport too, but it is no game of that sport.
        sport = row.genderedSport?.label?.takeIf { row.game != null || isGame() } ?: row.sport,
        sourceUids = row.sourceUids,
        crests = row.crests(),
    ).takeIf { it.fitsAlarm() }
}

/** Whether this reminder is small enough for its alarm. Its text form holds every field the alarm carries. */
private fun Reminder.fitsAlarm(): Boolean = toString().length <= REMINDER_CHARS_MAX

/** This broadcast's row at [now] in [zone] as [present] makes it with no board: its status and links Varsity Network's, all a reminder reads. */
private fun ContentItem.rowAt(now: Instant, zone: TimeZone): Matchup = present(facts(), now, zone, Board(), scoresOn = true)

/** Whether one of this broadcast's sources is of a [starred] team. */
private fun ContentItem.isOf(starred: Set<String>): Boolean = sources.any { source -> source.sourceUid in starred }

/** Whether this reminder is for a game that starts after [now]. None is not. */
private fun Reminder?.startsAfter(now: Instant): Boolean = this != null && startsAt > now

/** Whether this reminder has yet to go off at [now], or is one of the [undelivered] still due before its game starts. */
private fun Reminder.isStillToCome(now: Instant, undelivered: Set<String>): Boolean = at > now || (contentUid in undelivered && startsAt > now)
