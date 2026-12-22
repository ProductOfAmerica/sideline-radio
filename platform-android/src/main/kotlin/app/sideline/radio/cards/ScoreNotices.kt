package app.sideline.radio.cards

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.sideline.radio.core.ScoreCard
import app.sideline.radio.core.ScoreCardStep
import app.sideline.radio.platform.R
import app.sideline.radio.reminders.notificationsPermitted
import app.sideline.radio.showGameIntent
import app.sideline.radio.widget.setGameTimeAlarm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val TAG = "SidelineScores"

// Apart from the widget's channel, so that silencing the widget service's notification keeps these.
private const val CHANNEL = "followed_scores"

// A reminder's notification has the same tag, with id 0.
private const val FINISHED_ID = 2

// A card's notification id: this bit, and the lower bits of its broadcast's hash.
private const val CARD_ID_BIT = 0x40000000
private const val CARD_ID_HASH = 0x3FFFFFFF

// Keeps the cards' alarm apart from the widget's, which starts the same service.
private const val ACTION_SCORE_CARD = "app.sideline.radio.SCORE_CARD"

/**
 * The followed games' notifications: carries out the core's [ScoreCardStep]s. Safe to use from any thread.
 */
class ScoreNotices(
    private val context: Context,
    /** Where logos are fetched, after which the notification is posted again. */
    private val scope: CoroutineScope,
    private val logos: ScoreLogos,
    /** The card the core has for a followed game now, to post again. */
    private val posted: (String) -> ScoreCard?,
) {
    /** Carries out [step]. */
    fun perform(step: ScoreCardStep) {
        synchronized(this) {
            when (step) {
                is ScoreCardStep.Post -> post(step.card)
                is ScoreCardStep.Finish -> finish(step.card)
                is ScoreCardStep.Cancel -> cancel(step.contentUid)
                is ScoreCardStep.AlarmAt -> setGameTimeAlarm(context, step.at, ACTION_SCORE_CARD)
            }
        }
    }

    /** Posts the card of [contentUid] again as the core has it now, or removes it when the core has none. */
    fun repost(contentUid: String) {
        // Read and posted under the lock a Cancel takes, so that a card just removed is not posted again.
        synchronized(this) { posted(contentUid)?.let(::post) ?: cancel(contentUid) }
    }

    /** [card] as its notification, in the channel this makes: also what the game-time service shows as its own. */
    fun notification(card: ScoreCard): Notification {
        makeChannel()
        val open = PendingIntent.getActivity(context, 0, showGameIntent(context, card.contentUid), PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sideline)
            .setContentTitle(card.title)
            .setContentText(card.line)
            .setLargeIcon(logos.cached(home = card.homeLogo, away = card.awayLogo))
            .setContentIntent(open)
            // A score is not private: the lock screen shows it.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(card.startsAt != null)
            .setRequestPromotedOngoing(card.promoted)
            .setShortCriticalText(card.shortCriticalText())
            // Else Android 12 and later may hold the service's notification back for ten seconds.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        card.startsAt?.let { start -> builder.setWhen(start.toEpochMilliseconds()) }
        if (card.over) return builder.setAutoCancel(true).build()
        val unfollow = unfollow(card.contentUid)
        return builder.setOngoing(true).setDeleteIntent(unfollow).addAction(0, "Stop following", unfollow).build()
    }

    private fun post(card: ScoreCard) {
        if (!context.notificationsPermitted()) return
        val notification = notification(card)
        NotificationManagerCompat.from(context).notify(cardNotificationId(card.contentUid), notification)
        Log.i(TAG, "card ${card.contentUid}: ${card.title} | ${card.line} | promotable=${NotificationCompat.hasPromotableCharacteristics(notification)}")
        withLogos(card) { posted(card.contentUid)?.let(::post) }
    }

    // Under a tag of its own, so that nothing done to the game's ongoing notification, the game-time service's included,
    // reaches the last card.
    private fun finish(card: ScoreCard) {
        cancel(card.contentUid)
        if (!context.notificationsPermitted()) return
        postFinished(card)
        Log.i(TAG, "last card ${card.contentUid}: ${card.title} | ${card.line}")
        // Not once dismissed: posted again, it would come back.
        withLogos(card) { if (isFinishedShowing(card.contentUid)) postFinished(card) }
    }

    private fun postFinished(card: ScoreCard) {
        NotificationManagerCompat.from(context).notify(card.contentUid, FINISHED_ID, notification(card))
    }

    private fun isFinishedShowing(contentUid: String): Boolean = NotificationManagerCompat.from(context).activeNotifications.any { shown -> shown.tag == contentUid && shown.id == FINISHED_ID }

    // Fetches the logos of [card] not on hand, then runs [again] when any came: nothing to post twice otherwise.
    private fun withLogos(card: ScoreCard, again: () -> Unit) {
        if (!logos.lacks(home = card.homeLogo, away = card.awayLogo)) return
        scope.launch {
            if (logos.load(home = card.homeLogo, away = card.awayLogo)) synchronized(this@ScoreNotices) { again() }
        }
    }

    private fun cancel(contentUid: String) {
        NotificationManagerCompat.from(context).cancel(cardNotificationId(contentUid))
    }

    private fun makeChannel() {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName("Followed games")
            .setDescription("Scores of the games you follow")
            .build()
        NotificationManagerCompat.from(context).createNotificationChannel(channel)
    }

    // The broadcast is in the data, which tells one game's intent from another's.
    private fun unfollow(contentUid: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, UnfollowReceiver::class.java).setData(Uri.fromParts("sideline-card", contentUid, null)),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/**
 * This card's chip as Android takes it: "" for none, as null has Android count down to the start, which is right only
 * while the card holds one ([ScoreCard.startsAt]).
 */
internal fun ScoreCard.shortCriticalText(): String? = chip ?: "".takeIf { startsAt == null }

/**
 * The notification id of the followed game [contentUid]'s card: apart from the game-time service's (1) and the media
 * service's (1001).
 */
fun cardNotificationId(contentUid: String): Int = CARD_ID_BIT or (contentUid.hashCode() and CARD_ID_HASH)

/**
 * Whether a followed game's card posted now would be seen: notifications allowed for the app (the permission, from
 * Android 13) and the cards' channel not switched off in Android's settings.
 */
fun Context.followNotificationsShown(): Boolean {
    val manager = NotificationManagerCompat.from(this)
    // Null until the first card makes the channel, and a channel not made yet is not switched off.
    return notificationsPermitted() && manager.areNotificationsEnabled() && manager.getNotificationChannelCompat(CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE
}
