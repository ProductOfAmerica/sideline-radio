package app.sideline.radio

import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.Reminding
import app.sideline.radio.core.Updating
import app.sideline.radio.data.Car
import app.sideline.radio.data.CrashFile
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.Releases
import app.sideline.radio.data.Settings
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.playback.ArtworkAddresses
import app.sideline.radio.playback.Covers
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.playback.WarmConnections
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

/** What the application knows of its own build. */
interface OwnBuild {
    /** The installed build's version name: "0.5.0", or a longer name between releases. */
    val versionName: String

    /** Whether a newer release is out. */
    val releases: Releases

    /** The app's update of itself to that release. */
    val updates: Updating

    /** The last crash, until it is reported. */
    val crashes: CrashFile
}

/** What streams are reached and played through. */
interface Streaming {
    val player: PlayerConnection
    val mediaClient: OkHttpClient

    /** Keeps connections ready to the servers of what a tap could start. */
    val warmConnections: WarmConnections
}

/**
 * What the services, receivers and screens take from the application, with [ListenerStores], [OwnBuild] and [Streaming]. [SidelineApp] in `:app`
 * implements it; the libraries, which cannot name that class, reach it as `application as AppGraph`.
 */
interface AppGraph :
    ListenerStores,
    OwnBuild,
    Streaming {
    val contentApi: ContentApi
    val artworkAddresses: ArtworkAddresses
    val reminding: Reminding
    val core: Core

    /** Where everything the application builds reads the time and the listener's zone: the core's. */
    val clock: Clock

    val shownBoard: StateFlow<ShownBoard>

    /** The logos and pictures shown outside the app's screens: what ArtworkProvider serves, and a reminder's icon. */
    val covers: Covers

    /** Called by an activity once its first frame is up. */
    fun firstFrameShown()
}
