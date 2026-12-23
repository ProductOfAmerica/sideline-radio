package app.sideline.radio.ui.player

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.ui.components.Handle
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.LocalSheetWash
import app.sideline.radio.ui.components.PlacedWhile
import app.sideline.radio.ui.components.WASH_HEIGHT
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.drawWash
import app.sideline.radio.ui.components.sideInsets
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.theme.Sideline
import kotlin.math.roundToInt

// The parts of the player's card, which PlayerSurface puts together: each reads where the card is as it lays out, draws
// or sets its layer, so that a move composes nothing.

/** The mini player as the card draws it: what plays, its game's teams, and its colors. */
internal data class MiniLook(val player: NowPlaying, val game: MiniGame?, val palette: MiniPlayerPalette, val colors: MiniColors)

/** The mini player's look for [player], its game's teams from [session]'s pick. */
@Composable
internal fun rememberMiniLook(session: PlayerSession, player: NowPlaying): MiniLook {
    val schoolColors = LocalSchoolColors.current
    val game = session.pick?.takeIf { it.covers(player.id) }?.miniGame(schoolColors)
    val home = game?.homeColor ?: player.item?.color
    val away = game?.awayColor
    // Remembered: it measures contrast all along the bar, too slow for a frame of the card's move.
    val palette = remember(key1 = home, key2 = away) { miniPlayerPalette(home = home, away = away) }
    return MiniLook(player, game, palette, rememberMiniColors(palette))
}

/** Darkens the screens under the card as it opens. While the player is [open] a tap above it reaches nothing. */
@Composable
internal fun Scrim(motion: PlayerMotion, open: Boolean) {
    PlacedWhile({ motion.pageShown && !motion.covering }) {
        val color = Sideline.colors.scrim
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawAround(cardAt(motion, size), corner = MINI_CORNER.toPx() * (1 - motion.progress), motion, color) }
                .then(if (open) Modifier.pointerInput(Unit) {} else Modifier),
        )
    }
}

/**
 * While [passing], touches reach what is under this: it is placed its own height lower, where no touch finds it, and
 * drawn back up, which a canvas's translation does without moving where touches are found.
 */
internal fun Modifier.passingWhile(passing: () -> Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(width = placeable.width, height = placeable.height) { placeable.place(x = 0, y = if (passing()) placeable.height else 0) }
}.drawWithContent {
    translate(top = if (passing()) -size.height else 0f) { this@drawWithContent.drawContent() }
}

/** The mini player's shadow, on a node of its own under the card, which would clip it: gone with the mini player's parts. */
@Composable
internal fun MiniShadow(motion: PlayerMotion, place: MiniPlace) {
    PlacedWhile({ motion.miniShown }) {
        Box(
            Modifier
                .windowInsetsPadding(sideInsets)
                .padding(start = place.start, end = place.end)
                .fillMaxWidth()
                .height(with(LocalDensity.current) { miniHeight() })
                .graphicsLayer {
                    translationY = (1 - motion.progress) * motion.miniTop
                    alpha = miniAlpha(motion.progress)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .dropShadow(BarShape, BarShadow),
        )
    }
}

/**
 * The card: the whole window, clipped to where it is between its ends, dragged and caught by the finger, with the page's
 * scroll handed on to it ([PlayerScroll]). [letGo] settles it.
 */
@Composable
internal fun PlayerCard(motion: PlayerMotion, letGo: (velocity: Float) -> Unit, content: @Composable () -> Unit) {
    val settle by rememberUpdatedState(letGo)
    val scrolls = remember(motion) { PlayerScroll(motion) { velocity -> settle(velocity) } }
    val drags = rememberDraggableState { motion.drag(it) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                clip = true
                shape = CardShape(cardAt(motion, size), MINI_CORNER.toPx() * (1 - motion.progress))
            }
            .touches(motion)
            .nestedScroll(scrolls)
            .draggable(
                state = drags,
                orientation = Orientation.Vertical,
                enabled = !motion.leaving,
                // Catching a moving card presses nothing on it.
                startDragImmediately = motion.moving,
                onDragStarted = { motion.grab() },
                onDragStopped = { velocity -> settle(velocity) },
            ),
    ) { content() }
}

/**
 * The card's ground as [motion] has it: the field and the page's [wash] from the card's top, coming in under the mini
 * player's gradient of [colors] as that goes. Each is a layer of its own, so a move changes where it lies and how clear
 * it is, and draws nothing anew.
 */
@Composable
internal fun CardGround(motion: PlayerMotion, colors: MiniColors, wash: State<(() -> Wash)?>) {
    val field = Sideline.colors.field
    // At the mini player's end its gradient alone: anything under it would show through at the rounded corners.
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (motion.progress > 0f) 1f else 0f }.drawBehind { drawRect(field) })
    Box(
        Modifier
            .fillMaxWidth()
            .height(WASH_HEIGHT)
            .graphicsLayer {
                translationY = (1 - motion.progress) * motion.miniTop
                alpha = if (motion.progress > 0f) 1f else 0f
                // Its gradients are blended once, into an image that each frame only moves: on a Galaxy A16 this took a
                // third off the GPU's work in the move.
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawBehind { drawWash(wash.value?.invoke() ?: Wash.None, WASH_HEIGHT, field) },
    )
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = 1f - motion.progress
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawBehind {
                // From one side of the mini player to the other, which the card's outline covers at every point after.
                drawRect(Brush.horizontalGradient(listOf(colors.start.value, colors.end.value), startX = motion.miniLeft, endX = size.width - motion.miniRight))
            },
    )
}

/**
 * The card's upper end: the page under its handle, below the status bar, coming in as the card nears the window, drawn so
 * that the hero's art of [flight] sits on the flyers. It is a pane of its own, which a screen reader can dismiss while the
 * player is [open].
 */
@Composable
internal fun PageEnd(motion: PlayerMotion, flight: PlayerFlight, open: Boolean, close: () -> Unit, wash: MutableState<(() -> Wash)?>, content: @Composable () -> Unit) {
    PlacedWhile({ motion.pageShown }) {
        val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val top = (1 - motion.progress) * motion.miniTop
                    // The mini player centres its art down its row.
                    translationY = pageShift(motion.progress, miniCentreY = motion.miniTop + miniHeight().toPx() / 2, heroCentreY = flight.heroCentreY(), top = top)
                    alpha = pageAlpha(motion.pageProgress)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                // Inside the layer, so the places measured from it are free of its shift.
                .onPlaced { flight.pageRoot = it }
                // Inside what is measured from, which stays the window's width, as the card's flyers are.
                .windowInsetsPadding(sideInsets)
                .semantics {
                    isTraversalGroup = true
                    if (open) {
                        paneTitle = "Player"
                        dismiss {
                            close()
                            true
                        }
                    }
                },
        ) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Handle(top = 0.dp)
            CompositionLocalProvider(LocalBottomChrome provides navigationBar, LocalSheetWash provides wash) {
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }
}

/**
 * The card's lower end: the mini player, riding the card's top up as its parts fade, placed only short of open, at the
 * sides [place] gives. Its art flies by [flight].
 */
@Composable
internal fun MiniEnd(motion: PlayerMotion, flight: PlayerFlight, look: MiniLook, place: MiniPlace, clock: Clock, connection: PlayerConnection, navigator: Navigator, focus: Modifier) {
    val art = remember(flight) { { slot: ArtSlot, url: String? -> flight.place(ArtEnd.Mini, slot, url) } }
    PlacedWhile({ motion.miniShown }) {
        MiniPlayerRow(
            player = look.player,
            game = look.game,
            palette = look.palette,
            colors = look.colors,
            clock = clock,
            onOpen = { navigator.navigate(PlayerRoute) },
            onMainAction = { connection.perform(look.player) },
            art = art,
            modifier = Modifier
                .windowInsetsPadding(sideInsets)
                .padding(start = place.start, end = place.end)
                .graphicsLayer {
                    translationY = (1 - motion.progress) * motion.miniTop
                    alpha = miniAlpha(motion.progress)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .onPlaced { flight.miniRoot = it }
                .then(focus),
        )
    }
}

/**
 * [color] over what the card at [card], with corners of [corner], leaves in sight, as dark as the card is open and on
 * screen: under the card it would be blended for nothing.
 */
private fun DrawScope.drawAround(card: Rect, corner: Float, motion: PlayerMotion, color: Color) {
    val alpha = motion.progress * (1 - motion.away)
    // To whole pixels as the card's outline is, and moved off the screen as the card is.
    val shift = motion.away * (size.height - motion.miniTop)
    val left = card.left.roundToInt().toFloat()
    val right = card.right.roundToInt().toFloat()
    val top = (card.top + shift + corner).roundToInt().toFloat()
    val bottom = (card.bottom + shift - corner).roundToInt().toFloat().coerceIn(top, maxOf(top, size.height))
    drawRect(color, size = Size(size.width, top), alpha = alpha)
    drawRect(color, topLeft = Offset(x = 0f, y = top), size = Size(left, bottom - top), alpha = alpha)
    drawRect(color, topLeft = Offset(x = right, y = top), size = Size(size.width - right, bottom - top), alpha = alpha)
    drawRect(color, topLeft = Offset(x = 0f, y = bottom), size = Size(size.width, size.height - bottom), alpha = alpha)
}

/** The card's bounds in a surface of [size] where [motion] has it ([cardBounds]). */
private fun Density.cardAt(motion: PlayerMotion, size: Size): Rect {
    val mini = Rect(left = motion.miniLeft, top = motion.miniTop, right = size.width - motion.miniRight, bottom = motion.miniTop + miniHeight().roundToPx())
    return cardBounds(progress = motion.progress, window = size, mini = mini)
}
