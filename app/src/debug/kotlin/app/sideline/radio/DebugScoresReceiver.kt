package app.sideline.radio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.restored
import app.sideline.radio.core.todayListed
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime

private const val TAG = "SidelineScores"

/**
 * Debug builds only. Logs, for each topic on the live scores' board, how many of today's broadcasts in the core's
 * catalog (the last answer, or the copy its snapshot kept) with a key for its sport find their game in it ([matchRates]), and the names of those that do not,
 * with the sport's other topic that holds the game when one does:
 *
 *     adb shell am broadcast -n app.sideline.radio/.DebugScoresReceiver
 *     adb logcat -s SidelineScores
 */
class DebugScoresReceiver : BroadcastReceiver() {
    // Android makes a receiver with no arguments, so there is nothing to pass a dispatcher in by; no test runs this one.
    @Suppress("InjectDispatcher")
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SidelineApp
        val done = goAsync()
        // In a process started by this, once the core's snapshot is read in: off the main thread, Android keeping the process until done.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                logMatchRates(app.core, app.clock)
            } finally {
                done.finish()
            }
        }
    }

    private suspend fun logMatchRates(core: Core, clock: Clock) {
        val now = clock.now()
        val zone = clock.zone()
        val noBoard = Board()
        val rows = core.restored().todayListed(now).orEmpty().facts().map { facts -> present(facts, now, zone, noBoard, scoresOn = true) }
        val rates = matchRates(rows, core.state.value.board, now.toLocalDateTime(zone).date, zone)
        if (rates.isEmpty()) Log.i(TAG, "no topic on the board")
        for (rate in rates) {
            Log.i(TAG, "${rate.topic} (${rate.state}): matched ${rate.matched} of ${rate.keyed}")
            rate.unmatched.forEach { name -> Log.i(TAG, "  unmatched: $name") }
        }
    }
}
