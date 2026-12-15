package app.sideline.radio.ui.drive

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

// Classic Bluetooth audio, and LE Audio. Not SCO, which carries calls.
private val BLUETOOTH_MEDIA = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
)

/** The product names of the Bluetooth audio outputs connected now, kept up to date. Needs no permission. */
internal fun bluetoothOutputs(context: Context): Flow<Set<String>> = callbackFlow {
    val audio = context.getSystemService(AudioManager::class.java)
    fun connected(): Set<String> = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { it.type in BLUETOOTH_MEDIA }
        .mapTo(LinkedHashSet()) { it.productName.toString() }

    val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            trySend(connected())
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            trySend(connected())
        }
    }
    // Read here as well: the platform does not document that registering reports what is already connected.
    send(connected())
    audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    awaitClose { audio.unregisterAudioDeviceCallback(callback) }
}.conflate().distinctUntilChanged()
