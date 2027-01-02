package dk.rohden.denz.progress.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.data.progress.TrendData
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.TrendSet
import dk.rohden.denz.domain.records.RecordSetup
import dk.rohden.denz.domain.records.setup
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.testing.TREND_TODAY
import dk.rohden.denz.testing.risingSquat
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.trendData
import dk.rohden.denz.testing.trendSet
import dk.rohden.denz.testing.trendViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class TrendDetailScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val data = MutableStateFlow(trendData(risingSquat()))
    private val units = MutableStateFlow(UnitDefaults(WeightUnit.KG, DistanceUnit.KM))
    private val opened = mutableListOf<String>()
    private var left = 0

    private fun show(shown: TrendData = data.value) {
        data.value = shown
        val viewModel = trendViewModel(data, units = units)
        rule.setContent {
            MatrixHost { TrendRoute(viewModel, onNavigateUp = { left++ }, onOpenLog = { opened += it }) }
        }
        rule.waitForIdle()
    }

    private fun scrollTo(text: String) =
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun chart() = rule.onNodeWithContentDescription("last ", substring = true)

    @Test
    fun theChartIsAnnouncedWithTheWholeTrend() {
        show()

        rule
            .onNodeWithContentDescription(
                "Estimated 1RM, last 6 months, 14 workouts: from 80 to 92.5 kilograms, highest 92.5, lowest 80, " +
                    "2 personal records",
            ).assertIsDisplayed()
    }

    @Test
    fun theSummaryShowsTheLatestValueTheChangeAndTheRecord() {
        show()

        rule.onNodeWithText("Latest: 92.5 kg").assertIsDisplayed()
        rule.onNodeWithText("Change: +12.5 kg").assertIsDisplayed()
        rule.onNodeWithText("Current record: Estimated 1RM 92.5 kg").assertIsDisplayed()
    }

    @Test
    fun aRangeAndMetricCanBePicked() {
        show(trendData(listOf(trendSet(TREND_TODAY.minusMonths(8), 90.0), trendSet(TREND_TODAY, 100.0))))
        rule.onNodeWithText(string(R.string.trend_range_six_months)).assertIsSelected()
        rule.onNodeWithText("Latest: 100 kg").assertIsDisplayed()
        rule.onNodeWithText("Change: +10 kg").assertDoesNotExist()
        rule.onNodeWithText(string(R.string.trend_not_enough)).assertIsDisplayed()

        rule.onNodeWithText(string(R.string.trend_range_one_year)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Change: +10 kg").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.trend_not_enough)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.trend_metric_volume)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(string(R.string.trend_metric_volume)).assertIsSelected()
        rule.onNodeWithContentDescription("Volume, last year", substring = true).assertExists()
    }

    @Test
    fun theValuesAreListedNewestFirstAndOpenTheirWorkout() {
        val first = TREND_TODAY.minusDays(20)
        show(trendData(listOf(trendSet(first, 100.0), trendSet(TREND_TODAY, 105.0))))
        scrollTo("Dec 13, 2026")

        val newest = rule.onNode(hasText("Jan 2, 2027") and hasText("105 kg"))
        val oldest = rule.onNode(hasText("Dec 13, 2026") and hasText("100 kg"))
        assertThat(newest.fetchSemanticsNode().positionInRoot.y)
            .isLessThan(oldest.fetchSemanticsNode().positionInRoot.y)
        newest.assert(hasContentDescription(string(R.string.chart_personal_record)))
        oldest.performClick()

        assertThat(opened).containsExactly(first.toString())
    }

    @Test
    fun aRangeWithoutWorkoutsOffersToShowAll() {
        show(trendData(listOf(trendSet(TREND_TODAY.minusMonths(8), 90.0))))
        rule.onNodeWithText(string(R.string.trend_none_in_range)).assertIsDisplayed()
        rule.onNodeWithContentDescription("last 6 months", substring = true).assertDoesNotExist()

        rule.onNodeWithText(string(R.string.trend_show_all)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(string(R.string.trend_none_in_range)).assertDoesNotExist()
        rule.onNodeWithContentDescription("all time", substring = true).assertExists()
    }

    @Test
    fun anUnknownTrackingTypeSaysSoAndDrawsNoChart() {
        val unknown = TrackingType.Unknown("swim_laps")
        show(
            trendData(
                listOf(trendSet(TREND_TODAY, trackingType = unknown)),
                setup = setup().copy(trackingType = unknown),
            ),
        )

        rule.onNodeWithText(string(R.string.trend_unavailable)).assertIsDisplayed()
        chart().assertDoesNotExist()
        rule.onNodeWithText(string(R.string.trend_range_six_months)).assertDoesNotExist()
    }

    @Test
    fun anUnknownExerciseIsNamedSo() {
        show(trendData(listOf(trendSet(TREND_TODAY, 100.0)), name = null))

        rule.onNodeWithText(string(R.string.progress_unknown_exercise)).assertIsDisplayed()
    }

    private fun family(
        set: TrendSet,
        setup: RecordSetup,
        expected: List<Int>,
        value: String,
    ) {
        data.value = trendData(listOf(set), setup = setup)
        rule.waitForIdle()
        val chips = expected.map { rule.onNodeWithText(string(it)) }
        chips.forEach { it.assertIsDisplayed() }
        chips.first().assertIsSelected()
        scrollTo(value)
        rule.onNode(hasText("Jan 2, 2027") and hasText(value)).assertExists()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(string(expected.first())))
    }

    @Test
    fun eachTrackingTypeHasItsOwnMetricsAndValues() {
        val reps = setup()
        show(trendData(listOf(trendSet(TREND_TODAY, 100.0))))

        fun set(
            type: TrackingType,
            convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
            weight: Double? = null,
            count: Int? = null,
            seconds: Double? = null,
            metres: Double? = null,
        ) = trendSet(TREND_TODAY, weight, count, seconds, metres, type, convention)

        fun tracked(
            type: TrackingType,
            convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
        ) = reps.copy(trackingType = type, convention = convention, threshold = null)

        val lifts = TrackingType.Known.REPS_WEIGHT
        val weighted = WeightConvention.Known.WEIGHTED
        val assisted = WeightConvention.Known.ASSISTED
        family(
            set(lifts, weighted, weight = 20.0, count = 5),
            tracked(lifts, weighted),
            listOf(R.string.trend_metric_top_set, R.string.trend_metric_volume),
            "20 kg",
        )
        family(
            set(lifts, assisted, weight = 30.0, count = 5),
            tracked(lifts, assisted),
            listOf(R.string.trend_metric_least_assistance, R.string.trend_metric_total_reps),
            "30 kg",
        )
        family(
            set(TrackingType.Known.REPS, count = 12),
            tracked(TrackingType.Known.REPS),
            listOf(R.string.trend_metric_most_reps, R.string.trend_metric_total_reps),
            "12 reps",
        )
        family(
            set(TrackingType.Known.DURATION, seconds = 90.0),
            tracked(TrackingType.Known.DURATION),
            listOf(R.string.trend_metric_longest, R.string.trend_metric_total_duration),
            "1:30",
        )
        family(
            set(TrackingType.Known.DISTANCE, metres = 5_000.0),
            tracked(TrackingType.Known.DISTANCE),
            listOf(R.string.trend_metric_longest, R.string.trend_metric_total_distance),
            "5 km",
        )
        family(
            set(TrackingType.Known.DISTANCE_DURATION, seconds = 1500.0, metres = 5_000.0),
            tracked(TrackingType.Known.DISTANCE_DURATION),
            listOf(R.string.trend_metric_longest_distance, R.string.trend_metric_fastest_pace),
            "5 km",
        )
        family(
            set(TrackingType.Known.WEIGHT_DISTANCE, weight = 40.0, metres = 20.0),
            tracked(TrackingType.Known.WEIGHT_DISTANCE),
            listOf(R.string.trend_metric_heaviest, R.string.trend_metric_total_distance),
            "40 kg",
        )
    }

    @Test
    @Config(qualifiers = "da-rDK-w411dp-h891dp-xhdpi")
    fun numbersAndDatesFollowTheRegionAndTheUnitsUpdateInPlace() {
        val day = TREND_TODAY.minusDays(1)
        show(trendData(listOf(trendSet(day, 102.5))))
        rule.onNodeWithText("Latest: 102,5 kg").assertIsDisplayed()
        scrollTo("102,5 kg")
        rule.onNode(hasText("1. jan. 2027") and hasText("102,5 kg")).assertExists()

        units.value = UnitDefaults(WeightUnit.LB, DistanceUnit.KM)
        rule.waitForIdle()

        rule.onNode(hasText("1. jan. 2027") and hasText("226 lb")).assertExists()
        rule.onNode(hasText("kg", substring = true)).assertDoesNotExist()
    }

    // The chart is built off the main thread and answers to touch once it is drawn.
    private fun draw() =
        repeat(5) {
            rule.waitForIdle()
            rule.onRoot().captureToImage()
            Thread.sleep(50)
        }

    @Test
    fun aSidewaysDragOnTheChartInspectsAndAVerticalOneScrolls() {
        show()
        draw()
        val before = chart().fetchSemanticsNode().positionInRoot.y

        chart().performTouchInput {
            down(percentOffset(0.15f, 0.5f))
            repeat(20) { moveBy(percentOffset(0.042f, 0f)) }
        }
        rule.waitUntil(5_000) {
            rule.onRoot().captureToImage()
            rule.onAllNodes(hasText("92.5 kg (Jan 2, 2027)")).fetchSemanticsNodes().isNotEmpty()
        }
        chart().performTouchInput { up() }
        assertThat(opened).isEmpty()
        rule.onNodeWithText("Barbell Squat").assertExists()
        assertThat(chart().fetchSemanticsNode().positionInRoot.y).isEqualTo(before)

        chart().performTouchInput { swipeUp() }
        rule.waitForIdle()

        val after = rule.onAllNodes(hasContentDescription("last 6 months", substring = true))
        after.fetchSemanticsNodes().forEach { assertThat(it.positionInRoot.y).isLessThan(before) }
        assertThat(left).isEqualTo(0)
    }

    private fun everythingIsReachableAtTwiceTheFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        show()
        val list = rule.onNode(hasScrollToNodeAction())

        listOf(
            string(R.string.trend_metric_volume),
            string(R.string.trend_range_all),
            "Latest: 92.5 kg",
            "Current record",
        ).forEach {
            list.performScrollToNode(hasText(it, substring = true))
            rule.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        list.performScrollToNode(hasContentDescription("last 6 months", substring = true))
        chart().assertIsDisplayed()
        list.performScrollToNode(hasText("Aug 25, 2026"))
        rule.onAllNodes(hasText("Aug 25, 2026")).assertCountEquals(1)
    }

    @Test
    fun everythingIsReachableAtTwiceTheFontSizeUpright() = everythingIsReachableAtTwiceTheFontSize()

    @Test
    @Config(qualifiers = "en-rUS-w891dp-h363dp-xhdpi")
    fun everythingIsReachableAtTwiceTheFontSizeOnItsSide() = everythingIsReachableAtTwiceTheFontSize()
}
