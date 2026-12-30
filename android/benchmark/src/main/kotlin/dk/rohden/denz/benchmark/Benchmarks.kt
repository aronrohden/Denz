package dk.rohden.denz.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import org.junit.Rule
import org.junit.Test

private const val STARTUP_ITERATIONS = 10
private const val FRAME_TIMING_ITERATIONS = 5
private const val FIRST_CONTENT_ITERATIONS = 10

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
                if (iteration == 0) {
                    // Without what earlier classes left behind, such as the large program.
                    clearApp()
                    signInWithUnsyncedChanges()
                }
                pressHome()
            },
        ) {
            startActivityAndWait()
        }
}

// A class of its own, so that ci/compare-benchmarks.mjs keeps comparing StartupBenchmark against its baseline.
class FreshInstallStartupBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    // The first start imports the whole default content, in the background.
    @Test
    fun coldStartOfAFreshInstallToFirstHomeFrame() =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.COLD,
            iterations = STARTUP_ITERATIONS,
            setupBlock = {
                pressHome()
                clearApp()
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
                ensureTwentyGyms()
            },
        ) {
            navigationAndScrollJourney()
        }
}

// The large program's frames, apart from the navigation journey so that each has its own result and baseline.
class LargeProgramFrameTimingBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun openScrollAndDragALargeProgram() =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = null,
            iterations = FRAME_TIMING_ITERATIONS,
            setupBlock = {
                if (iteration == 0) clearApp()
                launchHome()
                requireAppDrawn()
                if (iteration == 0) ensureLargeProgram()
                useRefuseRecoveryMode()
            },
        ) {
            programsJourney()
        }
}

class CalendarFrameTimingBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun swipeMonthsScrollTheListAndPreviewASession() =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = null,
            iterations = FRAME_TIMING_ITERATIONS,
            setupBlock = {
                if (iteration == 0) clearApp()
                launchHome()
                requireAppDrawn()
                if (iteration == 0) ensureCalendarPrograms()
            },
        ) {
            calendarJourney()
        }
}

@OptIn(ExperimentalMetricApi::class)
class CalendarFirstContentBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    // The section is traced by this package, not by the app.
    @Test
    fun openTheCalendarForTheFirstTimeAfterAStart() =
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics =
                listOf(
                    TraceSectionMetric(
                        CALENDAR_FIRST_CONTENT_SECTION,
                        TraceSectionMetric.Mode.First,
                        targetPackageOnly = false,
                    ),
                ),
            compilationMode = CompilationMode.Partial(),
            startupMode = null,
            iterations = FIRST_CONTENT_ITERATIONS,
            setupBlock = {
                if (iteration == 0) {
                    clearApp()
                    launchHome()
                    ensureCalendarPrograms()
                }
                killProcess()
                launchHome()
                requireAppDrawn()
            },
        ) {
            openCalendar()
        }
}
