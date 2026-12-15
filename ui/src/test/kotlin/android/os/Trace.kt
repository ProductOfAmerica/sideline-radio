package android.os

/**
 * Takes the place of the framework's Trace in unit tests, where android.jar's stub of it throws. Compose's runtime
 * opens a section on every composition, so LiveRowsSkipTest could not compose without it. Records nothing.
 */
object Trace {
    @JvmStatic
    fun beginSection(ignored: String) = Unit

    @JvmStatic
    fun endSection() = Unit
}
