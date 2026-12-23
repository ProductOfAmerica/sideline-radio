package app.sideline.radio.ui.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.nav.Sheet
import app.sideline.radio.ui.nav.SheetSceneStrategy
import app.sideline.radio.ui.theme.Sideline
import kotlinx.serialization.Serializable

// Android Auto lists an app that did not come from a store only once its developer setting "Unknown sources" is on.
// See https://developer.android.com/training/cars/testing#unknown-sources

private const val ANDROID_AUTO = "com.google.android.projection.gearhead"

private val STEPS = listOf(
    "Open Android Auto's settings on this phone.",
    "Near the bottom, tap Version, then keep tapping it until you are asked to allow developer settings. Accept.",
    "In the menu at the top, open Developer settings and turn on Unknown sources.",
    "Connect the phone to your car again.",
)

/** How to have Android Auto list the app, opened from Settings. */
@Serializable
data object AndroidAutoRoute : Sheet

internal fun EntryProviderScope<NavKey>.androidAutoEntries() {
    entry<AndroidAutoRoute>(metadata = { SheetSceneStrategy.sheet(it) }) {
        val context = LocalContext.current
        val settings = remember(context) { context.androidAutoSettings() }
        // The sheet stays, to be read again on the way back.
        AndroidAutoSteps(onOpenSettings = settings?.let { intent -> { context.startActivity(intent) } })
    }
}

/** [onOpenSettings] is null where this phone's Android Auto has no settings to open, and no button offers it. */
@Composable
private fun AndroidAutoSteps(onOpenSettings: (() -> Unit)?) {
    val colors = Sideline.colors
    val body = Sideline.type.body.copy(fontSize = 14.sp)
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = LocalBottomChrome.current + 16.dp),
    ) {
        BasicText("Android Auto", style = Sideline.type.bigHead.copy(color = colors.ink), modifier = Modifier.semantics { heading() })
        BasicText(
            "Android Auto hides apps that did not come from a store until you allow them.",
            style = body.copy(color = colors.secondary),
            modifier = Modifier.padding(top = 10.dp),
        )
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            STEPS.forEachIndexed { index, step ->
                // Read as one, so a screen reader says each number with its step.
                Row(Modifier.semantics(mergeDescendants = true) {}) {
                    BasicText("${index + 1}", style = body.copy(color = colors.secondary), modifier = Modifier.width(24.dp))
                    BasicText(step, style = body.copy(color = colors.ink))
                }
            }
        }
        onOpenSettings?.let { open -> PrimaryPill("Open Android Auto settings", open, Modifier.padding(top = 24.dp).height(48.dp), wide = true) }
    }
}

/** The page Android Auto offers for its settings, or null where there is none. */
private fun Context.androidAutoSettings(): Intent? = Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(ANDROID_AUTO)
    .takeIf { intent -> intent.resolveActivity(packageManager) != null }
