package app.sideline.radio.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Android Auto's own word on whether it shows this phone on a car's screen, read as androidx.car.app's CarConnection
// reads it: https://developer.android.com/reference/androidx/car/app/connection/CarConnection
// Android Auto's package is visible to this app by the <queries> entry in :ui's manifest.
private val CAR_CONNECTION: Uri = "content://androidx.car.app.connection".toUri()
private const val CONNECTION_STATE = "CarConnectionState"
private const val CONNECTION_CHANGED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
private const val PROJECTION = 2

/**
 * Tells [onChange], on [scope]'s thread, whether Android Auto shows this phone on a car's screen: once as this is made,
 * then at each change, until [release]. A session's connected controllers cannot say: Android Auto's browser stays among
 * them after the car is left.
 */
internal class CarScreen(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onChange: (Boolean) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private var reading: Job? = null

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = read()
    }

    init {
        ContextCompat.registerReceiver(context, changes, IntentFilter(CONNECTION_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        read()
    }

    fun release() = context.unregisterReceiver(changes)

    private fun read() {
        reading?.cancel()
        reading = scope.launch { onChange(withContext(ioDispatcher) { isProjecting() }) }
    }

    // False on a phone with no Android Auto, where nothing answers.
    private fun isProjecting(): Boolean = context.contentResolver.query(CAR_CONNECTION, arrayOf(CONNECTION_STATE), null, null, null)?.use { answer ->
        val column = answer.getColumnIndex(CONNECTION_STATE)
        column >= 0 && answer.moveToFirst() && answer.getInt(column) == PROJECTION
    } == true
}
