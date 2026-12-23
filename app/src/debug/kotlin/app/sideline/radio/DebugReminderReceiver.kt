package app.sideline.radio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.sideline.radio.core.CatalogEvent
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.ReminderRefresh
import app.sideline.radio.core.remindedTeams
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.ContentType
import app.sideline.radio.data.api.Source
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.time.truncatedTo
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val TAG = "SidelineReminder"

/**
 * Debug builds only. Puts a live broadcast of a starred team that opens in a few minutes into today's list in the
 * core's catalog, as an answer to its latest request, then has the reminders worked out again from what is known
 * (a restart's refresh, which asks nothing), so that its alarm is set for ten minutes before it opens:
 *
 *     adb shell am broadcast -n app.sideline.radio/.DebugReminderReceiver --es source oas-1503 --ei minutes 12
 *     adb logcat -s SidelineReminder
 *
 * With `--es like <contentUid>` of a broadcast in today's list, the one put in has that broadcast's teams and title, so
 * that its notification is drawn as a real one; the source is then added to that broadcast's own.
 *
 * The source is the first team the reminders are for unless given; the minutes are 12 unless given, and must be
 * over ten for an alarm to be set. The next answer to today's request drops the broadcast again, and the next plan
 * after it, as the app comes on screen, cancels its alarm.
 */
class DebugReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SidelineApp
        val state = app.core.state.value
        val today = state.catalog.today
        val listed = (today.load as? Load.Loaded)?.value.orEmpty()
        val opens = (app.clock.now() + intent.getIntExtra("minutes", 12).minutes).truncatedTo(1.seconds)
        val source = intent.getStringExtra("source") ?: requireNotNull(state.choices.remindedTeams.firstOrNull()) { "Star a team with reminders on, or pass --es source" }
        val like = intent.getStringExtra("like")
        val item = if (like == null) plain(source, opens) else copyOf(listed.first { broadcast -> broadcast.contentUid == like }, source, opens)
        app.core.post(CatalogEvent.TodayFetched(today.asking.asked, LoadEvent.Arrived(listed + item)))
        app.core.post(ReminderEvent.Asked(ReminderRefresh.Restart))
        Log.i(TAG, "${item.contentUid} of ${item.sources.firstOrNull()?.sourceUid} opens at $opens")
    }

    private fun plain(source: String, opens: Instant) = ContentItem(
        contentUid = "debug-reminder-${opens.epochSeconds}",
        type = ContentType.Broadcast.wire,
        title = "Debug broadcast",
        publishDate = opens,
        expireDate = opens.plus(2.hours),
        isLive = true,
        sources = listOf(Source(sourceUid = source, name = source)),
    )

    /** [listed] as a broadcast of its own, [source]'s too, that opens, and whose game starts, at [opens]. */
    private fun copyOf(listed: ContentItem, source: String, opens: Instant) = listed.copy(
        sources = listed.sources + Source(sourceUid = source, name = source),
        contentUid = "debug-reminder-${opens.epochSeconds}",
        publishDate = opens,
        expireDate = opens.plus(2.hours),
        isLive = true,
        alternates = emptyList(),
        game = listed.game?.copy(result = null, dateInfo = null),
    )
}
