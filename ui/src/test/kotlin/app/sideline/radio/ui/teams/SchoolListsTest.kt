package app.sideline.radio.ui.teams

import app.sideline.radio.core.stateAt
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Sport
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.encodeContexts
import app.sideline.radio.data.rowAt
import app.sideline.radio.data.sports
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.next
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** The school page's chips, what a chip asks for, and its lists. */
class SchoolListsTest {

    private val chicago = TimeZone.of("America/Chicago")
    private val sources = JSON.decodeFromString<List<Source>>(fixture("sources-tagged.json")).associateBy { it.sourceUid }
    private val dartmouth = sources.getValue("oas-1474")
    private val mensHockey = Chip.SportChip(Sport(key = "mhockey", label = "Men's hockey"))

    // Oklahoma's two calls of its game against Michigan at 19:00Z on 5 December, English and Spanish,
    // linked as one game; at 18:40Z the English one has opened and the Spanish one has not.
    private val linked = JSON.decodeFromString<List<ContentItem>>(fixture("content-live-linked.json"))
    private val beforeTipOff = Instant.parse("2026-12-05T18:40:00Z")
    private val oklahomaItems = listOf(linked[3], linked[5])
    private val oklahoma = oklahomaItems.map { it.rowAt(beforeTipOff, chicago) }

    @Test
    fun `the chips are the sports the school has audio for, in the school list's order`() {
        assertEquals(
            listOf("Football", "Men's basketball", "Men's hockey", "Women's basketball", "Women's hockey"),
            schoolChips(dartmouth.sports, chosen = null).map { it.label },
        )
        assertEquals(schoolChips(dartmouth.sports, null), schoolChips(dartmouth.sports, chosen = mensHockey))
        // A national show has none, so its page has no chip row.
        assertEquals(emptyList<Chip>(), schoolChips(sources.getValue("oas-2058").sports, chosen = null))
    }

    @Test
    fun `a chosen chip the school no longer lists stays, after its own`() {
        val wrestling = Chip.SportChip(Sport(key = "wrestling", label = "Wrestling"))

        assertEquals(schoolChips(dartmouth.sports, null) + wrestling, schoolChips(dartmouth.sports, chosen = wrestling))
    }

    @Test
    fun `a chip asks for the school's replays of its sport`() {
        assertEquals("sourceUid=oas-1474", encodeContexts(listOf(replaysFilter("oas-1474", chip = null))))
        // As verified on Tennessee's basketball archives: sourceUid=oas-1320&sport=mbball%2Cwbball in one filter.
        assertEquals("sourceUid=oas-1474&sport=mhockey", encodeContexts(listOf(replaysFilter("oas-1474", mensHockey))))
    }

    @Test
    fun `a school listed twice asks for both its entries in one request, the chip's sport with each`() {
        val football = Chip.SportChip(Sport(key = "football", label = "Football"))

        assertEquals("sourceUid=oas-1513|sourceUid=oas-2245", encodeContexts(schoolFilters(setOf("oas-2245", "oas-1513"), chip = null)))
        assertEquals("sourceUid=oas-1513&sport=football|sourceUid=oas-2245&sport=football", encodeContexts(schoolFilters(setOf("oas-2245", "oas-1513"), football)))
        // A school listed once asks as it did.
        assertEquals("sourceUid=oas-1474", encodeContexts(schoolFilters(setOf("oas-1474"), chip = null)))
    }

    @Test
    fun `today's rows are narrowed by the chip on the phone, then one row per linked game`() {
        val womens = Chip.SportChip(Sport(key = "wbball", label = "Women's basketball"))
        val football = Chip.SportChip(Sport(key = "football", label = "Football"))

        assertEquals(listOf("oklahoma:allaccess-Live-2617"), schoolLists(oklahoma, chip = null, emptySet(), chicago).later.map { it.id })
        assertEquals(listOf("oklahoma:allaccess-Live-2617"), schoolLists(oklahoma, womens, emptySet(), chicago).later.map { it.id })
        assertEquals(emptyList<String>(), schoolLists(oklahoma, football, emptySet(), chicago).later.map { it.id })
    }

    @Test
    fun `the status line reads all of today whatever the chip, and the page's star is its own`() {
        val day = Load.Loaded(SchoolDay(website = null, sports = emptyList(), items = oklahomaItems), LastRefresh.Ok)
        val replays = ChipReplays(mensHockey, Load.Loaded(emptyList(), LastRefresh.Ok))

        val page = schoolPage("oas-1680", day, replays, stateAt(beforeTipOff, starred = setOf("oas-1680"), zone = chicago)) as SchoolPage.Shown

        val today = (page.today as Load.Loaded).value
        assertEquals(emptyList<String>(), today.lists.later.map { it.id })
        assertEquals(2, today.day.later.size)
        assertEquals(listOf(mensHockey), today.chips)
        assertEquals(true, page.favorite)
    }

    @Test
    fun `today's rows are made again at the time they are shown, so their status follows the clock`() {
        val day = Load.Loaded(SchoolDay(website = null, sports = emptyList(), items = oklahomaItems), LastRefresh.Ok)
        val replays = ChipReplays(chip = null, Load.Loaded(emptyList(), LastRefresh.Ok))
        fun lists(at: Instant) = ((schoolPage("oas-1680", day, replays, stateAt(at, zone = chicago)) as SchoolPage.Shown).today as Load.Loaded).value.lists

        assertEquals(listOf("oklahoma:allaccess-Live-2617"), lists(beforeTipOff).later.map { it.id })
        assertEquals(listOf("oklahoma:allaccess-Live-2617"), lists(Instant.parse("2026-12-05T19:30:00Z")).onAir.map { it.id })
        assertEquals(emptyList<String>(), lists(Instant.parse("2026-12-05T19:30:00Z")).later.map { it.id })
    }

    @Test
    fun `the replays are dated from the state's day, which moves on as a day starts where the listener is`() {
        val replays = ChipReplays(chip = null, Load.Loaded(emptyList(), LastRefresh.Ok))
        fun date(at: Instant) = (schoolPage("oas-1680", Load.Loading, replays, stateAt(at, zone = chicago)) as SchoolPage.Shown).day.date

        // 23:59:59 on the 5th in Chicago, then just past midnight there.
        assertEquals(LocalDate(year = 2026, month = 12, day = 5), date(Instant.parse("2026-12-06T05:59:59Z")))
        assertEquals(LocalDate(year = 2026, month = 12, day = 6), date(Instant.parse("2026-12-06T06:00:00.001Z")))
    }

    @Test
    fun `Try again shows a chip's failed replays as loading, and nothing else is tried again`() {
        val failed = ChipReplays(chip = null, replays = Load.Failed("No internet connection"))

        assertEquals(ChipReplays(chip = null, replays = Load.Loading), failed.next(ReplaysEvent.Retried))
        assertThrows(IllegalStateException::class.java) { failed.next(ReplaysEvent.Retried).next(ReplaysEvent.Retried) }
    }

    @Test
    fun `choosing another chip loads its replays, and only its own replays land`() {
        val all = ChipReplays(chip = null, Load.Loaded(emptyList(), LastRefresh.Ok))

        val hockey = all.next(ReplaysEvent.Chosen(mensHockey))
        assertEquals(ChipReplays(mensHockey, Load.Loading), hockey)
        assertEquals(ChipReplays(mensHockey, Load.Loaded(emptyList(), LastRefresh.Ok)), hockey.next(ReplaysEvent.Loaded(mensHockey, LoadEvent.Arrived(emptyList()))))
        assertThrows(IllegalStateException::class.java) { hockey.next(ReplaysEvent.Loaded(null, LoadEvent.Arrived(emptyList()))) }
        assertThrows(IllegalStateException::class.java) { hockey.next(ReplaysEvent.Chosen(mensHockey)) }
    }

    @Test
    fun `Live's saved list stands in for a school's today narrowed as the service narrows it`() {
        // Ten of the 108 broadcasts of Live's list at 21:28Z on 12 December, with all those the service listed for
        // Toledo, Oklahoma State and Tulane when asked for each; Rhode Island's call of the Tulane game is not Tulane's.
        val saved = JSON.decodeFromString<List<ContentItem>>(fixture("content-live-saved-1212.json"))
        fun ids(entries: Set<String>) = savedSchoolDay(entries.first(), sources = emptyList(), entries = entries, saved = saved).items.map { it.contentUid }

        assertEquals(listOf("utrockets:allaccess-Live-1223", "utrockets:allaccess-Live-1255"), ids(setOf("oas-1041")))
        assertEquals(listOf("okstate:allaccess-Live-6922", "okstate:allaccess-Live-7007"), ids(setOf("oas-1024")))
        assertEquals(listOf("tulane:allaccess-Live-10493"), ids(setOf("oas-1202")))
        // A school listed twice has the broadcasts of both its entries.
        assertEquals(listOf("utrockets:allaccess-Live-1223", "tulane:allaccess-Live-10493", "utrockets:allaccess-Live-1255"), ids(setOf("oas-1041", "oas-1202")))
        // Its website and sports come from the school list, as when the request answers.
        val day = savedSchoolDay("oas-1474", sources = sources.values.toList(), entries = setOf("oas-1474"), saved = saved)
        assertEquals(schoolDay("oas-1474", sources = sources.values.toList(), entries = setOf("oas-1474"), items = emptyList()), day)
        assertEquals("dartmouthsports.com", day.website?.host)
    }

    @Test
    fun `a page whose request failed with Live's list saved shows that list, saying it may be out of date`() {
        val saved = JSON.decodeFromString<List<ContentItem>>(fixture("content-live-saved-1212.json"))
        val standIn = savedSchoolDay("oas-1041", sources = emptyList(), entries = setOf("oas-1041"), saved = saved)
        val day = Load.Loading.next(LoadEvent.Saved(standIn)).next(LoadEvent.LoadFailed("No internet connection"))
        val replays = ChipReplays(chip = null, Load.Failed("No internet connection"))

        val page = schoolPage("oas-1041", day, replays, stateAt(Instant.parse("2026-12-12T21:30:00Z"), zone = chicago)) as SchoolPage.Shown

        val today = page.today as Load.Loaded
        assertEquals(2, today.value.day.let { it.onAir.size + it.later.size + it.finished.size })
        assertEquals(LastRefresh.Failed, page.lastRefresh)
        assertEquals(Load.Failed("No internet connection"), page.replays)
    }

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
