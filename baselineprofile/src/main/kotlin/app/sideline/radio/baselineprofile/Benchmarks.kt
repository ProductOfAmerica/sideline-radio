package app.sideline.radio.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private const val ITERATIONS = 10

/** Each measure with nothing compiled ahead, and with the APK's baseline profile compiled. */
@RunWith(Parameterized::class)
class Benchmarks(private val compilation: CompilationMode) {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldStartup() = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilation,
        startupMode = StartupMode.COLD,
        iterations = ITERATIONS,
        setupBlock = {
            // The first launch after an install also fills the app's caches, so it is not one of those measured.
            if (iteration == 0) coldStartOnLive()
            pressHome()
        },
    ) { startActivityAndWait() }

    @Test
    fun scrollLive() = measureFrames(setUp = { coldStartOnLive() }) { scrollDownAndBack() }

    @Test
    fun openAndClosePlayer() = measureFrames(
        setUp = {
            coldStartOnLive()
            playReplay()
        },
    ) {
        openPlayer()
        closePlayer()
    }

    /** Frame times of [measure], after [setUp] has started the app anew each time: what a listener meets first. */
    private fun measureFrames(setUp: MacrobenchmarkScope.() -> Unit, measure: MacrobenchmarkScope.() -> Unit) = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = compilation,
        iterations = ITERATIONS,
        setupBlock = setUp,
        measureBlock = measure,
    )

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun compilations(): List<CompilationMode> = listOf(CompilationMode.None(), CompilationMode.Partial(BaselineProfileMode.Require))
    }
}
