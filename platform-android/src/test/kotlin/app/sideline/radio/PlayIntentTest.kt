package app.sideline.radio

import android.app.SearchManager
import android.content.Intent
import android.provider.MediaStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What opened the app, by the intent it was opened with. */
class PlayIntentTest {
    @Test
    fun `an assistant's request is one, said with words or with none`() {
        assertTrue(fromSearch().putExtra(name = SearchManager.QUERY, value = "Iowa").isVoiceRequest())
        assertTrue("play anything", fromSearch().putExtra(name = SearchManager.QUERY, value = "").isVoiceRequest())
    }

    @Test
    fun `Android opening the app again after an update is no request, though it repeats the one the app was first opened with`() {
        assertFalse("its extras are gone", fromSearch().isVoiceRequest())
    }

    @Test
    fun `nothing else is a voice request`() {
        assertFalse(Intent("android.intent.action.MAIN").isVoiceRequest())
        assertFalse(Intent().putExtra(name = SearchManager.QUERY, value = "Iowa").isVoiceRequest())
    }

    private fun fromSearch() = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
}
