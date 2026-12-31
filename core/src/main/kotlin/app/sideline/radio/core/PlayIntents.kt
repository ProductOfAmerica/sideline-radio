package app.sideline.radio.core

import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.rules.Playable

/** Where a play intent arrives, which decides when its item may go to the player. */
enum class PlayFrom {
    /** The app: a tap, a widget row, a reminder. Its item goes to the player only while a screen is attached, and leaving the app drops it. */
    App,

    /** The media session: a car's "play this id". It arrives in the media service, which loads the item itself, and needs no screen; the service's end drops it. */
    Session,
}

/** An item to play, with the facts of its broadcast that [nowPlaying] gives its phase from while the catalog does not hold it. */
data class Picked(val item: Playable, val facts: BroadcastFacts)

/** A play intent numbered [sequence] ([Core.intent]), from [from]: [picked] once resolved, null while it is looked up. */
data class PlayIntent(val sequence: Long, val from: PlayFrom, val picked: Picked?)

/** The play intents as the core holds them ([CoreState.intents]). The latest wins by its sequence. */
data class Intents(
    /** The sequence of the latest intent, or of audio the app started otherwise ([PlayEvent.Started]); 0 before any. Any intent below it has lost. */
    val latest: Long = 0,
    /** The latest intent while it is looked up, or once resolved, while it waits for a screen. Null once handed on or dropped. */
    val pending: PlayIntent? = null,
    /** The sequence of the last intent whose item was handed on to the player; 0 before any. */
    val handedOn: Long = 0,
)

/** What changes the play intents. */
sealed interface PlayEvent : CoreEvent {
    /** An intent numbered [sequence] from [from]: [picked] when the asker has it already, as a tap on a row does; else null, and [Resolved] follows. */
    data class Asked(val sequence: Long, val from: PlayFrom, val picked: Picked? = null) : PlayEvent

    /** The intent [sequence] looked up: [picked], or null when there is nothing to play. Taken only for the intent pending. */
    data class Resolved(val sequence: Long, val picked: Picked?) : PlayEvent

    /** Audio the app started on what is loaded, numbered [sequence] as an intent is: a resume, Try again or Jump to live. An intent under way loses to it. */
    data class Started(val sequence: Long) : PlayEvent
}

/**
 * Asks from [from] to play [picked]; or, when null, what the asker looks up and hands on as [PlayEvent.Resolved] under
 * the sequence returned.
 */
fun Core.play(from: PlayFrom, picked: Picked? = null): Long = intent().also { sequence -> post(PlayEvent.Asked(sequence, from, picked)) }

/**
 * Asks from the app to play [item], tapped on a screen, which has no record of its broadcast to give: with its own facts
 * ([picked]). It is handed on with the facts of its broadcast as a list the core holds has it, which name its teams.
 */
fun Core.playTapped(item: Playable) {
    play(PlayFrom.App, item.picked())
}

/** [event] applied to the play intents, with the player step when the intent pending is handed on. An event older than the latest is dropped. */
internal fun CoreState.after(event: PlayEvent): CoreTurn = when (event) {
    is PlayEvent.Asked -> if (event.sequence > intents.latest) {
        copy(intents = intents.copy(latest = event.sequence, pending = PlayIntent(event.sequence, event.from, event.picked))).handingOn()
    } else {
        CoreTurn(this)
    }

    is PlayEvent.Started -> CoreTurn(if (event.sequence > intents.latest) copy(intents = intents.copy(latest = event.sequence, pending = null)) else this)

    is PlayEvent.Resolved -> {
        val pending = intents.pending?.takeIf { intent -> intent.sequence == event.sequence }
        when {
            pending == null -> CoreTurn(this)
            event.picked == null -> CoreTurn(copy(intents = intents.copy(pending = null)))
            else -> copy(intents = intents.copy(pending = pending.copy(picked = event.picked))).handingOn()
        }
    }
}

/**
 * The intent pending, handed on once it is resolved, and one from the app only while a screen is attached. Its item's
 * facts go into the state ([CoreState.picked]) in the turn whose step hands the item to the player, so the player's first
 * report of it is read with them. A session's intent has no step: the media service, which asked, loads the item once
 * it reads that the intent was handed on ([Intents.handedOn]).
 */
internal fun CoreState.handingOn(): CoreTurn {
    val intent = intents.pending
    val asked = intent?.picked
    val waitsForScreen = intent?.from == PlayFrom.App && Host.Screen !in hosts
    if (asked == null || waitsForScreen) return CoreTurn(this)
    val picked = if (intent.from == PlayFrom.App) asked.listed(this) else asked
    val handed = copy(picked = picked, intents = intents.copy(pending = null, handedOn = intent.sequence))
    return CoreTurn(handed, if (intent.from == PlayFrom.App) listOf(CoreStep.Play(picked.item)) else emptyList())
}

/**
 * This state with one [host] fewer. Leaving the app, the last screen's detach drops an intent from the app, unless
 * the screen is [rotating]. The media service's end drops one from the session, whose lookup it cuts off, and ends what
 * the service was handed ([CoreState.picked]).
 */
internal fun CoreState.detached(host: Host, rotating: Boolean): CoreState {
    val left = copy(hosts = hosts.detach(host))
    return when {
        host in left.hosts -> left
        host == Host.Screen && !rotating -> left.dropping(PlayFrom.App)
        host == Host.Playback -> left.dropping(PlayFrom.Session).copy(picked = null)
        else -> left
    }
}

/** This state without the intent pending, if that is [from] there. */
private fun CoreState.dropping(from: PlayFrom): CoreState = if (intents.pending?.from == from) copy(intents = intents.copy(pending = null)) else this

/** A tap on a screen picks with the item's own facts, which name no teams: the listed broadcast's stand in for them. */
private fun Picked.listed(state: CoreState): Picked = if (facts.away != null) this else state.listedFacts(item.id)?.let { listed -> copy(facts = listed) } ?: this
