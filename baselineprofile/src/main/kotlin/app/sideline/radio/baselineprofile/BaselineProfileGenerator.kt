package app.sideline.radio.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Writes the baseline profile and the startup profile that :app's release and share builds carry. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    // Short output names: Gradle pulls each file into baselineprofile/build, and Windows caps a path at 260 characters.

    /** A cold start, which alone orders the DEX files: it is in the startup profile as well as the baseline one. */
    @Test
    fun startup() = rule.collect(packageName = TARGET_PACKAGE, outputFilePrefix = "startup", includeInStartupProfile = true) { coldStartOnLive() }

    @Test
    fun listening() = rule.collect(packageName = TARGET_PACKAGE, outputFilePrefix = "listening") {
        coldStartOnLive()
        scrollDownAndBack()
        browseUpcoming()
        searchForSchool()
        browseListen()
        playReplay()
        openPlayer()
        seekInPlayer()
        scrollPlayer()
        closePlayer()
        dragPlayerOpenAndShut()
    }
}
