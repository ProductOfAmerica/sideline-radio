package app.sideline.radio

import android.app.Application
import app.sideline.radio.core.Core
import app.sideline.radio.core.Reminding
import app.sideline.radio.data.Car
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.Settings
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.playback.ArtworkAddresses
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.reminders.NoticesOnDevice
import app.sideline.radio.reminders.ReminderStore
import app.sideline.radio.rules.ShownBoard
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient

/**
 * What the services, receivers and screens take from the application. [SidelineApp] in `:app` builds it; the libraries,
 * which cannot name that class, reach it as `application as AppGraph`.
 */
abstract class AppGraph : Application() {
    abstract val contentApi: ContentApi
    abstract val player: PlayerConnection
    abstract val artworkAddresses: ArtworkAddresses
    abstract val favorites: Favorites
    abstract val car: Car
    abstract val settings: Settings
    abstract val reminderStore: ReminderStore
    abstract val reminderNotices: NoticesOnDevice
    abstract val reminding: Reminding
    abstract val listeningHistory: ListeningHistory
    abstract val mediaClient: OkHttpClient
    abstract val core: Core
    abstract val shownBoard: StateFlow<ShownBoard>

    /** Called by an activity once its first frame is up. */
    abstract fun firstFrameShown()
}
