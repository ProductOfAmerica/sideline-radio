package app.sideline.radio.core

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.reminders.LEAD
import kotlin.time.Instant

/**
 * The score notifications of the games the listener follows ([CoreState.scoreCards]), called score cards so that they
 * are not confused with what the live scores follow ([Followed]). Changed only by [reduce]. A game is followed until it
 * is over, the feed turns out not to have it, scores are switched off, or the listener stops.
 */
data class ScoreCards(
    /** The followed broadcasts, in the order followed; kept in the snapshot. */
    val games: List<ContentItem> = emptyList(),
    /** Unfollowed in this process: left out of a snapshot read after that, as for a card swiped away as the process starts. */
    val unfollowed: Set<String> = emptySet(),
    /** The cards last handed on, by contentUid. */
    val posted: Map<String, ScoreCard> = emptyMap(),
    /** The alarm last handed on ([ScoreCardStep.AlarmAt]); null for none. */
    val alarmAt: Instant? = null,
)

/** What one followed game's notification says. */
data class ScoreCard(
    val contentUid: String,
    /** "Iowa 54, Liberty 50", or "Iowa v Liberty" with no score. */
    val title: String,
    /** The clock, when it starts, or why there is no score. */
    val line: String,
    /** The status bar chip; null for none, and while [startsAt] is set, when Android counts down to it there. */
    val chip: String?,
    /** The game's start, while promoted and still to come; null otherwise. */
    val startsAt: Instant?,
    val homeLogo: String?,
    val awayLogo: String?,
    /** Whether it asks to be a Live Update: a game under way or about to start. */
    val promoted: Boolean,
    /** Whether the follow is over: a card the listener can dismiss, with nothing to stop. */
    val over: Boolean,
)

/** What changes which games are followed. */
sealed interface ScoreCardEvent : CoreEvent {
    /** The listener follows the score of [item]'s game. */
    data class Followed(val item: ContentItem) : ScoreCardEvent

    /** The listener stopped following the broadcast [contentUid]: the game's sheet, the player, Stop following or a swipe. */
    data class Unfollowed(val contentUid: String) : ScoreCardEvent
}

/** What the score cards hand the device. */
sealed interface ScoreCardStep : CoreStep {
    /** Post [card] as its game's notification, or change the one posted. */
    data class Post(val card: ScoreCard) : ScoreCardStep

    /** Post [card], the last of its game's, in place of the game's notification, for the listener to dismiss. */
    data class Finish(val card: ScoreCard) : ScoreCardStep

    /** Remove the notification of [contentUid]'s game. */
    data class Cancel(val contentUid: String) : ScoreCardStep

    /**
     * Start the game-time service at [at] with an exact alarm, in place of the last one asked for; none when null. Only
     * asked for while alarms may be exact, as only an exact one may start it with the app closed.
     */
    data class AlarmAt(val at: Instant?) : ScoreCardStep
}

/** What a game's sheet, or the player's page, offers for following its score. */
sealed interface FollowOffer {
    data object Start : FollowOffer

    /** Followed as [contentUid]: the row's own broadcast or one of its crews'. */
    data class Stop(val contentUid: String) : FollowOffer
}

/** The event that does what [this] offers, following [item]; null for a start with no item yet. */
fun FollowOffer.event(item: ContentItem?): ScoreCardEvent? = when (this) {
    FollowOffer.Start -> item?.let(ScoreCardEvent::Followed)
    is FollowOffer.Stop -> ScoreCardEvent.Unfollowed(contentUid)
}

/** What following [row]'s game offers: null with scores off, and for a game that cannot be followed and is not. */
fun CoreState.followOffer(row: Matchup): FollowOffer? {
    if (choices.switches?.scores != true) return null
    val followed = scoreCards.games.firstOrNull { game -> game.contentUid == row.id || row.crews.any { crew -> crew.id == game.contentUid } }
    if (followed != null) return FollowOffer.Stop(followed.contentUid)
    return FollowOffer.Start.takeIf { row.canBeFollowed() }
}

/** Whether a followed game keeps the game-time service running. */
fun scoreCardsRun(state: CoreState): Boolean = state.choices.switches?.scores == true && state.scoreCards.games.any(state::needsService)

/** The card the game-time service's notification is: the first followed game's that needs the service; null for none. */
fun CoreState.serviceCard(): ScoreCard? = scoreCards.games.firstOrNull(::needsService)?.let { game -> scoreCards.posted[game.contentUid] }

/** When [item]'s game comes to be followed by the game-time service: [LEAD] before its start, as its card is promoted. */
internal fun dueAt(item: ContentItem): Instant? = item.game?.dateInfo?.startDateTime?.minus(LEAD)

// Without exact alarms nothing could start the service at a game with the app closed, so it runs from the follow on.
private fun CoreState.needsService(item: ContentItem): Boolean = reminders.exact != true || dueAt(item)?.let { due -> due <= now } == true

/** A game of two teams, still to be played or in play, of a sport the live scores have and with the clock time they find it by. */
private fun Matchup.canBeFollowed(): Boolean {
    val key = feedKey ?: return false
    if (away == null || topicsOf(key.sport).isEmpty()) return false
    return when (status) {
        is BroadcastStatus.StartsAt, is BroadcastStatus.Pregame, is BroadcastStatus.OnAir -> true
        is BroadcastStatus.Final, is BroadcastStatus.Untimed, is BroadcastStatus.Replay -> false
    }
}
