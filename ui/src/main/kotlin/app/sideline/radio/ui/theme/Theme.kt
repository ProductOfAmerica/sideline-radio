package app.sideline.radio.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.sideline.radio.ui.R

private val Colors = SidelineColors(
    // As res/values/colors.xml's field, the launch screen's.
    field = Color(0xFF161616),
    sheet = Color(0xFF1C1C1C),
    panel = Color(0xFF222222),
    inner = Color(0xFF2C2C2C),
    ink = Color.White,
    secondary = Color(0xFF9A9A9A),
    mutedOnWash = Color(0xFFB3B3B3),
    hairline = Color(0x12FFFFFF),
    ring = Color(0x2EFFFFFF),
    onAir = Color(0xFF3CCF73),
    button = Color.White,
    onButton = Color(0xFF111111),
    track = Color(0xFF3A3A3A),
    listened = Color(0xFFBDBDBD),
    segment = Color(0x12FFFFFF),
    segmentChosen = Color(0x21FFFFFF),
    segmentOn = Color.White,
    onSegmentOn = Color(0xFF111111),
    placeholder = Color(0xFF2C2C2C),
    separator = Color(0xD1121212),
    scrim = Color(0xC7080808),
    switchOn = Color(0xFF5E5E5E),
)

// DM Sans, under the SIL Open Font License (docs/licenses/DMSans-OFL.txt): the static instances at
// https://github.com/googlefonts/dm-fonts/tree/4412393b7d2de9fe7a92064c2dce9b5af5d7fd26/Sans/fonts/ttf.
private val DmSans = FontFamily(
    Font(R.font.dm_sans_regular, FontWeight.Normal),
    Font(R.font.dm_sans_medium, FontWeight.Medium),
    Font(R.font.dm_sans_bold, FontWeight.Bold),
)

/**
 * A line box as CSS draws one: the line height's extra space split evenly above and below the text. Compose's default
 * (Trim.Both) drops that space above a first line and below a last one, so a single line is only its font's own height.
 */
private val LINE_BOX = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private fun dmSans(weight: FontWeight, size: Float): TextStyle = TextStyle(fontFamily = DmSans, fontWeight = weight, fontSize = size.sp)

// The approved "Matchday" look, in its dark form only: design/mockups/app/kit.css holds every metric, one CSS px a dp.

@Immutable
data class SidelineColors(
    /**
     * Behind every screen, the status bar and a full-height sheet (the player). A screen with a subject washes its top
     * in the subject's colors (ui/components/Wash.kt); a screen with none draws none. A screen that draws one also puts
     * its top behind the status bar (PublishStatusStrip).
     */
    val field: Color,
    /** A sheet as tall as its content, the game sheet. */
    val sheet: Color,
    val panel: Color,
    /** A card set inside a panel or sheet. */
    val inner: Color,
    val ink: Color,
    val secondary: Color,
    /** Quiet text on a wash, where [secondary] is too dark on the lightest: see LocalMutedInk. Also the hero's quiet lines. */
    val mutedOnWash: Color,
    val hairline: Color,
    /** An outline: a button that is not the primary action, a chip not chosen, a ring play button. */
    val ring: Color,
    val onAir: Color,
    /** A screen's primary action, the white disc or pill, and the chosen state: a chip, a switch that is on. */
    val button: Color,
    val onButton: Color,
    /** The unplayed part of a progress bar, the sheet's handle and an off switch's track. */
    val track: Color,
    /** The played part of a progress bar, on [track]. Also the player's seek line while on air. */
    val listened: Color,
    /** The track of a segmented control, such as Live's Today and Upcoming. Its chosen segment is [segmentChosen]. */
    val segment: Color,
    val segmentChosen: Color,
    /** The chosen crew and its label: white with near-black. */
    val segmentOn: Color,
    val onSegmentOn: Color,
    /** What stands where an image is not drawn: a logo's disc and artwork's square until it loads, or for good with none. */
    val placeholder: Color,
    /** Around the second of two overlapping logo discs, so its edge shows on the first. */
    val separator: Color,
    /** Over the screen under a sheet. */
    val scrim: Color,
    /** The track of a switch that is on. */
    val switchOn: Color,
)

@Immutable
data class SidelineType(
    /** A tab's title: Live, Search, Listen. */
    val title: TextStyle = dmSans(FontWeight.Bold, 27f).copy(letterSpacing = (-0.3).sp),
    val score: TextStyle = dmSans(FontWeight.Bold, 24f).copy(letterSpacing = (-0.2).sp),
    val status: TextStyle = dmSans(FontWeight.Bold, 12.5f),
    val label: TextStyle = dmSans(FontWeight.Medium, 12.5f),
    val caption: TextStyle = dmSans(FontWeight.Normal, 10.5f),
    /** Text with no other style: a message where a list would be, a primary pill's label. */
    val body: TextStyle = dmSans(FontWeight.Medium, 14.5f),
    /** A title: of a screen, a card, a show or an episode. */
    val heading: TextStyle = dmSans(FontWeight.Bold, 19f),
    /** A line under a title, such as a row's second line. */
    val small: TextStyle = dmSans(FontWeight.Normal, 12f),
    /** A list row's title, up to two lines. */
    val rowTitle: TextStyle = dmSans(FontWeight.Bold, 14.5f).copy(lineHeight = 18.125.sp, lineHeightStyle = LINE_BOX),
    /** A list row's second line. */
    val rowLine: TextStyle = dmSans(FontWeight.Normal, 12f).copy(lineHeight = 15.6.sp, lineHeightStyle = LINE_BOX),
    /** A section's label, written in capitals: "MY TEAMS". */
    val section: TextStyle = dmSans(FontWeight.Bold, 12f).copy(letterSpacing = 0.09.em),
    /** A start time at a row's end: "9:00". */
    val time: TextStyle = dmSans(FontWeight.Bold, 15f).copy(lineHeight = 17.25.sp, lineHeightStyle = LINE_BOX),
    /** "pm" after a start time. */
    val timeMarker: TextStyle = dmSans(FontWeight.Medium, 11f),
    /** A small capital word over or under a row's time: the weekday, the game clock, PREGAME. */
    val tag: TextStyle = dmSans(FontWeight.Bold, 10.5f).copy(letterSpacing = 0.08.em, lineHeight = 12.075.sp, lineHeightStyle = LINE_BOX),
    /** A row's state in capitals: ON AIR, LISTENING, FINAL. */
    val state: TextStyle = dmSans(FontWeight.Bold, 11f).copy(letterSpacing = 0.1.em, lineHeight = 12.65.sp, lineHeightStyle = LINE_BOX),
    /** An outline button's label. */
    val button: TextStyle = dmSans(FontWeight.Medium, 13.5f),
    /** A small outline button's label. */
    val smallButton: TextStyle = dmSans(FontWeight.Bold, 12.5f),
    /** A primary pill's label. */
    val pill: TextStyle = dmSans(FontWeight.Bold, 14.5f),
    /** A filter chip's or a segment's label; the chosen one is bold. */
    val choice: TextStyle = dmSans(FontWeight.Medium, 13.5f),
    /** A notice line, and the line saying what a chip keeps. */
    val notice: TextStyle = dmSans(FontWeight.Normal, 13f).copy(lineHeight = 18.2.sp),
    /** A message where a list would be. */
    val message: TextStyle = dmSans(FontWeight.Medium, 14.5f).copy(lineHeight = 21.sp),
    /** A team's name under its logo in a matchup. */
    val team: TextStyle = dmSans(FontWeight.Bold, 15f).copy(lineHeight = 18.sp, lineHeightStyle = LINE_BOX),
    /** The small capital line over a matchup's score or time: ON AIR, TODAY, FINAL. */
    val over: TextStyle = dmSans(FontWeight.Bold, 10.5f).copy(letterSpacing = 0.16.em),
    /** A matchup's score. */
    val bigScore: TextStyle = dmSans(FontWeight.Bold, 38f).copy(letterSpacing = (-1.2).sp, lineHeight = 38.sp, lineHeightStyle = LINE_BOX),
    /** A matchup's start time, in place of its score. */
    val clock: TextStyle = dmSans(FontWeight.Bold, 34f).copy(letterSpacing = (-1).sp, lineHeight = 34.sp, lineHeightStyle = LINE_BOX),
    /** "pm" after a matchup's start time. */
    val clockMarker: TextStyle = dmSans(FontWeight.Medium, 14f),
    /** The line under a matchup's score: the game clock. */
    val under: TextStyle = dmSans(FontWeight.Medium, 12f),
    /** The line under a matchup: its sport and whose call it is. */
    val context: TextStyle = dmSans(FontWeight.Normal, 12.5f),
    /** A bottom bar tab's label. */
    val tab: TextStyle = dmSans(FontWeight.Bold, 11f),
)

object Sideline {
    val colors: SidelineColors = Colors
    val type: SidelineType = SidelineType()
}
