package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Side
import app.sideline.radio.data.leads
import app.sideline.radio.rules.scoreClock
import app.sideline.radio.ui.theme.Sideline
import coil3.compose.AsyncImage
import kotlin.math.ceil

private val HERO_CORNER = 20.dp
private val HERO_SHAPE = RoundedCornerShape(HERO_CORNER)

/** How much of the wash tints a matchup or title card's top. */
private const val CARD_TINT = 0.38f

/** A team's logo, as a share of its disc: 48 dp in a full card's 64. */
private const val LOGO_SHARE = 0.75f

/** A logo's padding in the hero, as a share of the hero's size. */
private const val LOGO_INSET = 0.16f

/** What a matchup card's badge says: [label], in the on-air green with a dot when [onAir]. */
internal data class HeroBadge(val label: String, val onAir: Boolean)

/**
 * [row]'s game against [away] as the hero: [context] and [badge] at its top, and the crews to choose from with
 * [selectedCrew] chosen. [status], a row's status line, takes the sport's place under the score. The sides' scores
 * are drawn as given: a caller showing the feed's passes the row through [withFeedScore].
 */
@Composable
internal fun MatchupHeroCard(
    row: Matchup,
    away: Side,
    badge: HeroBadge?,
    wash: Color,
    minHeight: Dp,
    embeddedCrews: List<CrewOption>,
    selectedCrew: String?,
    onChooseCrew: (String) -> Unit,
    context: String = heroContext(row),
    status: AnnotatedString? = null,
) {
    val colors = Sideline.colors
    // The feed's clock under the score in place of the sport.
    val live = row.gameScore
    val home = row.home
    val scored = home.score != null || away.score != null

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .heroGround(wash)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                context,
                style = Sideline.type.caption.copy(color = colors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            badge?.let { Badge(it) }
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroTeam(home, leading = leads(side = home, other = away), Modifier.weight(1f))
            HeroCenter(home = home, away = away, scored = scored, line = status ?: (live?.state?.let(::scoreClock) ?: row.genderedSport?.label)?.let(::AnnotatedString))
            HeroTeam(away, leading = leads(side = away, other = home), Modifier.weight(1f))
        }

        if (embeddedCrews.isNotEmpty()) {
            CrewSwitch(
                options = embeddedCrews,
                selected = selectedCrew,
                onChoose = onChooseCrew,
                track = colors.field,
            )
        } else {
            Spacer(Modifier.height(2.dp))
        }
    }
}

/**
 * [row]'s game against [away] as Live's hero, smaller than [MatchupHeroCard]: [context] over the teams in
 * [teamDisc] discs, the score with [status] under it between them, and [action] at the end. Drawn with fills
 * only, as Live's first frame is (see Round.kt), with the logo files its gate waits for ([HERO_LOGO]).
 */
@Composable
internal fun CompactMatchupCard(row: Matchup, away: Side, wash: Color, context: String, status: AnnotatedString, teamDisc: Dp, action: @Composable () -> Unit) {
    val home = row.home
    Column(Modifier.fillMaxWidth().filledHeroGround(wash).padding(14.dp)) {
        BasicText(
            context,
            style = Sideline.type.caption.copy(color = Sideline.colors.secondary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            HeroTeam(home, leading = leads(side = home, other = away), Modifier.weight(1f), compactDisc = teamDisc)
            HeroCenter(home = home, away = away, scored = home.score != null || away.score != null, line = status)
            HeroTeam(away, leading = leads(side = away, other = home), Modifier.weight(1f), compactDisc = teamDisc)
            Box(Modifier.padding(start = 8.dp)) { action() }
        }
    }
}

/** A broadcast with no opponent as the hero, as the game sheet heads a show: its [title], [context] and [status]. */
@Composable
internal fun TitleHeroCard(title: String, context: String?, status: AnnotatedString, wash: Color) {
    val colors = Sideline.colors
    Column(Modifier.fillMaxWidth().heroGround(wash).padding(16.dp)) {
        BasicText(title, style = Sideline.type.heading.copy(color = colors.ink), modifier = Modifier.semantics { heading() })
        context?.let { BasicText(it, style = Sideline.type.small.copy(color = colors.secondary), modifier = Modifier.padding(top = 2.dp)) }
        BasicText(status, style = Sideline.type.caption.copy(color = colors.ink), modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * Responsive square Spotify artwork hero for podcast episodes, non-game radio shows (`away == null`),
 * test streams, and the brief loading moment before `PlayerDetails` arrives.
 *
 * Podcast cover art ([fullBleed] = true) fills the square edge-to-edge; transparent school crests on
 * coaches/radio shows ([fullBleed] = false) fit cleanly inside with padding so shields are never cropped,
 * and the fallback badge hides as soon as the image loads so it never bleeds behind transparent PNGs.
 */
@Composable
internal fun ArtworkHeroCard(
    artworkUrl: String?,
    isLive: Boolean,
    fullBleed: Boolean,
    heroSize: Dp,
    wash: Color,
) {
    val colors = Sideline.colors
    val cardTop = lerp(colors.panel, wash, 0.48f)
    var imageLoaded by remember(artworkUrl) { mutableStateOf(false) }
    Box(
        Modifier
            .size(heroSize)
            .clip(HERO_SHAPE)
            .background(Brush.verticalGradient(listOf(cardTop, colors.panel)))
            .border(1.dp, colors.hairline, HERO_SHAPE),
        contentAlignment = Alignment.Center,
    ) {
        if (artworkUrl == null || !imageLoaded) {
            Box(Modifier.size(76.dp).ringed(colors.inner), contentAlignment = Alignment.Center) {
                Icon(
                    if (isLive) Icons.Radio else Icons.Headphones,
                    colors.secondary,
                    Modifier.size(32.dp),
                )
            }
        }
        if (artworkUrl != null) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                contentScale = if (fullBleed) ContentScale.Crop else ContentScale.Fit,
                onSuccess = { imageLoaded = true },
                onError = { imageLoaded = false },
                modifier = if (fullBleed) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxSize().padding(heroSize * LOGO_INSET)
                },
            )
        }
    }
}

/** What heads a matchup card unless its caller says: the tournament, else where it is played, else the sport. */
private fun heroContext(row: Matchup): String = row.game?.tournament
    ?: listOfNotNull(row.game?.venue, row.game?.city).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    ?: row.genderedSport?.label.orEmpty()

/** A matchup or title card's ground: the panel tinted at its top by [wash], with the hairline edge. */
private fun Modifier.heroGround(wash: Color): Modifier {
    val colors = Sideline.colors
    return clip(HERO_SHAPE)
        .background(Brush.verticalGradient(listOf(lerp(colors.panel, wash, CARD_TINT), colors.panel)))
        .border(1.dp, colors.hairline, HERO_SHAPE)
}

/** [heroGround] drawn as two fills, as [ringed] draws its ring: the edge's colour, and the ground inside it. */
private fun Modifier.filledHeroGround(wash: Color): Modifier = drawWithCache {
    val colors = Sideline.colors
    val top = lerp(colors.panel, wash, CARD_TINT)
    val ring = ceil(1.dp.toPx())
    val corner = HERO_CORNER.toPx()
    val edge = Brush.verticalGradient(listOf(colors.hairline.compositeOver(top), colors.hairline.compositeOver(colors.panel)))
    val ground = Brush.verticalGradient(listOf(top, colors.panel))
    onDrawBehind {
        drawRoundRect(edge, cornerRadius = CornerRadius(corner))
        drawRoundRect(ground, topLeft = Offset(ring, ring), size = Size(size.width - 2 * ring, size.height - 2 * ring), cornerRadius = CornerRadius(corner - ring))
    }
}

@Composable
private fun Badge(badge: HeroBadge) {
    val colors = Sideline.colors
    val onAir = badge.onAir
    val pillBg = if (onAir) colors.onAir.copy(alpha = 0.16f) else colors.inner
    val pillInk = if (onAir) colors.onAir else colors.secondary
    Row(
        Modifier
            .clip(CircleShape)
            .background(pillBg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (onAir) {
            Box(Modifier.size(5.dp).background(colors.onAir, CircleShape))
        }
        BasicText(badge.label, style = Sideline.type.caption.copy(color = pillInk))
    }
}

/** A team on a matchup card; on a [CompactMatchupCard], in a [compactDisc] with its name on one line. */
@Composable
private fun HeroTeam(side: Side, leading: Boolean, modifier: Modifier = Modifier, compactDisc: Dp? = null) {
    val colors = Sideline.colors
    val ink = if (leading) colors.ink else colors.secondary
    val disc = compactDisc ?: 64.dp
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // Round still in a column narrower than the disc, as on a 256 dp wide screen.
        Box(Modifier.sizeIn(maxWidth = disc, maxHeight = disc).aspectRatio(1f).ringed(colors.inner), contentAlignment = Alignment.Center) {
            if (compactDisc == null) {
                AsyncImage(
                    model = side.logoUrl,
                    contentDescription = null,
                    contentScale = InsideCircle,
                    modifier = Modifier.fillMaxSize(LOGO_SHARE),
                )
            } else {
                ListImage(side.logoUrl, HERO_LOGO, HERO_LOGO, Modifier.fillMaxSize(LOGO_SHARE), contentScale = InsideCircle)
            }
        }
        BasicText(
            side.name,
            style = Sideline.type.status.copy(color = ink, textAlign = TextAlign.Center),
            maxLines = if (compactDisc == null) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = if (compactDisc == null) 10.dp else 6.dp),
        )
    }
}

@Composable
private fun HeroCenter(home: Side, away: Side, scored: Boolean, line: AnnotatedString?) {
    val colors = Sideline.colors
    Column(
        Modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (scored) {
            val scoreStyle = Sideline.type.score.copy(fontFeatureSettings = "tnum")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BasicText(
                    home.score.orEmpty(),
                    style = scoreStyle.copy(color = if (leads(side = home, other = away)) colors.ink else colors.secondary),
                )
                BasicText("–", style = Sideline.type.body.copy(color = colors.secondary))
                BasicText(
                    away.score.orEmpty(),
                    style = scoreStyle.copy(color = if (leads(side = away, other = home)) colors.ink else colors.secondary),
                )
            }
        } else {
            BasicText("vs", style = Sideline.type.status.copy(color = colors.secondary))
        }
        line?.let {
            BasicText(
                it,
                style = Sideline.type.caption.copy(color = colors.secondary, textAlign = TextAlign.Center),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
