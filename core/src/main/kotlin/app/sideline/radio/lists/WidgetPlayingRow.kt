package app.sideline.radio.lists

import app.sideline.radio.data.Matchup

/**
 * Whether this is the row of the broadcast [broadcastId]: its own, or one of its linked crews ([Matchup.crews]). With
 * what plays as the pause controls read it (NowPlaying.pausableId), the row the widget marks as playing. False for null.
 */
fun Matchup.isRowOf(broadcastId: String?): Boolean = broadcastId != null && (broadcastId == id || crews.any { crew -> crew.id == broadcastId })

/**
 * The places, among the first [rowCount] rows of [content], of the row of [playing] ([isRowOf]): the one the widget marks
 * as playing. Empty when what plays is in none of them, or nothing plays.
 */
fun playingRows(content: WidgetContent, playing: String?, rowCount: Int): List<Int> = when (content) {
    WidgetContent.NothingSaved, WidgetContent.OutOfDate, WidgetContent.NothingOn -> emptyList()
    is WidgetContent.Rows -> content.rows.take(rowCount).mapIndexedNotNull { index, row -> index.takeIf { row.isRowOf(playing) } }
}
