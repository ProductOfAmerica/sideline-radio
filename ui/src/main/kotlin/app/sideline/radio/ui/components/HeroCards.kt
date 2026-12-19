package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

/**
 * A broadcast with no opponent as the hero, as the game sheet heads a show, in plain text on the wash: its [context] in
 * small capitals over its [title], and its [status] under them (kit's "A show" sheet).
 */
@Composable
internal fun TitleHeroCard(title: String, context: String?, status: AnnotatedString) {
    val type = Sideline.type
    val muted = LocalMutedInk.current
    Column(Modifier.fillMaxWidth()) {
        context?.let { BasicText(it.uppercase(), style = type.over.copy(color = muted), modifier = Modifier.padding(bottom = 6.dp)) }
        BasicText(title, style = type.bigHead.copy(color = Sideline.colors.ink), modifier = Modifier.semantics { heading() })
        BasicText(status, style = type.under.copy(color = muted), modifier = Modifier.padding(top = 10.dp))
    }
}
