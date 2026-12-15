package app.sideline.radio.data.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextsTest {

    @Test
    fun `encodes one team with two sports as the API's own client does`() {
        // The value verified against the live API on 2026-12-04, before the HTTP layer's own encoding.
        val encoded = encodeContexts(listOf(ContextFilter(sourceUids = listOf("oas-1320"), sports = listOf("mbball", "wbball"))))

        assertEquals("sourceUid=oas-1320&sport=mbball%2Cwbball", encoded)
    }

    @Test
    fun `joins followed teams with a pipe`() {
        val encoded = encodeContexts(
            listOf(
                ContextFilter(sourceUids = listOf("oas-1320")),
                ContextFilter(sourceUids = listOf("oas-824"), sports = listOf("football")),
            ),
        )

        assertEquals("sourceUid=oas-1320|sourceUid=oas-824&sport=football", encoded)
    }

    @Test
    fun `percent-encodes search text including spaces and non-ASCII`() {
        val encoded = encodeContexts(listOf(ContextFilter(query = "san josé & co")))

        assertEquals("query=san%20jos%C3%A9%20%26%20co", encoded)
    }

    @Test
    fun `a filter with no search text, or only spaces, sends no query`() {
        assertEquals("sourceUid=oas-1320", encodeContexts(listOf(ContextFilter(sourceUids = listOf("oas-1320")))))
        assertEquals("sourceUid=oas-1320", encodeContexts(listOf(ContextFilter(sourceUids = listOf("oas-1320"), query = " "))))
    }

    @Test
    fun `no filters encode to an empty string`() {
        assertEquals("", encodeContexts(emptyList()))
    }
}
