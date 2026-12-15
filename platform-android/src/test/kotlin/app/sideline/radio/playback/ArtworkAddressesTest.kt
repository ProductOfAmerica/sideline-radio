package app.sideline.radio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

/** Which artwork addresses [ArtworkProvider] fetches: those this install gave out, and no other. */
class ArtworkAddressesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val logo = "https://a.espncdn.com/i/teamlogos/ncaa/500/2579.png"
    private val artwork by lazy { ArtworkAddresses(folder.root.resolve("artwork.key")) }

    @Test
    fun `an address it gave out is accepted`() {
        assertEquals(logo, artwork.addressOf(artwork.issue(logo)))
        val withQuery = "https://example.com/art.jpg?w=300&h=300&name=Café"
        assertEquals(withQuery, artwork.addressOf(artwork.issue(withQuery)))
    }

    @Test
    fun `what it gives out stays one URI path segment that no encoding changes`() {
        // uriFor appends it with Uri.Builder.appendPath, which leaves these characters as they are.
        assertTrue(Regex("[A-Za-z0-9_.-]+").matches(artwork.issue("$logo?a=1&b=/2")))
    }

    @Test
    fun `an address given out before the process restarted is accepted after`() {
        val issued = artwork.issue(logo)

        val restarted = ArtworkAddresses(folder.root.resolve("artwork.key"))

        assertEquals(logo, restarted.addressOf(issued))
    }

    @Test
    fun `a hand-made address is refused`() {
        val bare = Base64.getUrlEncoder().withoutPadding().encodeToString("https://evil.example/".toByteArray())
        // As the builds before this one issued it: the address alone.
        assertNull(artwork.addressOf(Base64.getUrlEncoder().encodeToString(logo.toByteArray())))
        assertNull(artwork.addressOf(bare))
        assertNull(artwork.addressOf("$bare."))
        assertNull(artwork.addressOf("$bare.AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        assertNull(artwork.addressOf(""))
        assertNull(artwork.addressOf("."))
        assertNull(artwork.addressOf("not base64!.at all"))
    }

    @Test
    fun `an address it gave out, altered, is refused`() {
        val (address, signature) = artwork.issue(logo).split('.')
        val other = artwork.issue("https://evil.example/").substringBefore('.')
        val flipped = (if (signature.first() == 'A') "B" else "A") + signature.drop(1)

        assertNull("another address under its signature", artwork.addressOf("$other.$signature"))
        assertNull("a changed signature", artwork.addressOf("$address.$flipped"))
        assertNull("a shortened signature", artwork.addressOf("$address.${signature.dropLast(1)}"))
        assertNull("an extra part", artwork.addressOf("$address.$signature.$signature"))
    }

    @Test
    fun `an address another install gave out is refused`() {
        val elsewhere = ArtworkAddresses(folder.newFolder().resolve("artwork.key"))

        assertNull(artwork.addressOf(elsewhere.issue(logo)))
    }
}
