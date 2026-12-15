package app.sideline.radio.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    onAir = Color(0xFF3CCF73),
    button = Color.White,
    onButton = Color(0xFF111111),
    track = Color(0xFF3A3A3A),
    listened = Color(0xFFBDBDBD),
    segment = Color(0xFF222222),
    segmentOn = Color.White,
    onSegmentOn = Color(0xFF111111),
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

// The approved "Soft with the Apple Sports scoreboard" look, in its dark form only.

@Immutable
data class SidelineColors(
    /**
     * Behind every screen, the status bar and a full-height sheet (the player): the lean spec's flat --phone-bg. A screen
     * with a hero subject draws one wash from that subject's color, faded into the field, and a screen with no subject
     * draws none (ui/components/Wash.kt). A screen that draws one also puts its top color behind the status bar
     * (PublishStatusStrip). The owner decided on no wash on 2026-12-06 and reversed that on 2026-12-12.
     */
    val field: Color,
    /** A sheet as tall as its content, the game sheet: the spec's .phone-sheet (frames 12 and 13). */
    val sheet: Color,
    val panel: Color,
    /** A card set inside a panel or sheet. */
    val inner: Color,
    val ink: Color,
    val secondary: Color,
    /** Quiet text on a wash, where [secondary] is too dark on the lightest: see LocalMutedInk. */
    val mutedOnWash: Color,
    val hairline: Color,
    val onAir: Color,
    /** A screen's primary action: the white disc (PrimaryDisc) on the player, Team, Live, Listen and a podcast show, Drive's large disc, and the game sheet's Listen button. */
    val button: Color,
    val onButton: Color,
    /** The unplayed part of a progress bar (the player's and Continue listening's), the sheet's handle and an off switch's track. */
    val track: Color,
    /** The played part of Continue listening's progress bar, on [track]: the spec's #BDBDBD. Also the player's seek line while on air. */
    val listened: Color,
    /** The track of a segmented control, such as Live's Today and Upcoming. Its chosen segment is [inner]. */
    val segment: Color,
    /** The chosen filter chip or crew and its label: white with near-black, as the spec's .p-chip.active and .crew-option.active. */
    val segmentOn: Color,
    val onSegmentOn: Color,
    /** Over the screen under a sheet: the spec's backdrop, rgba(8, 8, 8, 0.78). */
    val scrim: Color,
    /** The track of a switch that is on: the spec's .p-switch.on, grey, as green is for live things only. */
    val switchOn: Color,
)

@Immutable
data class SidelineType(
    val title: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold, fontSize = 27.sp, letterSpacing = (-0.3).sp),
    val score: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.2).sp),
    val status: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold, fontSize = 12.5.sp),
    val label: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 12.5.sp),
    val caption: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Normal, fontSize = 10.5.sp),
    val body: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Medium, fontSize = 14.5.sp),
    /** A title: a header's, a hero card's, a show's or an episode's, and Drive's tiles. */
    val heading: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold, fontSize = 19.sp),
    /** A line under a title, and notices: the player's team names, sport and times, a card's context line, the game sheet and Settings. */
    val small: TextStyle = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Normal, fontSize = 12.sp),
)

object Sideline {
    val colors: SidelineColors = Colors
    val type: SidelineType = SidelineType()
}
