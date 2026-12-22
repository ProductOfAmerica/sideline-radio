package app.sideline.radio

import app.sideline.radio.cards.ScoreNotices
import app.sideline.radio.core.CardSettling
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.Reminding
import app.sideline.radio.data.CachedFiles
import app.sideline.radio.data.Car
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.Settings
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.playback.ArtworkAddresses
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.reminders.ReminderStore
import app.sideline.radio.rules.ShownBoard
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient

/** What the listener keeps on this device, as the application holds it. */
interface ListenerStores {
    val favorites: Favorites
    val car: Car

    /** The product names of the Bluetooth audio outputs connected now, which the [car] is looked for among. */
    val bluetoothOutputs: Flow<Set<String>>

    val settings: Settings
    val reminderStore: ReminderStore
    val listeningHistory: ListeningHistory
}

/** What the followed games' notifications take from the application. */
interface FollowedScores {
    val scoreNotices: ScoreNotices
    val cards: CardSettling
}

/**
 * What the services, receivers and screens take from the application, with [ListenerStores] and [FollowedScores].
 * [SidelineApp] in `:app`
 * implements it; the libraries, which cannot name that class, reach it as `application as AppGraph`.
 */
interface AppGraph :
    ListenerStores,
    FollowedScores {
    val contentApi: ContentApi
    val player: PlayerConnection
    val artworkAddresses: ArtworkAddresses
    val reminding: Reminding
    val mediaClient: OkHttpClient
    val core: Core

    /** Where everything the application builds reads the time and the listener's zone: the core's. */
    val clock: Clock

    val shownBoard: StateFlow<ShownBoard>

    /** The images ArtworkProvider serves a car: one store for the process, as [CachedFiles] asks of a directory. */
    val artworkFiles: CachedFiles

    /** Called by an activity once its first frame is up. */
    fun firstFrameShown()
}
