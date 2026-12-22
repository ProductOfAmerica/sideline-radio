package app.sideline.radio.ui.components

import androidx.compose.ui.platform.UriHandler

/** [handler], saying in one of [notices] that a link cannot be opened where the phone has nothing that opens it. */
internal class NoticingUriHandler(private val handler: UriHandler, private val notices: Notices) : UriHandler {
    // Its only way to say so, which names nothing the listener needs.
    @Suppress("SwallowedException")
    override fun openUri(uri: String) {
        try {
            handler.openUri(uri)
        } catch (nothingOpensIt: IllegalArgumentException) {
            notices.show("Nothing on this phone can open that link")
        }
    }
}
