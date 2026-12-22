package app.sideline.radio

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Picked
import app.sideline.radio.core.nowPlaying
import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.data.headline
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.present
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.ShownBoard
import app.sideline.radio.rules.notStartedNotice
import app.sideline.radio.ui.components.rowStatus
import app.sideline.radio.ui.player.covers
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** What a home screen widget row or a reminder does once its broadcast is looked up. See [resolveIntentBroadcast]. */
sealed interface IntentBroadcastOutcome {
    /** Play [playable], with [facts], its record's, which give its phase while the catalog does not hold it. */
    data class Play(val playable: Playable, val facts: BroadcastFacts) : IntentBroadcastOutcome {
        val picked: Picked get() = Picked(playable, facts)
    }

    /**
     * Nothing to play: the game's sheet opens, which says why. [notice] stands in for it where the sheet may not open:
     * when it starts, else its names and status; null for a broadcast nothing is known of.
     */
    data class ShowGame(val notice: String?) : IntentBroadcastOutcome
}

/**
 * What is loaded, when a tap for the broadcast [contentUid] names it: the item itself, or one of the game its play intent
 * picked, so that the crew heard stays on. Null otherwise, and the broadcast is looked up.
 */
fun CoreState.loadedFor(contentUid: String): NowPlaying? {
    val loaded = nowPlaying(this)
    val id = loaded.id ?: return null
    val sameGame = picked?.let { pick -> pick.covers(contentUid) && pick.covers(id) } == true
    return loaded.takeIf { id == contentUid || sameGame }
}

/**
 * What an intent for the broadcast [contentUid] does at [now] in [zone]: play it, else show its game. It reads
 * [fetched], the broadcast's record from the API, or when that could not be fetched (null), [saved]:
 * today's list as the core's catalog holds it ([app.sideline.radio.core.todayListed]), whose answers are
 * saved as the schedule widget rows are made from. A reminder's broadcast was found in a list filtered
 * by team, which the catalog does not hold, so offline it is there only if today's whole list held it
 * too. Its status is decided with the live scores' [board] and the playing game's hold, as the widget
 * row's is: empty, with no hold, with scores switched off, so the row is Varsity Network's.
 */
// One parameter for each thing the outcome depends on, each of which a test fixes.
@Suppress("LongParameterList")
fun resolveIntentBroadcast(fetched: ContentItem?, saved: List<ContentItem>, contentUid: String, now: Instant, zone: TimeZone, board: ShownBoard): IntentBroadcastOutcome {
    val item = fetched ?: saved.firstOrNull { it.contentUid == contentUid } ?: return IntentBroadcastOutcome.ShowGame(notice = null)
    // The saved list holds the logo of a school without one that this item alone does not (schoolLogo).
    val facts = item.facts(held = listOf(item) + saved)
    val row = present(facts, now, zone, board.board, scoresOn = true, board.hold)
    val playable = row.playableAt(now)
    return if (playable != null) {
        IntentBroadcastOutcome.Play(playable, facts)
    } else {
        val notice = notStartedNotice(row, now, zone) ?: "${row.headline}, ${rowStatus(row, listening = false, withDay = true, today = ListenerDay(now, zone)).text}"
        IntentBroadcastOutcome.ShowGame(notice)
    }
}
