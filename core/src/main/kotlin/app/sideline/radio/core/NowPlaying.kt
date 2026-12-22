package app.sideline.radio.core

import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.BroadcastWindow
import app.sideline.radio.data.Side
import app.sideline.radio.data.StatusFacts
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.changes
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.scoreOn
import app.sideline.radio.rules.LiveEdge
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.PlayingScore
import app.sideline.radio.rules.map
import app.sideline.radio.rules.playingScore
import app.sideline.radio.time.EPOCH
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * What the player has loaded and how it plays. The item's facts are the ones it was loaded with, never looked up in the
 * catalog, which holds no replay, episode or search result. [CoreState.playing] holds it as the media service's player
 * reported it, which knows no broadcast's phase nor score: the phase in its [status], and its [score], are [nowPlaying]'s.
 */
data class NowPlaying(
    /** The loaded item, or null when nothing is loaded. In [CoreState.playing], with the facts of the play intent that put it there ([withFacts]). */
    val item: Playable? = null,
    val status: Status = Status.Idle,
    /** Null for a stream that cannot be seeked, and while the length is unknown. */
    val duration: Duration? = null,
    val liveEdge: LiveEdge = LiveEdge.Unknown,
    /** Whether the player is set to play when it can, though a call may hold it back: the listener wants it heard. */
    val wantsAudio: Boolean = false,
    /** The game [item] plays live, with its score, as [nowPlaying] gives it; null for none. */
    val score: PlayingScore? = null,
) {
    /** The loaded item's contentUid, or null when nothing is loaded. */
    val id: String? get() = item?.id

    /** Whether the loaded item is a broadcast heard as it happens. */
    val isLive: Boolean get() = item?.isLive == true

    /** [id] while it plays, which a row marks as listened to; null in any other status, its pregame and postgame too. */
    val listeningId: String? get() = id.takeIf { status == Status.Playing }

    /**
     * [id] while its audio is under way or being sought ([Status.offersPause]): what every pause control shows as playing
     * and pauses, the widget's ring included. Unlike [listeningId], held through a pregame, a postgame and a rebuffer.
     */
    val pausableId: String? get() = id.takeIf { status.offersPause() }

    enum class Status {
        /** Nothing loaded, or stopped. */
        Idle,

        /** Connecting, buffering or reconnecting. */
        Loading,

        /** Audio playing: a replay, an episode, or a live broadcast on air. The player reports a live broadcast in any phase as this. */
        Playing,

        /** A live broadcast playing while its row shows its game as not started ([nowPlaying]). */
        Pregame,

        /** A live broadcast playing while its row shows its game as over ([nowPlaying]): the station's postgame show. */
        Postgame,
        Paused,

        /** Played to its end, or a live broadcast closed and did not come back. */
        Ended,

        /** Given up after an error. */
        Failed,

        /** Given up on a live broadcast that has given no audio, as its server says nothing is there yet. The player reports it in any phase as this. */
        NotOnAir,

        /** [NotOnAir] for a broadcast whose row shows its game as over ([nowPlaying]): the station has ended it. */
        NoLongerOnAir,
        ;

        /**
         * Whether playback is under way or being sought (playing, its pregame or postgame, buffering, or waiting between
         * reconnect attempts), so a pause control and the main button offer pause and a toggle pauses. Otherwise a toggle
         * starts audio, which a play intent under way yields to.
         */
        fun offersPause(): Boolean = when (this) {
            Loading, Playing, Pregame, Postgame -> true
            Idle, Paused, Ended, Failed, NotOnAir, NoLongerOnAir -> false
        }
    }
}

/**
 * What is loaded and how it plays, as every surface that shows playback draws it, the notification and a car included:
 * as the player reported it, with a broadcast's phase as [present] shows its row at the state's time, with the state's
 * board and scores switch, and the score of the game it plays live ([scoreOf]). Playing, it is in its pregame, on air or
 * in its postgame; given up, not on air yet or no longer. The core wakes as that phase changes with time
 * ([playingChange]).
 */
fun nowPlaying(state: CoreState): NowPlaying {
    val playing = state.playing
    val item = playing.item ?: return playing
    val status = when (playing.status) {
        Status.Playing, Status.Pregame, Status.Postgame -> state.statusOf(item).heardAs()
        Status.NotOnAir, Status.NoLongerOnAir -> if (state.statusOf(item) is BroadcastStatus.Final) Status.NoLongerOnAir else Status.NotOnAir
        Status.Idle, Status.Loading, Status.Paused, Status.Ended, Status.Failed -> playing.status
    }
    return playing.copy(status = status, score = state.scoreOf(item))
}

/**
 * The facts of the broadcast [id] as a list the core holds has it, the catalog's or a surface's own, a crew's with its
 * own status. Null when none lists it.
 */
internal fun CoreState.listedFacts(id: String): BroadcastFacts? = contentLists().held(id)?.let { held -> held.row.copy(statusFacts = held.statusFacts) }

/**
 * The next moment after the state's time at which the loaded broadcast's phase reads otherwise with nothing else
 * changed: as for a row, from its status by Varsity Network alone ([changes]). Null when none will, or nothing is loaded.
 */
internal fun CoreState.playingChange(): Instant? {
    val item = playing.item ?: return null
    val facts = catalog.held(item.id)?.statusFacts ?: factsOf(item).statusFacts
    return facts.at(now, zone).changes().filter { it > now }.minOrNull()
}

/**
 * The loaded item [id] with the facts the listening state holds of it: as the play intent that handed it on picked it
 * ([CoreState.picked]), which is in the state before the player has the item, or failing that as the state last gave
 * it ([CoreState.playing]). The playback service reads here what the player's media item does not carry, never from
 * the catalog. Null for an item no play intent put there, until it is reported.
 */
fun CoreState.loadedFacts(id: String): Playable? = picked?.item?.takeIf { item -> item.id == id } ?: playing.item?.takeIf { item -> item.id == id }

/**
 * [reported] with its item given the facts this state holds of it ([loadedFacts]), for the player reports none: its
 * media item carries only its id, address and display text. An item no play intent put there keeps what it was
 * reported with. Its game's start and result stay with the intent's facts ([CoreState.picked]).
 */
internal fun CoreState.withFacts(reported: NowPlaying): NowPlaying {
    val item = reported.item ?: return reported
    val facts = loadedFacts(item.id)
    return if (facts == null) {
        reported
    } else {
        reported.copy(item = item.copy(isLive = facts.isLive, description = facts.description, endsAt = facts.endsAt, color = facts.color, feedKey = facts.feedKey))
    }
}

/** [this] as a tap on a row picks it, with no record of its broadcast to read facts from: its own ([ownFacts]). */
fun Playable.picked(): Picked = Picked(this, ownFacts())

/**
 * The game a live [item] plays, by its feed key, as a row of it on air shows it with the state's board: the feed's
 * score in play or its final, the state's hold included. Null for any other item, before the game starts, while the board holds
 * nothing of it, and with scores off or not read yet.
 */
private fun CoreState.scoreOf(item: Playable): PlayingScore? {
    val key = item.feedKey?.takeIf { item.isLive && choices.switches?.scores == true } ?: return null
    return key.scoreOn(board, hold)?.let(key::playingScore)
}

/** How a broadcast whose row shows [this] status is heard while it plays. */
private fun BroadcastStatus.heardAs(): Status = when (this) {
    // Not open yet only by a clock that is off: before its game either way.
    is BroadcastStatus.StartsAt, is BroadcastStatus.Pregame -> Status.Pregame

    is BroadcastStatus.Final -> Status.Postgame

    // A game with no clock time is on air from when it plays; a replay simply plays.
    is BroadcastStatus.OnAir, is BroadcastStatus.Untimed, is BroadcastStatus.Replay -> Status.Playing
}

/**
 * The status the broadcast of [item] has at the state's time, as [present] shows its row with the state's board, hold
 * and scores switch: from the catalog's facts when it holds the broadcast, else from those it was picked with ([factsOf]).
 */
private fun CoreState.statusOf(item: Playable): BroadcastStatus {
    val held = catalog.held(item.id)
    // Until the switches are read, as with scores off: nothing from the board can give a result away.
    val row = present(held?.row ?: factsOf(item), now, zone, board, scoresOn = choices.switches?.scores == true, hold)
    return held?.crew?.let { crew -> row.crews.single { listed -> listed.id == crew }.status } ?: row.status
}

/** The facts of the row that holds a broadcast, and [crew], its id, when it is one of the row's crews rather than the row's own. */
private class Held(val row: BroadcastFacts, val crew: String?) {
    /** What the broadcast's own status is read from. */
    val statusFacts: StatusFacts get() = crew?.let { id -> row.crews.single { listed -> listed.id == id }.statusFacts } ?: row.statusFacts
}

/** The [items] of one list the core holds, and the [logos] its rows find a school's logo in. */
private class ContentList(val items: List<ContentItem>, val logos: List<ContentItem> = items) {
    fun item(id: String): Held? = items.firstOrNull { item -> item.contentUid == id }?.let { item -> Held(item.facts(held = logos), crew = null) }

    fun crew(id: String): Held? = items.asSequence()
        .filter { item -> item.alternates.any { alternate -> alternate.contentUid == id } }
        .map { item -> item.facts(held = logos) }
        .firstOrNull { facts -> facts.crews.any { crew -> crew.id == id } }
        ?.let { facts -> Held(facts, crew = id) }
}

/** Where these lists hold the broadcast [id]: as an item of one, or failing that as a crew of one of theirs. Null when none does. */
private fun List<ContentList>.held(id: String): Held? = firstNotNullOfOrNull { list -> list.item(id) } ?: firstNotNullOfOrNull { list -> list.crew(id) }

/** Where the catalog holds the broadcast [id], in today's list or the week's. Null when it holds none. */
private fun Catalog.held(id: String): Held? = listOf(ContentList(today.load.listed()), ContentList(week.load.map(Scheduled::items).listed())).held(id)

/** Every list a broadcast can have been tapped in: the catalog's, then what each surface holds itself or found. */
private fun CoreState.contentLists(): List<ContentList> {
    val today = catalog.today.load.listed()
    val week = catalog.week.load.map(Scheduled::items).listed()
    val starred = catalog.starred.load.map(StarredWeek::items).listed()
    val surfaces = listed.values.mapNotNull { surface ->
        when (surface) {
            is Listed.Own -> ContentList(surface.items)

            // Today's list lends a search's rows their logos, as it does on screen.
            is Listed.Found -> ContentList(surface.items, logos = surface.items + today)

            // Each shows the catalog's lists.
            is Listed.Widget, Listed.Today, is Listed.Live -> null
        }
    }
    return listOf(ContentList(today), ContentList(week), ContentList(starred)) + surfaces
}

/**
 * The facts of the loaded [item] for a catalog that does not hold it: those the play intent that loaded it was picked
 * with ([CoreState.picked]), or failing that the item's own as the player reports it ([ownFacts]).
 */
private fun CoreState.factsOf(item: Playable): BroadcastFacts = picked?.takeIf { picked -> picked.item.id == item.id }?.facts ?: item.ownFacts()

/**
 * The facts of a broadcast known only by this item: whether it is live, its scheduled end and its game's feed key, and,
 * as the row it was picked from showed them, its game's start ([Playable.startsAt]) and whether its game was over
 * ([Playable.gameOver]). Not when it opened: it was open when picked. As the player reports an item, it has neither of
 * the last two, so such a live one is on air from when it plays, unless the board, by the feed key, has its game not
 * started or over.
 */
private fun Playable.ownFacts(): BroadcastFacts = BroadcastFacts(
    id = id,
    // Only the status of the row made of these is read, so the id stands for every name.
    title = id,
    home = Side(name = id, logoUrl = null, score = null),
    away = null,
    sport = null,
    streamUrl = streamUrl,
    sourceUids = emptyList(),
    genderedSport = null,
    conference = null,
    school = null,
    crew = id,
    game = null,
    crews = emptyList(),
    carriesGame = true,
    feedKey = feedKey,
    statusFacts = StatusFacts(
        isLive = isLive,
        // Long open: it was open when picked, and it plays.
        window = BroadcastWindow(opens = EPOCH, endsAt = endsAt),
        dateInfo = startsAt?.let { start -> DateInfo(startDateTime = start) },
        gameOver = gameOver,
    ),
)
