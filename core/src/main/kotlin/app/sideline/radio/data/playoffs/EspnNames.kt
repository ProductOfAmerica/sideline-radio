package app.sideline.radio.data.playoffs

/**
 * Varsity Network's Division I schools that ESPN names as [app.sideline.radio.data.shortTeamName] does, a line breaking
 * between names only: each was on ESPN's basketball schedule of 2026 by this name (read 2026-12-31). A school in neither
 * list, one that joins later or of another division, is not looked up, as ESPN not naming it would look the same as it
 * not playing.
 */
private val NAMED_ALIKE: Set<String> = """
    Abilene Christian, Air Force, Akron, Alabama, Arkansas, Arkansas State, Army, Ball State, Boise State, Bowling Green,
    Bradley, Brown, Bucknell, California, Campbell, Charlotte, Colorado, Colorado State, Drake, Drexel, Duke,
    Eastern Michigan, Eastern Washington, Elon, Evansville, Florida, Fresno State, Furman, Georgia, Georgia Southern,
    Gonzaga, Grand Canyon, High Point, Houston, Idaho, Illinois, Illinois State, Indiana, Iowa, Iowa State, James Madison,
    Kansas, Kansas State, Kennesaw State, Lehigh, Liberty, Louisiana, Louisiana Tech, Louisville, Marist, Marquette,
    Marshall, Massachusetts, Memphis, Michigan, Milwaukee, Minnesota, Mississippi State, Missouri, Missouri State,
    Monmouth, Montana, Montana State, Murray State, NC State, Nevada, New Hampshire, North Alabama, North Carolina,
    North Dakota State, North Texas, Northern Arizona, Northern Iowa, Northwestern, Ohio, Ohio State, Oklahoma,
    Oklahoma State, Omaha, Oregon, Oregon State, Princeton, Purdue, Rhode Island, Rice, Rutgers, SMU, Saint Louis,
    Santa Clara, Seton Hall, South Alabama, South Carolina, South Dakota, South Dakota State, South Florida,
    Southern Illinois, St. John's, St. Thomas, Stanford, Stephen F. Austin, Syracuse, Tennessee, Texas, Texas A&M,
    Texas State, Texas Tech, Toledo, Troy, Tulane, Tulsa, UAB, UC Davis, UCLA, UNLV, UT Arlington, Utah State, Vanderbilt,
    Vermont, Villanova, Wake Forest, Washington, West Virginia, Western Kentucky, Wisconsin, Wyoming, Xavier
""".split(',').mapTo(HashSet()) { name -> name.trim() }

/** As [NAMED_ALIKE], the schools ESPN names otherwise. */
private val NAMED_OTHERWISE: Map<String, String> = mapOf(
    "CSUN" to "Cal State Northridge",
    "College of Charleston" to "Charleston",
    "Connecticut" to "UConn",
    "Dartmouth College" to "Dartmouth",
    "Davidson College" to "Davidson",
    "LIU" to "Long Island University",
    "Loyola University Chicago" to "Loyola Chicago",
    "Miami University (OH)" to "Miami (OH)",
    "Mississippi" to "Ole Miss",
    "Providence College" to "Providence",
    "Southern California" to "USC",
    "Southern Mississippi" to "Southern Miss",
    "Tennessee at Chattanooga" to "Chattanooga",
    "Texas Christian" to "TCU",
    "University at Buffalo" to "Buffalo",
    "Virginia Commonwealth" to "VCU",
)

/** What ESPN calls the school that Varsity Network's rows name [school], or null for one not known to be on its schedule. */
internal fun espnName(school: String): String? = NAMED_OTHERWISE[school] ?: school.takeIf { name -> name in NAMED_ALIKE }
