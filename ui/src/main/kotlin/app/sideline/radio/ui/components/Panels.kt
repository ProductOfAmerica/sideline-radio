package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

// The corners the player's style gives a card and a control, and a card's press shade, shared where more than one place draws them.

internal val CARD_CORNER = 18.dp

/** A card of content, such as the player's crew and show cards. */
val CardShape = RoundedCornerShape(CARD_CORNER)

/** The press shade of a card that is one tap target, such as the player's show card and [RetryCard]. */
val CardIndication = CornerIndication(CARD_CORNER)

private val CONTROL_CORNER = 14.dp

/** A control in a card or on the field, such as the crew switch's track and a link button. */
val ControlShape = RoundedCornerShape(CONTROL_CORNER)

/** The press shade of a control in [ControlShape], such as a link button and a crew switch's segment. */
val ControlIndication = CornerIndication(CONTROL_CORNER)

/** A card saying why what it stands for could not load, and a tap on it to try again. */
@Composable
fun RetryCard(reason: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Sideline.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = TOUCH_TARGET)
            .clip(CardShape)
            .background(colors.panel)
            .clickable(interactionSource = null, indication = CardIndication, role = Role.Button, onClick = onRetry)
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            reason,
            style = Sideline.type.label.copy(color = colors.secondary),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        BasicText(
            "Try again",
            style = Sideline.type.label.copy(color = colors.ink),
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
