package app.sideline.radio.data.scores

// Each measured before it was added. Men's basketball is the topic ESPN's own scoreboard page follows (its
// page state, 2026-12-12): on the night of 2026-12-12, at 20:13Z, its checkpoint held all 102 Division I
// games of that day's dated scoreboard (groups=50), starting 17:00Z to 04:59Z, where the picker topic
// (picker-basketball-mens-college-basketball-50) held its first 75, to 23:30Z. It costs more: 132 KB
// gzipped and 1.6 MB decoded against the picker's 15 KB and 115 KB.
//
// The others were recorded from 01:46Z on 2026-12-13, the night of the 12th: of each, how many of that day's
// games on ESPN's dated scoreboard of the same groups its checkpoint held, and how many of that day's broadcasts
// keyed with a start and two names (Live lists and replays read to 02:36Z) matched a game in it
// (research/slice-checks/scores4/scripts/topic_check.py). Women's volleyball has a topic of this shape too,
// holding both of that day's games, but no broadcast that day, so it is not here.
private val TOPICS = mapOf(
    "mbball" to listOf("scoreboard-basketball-mens-college-basketball-50"),
    // 2026-12-12: 50 of 50 games; 41 of 44 broadcasts, the other three of Division II games ESPN does not list.
    "wbball" to listOf("scoreboard-basketball-womens-college-basketball-50"),
    // 2026-12-12: group 80 (FBS) held its 1 game and 81 (FCS) its 4; of 8 broadcasts, 3 matched in 80 and 5 in 81.
    // A game between teams of the two groups is on both: 38 of 2026-09-05's were on both groups' dated scoreboards.
    "football" to listOf("scoreboard-football-college-football-80", "scoreboard-football-college-football-81"),
    // 2026-12-12: 18 of 18 games; 5 of 5 broadcasts.
    "mhockey" to listOf("scoreboard-hockey-mens-college-hockey"),
    // 2026-12-12: 3 of 3 games; 3 of 3 broadcasts.
    "whockey" to listOf("scoreboard-hockey-womens-college-hockey"),
)

/** The Fastcast topics that together hold every game of a sport, by the content API's sport key; none for a sport without. */
fun topicsOf(sport: String): List<String> = TOPICS[sport].orEmpty()
