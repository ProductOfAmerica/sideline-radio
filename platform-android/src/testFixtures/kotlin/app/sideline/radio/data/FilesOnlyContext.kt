package app.sideline.radio.data

import android.content.Context
import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files

private val settingsFolder: File by lazy { Files.createTempDirectory("settings").toFile().apply { deleteOnExit() } }

/**
 * The switches as a new install has them. Their store is one per process and keeps the folder of the first Context
 * that reads it, so every test shares one empty folder; reading never writes to it.
 */
fun newInstallSettings(): Settings = Settings(FilesOnlyContext(settingsFolder))

/**
 * A Context that answers only what a store made by `preferencesDataStore` asks of one: the application's context and
 * the folder its files go in. Every other call throws, as the android.jar stub does.
 */
private class FilesOnlyContext(private val files: File) : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this

    override fun getFilesDir(): File = files
}
