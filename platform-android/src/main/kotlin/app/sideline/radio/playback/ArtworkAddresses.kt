package app.sideline.radio.playback

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val ALGORITHM = "HmacSHA256"
private const val KEY_BYTES = 32

// Not in either half of a segment, whose characters are all ones Uri.Builder.appendPath leaves alone.
private const val SEPARATOR = '.'
private val ENCODER: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

/**
 * The artwork addresses this install gave out, told apart from any other: each is signed with a key
 * made once and kept in [keyFile], so one given out before the process restarted still passes after.
 */
class ArtworkAddresses(private val keyFile: File) {
    private val key: SecretKeySpec by lazy { SecretKeySpec(keptKey(), ALGORITHM) }

    /** [url] and its signature, as one URI path segment. */
    fun issue(url: String): String {
        val address = ENCODER.encodeToString(url.toByteArray())
        return "$address$SEPARATOR${signatureOf(address)}"
    }

    /** The address in [segment] if [issue] made it with this install's key, or null for any other. */
    fun addressOf(segment: String): String? {
        val (address, signature) = segment.split(SEPARATOR).takeIf { it.size == 2 } ?: return null
        // Compared as text, so a signature has one spelling, and in constant time.
        val signed = MessageDigest.isEqual(signatureOf(address).toByteArray(), signature.toByteArray())
        return if (signed) Base64.getUrlDecoder().decode(address).decodeToString() else null
    }

    private fun signatureOf(address: String): String = ENCODER.encodeToString(Mac.getInstance(ALGORITHM).apply { init(key) }.doFinal(address.toByteArray()))

    private fun keptKey(): ByteArray {
        if (keyFile.length() == KEY_BYTES.toLong()) return keyFile.readBytes()
        val made = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)
        try {
            // Written beside it and renamed, as CachedFiles keeps a file, so no reader finds part of a key.
            val part = File(keyFile.path + ".part")
            FileOutputStream(part).use { out ->
                out.write(made)
                out.fd.sync()
            }
            Files.move(part.toPath(), keyFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            // Still signs and checks while this process lives; the next one makes a key of its own.
        }
        return made
    }
}
