package app.sideline.radio.ui.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private const val STAR = "M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1.1 5.9L12 16.9l-5.3 2.8 1.1-5.9L3.5 9.7l5.9-.8z"
private const val SEEK_ARC = "M12 5.2V2.6L8.6 5.4 12 8.2V5.2a7 7 0 1 1-6.6 4.7"

/** The app's own icons: a 24 unit grid, 1.9 stroke, round caps. Drawn for the approved mockup. */
object Icons {
    val Radio = line(
        name = "Radio",
        path = "M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0M8 16a5.7 5.7 0 0 1 0-8M16 8a5.7 5.7 0 0 1 0 8" +
            "M5.2 18.8a9.6 9.6 0 0 1 0-13.6M18.8 5.2a9.6 9.6 0 0 1 0 13.6",
    )
    val Search = line(name = "Search", path = "M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0-13 0M20 20l-4.3-4.3")
    val ChevronDown = line(name = "ChevronDown", path = "M6 9.5l6 6 6-6")
    val ChevronLeft = line(name = "ChevronLeft", path = "M14.5 6l-6 6 6 6")
    val StarOutline = line(name = "StarOutline", path = STAR)
    val Star = solid(name = "Star", path = STAR)
    val Play = solid(name = "Play", path = "M8 5.5v13a.8.8 0 0 0 1.2.7l10.3-6.5a.8.8 0 0 0 0-1.4L9.2 4.8A.8.8 0 0 0 8 5.5z")
    val Pause = solid(
        name = "Pause",
        path = "M7.7 5h1.6a1.2 1.2 0 0 1 1.2 1.2v11.6a1.2 1.2 0 0 1-1.2 1.2H7.7a1.2 1.2 0 0 1-1.2-1.2V6.2A1.2 1.2 0 0 1 7.7 5z" +
            "M14.7 5h1.6a1.2 1.2 0 0 1 1.2 1.2v11.6a1.2 1.2 0 0 1-1.2 1.2h-1.6a1.2 1.2 0 0 1-1.2-1.2V6.2a1.2 1.2 0 0 1 1.2-1.2z",
    )

    /** The arrow only. The mockup sets the number of seconds inside it as text. */
    val SeekBack = line(name = "SeekBack", path = SEEK_ARC)
    val SeekForward = line(name = "SeekForward", path = SEEK_ARC, mirrored = true)
    val Retry = line(name = "Retry", path = SEEK_ARC)

    // The redesign's spec (its ICONS), moved from its 16 and 20 unit grids onto this one.

    /** Settings, as the spec draws it: two sliders. */
    val Sliders = line(
        name = "Sliders",
        path = "M3.6 7.2H6M10.8 7.2h9.6M3.6 16.8h9.6M18 16.8h2.4" +
            "M6 7.2a2.4 2.4 0 1 0 4.8 0a2.4 2.4 0 1 0-4.8 0M13.2 16.8a2.4 2.4 0 1 0 4.8 0a2.4 2.4 0 1 0-4.8 0",
    )
    val Headphones = line(
        name = "Headphones",
        path = "M4.8 13.8V12a7.2 7.2 0 0 1 14.4 0v1.8" +
            "M5.04 13.2h0.72a1.44 1.44 0 0 1 1.44 1.44v3.12a1.44 1.44 0 0 1-1.44 1.44h-0.72a1.44 1.44 0 0 1-1.44-1.44v-3.12a1.44 1.44 0 0 1 1.44-1.44z" +
            "M18.24 13.2h0.72a1.44 1.44 0 0 1 1.44 1.44v3.12a1.44 1.44 0 0 1-1.44 1.44h-0.72a1.44 1.44 0 0 1-1.44-1.44v-3.12a1.44 1.44 0 0 1 1.44-1.44z",
    )
    val Info = line(
        name = "Info",
        path = "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0M12 10.8v5.4",
        dots = "M10.95 7.35a1.05 1.05 0 1 0 2.1 0a1.05 1.05 0 1 0-2.1 0",
    )

    /** Drive mode. Moved up a unit from the spec's drawing, which sits low in its box. */
    val Car = line(
        name = "Car",
        path = "M4.8 12l1.8-4.8h10.8l1.8 4.8M4.2 12h15.6v4.8H4.2z",
        dots = "M6.84 14.4a0.96 0.96 0 1 0 1.92 0a0.96 0.96 0 1 0-1.92 0M15.24 14.4a0.96 0.96 0 1 0 1.92 0a0.96 0.96 0 1 0-1.92 0",
    )
    val Stop = solid(name = "Stop", path = "M7.5 4.5h9a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3h-9a3 3 0 0 1-3-3v-9a3 3 0 0 1 3-3z")
    val Close = line(name = "Close", path = "M6 6l12 12M18 6L6 18")

    /** The sleep timer. The mockup has none: drawn as the app's other line icons. */
    val Moon = line(name = "Moon", path = "M20.2 14.6a8.4 8.4 0 0 1-10.8-10.8a8.4 8.4 0 1 0 10.8 10.8z")

    /** [ChevronLeft] turned around. */
    val ChevronRight = line(name = "ChevronRight", path = "M9.5 6l6 6-6 6")
    val ExternalLink = line(name = "ExternalLink", path = "M9.75 5.25H5.25v13.5h13.5v-4.5M13.5 5.25h5.25v5.25M10.5 13.5l8.25-8.25")
}

@Composable
fun Icon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val filter = remember(tint) { ColorFilter.tint(tint) }
    Image(icon, contentDescription, modifier, colorFilter = filter)
}

/** [dots] are filled, for the small round parts a line would draw too thin. */
private fun line(name: String, path: String, mirrored: Boolean = false, dots: String? = null) = icon(name, stroked = path, filled = dots, mirrored)

private fun solid(name: String, path: String) = icon(name, stroked = null, filled = path, mirrored = false)

private fun icon(name: String, stroked: String?, filled: String?, mirrored: Boolean): ImageVector {
    val builder = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    builder.addGroup(scaleX = if (mirrored) -1f else 1f, pivotX = 12f)
    if (stroked != null) {
        builder.addPath(
            pathData = addPathNodes(stroked),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    if (filled != null) builder.addPath(pathData = addPathNodes(filled), fill = SolidColor(Color.Black))
    builder.clearGroup()
    return builder.build()
}
