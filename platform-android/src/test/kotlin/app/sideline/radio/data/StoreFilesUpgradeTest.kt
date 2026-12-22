package app.sideline.radio.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.sideline.radio.reminders.ReminderStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Duration.Companion.seconds

private val CAR_NAME = stringPreferencesKey("name")
private val SCHEDULED = stringSetPreferencesKey("scheduled")
private val TEAMS = stringSetPreferencesKey("teams")
private val SAME_SCHOOL = stringSetPreferencesKey("same_school")
private val LIVE_SCORES = booleanPreferencesKey("live_scores")
private val TIP_OFF_REMINDERS = booleanPreferencesKey("tip_off_reminders")
private val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
private const val TENNESSEE = "oas-1320"
private val ASKED = booleanPreferencesKey("asked_for_notifications")
private val VERSION = intPreferencesKey("version")

/**
 * The store files release 0.3.0 wrote, read and written in place through the classes of today: reading writes nothing,
 * and a change keeps every key 0.3.0 wrote, beside the document's version.
 */
class StoreFilesUpgradeTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `the stars read as they were, and a star added keeps the school groups beside them`() = runTest {
        val file = copyOf("favorites.preferences_pb")
        val written = file.readBytes()
        val before = read(file)
        val favorites = Favorites(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()), MutableStateFlow(null))

        val teams = checkNotNull(before[TEAMS])
        assertEquals(teams, favorites.teams.first())
        assertEquals(Reset.None, favorites.reset.first())
        favorites.acknowledgeReset()
        assertArrayEquals(written, file.readBytes())

        // Tennessee, in neither group the capture kept.
        favorites.toggle(TENNESSEE)
        assertEquals(preferencesOf(TEAMS to teams + TENNESSEE, SAME_SCHOOL to checkNotNull(before[SAME_SCHOOL]), VERSION to 1), read(file))
    }

    @Test
    fun `the switches read as they were, and switching the other keeps the one the capture turned off`() = runTest {
        val file = copyOf("settings.preferences_pb")
        val written = file.readBytes()
        val settings = Settings(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()))

        assertFalse(settings.liveScores.first())
        assertTrue(settings.tipOffReminders.first())
        assertEquals(Reset.None, settings.reset.first())
        settings.acknowledgeReset()
        // Off already: switching it off again changes nothing.
        settings.setLiveScores(false)
        assertArrayEquals(written, file.readBytes())

        settings.setTipOffReminders(false)
        assertEquals(preferencesOf(LIVE_SCORES to false, TIP_OFF_REMINDERS to false, VERSION to 1), read(file))
    }

    @Test
    fun `the switches of 0_3_0 give a speed of 1, and writing a speed keeps them`() = runTest {
        val file = copyOf("settings.preferences_pb")
        val written = file.readBytes()
        val settings = Settings(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()))

        assertEquals(1f, settings.playbackSpeed.first())
        assertArrayEquals(written, file.readBytes())

        settings.setPlaybackSpeed(1.5f)
        assertEquals(1.5f, settings.playbackSpeed.first())
        // The capture switched the scores off and never touched the reminders, so it holds no key for them.
        assertEquals(preferencesOf(LIVE_SCORES to false, PLAYBACK_SPEED to 1.5f, VERSION to 1), read(file))
    }

    @Test
    fun `the listening history reads as it was and is written as this build writes it, its bytes unchanged`() = runTest {
        val file = copyOf("listening_history.json")
        val written = file.readBytes()
        val kept = decodeHistory(written).entries.single()
        // Its format field is its version: what 0.3.0 wrote is what this build writes for the same history.
        assertArrayEquals(written, encodeHistory(decodeHistory(written)))

        val history = ListeningHistory(testDataStore(HistorySerializer, file, scope = backgroundScope, corruptionHandler = clearedWhenUnreadable()), backgroundScope)
        assertEquals(listOf(kept), history.entries.first())
        assertEquals(kept, history.entry(kept.id))
        assertEquals(Reset.None, history.reset.first())
        history.acknowledgeReset()
        assertArrayEquals(written, file.readBytes())

        val next = kept.copy(id = "next", lastPlayed = kept.lastPlayed.plus(60.seconds))
        history.record(next)
        assertEquals(listOf(next, kept), history.entries.first { entries -> entries.size == 2 })
        assertArrayEquals(encodeHistory(History(entries = listOf(next, kept))), file.readBytes())
    }

    // The capture has no car (store-v0.3.0/SOURCE.txt), so the file is made as 0.3.0's Car.toggle wrote it on a new
    // install: one key, "name", written by DataStore 1.3.0, the version that release used.
    @Test
    fun `a car marked by 0_3_0 reads as it was, and marking another writes its name and the version alone`() = runTest {
        val file = File(folder.root, "car.preferences_pb")
        val opened = Job()
        testPreferencesStore(file, CoroutineScope(Dispatchers.IO + opened)).edit { it[CAR_NAME] = "CAR MULTIMEDIA" }
        opened.cancelAndJoin()
        val written = file.readBytes()

        val car = Car(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()))
        assertEquals("CAR MULTIMEDIA", car.name.first())
        assertEquals(Reset.None, car.reset.first())
        // With no reset to acknowledge, nothing is written either.
        car.acknowledgeReset()
        assertArrayEquals(written, file.readBytes())

        car.toggle("Car Kit")
        assertEquals(preferencesOf(CAR_NAME to "Car Kit", VERSION to 1), read(file))
    }

    @Test
    fun `the reminders' bookkeeping reads as it was, and a change keeps the other key`() = runTest {
        val file = copyOf("reminders.preferences_pb")
        val written = file.readBytes()
        val store = ReminderStore(testPreferencesStore(file, scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()))

        val scheduled = store.read()
        assertEquals(read(file)[SCHEDULED], scheduled)
        assertEquals(12, scheduled.size)
        assertTrue(store.askedForNotifications())
        assertEquals(Reset.None, store.reset.first())
        // Asked already, and no reset to acknowledge: nothing changes, so nothing is written.
        store.markAskedForNotifications()
        store.acknowledgeReset()
        assertArrayEquals(written, file.readBytes())

        val kept = scheduled - scheduled.first()
        store.write(kept)
        assertEquals(preferencesOf(SCHEDULED to kept, ASKED to true, VERSION to 1), read(file))
    }

    @Test
    fun `the reminders store kept before an update never offered exact alarms, and offers them once`() = runTest {
        val store = ReminderStore(testPreferencesStore(copyOf("reminders.preferences_pb"), scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()))

        assertTrue(store.claimExactAlarmsOffer())
        assertFalse(store.claimExactAlarmsOffer())
    }

    private fun copyOf(name: String): File = File(checkNotNull(javaClass.getResource("/store-v0.3.0/$name")).toURI()).copyTo(File(folder.root, name))

    private suspend fun read(file: File): Preferences = file.inputStream().use { PreferencesFileSerializer.readFrom(it) }
}
