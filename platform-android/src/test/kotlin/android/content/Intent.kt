package android.content

import android.net.Uri
import android.os.Parcel
import android.os.Parcelable

/**
 * Takes the place of the framework's Intent in this module's unit tests, where android.jar's stub of it throws: an install
 * message can then be made as Android, or an attacker, would, and what is opened of it looked at. It holds what is set and
 * no more.
 */
class Intent(val action: String? = null) : Parcelable {
    @get:JvmName("getPackage")
    var packageName: String? = null
        private set

    var component: ComponentName? = null
    var selector: Intent? = null
    var clipData: ClipData? = null
    var data: Uri? = null
    var flags: Int = 0

    /** Every extra, by its name. */
    val held: Map<String, Any?> get() = extras

    private val extras = mutableMapOf<String, Any?>()

    override fun describeContents(): Int = 0

    override fun writeToParcel(destination: Parcel, flags: Int) = Unit

    fun setPackage(name: String?): Intent = apply { packageName = name }

    fun hasExtra(name: String): Boolean = name in extras

    fun getIntExtra(name: String, default: Int): Int = extras[name] as? Int ?: default

    fun getStringExtra(name: String): String? = extras[name] as? String

    // As the framework's: the caller names the class, which IntentCompat then checks.
    @Suppress("UNCHECKED_CAST")
    fun <T : Parcelable> getParcelableExtra(name: String): T? = extras[name] as? T

    fun putExtra(name: String, value: Int): Intent = apply { extras[name] = value }

    fun putExtra(name: String, value: String?): Intent = apply { extras[name] = value }

    fun putExtra(name: String, value: Parcelable?): Intent = apply { extras[name] = value }

    companion object {
        const val EXTRA_INTENT = "android.intent.extra.INTENT"
    }
}
