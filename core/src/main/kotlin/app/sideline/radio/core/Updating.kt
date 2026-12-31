package app.sideline.radio.core

import app.sideline.radio.rules.ConfirmScreen
import app.sideline.radio.rules.InstallMessage
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateEvent
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateState
import app.sideline.radio.rules.UpdateStep
import app.sideline.radio.rules.after
import app.sideline.radio.rules.event
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How long Android is given to answer while the app is on screen: it sends no word after some ways of leaving its own. An
 * update of Signal's had ended the process in 3 s (https://github.com/signalapp/Signal-Android/issues/13697).
 */
private val ANSWER_WAIT: Duration = 8.seconds

/**
 * The app's update of itself: downloads the newer release's APK, checks it and has Android install it, through the [ports].
 * Nothing begins one but [start], which only a tap on the app's own screens may call. Installing ends the process, so
 * nothing is installed while audio is under way in the [core] ([audioUnderWay]). [releaseSigner] is the SHA-256, in hex, of
 * the certificate the releases are signed with: Android puts them in place of no copy signed otherwise.
 *
 * The process has one, and a new process starts with none under way: what an earlier one left with Android waits there for
 * the listener's answer, and is given up once audio is under way. A loop in [scope] applies each event in its turn ([after])
 * and carries out the turn's steps in order; a download and an install run beside it ([UpdateWork]), one at a time, as no
 * state begins another while one runs.
 */
class Updating(private val ports: UpdatePorts, releaseSigner: String, private val core: StateFlow<CoreState>, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Idle)

    val state: StateFlow<UpdateState> = mutableState

    private val work = UpdateWork(ports, releaseSigner, core, ::post)

    /** The release newer than this build, null while there is none: without its APK where this copy or this phone cannot take that, which leaves its release page. */
    val newer: Flow<NewerRelease?> = ports.releases.newerPublished.map(work::offered).distinctUntilChanged()

    private val posted = Channel<UpdateEvent>(Channel.UNLIMITED)

    init {
        scope.launch { for (event in posted) on(event) }
        scope.launch { takeBackForAudio() }
    }

    /**
     * The listener asks for [release], as [newer] gave it: begins its download, or installs it when it is the one held. False,
     * and nothing begins, while audio is under way. Nothing changes while an update runs.
     */
    fun start(release: NewerRelease): Boolean {
        if (core.value.audioUnderWay) return false
        post(UpdateEvent.Tapped(release))
        return true
    }

    /** What Android's installer says, as UpdateReceiver read it. Of any session but the one this process handed over last, it changes nothing. */
    fun answered(message: InstallMessage) {
        message.event(ports.installer.ownPackage, ports.installer::isSystemApp)?.let(::post)
    }

    /**
     * Runs while the app is on screen, from the activity there: opens each screen on which Android has the listener confirm
     * with [open], which says whether it could, and offers the update again where Android leaves it without an answer. On the
     * main thread, until it is cancelled.
     */
    suspend fun follow(open: (screen: ConfirmScreen, session: Int) -> Boolean) {
        state.collectLatest { update -> if (update is UpdateState.WithAndroid) askOrWait(update, open) }
    }

    /** This build has just taken another's place: the APK it may have come from goes, and what the one before left with Android. */
    fun replaced() = post(UpdateEvent.Replaced)

    private suspend fun askOrWait(update: UpdateState.WithAndroid, open: (ConfirmScreen, Int) -> Boolean) {
        val question = update.question
        if (question != null) {
            ask(question, update.session, open)
        } else if (!update.overdue) {
            delay(ANSWER_WAIT)
            post(UpdateEvent.Overdue(update.session))
        }
    }

    private fun ask(question: ConfirmScreen, session: Int, open: (ConfirmScreen, Int) -> Boolean) {
        // The last look before Android's screen, whose button installs with nothing of the app's in between.
        if (core.value.audioUnderWay) return post(UpdateEvent.AudioStarted)
        post(UpdateEvent.Opened(session))
        if (!open(question, session)) post(UpdateEvent.Refused(session, UpdateFailure.Unexplained))
    }

    private fun post(event: UpdateEvent) {
        posted.trySend(event)
    }

    private suspend fun on(event: UpdateEvent) {
        val turn = mutableState.value.after(event)
        mutableState.value = turn.state
        turn.steps.forEach { step -> perform(step) }
    }

    private suspend fun perform(step: UpdateStep) {
        when (step) {
            is UpdateStep.Download -> beside { work.download(step) }
            is UpdateStep.Install -> beside { work.install(step.release) }
            is UpdateStep.Abandon -> ports.installer.abandon(step.session)
            UpdateStep.AbandonLeftovers -> work.abandonLeftovers()
            UpdateStep.Delete -> ports.download.delete()
        }
    }

    /** Runs [step] beside the loop, and posts why when it stops. */
    private fun beside(step: suspend () -> Unit) {
        scope.launch {
            try {
                step()
            } catch (stopped: UpdateStopped) {
                post(UpdateEvent.Stopped(stopped.failure))
            }
        }
    }

    /** Has the APK taken back from Android whenever audio is under way: until the listener confirms, or Android begins, it is not installed yet. */
    private suspend fun takeBackForAudio() {
        val underWay = core.map { playing -> playing.audioUnderWay }.distinctUntilChanged()
        combine(state, underWay) { update, audio -> (update as? UpdateState.WithAndroid)?.session to audio }
            .distinctUntilChanged()
            .collect { (_, audio) -> if (audio) post(UpdateEvent.AudioStarted) }
    }
}
