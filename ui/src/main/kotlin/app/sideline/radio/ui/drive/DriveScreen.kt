package app.sideline.radio.ui.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import app.sideline.radio.ui.components.ListImage
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.REFRESH_FAILED
import app.sideline.radio.ui.components.REFRESH_FAILED_KEY
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.rememberLogoGround
import app.sideline.radio.ui.components.ringed
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.player.mainAction
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.launch

// Read and tapped at arm's length: the app's own styles, larger, and no target under 72 dp. The
// spec's frames 17 and 18 draw them at 0.91 px to the dp.
internal val TARGET = 72.dp
internal val TEXT_SIZE = 18.5.sp
private val TILE_HEIGHT = 88.dp
private val BADGE = 56.dp
private val BADGE_LOGO = 42.dp
private val PANEL_RADIUS = 20.dp
private val TILE_TITLE_SIZE = 21.sp
private val TILE_LINE_SIZE = 16.5.sp
private val BUTTON_SIZE = 20.sp
private val LABEL_SIZE = 18.sp

/**
 * Drive mode (the spec's frames 17 and 18): what is playing with the player's controls, and what
 * else can be played, all large enough to read and tap at arm's length. [outputs] are the
 * Bluetooth outputs connected now; [car] is the one marked as the car. [onMain] does the player's
 * main action ([mainAction]): play, pause, or try again. [clock] gives the zone the playing game's score time is written in.
 */
@Composable
fun DriveScreen(
    onAir: Load<OnAir>,
    player: NowPlaying,
    clock: Clock,
    outputs: Set<String>,
    car: String?,
    onMain: () -> Unit,
    onStop: () -> Unit,
    onSeekBack: () -> Unit,
    onGoToLive: () -> Unit,
    onPlay: (Playable) -> Unit,
    onRetry: () -> Unit,
    onRefresh: suspend () -> Unit,
    onToggleCar: (String) -> Unit,
    onExit: () -> Unit,
) {
    val colors = Sideline.colors
    // Nothing playing, no wash.
    val screenWash = player.item?.color?.let(::schoolWash) ?: Wash.None
    val washed = screenWash != Wash.None
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the list.
    val readWash = remember(screenWash) { { screenWash } }
    val wash = remember(readWash) { Modifier.wash(wash = readWash) }
    if (washed) PublishStatusStrip(readWash)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        Box(Modifier.fillMaxSize()) {
            // Below the status bar, where the shell paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            PullToRefresh(onRefresh, Modifier.fillMaxSize().keepScreenOn()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
                    item(key = "exit") { BigButton("Exit drive mode", onExit) }
                    item(key = "now") { DriveNowPlaying(player, clock, onMain, onStop, onSeekBack, onGoToLive) }
                    onAirItems(onAir, player, onRetry, onRefresh, onPlay)
                    items(outputs.toList(), key = { "car-$it" }) { name ->
                        CarSwitch(name, isCar = name == car, onToggle = { onToggleCar(name) })
                    }
                }
            }
        }
    }
}

/**
 * A button as wide as the tiles and at least [TARGET] tall: on the panel colour, or white with
 * near-black bold text when [main], as the player's main action.
 */
@Composable
internal fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, main: Boolean = false) {
    val colors = Sideline.colors
    Box(
        modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .heightIn(min = TARGET)
            .clip(RoundedCornerShape(PANEL_RADIUS))
            .background(if (main) colors.button else colors.panel)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = Sideline.type.body.copy(
                color = if (main) colors.onButton else colors.ink,
                fontSize = BUTTON_SIZE,
                fontWeight = if (main) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

/** What is on air below the controls: its loading note or failure, or its tiles, with a large retry above them when a refresh failed. */
private fun LazyListScope.onAirItems(onAir: Load<OnAir>, player: NowPlaying, onRetry: () -> Unit, onRefresh: suspend () -> Unit, onPlay: (Playable) -> Unit) {
    when (onAir) {
        Load.Loading -> item(key = "note") { Note("Loading what is on air") }
        is Load.Failed -> item(key = "failure") { Failure(onAir.reason, onRetry) }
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

private fun LazyListScope.group(label: String, starred: Boolean, tiles: List<DriveRow>, onPlay: (Playable) -> Unit) {
    if (tiles.isEmpty()) return
    item(key = "label-$label") { GroupLabel(label, starred) }
    items(tiles, key = { it.playable.id }) { tile -> Tile(tile, onPlay) }
}

/** Live's section label, larger. "My teams" keeps its star. */
@Composable
private fun GroupLabel(text: String, starred: Boolean) {
    val muted = LocalMutedInk.current
    Row(Modifier.padding(start = 22.dp, top = 20.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (starred) {
            Icon(Icons.Star, muted, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        BasicText(text, style = Sideline.type.label.copy(color = muted, fontSize = LABEL_SIZE))
    }
}

/** One broadcast on its own panel: a tap plays it. */
@Composable
private fun Tile(tile: DriveRow, onPlay: (Playable) -> Unit) {
    val colors = Sideline.colors
    // After the sport, as Live's rows mark a game not started (in green) or over (quiet).
    val airing = when (tile.airing) {
        Airing.Pregame -> "Pregame" to colors.onAir

        Airing.OnAir -> null

        Airing.Final -> "Final" to colors.secondary

        // Quiet: not known to be on air.
        Airing.TimeTbd -> untimedLabel(BroadcastStatus.Untimed.Kind.TimeTbd) to colors.secondary

        Airing.AllDay -> untimedLabel(BroadcastStatus.Untimed.Kind.AllDay) to colors.secondary
    }
    val sport = tile.row.genderedSport?.label
    Row(
        Modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 9.dp)
            .fillMaxWidth()
            .heightIn(min = TILE_HEIGHT)
            .clip(RoundedCornerShape(PANEL_RADIUS))
            .background(colors.panel)
            .clickable { onPlay(tile.playable) }
            .padding(horizontal = 15.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Live's round logo badge, larger, on its ground as there.
        val ground = rememberLogoGround(tile.playable.artworkUrl)
        Box(Modifier.size(BADGE).ringed(ground::color), contentAlignment = Alignment.Center) {
            ListImage(tile.playable.artworkUrl, BADGE_LOGO, BADGE_LOGO, Modifier.size(BADGE_LOGO), onState = ground::onState)
        }
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            BasicText(
                tile.playable.title.orEmpty(),
                style = Sideline.type.heading.copy(color = colors.ink, fontSize = TILE_TITLE_SIZE),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (sport != null || airing != null) {
                Row(Modifier.padding(top = 2.dp)) {
                    sport?.let {
                        BasicText(it, style = Sideline.type.label.copy(color = colors.secondary, fontSize = TILE_LINE_SIZE), modifier = Modifier.padding(end = 13.dp))
                    }
                    airing?.let { (text, color) -> BasicText(text, style = Sideline.type.label.copy(color = color, fontSize = TILE_LINE_SIZE)) }
                }
            }
        }
    }
}

/** Marks the connected output [name] as the car, or unmarks it. */
@Composable
private fun CarSwitch(name: String, isCar: Boolean, onToggle: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier
            .padding(start = 12.dp, end = 12.dp, top = 22.dp)
            .fillMaxWidth()
            .heightIn(min = TILE_HEIGHT)
            .clip(RoundedCornerShape(PANEL_RADIUS))
            .background(colors.panel)
            .toggleable(value = isCar, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 15.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            "Open like this when connected to $name",
            style = Sideline.type.body.copy(color = colors.ink, fontSize = TEXT_SIZE),
            modifier = Modifier.weight(1f),
        )
        BasicText(
            if (isCar) "On" else "Off",
            style = Sideline.type.status.copy(color = if (isCar) colors.ink else colors.secondary, fontSize = TEXT_SIZE),
            modifier = Modifier.padding(start = 13.dp),
        )
    }
}

@Composable
private fun Failure(reason: String, onRetry: () -> Unit) {
    Column(Modifier.padding(top = 26.dp)) {
        BasicText(
            reason,
            style = Sideline.type.body.copy(color = LocalMutedInk.current, fontSize = TEXT_SIZE),
            modifier = Modifier.padding(horizontal = 22.dp),
        )
        BigButton("Try again", onRetry, Modifier.padding(top = 13.dp))
    }
}

@Composable
private fun Note(text: String) {
    BasicText(
        text,
        style = Sideline.type.body.copy(color = LocalMutedInk.current, fontSize = TEXT_SIZE),
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 26.dp),
    )
}
