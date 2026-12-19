package app.sideline.radio.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

// The corners the player's style gives a card and a control, and a card's press shade, shared where more than one place draws them.

internal val CARD_CORNER = 18.dp

/** A card of content, such as the player's crew and show cards. */
val CardShape = RoundedCornerShape(CARD_CORNER)

/** The press shade of a card that is one tap target, such as the player's show card. */
val CardIndication = CornerIndication(CARD_CORNER)

private val CONTROL_CORNER = 14.dp

/** A control in a card or on the field, such as the crew switch's track and a link button. */
val ControlShape = RoundedCornerShape(CONTROL_CORNER)

/** The press shade of a control in [ControlShape], such as a link button and a crew switch's segment. */
val ControlIndication = CornerIndication(CONTROL_CORNER)
