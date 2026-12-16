package app.sideline.radio.reminders

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

class RemindersTest {

    private val items: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-two.json")).readText())
    private val liberty = items[0] // opens 2026-12-04T21:30Z, game at 23:00Z, source oas-2308, football against Jacksonville State
    private val iowa = items[1] // starts 2026-12-04T22:45Z, source oas-2055, no game object
    private val drexel: ContentItem = // opens 2026-12-05T14:00Z, game against La Salle at 19:00Z, source oas-41
        JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-pregame.json")).readText())[0]

    private val morning = Instant.parse("2026-12-04T15:00:00Z")
    private val zone = TimeZone.of("America/Chicago")

    private val volleyball: ContentItem = // Minnesota v NCAA Tournament on 2026-12-05, its time "tbd": opens 2026-12-06T00:00Z, source oas-1469
        JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-tbd.json")).readText())[0]

    @Test
    fun `a starred team's broadcast is reminded of ten minutes before its game starts, with both teams and the sport`() {
        val reminder = reminders(listOf(liberty), starred = setOf("oas-2308"), morning, zone, undelivered = emptySet()).single()

        assertEquals(
            Reminder(
                contentUid = "libertyuni:allaccess-Live-772",
                at = Instant.parse("2026-12-04T22:50:00Z"),
                startsAt = Instant.parse("2026-12-04T23:00:00Z"),
                title = "Liberty and Jacksonville State",
                sport = "Football",
                sourceUids = listOf("oas-2308"),
            ),
            reminder,
        )
    }

    @Test
    fun `a broadcast with no opponent is named by its title`() {
        val reminder = reminders(listOf(iowa), starred = setOf("oas-2055"), morning, zone, undelivered = emptySet()).single()

        assertEquals("Iowa @ Pitt", reminder.title)
        assertEquals(null, reminder.sport)
    }

    @Test
    fun `only starred teams are reminded of`() {
        assertEquals(listOf("uiowa:allaccess-Live-1126"), reminders(items, starred = setOf("oas-2055"), morning, zone, undelivered = emptySet()).map { it.contentUid })
        assertEquals(emptyList<Reminder>(), reminders(items, starred = emptySet(), morning, zone, undelivered = emptySet()))
    }

    @Test
    fun `a reminder whose time has come and gone off is not set again`() {
        val starred = setOf("oas-2308", "oas-2055")

        // Iowa's reminder is due at 22:35 exactly; Liberty's at 22:50.
        assertEquals(listOf("libertyuni:allaccess-Live-772"), reminders(items, starred, Instant.parse("2026-12-04T22:35:00Z"), zone, undelivered = emptySet()).map { it.contentUid })
        assertEquals(2, reminders(items, starred, Instant.parse("2026-12-04T22:34:59Z"), zone, undelivered = emptySet()).size)
    }

    @Test
    fun `a due reminder that never went off is set again until its game starts`() {
        val undelivered = setOf(liberty.contentUid)

        // The phone was off at 22:50 and is back at 22:55, before the game at 23:00.
        val late = reminders(listOf(liberty), setOf("oas-2308"), Instant.parse("2026-12-04T22:55:00Z"), zone, undelivered).single()
        assertEquals(Instant.parse("2026-12-04T22:50:00Z"), late.at)
        assertEquals(emptyList<Reminder>(), reminders(listOf(liberty), setOf("oas-2308"), Instant.parse("2026-12-04T23:00:00Z"), zone, undelivered))
    }

    @Test
    fun `reminders come soonest first, whatever order the broadcasts are in`() {
        val soonestFirst = reminders(listOf(liberty, iowa), starred = setOf("oas-2308", "oas-2055"), morning, zone, undelivered = emptySet())

        assertEquals(listOf("uiowa:allaccess-Live-1126", "libertyuni:allaccess-Live-772"), soonestFirst.map { it.contentUid })
    }

    @Test
    fun `of two copies of a broadcast the first wins, so a fresh answer replaces a moved start`() {
        val moved = liberty.copy(game = liberty.game?.copy(dateInfo = DateInfo(Instant.parse("2026-12-04T23:30:00Z"))))

        val reminder = reminders(listOf(moved, liberty), starred = setOf("oas-2308"), morning, zone, undelivered = emptySet()).single()

        assertEquals(Instant.parse("2026-12-04T23:20:00Z"), reminder.at)
    }

    @Test
    fun `a game five hours after its broadcast opens is reminded of before the game, even in its pregame`() {
        val pregame = Instant.parse("2026-12-05T15:00:00Z")

        val reminder = reminders(listOf(drexel), starred = setOf("oas-41"), pregame, zone, undelivered = emptySet()).single()

        assertEquals(Instant.parse("2026-12-05T18:50:00Z"), reminder.at)
        assertEquals(Instant.parse("2026-12-05T19:00:00Z"), reminder.startsAt)
        assertEquals("Drexel and La Salle", reminder.title)
    }

    @Test
    fun `a broadcast is kept for later refreshes until its game starts, not only until it opens`() {
        val broadcasts = listOf(drexel, iowa)

        // At 15:00 Drexel's broadcast has been open an hour; its game is at 19:00.
        assertEquals(listOf(drexel.contentUid), keptForLater(broadcasts, starred = setOf("oas-41", "oas-2055"), Instant.parse("2026-12-05T15:00:00Z"), zone).map { it.contentUid })
        assertEquals(emptyList<ContentItem>(), keptForLater(broadcasts, starred = setOf("oas-41"), Instant.parse("2026-12-05T19:00:00Z"), zone))
        assertEquals(emptyList<ContentItem>(), keptForLater(broadcasts, starred = setOf("oas-2055"), Instant.parse("2026-12-05T15:00:00Z"), zone))
    }

    @Test
    fun `after a restart in a long pregame a missed reminder still goes off until the game starts`() {
        val undelivered = setOf(drexel.contentUid)

        // Due at 18:50 while the phone was off; back at 18:55, five hours into the broadcast.
        assertEquals(Instant.parse("2026-12-05T18:50:00Z"), reminders(listOf(drexel), setOf("oas-41"), Instant.parse("2026-12-05T18:55:00Z"), zone, undelivered).single().at)
        assertEquals(emptyList<Reminder>(), reminders(listOf(drexel), setOf("oas-41"), Instant.parse("2026-12-05T19:00:00Z"), zone, undelivered))
    }

    @Test
    fun `a finished broadcast kept as a replay is not reminded of`() {
        val replay = liberty.copy(isLive = false)

        assertEquals(emptyList<Reminder>(), reminders(listOf(replay), starred = setOf("oas-2308"), morning, zone, undelivered = emptySet()))
    }

    @Test
    fun `a game whose time is to be decided is not reminded of`() {
        assertEquals(emptyList<Reminder>(), reminders(listOf(volleyball), starred = setOf("oas-1469"), morning, zone, undelivered = emptySet()))
    }

    @Test
    fun `a due alarm that never went off is not kept for a game whose time is to be decided`() {
        // As one set before its time was known to be undecided, for ten minutes before its opening.
        val undelivered = setOf(volleyball.contentUid)

        assertEquals(emptyList<Reminder>(), reminders(listOf(volleyball), setOf("oas-1469"), Instant.parse("2026-12-05T23:55:00Z"), zone, undelivered))
    }

    @Test
    fun `an all day game is not reminded of`() {
        val wrestling: ContentItem = // Oklahoma State's "Cougar Clash" on 2026-12-06, "allDay": opens 09:00Z, source oas-1024
            JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-upcoming-all-day.json")).readText())[0]

        assertEquals(emptyList<Reminder>(), reminders(listOf(wrestling), starred = setOf("oas-1024"), morning, zone, undelivered = emptySet()))
    }

    @Test
    fun `once a later schedule gives it a time, it is reminded of as usual`() {
        val timed = volleyball.copy(game = volleyball.game?.copy(dateInfo = DateInfo(startDateTime = Instant.parse("2026-12-06T01:00:00Z"))))

        // The fresh copy first, as a refresh merges them.
        val reminder = reminders(listOf(timed, volleyball), starred = setOf("oas-1469"), morning, zone, undelivered = emptySet()).single()

        assertEquals(Instant.parse("2026-12-06T00:50:00Z"), reminder.at)
        assertEquals(Instant.parse("2026-12-06T01:00:00Z"), reminder.startsAt)
    }

    @Test
    fun `a school's two calls of one game are one reminder, its English call's`() {
        // Oklahoma's English and Spanish calls of its game against Michigan at 19:00Z on 5 December, linked as one game.
        val linked = JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
        val calls = listOf(linked[5], linked[3])

        val reminder = reminders(calls, starred = setOf("oas-1680"), Instant.parse("2026-12-05T18:40:00Z"), zone, undelivered = emptySet()).single()

        assertEquals("oklahoma:allaccess-Live-2617", reminder.contentUid)
        assertEquals(Instant.parse("2026-12-05T18:50:00Z"), reminder.at)
    }

    @Test
    fun `two starred schools' crews of one game are one reminder`() {
        // Kansas at UConn, 01:00Z on 13 December, each school's crew linked to the other's.
        val (kansas, uconn) = JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-upcoming-kansas-uconn.json")).readText())
        val week = Instant.parse("2026-12-12T12:00:00Z")

        assertEquals(listOf(kansas.contentUid), reminders(listOf(kansas, uconn), starred = setOf("oas-2566", "oas-1502"), week, zone, undelivered = emptySet()).map { it.contentUid })
        assertEquals(listOf(uconn.contentUid), reminders(listOf(kansas, uconn), starred = setOf("oas-1502"), week, zone, undelivered = emptySet()).map { it.contentUid })
    }
}
