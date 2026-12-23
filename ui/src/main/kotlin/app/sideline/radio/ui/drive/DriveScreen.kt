package app.sideline.radio.ui.drive

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.untimedLabel
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.OutlineSize
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.REFRESH_FAILED
import app.sideline.radio.ui.components.REFRESH_FAILED_KEY
import app.sideline.radio.ui.components.ScoredNames
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.announced
import app.sideline.radio.ui.components.endsAboveChrome
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.isScored
import app.sideline.radio.ui.components.largeText
import app.sideline.radio.ui.components.matchupWash
import app.sideline.radio.ui.components.refreshAction
import app.sideline.radio.ui.components.rowMeta
import app.sideline.radio.ui.components.rowNames
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.shortAndWide
import app.sideline.radio.ui.components.toggleHaptic
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.wholeWords
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.launch

// Drive mode's rows, text and buttons are kit.css's, at arm's length: no target under 64 dp.
private val ROW_LEAD = 76.dp
private val ROW_GAP = 16.dp
private val ROW_ART = 44.dp
private val ROW_TITLE = 21.sp
private val ROW_LINE = 15.sp
private val LABEL_SIZE = 14.sp
private val MESSAGE_SIZE = 19.sp

/** The widest drive mode's column is in a tall window. */
private val COLUMN_WIDEST = 640.dp

/**
 * Drive mode (kit's "Drive mode"): the outline "Exit drive mode", what is playing with the player's controls on its
 * game's wash, and what else can be played as flat rows, all large enough to read and tap at arm's length. [onMain] does
 * the player's main action ([app.sideline.radio.ui.player.mainAction]): play, pause, or try again. [clock] gives the zone
 * the playing game's score time is written in.
 */
@Composable
fun DriveScreen(
    onAir: Load<OnAir>,
    player: NowPlaying,
    clock: Clock,
    onMain: () -> Unit,
    onStop: () -> Unit,
    onSeekBack: () -> Unit,
    onGoToLive: () -> Unit,
    onPlay: (Playable) -> Unit,
    onRetry: () -> Unit,
    onRefresh: suspend () -> Unit,
    onExit: () -> Unit,
) {
    val colors = Sideline.colors
    val loaded = (onAir as? Load.Loaded)?.value
    val playing = loaded?.playing(player)
    // The playing game's two teams split the wash, a show's or episode's school fills it, nothing playing leaves it plain.
    val schoolColors = LocalSchoolColors.current
    val screenWash = remember(playing, player.item?.color, schoolColors) { playing?.let { matchupWash(it.row, schoolColors) } ?: player.item?.color?.let(::schoolWash) ?: Wash.None }
    val washed = screenWash != Wash.None
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the list.
    val readWash = remember(screenWash) { { screenWash } }
    val wash = remember(readWash) { Modifier.wash(wash = readWash) }
    if (washed) PublishStatusStrip(readWash)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        Box(Modifier.fillMaxSize()) {
            // Below the status bar, where the drive layer paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            val list = rememberLazyListState()
            val scope = rememberCoroutineScope()
            // The row tapped leaves the list, and the controls at its top show that the tap took.
            val play: (Playable) -> Unit = { playable ->
                onPlay(playable)
                scope.launch { list.animateScrollToItem(0) }
            }
            val padding = screenPadding(widest = if (shortAndWide()) Dp.Infinity else COLUMN_WIDEST)
            PullToRefresh(onRefresh, Modifier.fillMaxSize().keepScreenOn()) {
                LazyColumn(Modifier.fillMaxSize().endsAboveChrome(), state = list, contentPadding = padding) {
                    item(key = "exit") { OutlineButton("Exit drive mode", onExit, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), size = OutlineSize.Big, wide = true) }
                    item(key = "now") { DriveNowPlaying(player, playing, clock, onMain, onStop, onSeekBack, onGoToLive) }
                    onAirItems(onAir, player, onRetry, onRefresh, play)
                }
            }
        }
    }
}

/** What is on air below the controls: its loading note or failure, or its rows, with a large retry above them when a refresh failed. */
private fun LazyListScope.onAirItems(onAir: Load<OnAir>, player: NowPlaying, onRetry: () -> Unit, onRefresh: suspend () -> Unit, onPlay: (Playable) -> Unit) {
    when (onAir) {
        Load.Loading -> item(key = "note") { Note("Loading what is on air") }

        is Load.Failed -> {
            item(key = "label-On air") { GroupLabel("On air", starred = false) }
            item(key = "failure") { Failure(onAir.reason, onRetry) }
        }

        is Load.Loaded -> loadedOnAirItems(onAir, player, onRefresh, onPlay)
    }
}

private fun LazyListScope.loadedOnAirItems(onAir: Load.Loaded<OnAir>, player: NowPlaying, onRefresh: suspend () -> Unit, onPlay: (Playable) -> Unit) {
    when (onAir.lastRefresh) {
        LastRefresh.Ok -> Unit

        // Unlike other screens, a large way to ask again: a pull is awkward at arm's length.
        LastRefresh.Failed -> item(key = REFRESH_FAILED_KEY) {
            val scope = rememberCoroutineScope()
            Failure(REFRESH_FAILED, onRetry = { scope.launch { onRefresh() } })
        }
    }
    // What else can be played: the game already loaded belongs to the controls above.
    val listed = onAir.value.without(player)
    group("My teams", starred = true, listed.mine, onPlay)
    group("On air", starred = false, listed.others, onPlay)
    val nothingListed = if (player.id == null) "Nothing on air right now" else "Nothing else on air right now"
    if (listed.mine.isEmpty() && listed.others.isEmpty()) {
        item(key = "note") { Note(nothingListed) }
    }
}

private fun LazyListScope.group(label: String, starred: Boolean, rows: List<DriveRow>, onPlay: (Playable) -> Unit) {
    if (rows.isEmpty()) return
    item(key = "label-$label") { GroupLabel(label, starred) }
    items(rows, key = { it.playable.id }) { row -> DriveRowItem(row, onPlay) }
}

/** A section label, larger than the app's: kit.css's .drive .sec. "My teams" keeps its star. */
@Composable
private fun GroupLabel(text: String, starred: Boolean) {
    val colors = Sideline.colors
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (starred) {
            Icon(Icons.Star, colors.ink, Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
        }
        BasicText(text.uppercase(), style = Sideline.type.section.copy(color = colors.ink, fontSize = LABEL_SIZE), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
    }
}

/** One broadcast as a flat row, kit.css's .drive .row: its logos, names and line, with the whole row the target for playing it. */
@Composable
private fun DriveRowItem(row: DriveRow, onPlay: (Playable) -> Unit) {
    val colors = Sideline.colors
    val type = Sideline.type
    // Each side kept whole on its line, as Live's rows keep it.
    val title = remember(row) { rowNames(row.row, unbreakable = true) }
    val line = remember(row) { driveLine(row, colors.onAir) }
    Row(
        Modifier
            .fillMaxWidth()
            .refreshAction()
            .clickable(onClickLabel = "play", onClick = hapticClick({ toggleHaptic(turnsOn = true) }) { onPlay(row.playable) })
            .heightIn(min = 76.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(ROW_LEAD)) {
            val away = row.row.away
            if (away != null) LogoPair(home = row.row.home.logoUrl, away = away.logoUrl, size = ROW_ART, image = ROW_ART) else ShowLogo(row.row.home.logoUrl, ROW_ART)
        }
        Column(Modifier.weight(1f)) {
            val style = type.rowTitle.copy(color = colors.ink, fontSize = ROW_TITLE, lineHeight = 26.sp, letterSpacing = (-0.3).sp)
            if (row.row.isScored()) {
                ScoredNames(whole = title, broken = remember(row) { rowNames(row.row) }, style = style)
            } else {
                BasicText(title, style = style, maxLines = if (largeText()) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, autoSize = wholeWords(style))
            }
            if (line.isNotEmpty()) {
                BasicText(line, style = type.rowLine.copy(color = colors.secondary, fontSize = ROW_LINE, lineHeight = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

/**
 * The line under a row's names: its sport, or a show's school, then where its game is. A game not started is "Pregame"
 * in [onAir] green, as the app's rows mark it; one over is "Final", and one with no clock time says so, quietly.
 */
private fun driveLine(row: DriveRow, onAir: Color): AnnotatedString {
    val meta = rowMeta(row.row)
    return buildAnnotatedString {
        append(meta)
        fun after(text: String) {
            if (meta.isNotEmpty()) append(" · ")
            append(text)
        }
        when (row.airing) {
            Airing.Pregame -> {
                if (meta.isNotEmpty()) append(" · ")
                withStyle(SpanStyle(color = onAir, fontWeight = FontWeight.Bold)) { append("Pregame") }
            }

            Airing.OnAir -> Unit

            Airing.Final -> after("Final")

            // Quiet: not known to be on air.
            Airing.TimeTbd -> after(untimedLabel(BroadcastStatus.Untimed.Kind.TimeTbd))

            Airing.AllDay -> after(untimedLabel(BroadcastStatus.Untimed.Kind.AllDay))
        }
    }
}

@Composable
private fun Failure(reason: String, onRetry: () -> Unit) {
    Column {
        Note(reason, Modifier.announced())
        OutlineButton("Try again", onRetry, Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp), size = OutlineSize.Big, wide = true)
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    BasicText(text, style = Sideline.type.message.copy(color = LocalMutedInk.current, fontSize = MESSAGE_SIZE, lineHeight = 27.sp), modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
}
