package app.sideline.radio.data.scores

/**
 * ESPN's team id for a team Varsity Network names otherwise than ESPN's location (or, in a sport [matchIn] reads them
 * in, its short name or abbreviation), by sport key and the name as [matchIn] compares it. Each row's name left a
 * broadcast of 2026-12-03 to 12 unmatched, and each row gives the games ESPN's board held for its broadcasts
 * (research/slice-checks/scores4/scripts/alias_check.py, 2026-12-13).
 *
 * A row names the team's id, not its location text: one team's text differs by sport (id 2900 is "St. Thomas"
 * in basketball and men's hockey and "St. Thomas-Minnesota" in women's hockey; 2349 is "UMass Lowell " with a
 * trailing space in men's hockey), and an id stays the team whatever ESPN writes. Some schools' ids differ by
 * sport (Long Island University: 112358 in basketball, 110133 in men's hockey, 2341 in women's), so a row
 * holds for its sport only.
 */
internal val ALIASES: Map<Pair<String, String>, String> = mapOf(
    // 2026-12-06 v College of Charleston (davidson:allaccess-Archive-2460, s:40~l:41~e:401925776), 2026-12-12 v
    // USC Upstate (davidson:allaccess-Live-1554, s:40~l:41~e:401922287): "Davidson".
    ("mbball" to "Davidson College") to "2166",
    // 2026-12-12 at Davidson, as above: "South Carolina Upstate".
    ("mbball" to "USC Upstate") to "2908",
    // 2026-12-06 at Davidson, as above: "Charleston".
    ("mbball" to "College of Charleston") to "232",
    // 2026-12-08 v William & Mary (olemiss:allaccess-Archive-7633, s:40~l:41~e:401918458), 2026-12-12 v ULM
    // (olemiss:allaccess-Live-1394, s:40~l:41~e:401917986): "Ole Miss".
    ("mbball" to "Mississippi") to "145",
    // 2026-12-11 v Howard (luc:allaccess-Archive-1518, s:40~l:41~e:401927394), 2026-12-13 01:00Z v IU Indy
    // (luc:allaccess-Live-279, s:40~l:41~e:401921178): "Loyola Chicago".
    ("mbball" to "Loyola University Chicago") to "2350",
    // 2026-12-12 at Texas (utexas:allaccess-Live-935, 22:30Z; s:40~l:41~e:401906872, 22:50Z): "Miami".
    ("mbball" to "Miami (Fla.)") to "2390",
    // 2026-12-06 v Maine Maritime Academy (dartmouth:allaccess-Archive-8396, s:40~l:41~e:401920240): "Dartmouth".
    ("mbball" to "Dartmouth College") to "159",
    // 2026-12-06 v ULM (olemiss:allaccess-Archive-7629, s:40~l:54~e:401918651), 2026-12-12 v SC State
    // (olemiss:allaccess-Live-1426, s:40~l:54~e:401924636): "Ole Miss".
    ("wbball" to "Mississippi") to "145",
    // 2026-12-05 at Washington (usc:allaccess-Archive-9828, s:40~l:54~e:401921850), 2026-12-09 03:00Z v Grambling
    // State (usc:allaccess-Archive-9864, s:40~l:54~e:401927109): "USC".
    ("wbball" to "Southern California") to "30",
    // 2026-12-09 at USC, as above: "Grambling".
    ("wbball" to "Grambling State") to "2755",
)
