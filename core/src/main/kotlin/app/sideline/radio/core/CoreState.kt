package app.sideline.radio.core

import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.Heard
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.Listening
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * The process's state, one value, changed only by [reduce]. It holds the [catalog] and what each surface lists, and
 * mirrors what the app's other components hold. What a surface shows is never stored: its selector makes it from this.
 */
data class CoreState(
    /** As the [Clock] read it for the last event, or when the [Core] was made. */
    val now: Instant,
    /** The listener's zone, as the [Clock] read it with [now]: where a day starts for what the surfaces show. */
    val zone: TimeZone = TimeZone.UTC,
    val hosts: Hosts = Hosts(),
    val choices: ListenerChoices = ListenerChoices(),
    /** The live scores' board as their socket last showed it ([Scores.socket]), made again only when it shows another, so that its readers share what it caches. */
    val board: Board = Board(),
    /** The live scores: the socket, what is wanted of it, and their waits. */
    val scores: Scores = Scores(),
    /** As the media service's player last reported it. Read it through [nowPlaying], which gives a broadcast's phase as its row has it. */
    val playing: NowPlaying = NowPlaying(),
    /** The play intents: the latest, and the one waiting to be looked up or for a screen. */
    val intents: Intents = Intents(),
    /**
     * The item the last play intent handed on, with its facts: what [nowPlaying] gives the phase of a loaded item the
     * catalog does not hold from, and what the media service reads that item's facts from ([loadedFacts]). Kept while the
     * media service runs, and never on the device.
     */
    val picked: Picked? = null,
    /** How the media service's player is heard, as it reported ([CoreEvent.Listened]): whether the playing game is held, and how much of it is heard. */
    val listening: Listening = Listening(),
    /** The playing game as far as its listener has heard it, and the changes of it still to be heard. */
    val heard: Heard = Heard(),
    /** The sleep timer as the media service last reported it; null while none runs. */
    val sleepTimer: SleepTimer? = null,
    /**
     * The playing game's hold: the game as far as it is [heard], while [listening] is behind live or a change of it is
     * still to be heard. Every row of it shows this in place of the board's ([shownAs]). Null while the board's is what
     * was heard, and until the topics have the game.
     */
    val hold: HeldGame? = null,
    val catalog: Catalog = Catalog(),
    /** What each surface lists, by its number ([Core.surface]), for as long as it exists. */
    val listed: Map<Int, Listed> = emptyMap(),
    /** The surfaces on screen, of those [listed]: what the one clock wakes for and the live scores follow. */
    val shown: Set<Int> = emptySet(),
    /** The next moment a row of a surface on screen, or the phase of what is playing, reads otherwise. */
    val changesAt: Instant? = null,
    /**
     * The moment the last [CoreStep.WakeAt] named: the soonest of [changesAt], the next wait of the live scores to end
     * ([Scores.dueAt]) and the next change of the playing game to be heard.
     */
    val wakeAt: Instant? = null,
    /** What the live scores follow: the rows the surfaces on screen want the scores of, and the game played live. */
    val followed: Followed = Followed(),
    /** What is kept on this device: as read in at process start, then as last handed on to be written ([CoreStep.Persist]). Null until read in. */
    val snapshot: Snapshot? = null,
    /** The reminders' plan: the alarms set, and what the next plan is made from. */
    val reminders: RemindersPlan = RemindersPlan(),
    /** The home screen widget's plan: what it draws, when it is drawn again, the games it last drew, and the game-time service's alarm. */
    val widget: WidgetPlan = WidgetPlan(),
    /** The followed games and their notifications. */
    val scoreCards: ScoreCards = ScoreCards(),
)

data class CoreTurn(val state: CoreState, val steps: List<CoreStep> = emptyList())
