package app.sideline.radio.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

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
    fun `GitHub is asked at most once a day`() {
        assertTrue(releaseAskDue(askedAt = null, now = now))
        assertFalse(releaseAskDue(askedAt = now - 1.minutes, now = now))
        assertFalse(releaseAskDue(askedAt = now - 23.hours, now = now))
        assertTrue(releaseAskDue(askedAt = now - 1.days, now = now))
        // The clock was set back since.
        assertTrue(releaseAskDue(askedAt = now + 1.hours, now = now))
    }
}
