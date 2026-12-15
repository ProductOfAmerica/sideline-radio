package app.sideline.radio.ui.listen

import app.sideline.radio.AppGraph

/**
 * Listen's part of warming the other tabs at launch: nothing. Its lists are asked for only once shown
 * (Replays when the tab opens, Podcasts when chosen), so this device holds no rows of theirs to warm,
 * and a request now would fetch what may never be shown.
 */
internal fun AppGraph.warmListen() = Unit
