package app.sideline.radio.golden

import org.junit.Test

/**
 * What each surface lists for the recorded fixtures (GoldenInputs.kt), against the text checked in under
 * ui/src/test/resources/golden/. The expected files were written once from the code before the surfaces moved onto
 * one pipeline; a difference is a change of behaviour, which the commit making it names.
 */
class GoldenRowsTest {

    @Test
    fun `Live's Today`() = inGoldenZone {
        assertGolden(name = "live-today.txt", actual = writtenToday((DAY_CASES + CHIP_CASES).map { case -> case to liveToday(DAY, case) }))
    }

    @Test
    fun `Live's Upcoming`() = inGoldenZone {
        assertGolden(name = "live-upcoming.txt", actual = writtenUpcoming(WEEK_CASES.map { case -> case to liveUpcoming(WEEK, case) }))
    }

    @Test
    fun `Search's titles`() = inGoldenZone {
        assertGolden(name = "search-titles.txt", actual = writtenTitles(DAY_CASES.map { case -> case to searchTitles(found = FOUND, saved = SAVED, case = case) }))
    }

    @Test
    fun `A school's page`() = inGoldenZone {
        assertGolden(name = "team-pages.txt", actual = writtenTeamPages(TEAM_CASES.map { case -> case to teamPage(case) }))
    }

    @Test
    fun `Drive mode's tiles`() = inGoldenZone {
        assertGolden(name = "drive.txt", actual = writtenDrive(DAY_CASES.map { case -> case to driveTiles(DAY, case) }))
    }

    @Test
    fun `The widget`() = inGoldenZone {
        assertGolden(name = "widget.txt", actual = writtenWidget(WIDGET_CASES.map { case -> case to widget(case) }))
    }

    @Test
    fun `The reminders`() = inGoldenZone {
        assertGolden(name = "reminders.txt", actual = writtenReminders(REMINDER_CASES.map { case -> case to remindersOf(case) }))
    }

    @Test
    fun `A widget row's or a reminder's intent`() = inGoldenZone {
        assertGolden(name = "intents.txt", actual = writtenIntents(INTENT_CASES.map { case -> case to intentOutcomes(case) }))
    }
}
