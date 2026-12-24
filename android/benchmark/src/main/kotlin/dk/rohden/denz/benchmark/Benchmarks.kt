package dk.rohden.denz.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import org.junit.Rule
import org.junit.Test

private const val STARTUP_ITERATIONS = 10
private const val FRAME_TIMING_ITERATIONS = 5

class StartupBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartToFirstHomeFrame() =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.COLD,
            iterations = STARTUP_ITERATIONS,
            setupBlock = {
                if (iteration == 0) signInWithUnsyncedChanges()
                pressHome()
            },
        ) {
            startActivityAndWait()
        }
}

class FrameTimingBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun navigationAndScrolling() =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = null,
            iterations = FRAME_TIMING_ITERATIONS,
            setupBlock = {
                launchHome()
                requireAppDrawn()
            },
        ) {
            navigationAndScrollJourney()
        }
}
