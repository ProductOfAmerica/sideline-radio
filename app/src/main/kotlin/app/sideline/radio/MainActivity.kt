package app.sideline.radio

import android.app.ActivityManager
import android.app.SearchManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.withStarted
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.Host
import app.sideline.radio.core.PlayEvent
import app.sideline.radio.core.PlayFrom
import app.sideline.radio.core.gameTimeDue
import app.sideline.radio.core.nowPlaying
import app.sideline.radio.core.play
import app.sideline.radio.core.restored
import app.sideline.radio.core.todayAnsweredAt
import app.sideline.radio.core.todayListed
import app.sideline.radio.data.api.item
import app.sideline.radio.playback.playFromSearch
import app.sideline.radio.rules.ShownBoard
import app.sideline.radio.ui.AppShell
import app.sideline.radio.ui.FirstFrameGate
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.player.playIfStopped
import app.sideline.radio.widget.gameTimeAsks
import app.sideline.radio.widget.startGameTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

private const val OPENING = "opening"
private const val OPENING_SEQUENCE = "openingSequence"

// Only drawn before Android 10, which cannot shade the bar itself. The library's own default.
private val NAVIGATION_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {

    private val app get() = application as SidelineApp

    private var opening: Opening? = null

    private val notices = Notices()

    /** What taps from outside ask the shell to show: buffered until it collects. */
    private val arrivals = Channel<Arrival>(Channel.UNLIMITED)

    /** Holds the launch screen for the first screen: see [holdLaunchScreen]. */
    private lateinit var gate: FirstFrameGate

    override fun onCreate(savedInstanceState: Bundle?) {
        // First, on the clock the launch screen is held by.
        val started = SystemClock.uptimeMillis().milliseconds
        // The app is dark whatever the phone's setting, so the system bars' icons are always light.
        // The navigation bar is "auto" told it is always dark: unlike dark(), that keeps the
        // system's own shade behind three-button navigation, which sits over the list.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(NAVIGATION_SCRIM, NAVIGATION_SCRIM) { true },
        )
        super.onCreate(savedInstanceState)
        // Kept across a rotation, which shows no launch screen: the cap counts from the activity that did.
        gate = ViewModelProvider(this, viewModelFactory { initializer { FirstFrameGate(started, uptime = { SystemClock.uptimeMillis().milliseconds }, shownBefore = app.firstFrameWasUp) } })[FirstFrameGate::class.java]
        setContent { AppShell(app, notices, gate, remember { arrivals.receiveAsFlow() }) }
        holdLaunchScreen()
        lifecycleScope.launch {
            gate.shown()
            app.firstFrameShown()
        }
        stopLookupWhenOverridden()
        keepGameTimeStarted()
        getSystemService(ActivityManager::class.java).hideClosedTasks()
        openFromIntent(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        answer(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        opening?.takeIf { isChangingConfigurations && it.job.isActive }?.let {
            outState.putString(OPENING, it.contentUid)
            outState.putLong(OPENING_SEQUENCE, it.sequence)
        }
    }

    override fun onStart() {
        super.onStart()
        app.core.post(CoreEvent.Attached(Host.Screen))
        app.player.connect()
    }

    override fun onStop() {
        // Left before it loaded: playing it at the next return, maybe hours later, would surprise. The core drops
        // the intent as the last screen detaches; this stops its lookup. A rotation is not leaving: the core keeps
        // the intent, and onSaveInstanceState hands the lookup to the new activity.
        if (!isChangingConfigurations) opening?.job?.cancel()
        app.player.release()
        app.core.post(CoreEvent.Detached(Host.Screen, rotating = isChangingConfigurations))
        super.onStop()
    }

    /** A newer play intent, or audio the app started since, wins over the intent's: its lookup stops. */
    private fun stopLookupWhenOverridden() {
        lifecycleScope.launch {
            app.core.state.map { state -> state.intents.latest }.distinctUntilChanged().collect { latest -> opening?.takeIf { current -> current.sequence < latest }?.job?.cancel() }
        }
    }

    /** On screen, the app may start the game-time service; once closed, only an exact alarm can. */
    private fun keepGameTimeStarted() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // As today's list is answered, or a widget is found placed as the process starts.
                val changes = app.core.state.map { state -> state.todayAnsweredAt to state.widget.placed }.distinctUntilChanged()
                gameTimeAsks(app.core.state.mapNotNull { state -> state.choices.switches?.scores }, changes).collect { if (gameTimeDue(app.core.state.value)) withStarted { startGameTime(app) } }
            }
        }
    }

    private fun openFromIntent(savedInstanceState: Bundle?) {
        when {
            // A rotation cut a load short: this activity finishes it.
            savedInstanceState != null -> savedInstanceState.getString(OPENING)?.let { startBroadcast(it, handedOver = savedInstanceState.getLong(OPENING_SEQUENCE)) }

            // Reopened from Recents, it carries an intent that was already handled.
            !intent.launchedFromHistory -> answer(intent)
        }
    }

    /**
     * Acts on what [intent] was tapped or said for, if it names anything. A widget row's and a reminder's broadcast plays,
     * and what is loaded is not looked up nor loaded again. An assistant's words are the media session's to answer.
     */
    private fun answer(intent: Intent) {
        if (intent.isVoiceRequest()) {
            // The player drops a command while the activity is stopped, as it still is here.
            lifecycleScope.launch { withStarted { app.player.playFromSearch(intent.getStringExtra(SearchManager.QUERY)) } }
            return
        }
        val state = app.core.state.value
        val broadcast = intent.getStringExtra(EXTRA_CONTENT_UID)
        val loaded = broadcast?.let(state::loadedFor)
        val shown = state.arrivalFor(openPlayer = intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false))
        val arrival = if (loaded == null) shown else Arrival.Player
        if (broadcast != null || arrival != null) arrivals.trySend(Arrival.Tapped)
        arrival?.let(arrivals::trySend)
        if (loaded != null) {
            // The newer tap wins over one still being looked up, which would otherwise stay pending: what plays already starts nothing.
            opening?.let { stopped ->
                stopped.job.cancel()
                app.core.post(PlayEvent.Resolved(stopped.sequence, picked = null))
            }
            opening = null
            // The player drops a command while the activity is stopped, as it still is here.
            lifecycleScope.launch { withStarted { app.player.playIfStopped(loaded) } }
        } else if (broadcast != null) {
            startBroadcast(broadcast)
        }
    }

    /**
     * Plays the broadcast [contentUid], as a tap on its Live row does, and then shows the player; with nothing to play,
     * shows its game. Offline, today's list in the core's catalog stands in for its record. It is a play intent from the
     * app: the core
     * hands it to the player once a screen is attached, and a newer intent, or audio the app starts
     * after it, wins over it. [handedOver] is the sequence of an intent whose lookup a rotation cut short,
     * which the core keeps.
     */
    private fun startBroadcast(contentUid: String, handedOver: Long? = null) {
        opening?.job?.cancel()
        opening = null
        val sequence = handedOver ?: app.core.play(PlayFrom.App)
        // A newer intent, or audio started, while the rotation handed the lookup over.
        if (app.core.state.value.intents.latest > sequence) return
        val job = lifecycleScope.launch {
            // Null when it cannot be fetched: offline, today's list in the core's catalog stands in for its record.
            @Suppress("NullForError")
            val fetched = try {
                app.contentApi.item(contentUid)
            } catch (_: IOException) {
                // A load cancelled while its answer was read or decoded still lands here when that step fails.
                ensureActive()
                null
            }
            // On a cold start, once the core's snapshot is read in.
            val catalog = app.core.restored()
            val now = app.clock.now()
            val outcome = resolveIntentBroadcast(fetched, catalog.todayListed(now).orEmpty(), contentUid, now, app.clock.zone(), if (app.settings.liveScores.first()) app.shownBoard.value else ShownBoard())
            app.core.post(PlayEvent.Resolved(sequence, (outcome as? IntentBroadcastOutcome.Play)?.picked))
            when (outcome) {
                is IntentBroadcastOutcome.Play -> {
                    // The player opens on what it is to show, not on what played before.
                    app.core.state.first { state -> nowPlaying(state).id == outcome.playable.id }
                    arrivals.trySend(Arrival.Player)
                }

                is IntentBroadcastOutcome.ShowGame -> {
                    // Its notice goes over the first screen, not over the launch screen that holds the window until then.
                    gate.shown()
                    arrivals.trySend(Arrival.Game(contentUid, outcome.notice))
                }
            }
        }
        opening = Opening(contentUid, sequence, job)
    }

    /**
     * Keeps the launch screen up until the first screen is composed with its content, so it
     * appears whole and not row by row, for as long as [gate] allows ([FirstFrameGate.mayDraw]).
     * See https://developer.android.com/develop/ui/views/launch/splash-screen
     */
    private fun holdLaunchScreen() {
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val draw = gate.mayDraw()
                if (draw) content.viewTreeObserver.removeOnPreDrawListener(this)
                return draw
            }
        })
    }

    /** The broadcast an intent asked for while it is looked up, with the sequence of its play intent in the core. See [startBroadcast]. */
    private data class Opening(val contentUid: String, val sequence: Long, val job: Job)
}

private val Intent.launchedFromHistory: Boolean get() = flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

/**
 * Hides this app's entries in Recents whose activity has finished, so that the open one is its only entry. Needed before
 * Android 11 only, where the app's task has no affinity (`R.string.task_affinity`) for Android to replace the old entry by.
 * Hidden and not removed: Android tells a started service of a removed task, and PlaybackService then stops the audio.
 */
private fun ActivityManager.hideClosedTasks() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) appTasks.forEach { task -> task.hideIfClosed() }
}

private fun ActivityManager.AppTask.hideIfClosed() {
    try {
        if (taskInfo?.numActivities == 0) setExcludeFromRecents(true)
    } catch (_: IllegalArgumentException) {
        // Android dropped the task since it was listed.
    }
}
