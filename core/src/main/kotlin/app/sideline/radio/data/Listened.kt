package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.InstantSerializer
import app.sideline.radio.rules.Playable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Rows on the Continue listening card (owner's decision, 2026-12-06). */
const val LISTED = 3

/** A podcast's sign-off or a broadcast's last half minute: left there, the item counts as played. */
val FINISHED_WITHIN: Duration = 30.seconds

/** Heard again on resuming. */
val REWIND: Duration = 5.seconds

/** One replay or episode the listener played, and where they are in it. */
@Serializable
data class Listened(
    /** The API's contentUid: what the item is fetched again by, as its stream address expires. */
    val id: String,
    val item: ListenedItem,
    val progress: Progress,
    /** Null when the player did not know it. */
    val lengthMs: Long?,
    @Serializable(with = InstantSerializer::class) val lastPlayed: Instant,
    /**
     * Whether the listener took it out of Continue listening and has not played it since. Its position is kept. Left out
     * while false, so that such an entry is stored as it was before this was kept.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val removed: Boolean = false,
) {
    /** [lengthMs] as a Duration: the stored entries keep milliseconds. */
    val length: Duration? get() = lengthMs?.milliseconds
}

/**
 * The live broadcast played since the last replay or episode, kept so that a play button resumes it. Its texts and
 * [artworkUrl] are what Android shows of it with no network; [endsAt] is its scheduled end, when the API gave one.
 */
@Serializable
data class LastLive(
    val id: String,
    val title: String? = null,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    @Serializable(with = InstantSerializer::class) val endsAt: Instant? = null,
    /** The teams of its picture. Null for a record kept before this was, which is shown with [artworkUrl]. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val crests: Crests? = null,
)

/** What Continue listening draws of an item, kept so that it draws without a request. Never a score. */
@Serializable
sealed interface ListenedItem {

    /** The primary color of the item's school or show, which Listen's wash is drawn from. Null for a record kept before this was, and when the API gave none. */
    val color: ArgbColor?

    /** A finished broadcast: a game, or a show with no opponent ([away] null), which [title] names. */
    @Serializable
    @SerialName("replay")
    data class Replay(val home: ReplayTeam, val away: ReplayTeam?, val title: String, val sport: String?, override val color: ArgbColor? = null) : ListenedItem

    /** [title] and [show] are null when the API names none. */
    @Serializable
    @SerialName("episode")
    data class Episode(val title: String?, val show: String?, val artworkUrl: String?, override val color: ArgbColor? = null) : ListenedItem
}

/**
 * A team of a kept replay. [name] is null for the home side of a broadcast that names no school; earlier builds kept an
 * empty one, and no [color] or [schoolId], which its picture is toned by ([Crest]).
 */
@Serializable
data class ReplayTeam(
    val name: String?,
    val logoUrl: String?,
    // Both left out while null, so that a record kept before them is written back as it was.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val color: ArgbColor? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val schoolId: Int? = null,
)

@Serializable
sealed interface Progress {
    /** Stopped [positionMs] in. */
    @Serializable
    @SerialName("unfinished")
    data class Unfinished(val positionMs: Long) : Progress {
        /** [positionMs] as a Duration: the stored entries keep milliseconds. */
        val position: Duration get() = positionMs.milliseconds
    }

    /** Played to its end, or to less than [FINISHED_WITHIN] from it. */
    @Serializable
    @SerialName("finished")
    data object Finished : Progress
}

/** How much of a replay or an episode was heard, as its rows say it. */
sealed interface HeardSoFar {
    /** Played to its end ([Progress.Finished]). */
    data object Whole : HeardSoFar

    /** Stopped [fraction] of the way in, from 0 to 1, with [left] to go. */
    data class Part(val fraction: Float, val left: Duration) : HeardSoFar
}

// Rules.

/**
 * What was heard of each item [entries] keeps, by its id. Nothing for one stopped in an item of unknown length, of which
 * neither a progress line nor the time left can be drawn.
 */
fun heardOf(entries: List<Listened>): Map<String, HeardSoFar> = entries.mapNotNull { entry ->
    val length = entry.length
    val heard = when (val progress = entry.progress) {
        Progress.Finished -> HeardSoFar.Whole
        is Progress.Unfinished -> length?.let { whole -> HeardSoFar.Part(fraction = (progress.position / whole).toFloat(), left = whole - progress.position) }
    }
    heard?.let { kept -> entry.id to kept }
}.toMap()

/** Where a listener [position] into an item of [length] stands: finished once less than [FINISHED_WITHIN] is left. */
fun progressAt(position: Duration, length: Duration?): Progress = if (length != null && length - position < FINISHED_WITHIN) Progress.Finished else Progress.Unfinished(position.inWholeMilliseconds)

/** How far the player has got with the item it has, as the playback service follows it. */
enum class ItemPhase {
    /** Set, and not ready since: its position is where it was asked to start, not where the listener is. */
    Opening,

    /** Ready at least once since it was set: playing, paused, buffering, or stopped where the listener left it. */
    Open,

    /** Played to its end. */
    Ended,
}

enum class PhaseEvent { Ready, Ended, Sought }

fun ItemPhase.after(event: PhaseEvent): ItemPhase = when (event) {
    PhaseEvent.Ready -> ItemPhase.Open

    PhaseEvent.Ended -> ItemPhase.Ended

    PhaseEvent.Sought -> when (this) {
        // Where it starts may move before it has opened; the listener has not been anywhere in it yet.
        ItemPhase.Opening -> ItemPhase.Opening

        // Back into an item played to its end, as Play does from there.
        ItemPhase.Open, ItemPhase.Ended -> ItemPhase.Open
    }
}

/**
 * Whether a seek plays an item again: one in [phase] played to its end, on a player still told to play ([playWhenReady]).
 * Play on such an item is a seek back with no change of that, which is how a press of play is otherwise heard.
 */
fun seekPlaysAgain(phase: ItemPhase, playWhenReady: Boolean): Boolean = phase == ItemPhase.Ended && playWhenReady

/** What the playback service reads of its player at one moment. */
data class PlayerSnapshot(
    val id: String,
    val isLive: Boolean,
    /** What the card draws of it, as it came with the item ([app.sideline.radio.rules.Playable.description]); null when none came. */
    val item: ListenedItem?,
    val seekable: Boolean,
    val position: Duration,
    val length: Duration?,
    val phase: ItemPhase,
)

/**
 * The one rule for what is kept of [snapshot], taken at [now]: an entry, or nothing. Nothing for a
 * live broadcast, for an item that cannot seek (it could not resume), for one that came with no
 * description, and for one not yet ready, whose position is not the listener's.
 */
fun listenedFrom(snapshot: PlayerSnapshot, now: Instant): Listened? {
    val item = snapshot.item
    val cannotResume = snapshot.isLive || !snapshot.seekable
    if (cannotResume || item == null) return null
    val progress = when (snapshot.phase) {
        ItemPhase.Opening -> null
        ItemPhase.Open -> progressAt(position = snapshot.position, length = snapshot.length)
        ItemPhase.Ended -> Progress.Finished
    }
    return progress?.let { kept -> Listened(snapshot.id, item, kept, lengthMs = snapshot.length?.inWholeMilliseconds, lastPlayed = now) }
}

/** What is kept of the live broadcast [item] in [phase]: itself once it has been ready, else nothing. */
fun liveHeard(item: Playable?, phase: ItemPhase): LastLive? = item
    ?.takeIf { it.isLive && phase != ItemPhase.Opening }
    ?.let { live -> LastLive(id = live.id, title = live.title, subtitle = live.subtitle, artworkUrl = live.artworkUrl, endsAt = live.endsAt, crests = live.crests) }

/**
 * Where an item being played starts, from its [entry]: null for its own start. A live broadcast never
 * resumes. A finished item plays again from its start. An unfinished one starts [REWIND] before
 * where the listener stopped, so they hear the last words again.
 */
fun resumeAt(isLive: Boolean, entry: Listened?): Duration? {
    if (isLive || entry == null) return null
    return when (val progress = entry.progress) {
        Progress.Finished -> null
        is Progress.Unfinished -> (progress.position - REWIND).coerceAtLeast(Duration.ZERO)
    }
}

/** An unfinished entry, as Continue listening lists it. */
data class InProgress(val entry: Listened, val position: Duration)

/**
 * What Continue listening lists: the [LISTED] most recently played unfinished entries not [Listened.removed], the most
 * recently played first. Older unfinished ones stay kept and show once one of these is finished, removed or cleared.
 */
fun inProgress(entries: List<Listened>): List<InProgress> = entries.mapNotNull { entry ->
    when (val progress = entry.progress) {
        Progress.Finished -> null
        is Progress.Unfinished -> InProgress(entry, progress.position).takeUnless { entry.removed }
    }
}.take(LISTED)

/** What is kept of a replay of this row's game: its teams' names, logos and colors, its sport as the rows name it and the [color] it plays with. Its score is left behind. */
fun Matchup.replayDescription(color: ArgbColor?): ListenedItem.Replay = ListenedItem.Replay(
    home = ReplayTeam(name = home.name, logoUrl = home.logoUrl, color = school?.color, schoolId = home.schoolId),
    away = away?.let { ReplayTeam(name = it.name, logoUrl = it.logoUrl, color = schoolOf(it)?.color, schoolId = it.schoolId) },
    title = title,
    sport = genderedSport?.label,
    color = color,
)
