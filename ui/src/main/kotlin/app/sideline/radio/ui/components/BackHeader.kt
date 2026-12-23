package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

/**
 * The top of a page opened on top of a tab (Listen's show pages, Settings), kit.js's backTop(): the way back and, beside
 * it, the page's [title] once known.
 */
@Composable
internal fun BackHeader(title: String?, onBack: () -> Unit) {
    // The chevron 14 dp in and the title 12 dp after it, as kit.css's .top.back: its 48 dp target starts 2 dp in.
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 2.dp, end = 20.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(onBack)
        title?.let {
            BasicText(
                it,
                style = Sideline.type.pageTitle.copy(color = Sideline.colors.ink),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }.refreshAction(),
            )
        }
    }
}
