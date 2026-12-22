package app.sideline.radio.core

import app.sideline.radio.data.scores.ZlibInflater
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.reasonFor
import app.sideline.radio.rules.requestFailure
import kotlinx.coroutines.CoroutineScope
import java.io.IOException

/**
 * The [core] and the performers that carry out its steps, in [scope] at the time [clock] gives: the app's wiring, which a
 * test runs as the app does with fakes at its edges. Each performer is built when first used, and only then calls the
 * one of [content], [store], [ports] and [transport] it needs, so that building this reads no file and opens no connection.
 */
// One parameter for each edge of the core, which the app fills with the device's and a test with fakes.
@Suppress("LongParameterList")
class CoreWiring(
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val content: () -> ContentSource,
    private val store: () -> SnapshotStore,
    private val ports: () -> ReminderPorts,
    private val transport: () -> ScoreTransport,
    private val zlib: ZlibInflater,
    /** Plays the item of a [CoreStep.Play]. Called from the core's loop. */
    private val play: (Playable) -> Unit,
    /** Carries out a [WidgetStep]. Called from the core's loop. */
    private val widget: (WidgetStep) -> Unit,
    /** Carries out a [ScoreCardStep]. Called from the core's loop. */
    private val scoreCards: (ScoreCardStep) -> Unit,
    /** Sees each [ScoreStep] before the score link carries it out. */
    private val logScoreStep: (ScoreStep) -> Unit = {},
    /** The words a failed list shows for the failure. */
    private val failure: (IOException) -> String = { exception -> reasonFor(requestFailure(exception)) },
) {
    /** Hands each of its steps to the performer for it, or to [play], [widget] or [scoreCards]. */
    val core: Core by lazy { Core(clock, scope, ::perform) }

    /** Reads the snapshot kept into the [core] ([Snapshots.restore]), and keeps the ones it hands on. */
    val snapshots: Snapshots by lazy { Snapshots(store(), scope, post = ::post) }

    /** Carries out the reminders' plans the [core] hands on, and settles a receiver's or a job's refresh. */
    val reminding: Reminding by lazy { Reminding(snapshots, ports(), scope, post = ::post) }

    /** Settles what a receiver asks of the score cards. */
    val cards: CardSettling by lazy { CardSettling(core, snapshots, scope) }

    private val catalogFetches: CatalogFetches by lazy { CatalogFetches(content(), LatestWins(scope), clock, post = ::post, failure = failure) }

    private val waker: Waker by lazy { Waker(scope, clock, post = ::post) }

    private val scoreLink: ScoreLink by lazy { ScoreLink(transport(), zlib, scope, clock, post = ::post) }

    private fun perform(step: CoreStep) {
        when (step) {
            is CoreStep.FetchList -> catalogFetches.perform(step)

            is CoreStep.WakeAt -> waker.perform(step)

            is CoreStep.Persist -> snapshots.perform(step)

            is CoreStep.Remind -> reminding.perform(step)

            is ScoreStep -> {
                logScoreStep(step)
                scoreLink.perform(step)
            }

            is CoreStep.Play -> play(step.item)

            is WidgetStep -> widget(step)

            is ScoreCardStep -> scoreCards(step)
        }
    }

    // The core read at each event, not bound once: building a performer does not build the core.
    private fun post(event: CoreEvent) = core.post(event)
}
