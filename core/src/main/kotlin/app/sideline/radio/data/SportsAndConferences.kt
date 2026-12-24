package app.sideline.radio.data

// Team sports from the API's /content/sports list. Anything else shows no label.
internal val SPORT_LABELS = mapOf(
    "football" to "Football",
    "mbball" to "Basketball",
    "wbball" to "Basketball",
    "baseball" to "Baseball",
    "softball" to "Softball",
    "mvball" to "Volleyball",
    "wvball" to "Volleyball",
    "mhockey" to "Hockey",
    "whockey" to "Hockey",
    "fhockey" to "Field hockey",
    "msoc" to "Soccer",
    "wsoc" to "Soccer",
    "mlax" to "Lacrosse",
    "wlax" to "Lacrosse",
    "wrestling" to "Wrestling",
)

/**
 * Every sport of the API's /content/sports list (31 on 2026-12-05), in the order filter chips list
 * them: the most broadcast first, a sport's men's and women's together. Named as the redesign's
 * spec names them, which writes "Men's hockey" for the API's "Men's Ice Hockey".
 */
private val SPORTS = listOf(
    Sport(key = "football", label = "Football"),
    Sport(key = "mbball", label = "Men's basketball"),
    Sport(key = "wbball", label = "Women's basketball"),
    Sport(key = "mhockey", label = "Men's hockey"),
    Sport(key = "whockey", label = "Women's hockey"),
    Sport(key = "wvball", label = "Women's volleyball"),
    Sport(key = "mvball", label = "Men's volleyball"),
    Sport(key = "baseball", label = "Baseball"),
    Sport(key = "softball", label = "Softball"),
    Sport(key = "msoc", label = "Men's soccer"),
    Sport(key = "wsoc", label = "Women's soccer"),
    Sport(key = "mlax", label = "Men's lacrosse"),
    Sport(key = "wlax", label = "Women's lacrosse"),
    Sport(key = "fhockey", label = "Field hockey"),
    Sport(key = "wrestling", label = "Wrestling"),
    Sport(key = "track", label = "Track and field"),
    Sport(key = "mtrack", label = "Men's track and field"),
    Sport(key = "wtrack", label = "Women's track and field"),
    Sport(key = "cross", label = "Cross country"),
    Sport(key = "mcross", label = "Men's cross country"),
    Sport(key = "wcross", label = "Women's cross country"),
    Sport(key = "mgolf", label = "Men's golf"),
    Sport(key = "wgolf", label = "Women's golf"),
    Sport(key = "mten", label = "Men's tennis"),
    Sport(key = "wten", label = "Women's tennis"),
    Sport(key = "mswim", label = "Men's swimming and diving"),
    Sport(key = "wswim", label = "Women's swimming and diving"),
    Sport(key = "wbowl", label = "Women's bowling"),
    Sport(key = "equest", label = "Equestrian"),
    Sport(key = "row", label = "Rowing"),
    Sport(key = "wfence", label = "Women's fencing"),
)

/** The chip order. */
internal val SPORT_ORDER: Comparator<Sport> = compareBy { SPORTS.indexOf(it) }

/** The chip order: by name. */
internal val CONFERENCE_ORDER: Comparator<Conference> = compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }

private val SPORT_BY_KEY = SPORTS.associateBy { it.key }

/**
 * The API's own conference list (/content/conferences, 51 on 2026-12-05), with the keys broadcasts
 * are filed under (30 of them in the saved responses), cut to ten characters as the API cuts them.
 * The API's conference= filter matches these keys (measured 2026-12-05). One not listed here has no
 * name to show, so it is no conference to filter by.
 */
private val CONFERENCES = listOf(
    Conference(key = "acc", name = "ACC"),
    Conference(key = "aha", name = "AHA"),
    Conference(key = "america_ea", name = "America East"),
    Conference(key = "american_a", name = "American Athletic Conference"),
    Conference(key = "atlantic_1", name = "Atlantic 10"),
    Conference(key = "atlantic_h", name = "Atlantic Hockey America"),
    Conference(key = "atlantic_s", name = "Atlantic Sun"),
    Conference(key = "big_12", name = "Big 12"),
    Conference(key = "big_east", name = "Big East"),
    Conference(key = "big_sky", name = "Big Sky"),
    Conference(key = "big_south", name = "Big South"),
    Conference(key = "big_ten", name = "Big Ten"),
    Conference(key = "big_west", name = "Big West"),
    Conference(key = "chicagolan", name = "Chicagoland Collegiate Athletic Conference"),
    Conference(key = "coastal_at", name = "Coastal Athletic Association"),
    Conference(key = "colonial_a", name = "Colonial Athletic"),
    Conference(key = "conference", name = "Conference USA"),
    Conference(key = "cusa", name = "CUSA"),
    Conference(key = "ecac_hocke", name = "ECAC Hockey"),
    Conference(key = "gliac", name = "GLIAC"),
    Conference(key = "glvc", name = "GLVC"),
    Conference(key = "gulf_south", name = "Gulf South Conference"),
    Conference(key = "horizon_le", name = "Horizon League"),
    Conference(key = "ivy_league", name = "Ivy League"),
    Conference(key = "meac", name = "MEAC"),
    Conference(key = "metro_atla", name = "Metro Atlantic Athletic"),
    Conference(key = "miaa", name = "MIAA"),
    Conference(key = "mid-americ", name = "Mid-American"),
    Conference(key = "missouri_v", name = "Missouri Valley"),
    Conference(key = "missouri_vfc", name = "Missouri Valley Football Conference"),
    Conference(key = "mountain_w", name = "Mountain West"),
    Conference(key = "national_c", name = "National Collegiate Hockey Conference"),
    Conference(key = "northeast", name = "Northeast"),
    Conference(key = "northern_s", name = "Northern Sun"),
    Conference(key = "northwest_", name = "Northwest (NWC)"),
    Conference(key = "ohio_valle", name = "Ohio Valley"),
    Conference(key = "other", name = "Other"),
    Conference(key = "pac-12", name = "Pac-12"),
    Conference(key = "patriot_le", name = "Patriot League"),
    Conference(key = "pioneer_fo", name = "Pioneer Football League"),
    Conference(key = "sec", name = "SEC"),
    Conference(key = "southern_c", name = "Southern Conference"),
    Conference(key = "southland", name = "Southland"),
    Conference(key = "sun_belt", name = "Sun Belt"),
    Conference(key = "swac", name = "SWAC"),
    Conference(key = "the_summit", name = "The Summit League"),
    Conference(key = "united_ath", name = "United Athletic Conference"),
    Conference(key = "varsity_ne", name = "Varsity Network National Programming"),
    Conference(key = "west_coast", name = "West Coast"),
    Conference(key = "western_at", name = "Western Athletic Conference"),
    Conference(key = "western_co", name = "Western Collegiate Hockey Association"),
)

private val CONFERENCE_BY_KEY = CONFERENCES.associateBy { it.key }

/** Far more characters than a school's name has. Nothing else limits what the API sends, and the screens lay a name out whole on the main thread. */
private const val LONGEST_TEAM_NAME = 80

/**
 * "University of Iowa" and "Liberty University" both lose the word that every school shares, and "University Of Missouri
 * Streaming" and "Purdue University Streaming" (2026-12-24) also what their source is. What is left is cut to
 * [LONGEST_TEAM_NAME] characters.
 */
internal fun shortTeamName(name: String): String = // Some API names end in a space, which would keep " University" from matching.
    name.trim().removeSuffix(" Streaming").removePrefix("The ").removePrefix("University of ").removePrefix("University Of ").removeSuffix(" University").trim().take(LONGEST_TEAM_NAME)

/** Null for a key the API's sports list does not name, such as "general". */
fun sportOf(key: String): Sport? = SPORT_BY_KEY[key]

fun conferenceOf(key: String): Conference? = CONFERENCE_BY_KEY[key]
