package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// One instance per process, as DataStore requires.
private val Context.settingsStore: DataStore<Preferences> by listenerPreferences("settings")

private val LIVE_SCORES = booleanPreferencesKey("live_scores")
private val TIP_OFF_REMINDERS = booleanPreferencesKey("tip_off_reminders")
private val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")

/** The listener's switches and playback speed, kept on this device and in Android's backup of it. */
class Settings internal constructor(store: DataStore<Preferences>) {

    private val document = store.asDocument()

    /** Whether the switches could not be read and were set back to their defaults, and the listener not yet told. */
    val reset: Flow<Reset> = document.reset

    /** Whether scores are shown. On unless switched off. */
    val liveScores: Flow<Boolean> = document.data.map { it[LIVE_SCORES] ?: true }

    /** Whether a notification goes out before a starred team's broadcast. On unless switched off. */
    val tipOffReminders: Flow<Boolean> = document.data.map { it[TIP_OFF_REMINDERS] ?: true }

    /** How fast replays and episodes play, as last chosen: 1 until then. The playback service writes it. */
    val playbackSpeed: Flow<Float> = document.data.map { it[PLAYBACK_SPEED] ?: 1f }

    constructor(context: Context) : this(context.settingsStore)

    suspend fun acknowledgeReset() {
        document.acknowledgeReset()
    }

    suspend fun setLiveScores(on: Boolean) {
        document.edit { it[LIVE_SCORES] = on }
    }

    suspend fun setTipOffReminders(on: Boolean) {
        document.edit { it[TIP_OFF_REMINDERS] = on }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        document.edit { it[PLAYBACK_SPEED] = speed }
    }
}
