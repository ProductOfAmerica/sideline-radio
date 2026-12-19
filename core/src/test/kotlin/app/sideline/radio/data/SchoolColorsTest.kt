package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.SourceColors
import org.junit.Assert.assertEquals
import org.junit.Test

class SchoolColorsTest {

    @Test
    fun `each school's color by its school id, from another entry when the kept one has none`() {
        val sources = listOf(
            Source(sourceUid = "oas-1", name = "Indiana", colors = SourceColors("#990000"), globalSchoolId = 10),
            // Kansas's two entries: the kept one, listing more sports, has no color.
            Source(sourceUid = "oas-2", name = "Kansas", globalSchoolId = 20, sportGlobalShortnames = listOf("football", "mbball")),
            Source(sourceUid = "oas-3", name = "Kansas", colors = SourceColors("#0051BA"), globalSchoolId = 20),
            Source(sourceUid = "oas-4", name = "No color", globalSchoolId = 30),
            Source(sourceUid = "oas-5", name = "No school id", colors = SourceColors("#FFFFFF")),
        )

        assertEquals(mapOf(10 to ArgbColor(0xFF990000.toInt()), 20 to ArgbColor(0xFF0051BA.toInt())), schoolColors(sources))
    }
}
