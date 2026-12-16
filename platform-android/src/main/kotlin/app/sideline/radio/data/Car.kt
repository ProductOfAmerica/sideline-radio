package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// One instance per process, as DataStore requires.
private val Context.carStore: DataStore<Preferences> by listenerPreferences("car")

private val NAME = stringPreferencesKey("name")

/** The Bluetooth audio output the listener marked as their car, kept on this device only. */
class Car internal constructor(store: DataStore<Preferences>) {

    private val document = store.asDocument()

    /** The output's product name, or null when no car is marked. */
    val name: Flow<String?> = document.data.map { it[NAME] }

    /** Whether the car could not be read and was unmarked, and the listener not yet told. */
    val reset: Flow<Reset> = document.reset

    constructor(context: Context) : this(context.carStore)

    /** Marks [name] as the car in place of any other, or clears the mark if it already is the car. */
    suspend fun toggle(name: String) {
        document.edit { preferences ->
            if (preferences[NAME] == name) preferences.remove(NAME) else preferences[NAME] = name
        }
    }

    suspend fun acknowledgeReset() {
        document.acknowledgeReset()
    }
}
