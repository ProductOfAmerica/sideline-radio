package app.sideline.radio.cards

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.sideline.radio.AppGraph

/** A followed game's card was unpinned or swiped away: the follow ends, kept on this device before the broadcast is done with. */
class UnfollowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as AppGraph
        val contentUid = requireNotNull(intent.data?.schemeSpecificPart) { "An unfollow carries its broadcast in its data" }
        app.cards.unfollow(contentUid, goAsync()::finish)
    }
}
