package app.sideline.radio.data

import app.sideline.radio.data.api.Source

/** Words that initials leave out: "University of Texas at El Paso" is UTEP. */
private val NOT_IN_INITIALS = setOf("of", "at", "the", "and")

/** What many schools' websites add to their name, as olemisssports.com does. */
private val WEBSITE_ENDINGS = listOf("sports", "athletics")

/** From how many letters on a website's name and [ALSO_CALLED] are searched: "go" begins forty of those websites. */
private const val MIN_LETTERS = 3

/**
 * What fans call a school that its name, its initials and its website's name all miss, by the name shown: mostly its
 * teams' nickname, as ESPN's team lists have it (2026-12-24). A school not here is found by those three.
 */
// Schools share nicknames: Kansas State and Kentucky are both Wildcats.
@Suppress("StringLiteralDuplication")
private val ALSO_CALLED: Map<String, List<String>> = mapOf(
    "Abilene Christian" to listOf("Wildcats"),
    "Alabama" to listOf("Crimson Tide"),
    "Arkansas" to listOf("Razorbacks", "Hogs"),
    "Army" to listOf("Black Knights"),
    "Ball State" to listOf("Cardinals"),
    "Boise State" to listOf("Broncos"),
    "Cal Poly" to listOf("Mustangs"),
    "California" to listOf("Golden Bears"),
    "Campbell" to listOf("Fighting Camels"),
    "Canisius" to listOf("Golden Griffins"),
    "Coastal Carolina" to listOf("Chanticleers"),
    "College of Charleston" to listOf("Cougars"),
    "Colorado" to listOf("Buffaloes"),
    "CSU Bakersfield" to listOf("Roadrunners", "Cal State Bakersfield"),
    "CSUN" to listOf("Cal State Northridge"),
    "Dartmouth College" to listOf("Big Green"),
    "Duke" to listOf("Blue Devils"),
    "Duquesne" to listOf("Dukes"),
    "Eastern Washington" to listOf("Eagles"),
    "Florida Atlantic" to listOf("Owls"),
    "Gardner-Webb" to listOf("Runnin' Bulldogs"),
    "George Washington" to listOf("Revolutionaries"),
    "Georgia" to listOf("Bulldogs", "UGA", "Dawgs"),
    "Gonzaga" to listOf("Bulldogs"),
    "Iowa" to listOf("Hawkeyes"),
    "Iowa State" to listOf("ISU"),
    "James Madison" to listOf("Dukes"),
    "Kansas" to listOf("Jayhawks"),
    "Kansas State" to listOf("Wildcats"),
    "Kent State" to listOf("Golden Flashes"),
    "Kentucky" to listOf("Wildcats"),
    "Lehigh" to listOf("Mountain Hawks"),
    "LIU" to listOf("Sharks", "Long Island"),
    "Louisiana Tech" to listOf("Bulldogs"),
    "Louisville" to listOf("Cardinals"),
    "Loyola University Chicago" to listOf("Loyola Chicago"),
    "Marquette" to listOf("Golden Eagles"),
    "Marshall" to listOf("Thundering Herd"),
    "Maryland" to listOf("Terrapins"),
    "Massachusetts" to listOf("Minutemen"),
    "Miami University (OH)" to listOf("Miami Ohio", "Miami of Ohio"),
    "Michigan" to listOf("Wolverines"),
    "Minnesota" to listOf("Golden Gophers"),
    "Mississippi" to listOf("Rebels"),
    "Mississippi State" to listOf("Bulldogs", "Miss State"),
    "Missouri" to listOf("Tigers"),
    "Montana" to listOf("Grizzlies"),
    "Mount St. Mary's (Md.)" to listOf("Mountaineers"),
    "NC State" to listOf("Wolfpack", "NCSU"),
    "North Carolina" to listOf("Tar Heels"),
    "North Carolina Wilmington" to listOf("Seahawks", "UNC Wilmington"),
    "Northern Arizona" to listOf("Lumberjacks"),
    "Northwestern" to listOf("Wildcats"),
    "Oklahoma" to listOf("Sooners"),
    "Oklahoma State" to listOf("Cowboys", "OSU"),
    "Omaha" to listOf("Mavericks"),
    "Purdue" to listOf("Boilermakers"),
    "Rhode Island" to listOf("Rams"),
    "Roosevelt" to listOf("Lakers"),
    "Samford" to listOf("Bulldogs"),
    "SIUE" to listOf("SIU Edwardsville"),
    "South Carolina" to listOf("Gamecocks"),
    "South Dakota" to listOf("Coyotes"),
    "South Dakota State" to listOf("Jackrabbits"),
    "Southern Mississippi" to listOf("Golden Eagles"),
    "St. Thomas" to listOf("Tommies"),
    "Stanford" to listOf("Cardinal"),
    "Stephen F. Austin" to listOf("Lumberjacks"),
    "Syracuse" to listOf("Orange"),
    "Temple" to listOf("Owls"),
    "Tennessee" to listOf("Volunteers", "Vols"),
    "Texas A&M" to listOf("Aggies", "TAMU", "Texas A and M"),
    "Texas Christian" to listOf("Horned Frogs"),
    "Texas State" to listOf("Bobcats"),
    "Texas Tech" to listOf("Red Raiders"),
    "Tulsa" to listOf("Golden Hurricane"),
    "UAB" to listOf("Blazers"),
    "UC Irvine" to listOf("Anteaters"),
    "Union University (Tenn.)" to listOf("Bulldogs"),
    "UT Arlington" to listOf("Mavericks"),
    "Vanderbilt" to listOf("Commodores"),
    "Vermont" to listOf("Catamounts"),
    "Villanova" to listOf("Wildcats"),
    "Virginia Commonwealth" to listOf("Rams"),
    "Virginia Tech" to listOf("Hokies", "Va Tech"),
    "Wake Forest" to listOf("Demon Deacons"),
    "Washburn" to listOf("Ichabods"),
    "Weber State" to listOf("Wildcats"),
    "West Virginia" to listOf("Mountaineers"),
    "Western Kentucky" to listOf("Hilltoppers"),
    "Wyoming" to listOf("Cowboys"),
    "Xavier" to listOf("Musketeers"),
)

/**
 * Whether [query] is what a fan would type for this school: part of its name, its initials, or part of its website's name
 * or of a name in [ALSO_CALLED]. Only letters and digits count, so "St Johns" finds "St. John's University". For a request
 * that must name one school, use [matches].
 */
fun Source.goesBy(query: String): Boolean {
    val asked = query.lettersAndDigits()
    return when {
        asked.isEmpty() -> false
        asked in name.lettersAndDigits() || asked == initials(name) -> true
        asked.length < MIN_LETTERS -> false
        else -> asked in websiteName(homePage) || ALSO_CALLED[shortTeamName(name)].orEmpty().any { asked in it.lettersAndDigits() }
    }
}

/** This without spaces, punctuation and case. */
internal fun String.lettersAndDigits(): String = filter(Char::isLetterOrDigit).lowercase()

/** "Texas Christian University" is "tcu". */
private fun initials(name: String): String = name.split(' ', '-').filter { word -> word.firstOrNull()?.isLetter() == true && word.lowercase() !in NOT_IN_INITIALS }.joinToString("") { it.take(1) }.lowercase()

/** "https://olemisssports.com" is "olemiss", and "https://mizzou.sidearmstreaming.com" is "mizzou". Empty for a school with none. */
private fun websiteName(homePage: String?): String = WEBSITE_ENDINGS.fold(homePage.orEmpty().substringAfter("://").removePrefix("www.").substringBefore('.')) { name, ending -> name.removeSuffix(ending) }
