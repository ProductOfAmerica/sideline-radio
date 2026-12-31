package app.sideline.radio.rules

import app.sideline.radio.data.scores.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val APK = ApkFile(bytes = 1_000, sha256 = "0123456789abcdef".repeat(4))

class ReleasesTest {

    private val now = Instant.parse("2026-12-22T18:00:00Z")

    @Test
    fun `a release is newer by its numbers, compared as numbers`() {
        assertEquals("0.7.0", newerRelease(tag = "v0.7.0", installed = "0.6.0"))
        assertEquals("0.10.0", newerRelease(tag = "v0.10.0", installed = "0.9.4"))
        assertEquals("1.0.0", newerRelease(tag = "v1.0.0", installed = "0.99.99"))
        assertNull(newerRelease(tag = "v0.6.0", installed = "0.6.0"))
        assertNull(newerRelease(tag = "v0.9.4", installed = "0.10.0"))
    }

    @Test
    fun `a build's suffix does not count, and a build ahead of every release is told of none`() {
        assertNull(newerRelease(tag = "v0.6.0", installed = "0.6.0-12-gabc123-dirty"))
        assertNull(newerRelease(tag = "v0.6.0", installed = "0.6.0-dirty"))
        assertNull(newerRelease(tag = "v0.6.0", installed = "0.7.0"))
        assertEquals("0.7.0", newerRelease(tag = "v0.7.0", installed = "0.6.0-12-gabc123"))
    }

    @Test
    fun `what cannot be read says nothing`() {
        assertNull(newerRelease(tag = null, installed = "0.6.0"))
        assertNull(newerRelease(tag = "nightly", installed = "0.6.0"))
        assertNull(newerRelease(tag = "v0.7", installed = "0.6.0"))
        assertNull(newerRelease(tag = "v0.7.0", installed = "unknown"))
        // Built without the tags: it may be older or newer.
        assertNull(newerRelease(tag = "v0.7.0", installed = "0.0.0-dev"))
    }

    @Test
    fun `GitHub's answer gives its tag, and an odd one gives none`() {
        assertEquals("v0.7.0", releaseTag("""{"url":"x","tag_name":"v0.7.0","assets":[]}"""))
        assertNull(releaseTag("""{"message":"Not Found"}"""))
        assertNull(releaseTag("""{"tag_name":7}"""))
        assertNull(releaseTag("""[]"""))
        assertNull(releaseTag("<html>"))
        assertNull(releaseTag(""))
    }

    @Test
    fun `GitHub's real answer for 0_6_3 gives the size and digest of its APK, not of the mapping file beside it`() {
        val answer = fixture("github-release-0.6.3.json")

        assertEquals("v0.6.3", releaseTag(answer))
        assertEquals(ApkFile(bytes = 4_733_514, sha256 = "c0d74f09356a2295a9efcbb811779d4d7d5fe91725e32ebded4c374ed94688cc"), releaseApk(answer))
    }

    @Test
    fun `the APK is found by its whole name, whatever is beside it and in whichever order`() {
        // The mapping file was -mapping.txt up to 0.6.2, listed first, and .mapping.txt since.
        val mappings = listOf(asset(name = "SidelineRadio-0.7.0-mapping.txt", bytes = 76_577_398), asset(name = "SidelineRadio-0.7.0.mapping.txt", bytes = 76_577_398))

        mappings.forEach { mapping ->
            assertEquals(APK, releaseApk(answer(assets = listOf(mapping, asset()))))
            assertEquals(APK, releaseApk(answer(assets = listOf(asset(), mapping))))
        }
    }

    @Test
    fun `an APK of another name, of no name of its own, or missing gives none`() {
        listOf("SidelineRadio-0.6.9.apk", "sidelineradio-0.7.0.apk", "SidelineRadio-0.7.0.apk.txt", "SidelineRadio-v0.7.0.apk", "").forEach { name ->
            assertNull(name, releaseApk(answer(assets = listOf(asset(name = name)))))
        }
        assertNull("two of its name", releaseApk(answer(assets = listOf(asset(), asset()))))
        assertNull("no file at all", releaseApk(answer(assets = emptyList())))
        assertNull("no list of files", releaseApk("""{"tag_name":"v0.7.0"}"""))
        assertNull("files that are none", releaseApk("""{"tag_name":"v0.7.0","assets":["SidelineRadio-0.7.0.apk",7,null]}"""))
        assertNull(releaseApk("""{"tag_name":"v0.7.0","assets":{"name":"SidelineRadio-0.7.0.apk"}}"""))
        assertNull(releaseApk("<html>"))
    }

    @Test
    fun `an APK not uploaded whole gives none`() {
        assertNull(releaseApk(answer(assets = listOf(asset(state = "\"starter\"")))))
        assertNull(releaseApk(answer(assets = listOf(asset(state = "\"open\"")))))
        assertNull(releaseApk(answer(assets = listOf(asset(state = "null")))))
    }

    @Test
    fun `an APK without a digest the app can go by gives none`() {
        val hex = APK.sha256
        val odd = listOf("null", "7", "\"\"", "\"$hex\"", "\"sha256:\"", "\"sha256:${hex.dropLast(1)}\"", "\"sha256:${hex}0\"", "\"sha256:${hex.uppercase()}\"", "\"sha512:$hex\"", "\"sha256:${hex.dropLast(1)}g\"")

        odd.forEach { digest -> assertNull(digest, releaseApk(answer(assets = listOf(asset(digest = digest))))) }
        assertNull("none given", releaseApk("""{"tag_name":"v0.7.0","assets":[{"name":"SidelineRadio-0.7.0.apk","state":"uploaded","size":1000}]}"""))
    }

    @Test
    fun `an APK of no size, or of more than the app downloads, gives none`() {
        assertEquals(MOST_APK_BYTES, releaseApk(answer(assets = listOf(asset(bytes = MOST_APK_BYTES))))?.bytes)
        assertNull(releaseApk(answer(assets = listOf(asset(bytes = MOST_APK_BYTES + 1)))))
        assertNull(releaseApk(answer(assets = listOf(asset(bytes = 0)))))
        assertNull(releaseApk(answer(assets = listOf(asset(bytes = -1)))))
        listOf("null", "\"1000\"", "1000.5", "1e99").forEach { size -> assertNull(size, releaseApk(answer(assets = listOf(asset(size = size))))) }
        assertTrue("the mapping file is over the limit", MOST_APK_BYTES < 76_577_398)
    }

    @Test
    fun `a tag that is not exactly a version gives no APK, though the release may still be told of`() {
        assertNull(releaseApk(answer(tag = "v0.7.0-beta", assets = listOf(asset()))))
        assertNull(releaseApk(answer(tag = "0.7.0", assets = listOf(asset()))))
        assertEquals("0.7.0", newerRelease(tag = "v0.7.0-beta", installed = "0.6.3"))
    }

    @Test
    fun `a tag stands for the version code the build gives it`() {
        assertEquals(6_003L, versionCodeOf("v0.6.3"))
        assertEquals(1L, versionCodeOf("v0.0.1"))
        assertEquals(999_999L, versionCodeOf("v0.999.999"))
        assertEquals(1_000_000L, versionCodeOf("v1.0.0"))
        assertEquals(Int.MAX_VALUE.toLong(), versionCodeOf("v2147.483.647"))
        listOf(
            "v2147.483.648", "v9999.0.0", "v10000.0.0", "v0.1000.0", "v0.0.1000",
            "v0.7", "v0.7.0.1", "0.7.0", "V0.7.0", "v0.7.0-beta", "v0.7.0-3-gabc123", "v0.7.0 ", " v0.7.0", "v0.7.0\n", "v00.7.0", "v0.07.0", "v0.7.00", "v-1.7.0", "v0.7.x", "",
        ).forEach { tag -> assertNull(tag, versionCodeOf(tag)) }
    }

    @Test
    fun `GitHub is asked at most once a day`() {
        assertTrue(releaseAskDue(askedAt = null, now = now))
        assertFalse(releaseAskDue(askedAt = now - 1.minutes, now = now))
        assertFalse(releaseAskDue(askedAt = now - 23.hours, now = now))
        assertTrue(releaseAskDue(askedAt = now - 1.days, now = now))
        // The clock was set back since.
        assertTrue(releaseAskDue(askedAt = now + 1.hours, now = now))
    }

    private fun answer(tag: String = "v0.7.0", assets: List<String>): String = """{"tag_name":"$tag","assets":[${assets.joinToString(",")}]}"""

    private fun asset(name: String = "SidelineRadio-0.7.0.apk", state: String = "\"uploaded\"", bytes: Long = APK.bytes, size: String = "$bytes", digest: String = "\"sha256:${APK.sha256}\""): String = """{"name":"$name","state":$state,"size":$size,"digest":$digest}"""
}
