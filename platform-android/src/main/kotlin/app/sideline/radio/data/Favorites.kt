package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.sideline.radio.data.api.Source
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformLatest
import java.io.IOException

// One instance per process, as DataStore requires.
private val Context.favoritesStore: DataStore<Preferences> by listenerPreferences("favorites")

private val TEAMS = stringSetPreferencesKey("teams")

// Beside the stars since 2026-12-06.
private val SAME_SCHOOL = stringSetPreferencesKey("same_school")

/**
 * The listener's teams, kept on this device and in Android's backup of it, as a set of sourceUids. A school listed twice is one
 * school ([SameSchool]), told from [schoolList], the school list as this process has it, or else from
 * the copy [keepSameSchool] keeps beside the stars. See [sameSchool] for when the list is read.
 */
class Favorites(store: DataStore<Preferences>, private val schoolList: Flow<List<Source>?>) {
    private val document = store.asDocument()

    /** Each school list [keepSameSchool] has read, from the time it runs. */
    private val listsRead = MutableStateFlow<List<Source>?>(null)

    // The stars and the copy of which entries are one school are one read of one file. The school list
    // was 205 entries, 139 KB on 2026-12-05.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saved: Flow<Saved> = document.data.transformLatest { preferences ->
        val stored = preferences[TEAMS].orEmpty()
        emitAll(groups(preferences[SAME_SCHOOL]).map { same -> Saved(stored, same) })
    }

    /**
     * Which entries are one school, as the stars count them: by the school list; with none in this process
     * (the HTTP cache cleared, no network), by the kept copy; with neither, each entry alone.
     *
     * With a copy kept, the list counted is one [keepSameSchool] has read, and that runs after the launch:
     * so the launch reads the copy with the stars and not the list. With
     * none kept, as on the first launch after the update from a build that kept none, [schoolList] is read at once.
     */
    val sameSchool: Flow<SameSchool> = saved.map { it.sameSchool }.distinctUntilChanged()

    /** Every entry of each school the listener starred ([starredSources]), whichever of them is stored. */
    val teams: Flow<Set<String>> = saved.map { starredSources(it.stored, it.sameSchool) }.distinctUntilChanged()

    /** Whether the saved teams could not be read and were cleared, and the listener not yet told. */
    val reset: Flow<Reset> = document.reset

    constructor(context: Context, schoolList: Flow<List<Source>?>) : this(context.favoritesStore, schoolList)

    /** Stars [sourceUid]'s school, or unstars it if it is already starred ([toggledStar]). */
    suspend fun toggle(sourceUid: String) {
        val sameSchool = sameSchool.first()
        document.edit { preferences -> preferences[TEAMS] = toggledStar(preferences[TEAMS].orEmpty(), sourceUid, sameSchool) }
    }

    /**
     * Reads each school list this process has ([schoolList]) into [sameSchool], and keeps which entries are
     * one school beside the stars, in the app's own files rather than in the cache folder, so that a school
     * stays one with the HTTP cache cleared and a launch reads no list. DataStore leaves the file alone when
     * the groups have not changed. Returns only when cancelled.
     */
    suspend fun keepSameSchool() {
        schoolList.filterNotNull().onEach { listsRead.value = it }.map(::sameSchool).distinctUntilChanged().collect { same ->
            try {
                document.edit { preferences -> preferences[SAME_SCHOOL] = same.kept() }
            } catch (_: IOException) {
                // The phone's storage failed. The copy stays as it was, the list in memory is used meanwhile,
                // and the next list read writes it again.
            }
        }
    }

    suspend fun acknowledgeReset() {
        document.acknowledgeReset()
    }

    /** [sameSchool] with [kept] the copy beside the stars, or null when there is none. */
    private fun groups(kept: Set<String>?): Flow<SameSchool> {
        val copy = kept?.let(::keptSameSchool)
        return (if (copy == null) schoolList else listsRead).map { schools -> schools?.let(::sameSchool) ?: copy ?: SameSchool.Unknown }
    }

    private data class Saved(val stored: Set<String>, val sameSchool: SameSchool)
}
