package app.sideline.radio.cards

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.sideline.radio.AppGraph
import app.sideline.radio.core.ScoreCardEvent

/** A followed game's card was unpinned or swiped away: the follow ends. */
class UnfollowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as AppGraph
        val contentUid = requireNotNull(intent.data?.schemeSpecificPart) { "An unfollow carries its broadcast in its data" }
        app.core.post(ScoreCardEvent.Unfollowed(contentUid))
    }
}
