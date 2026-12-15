package app.sideline.radio.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sideline.radio.core.Core
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.nowPlaying
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// How the screens read what is playing: the core's selector, nowPlaying.

/** What is loaded and how it plays, as the core holds it, each change once. */
val Core.playing: Flow<NowPlaying> get() = state.map(::nowPlaying).distinctUntilChanged()

/** What is loaded and how it plays at this moment, as the core holds it: for a tap, which reads it once. */
val Core.playingNow: NowPlaying get() = nowPlaying(state.value)

/** What is playing, while the caller's lifecycle is started. */
@Composable
fun Core.collectPlaying(): State<NowPlaying> = collectPlaying { playing -> playing }

/** [read] of what is playing, while the caller's lifecycle is started, so the caller recomposes only when that changes. [read] is taken once. */
@Composable
fun <T> Core.collectPlaying(read: (NowPlaying) -> T): State<T> = remember(this) { playing.map(read).distinctUntilChanged() }.collectAsStateWithLifecycle(initialValue = read(playingNow))
