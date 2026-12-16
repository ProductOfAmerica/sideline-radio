package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.sideline.radio.core.Clock
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * The time [clock] gives, read again when the moment [nextChange] names for it comes, and when [key] changes: for what
 * changes at a moment known in advance with nothing else changing, as a broadcast opening.
 */
@Composable
internal fun rememberNow(key: Any?, clock: Clock, nextChange: (Instant) -> Instant?): Instant {
    var now by remember(key) { mutableStateOf(clock.now()) }
    val next = nextChange(now)
    LaunchedEffect(next) {
        if (next == null) return@LaunchedEffect
        // By the wall clock, which delay does not follow; the extra millisecond keeps a wake-up from falling just short of [next].
        while (clock.now() < next) delay(next - clock.now() + 1.milliseconds)
        now = clock.now()
    }
    return now
}
