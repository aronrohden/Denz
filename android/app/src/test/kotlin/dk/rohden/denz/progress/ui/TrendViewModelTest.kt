package dk.rohden.denz.progress.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.progress.TrendData
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.progress.TrendRange
import dk.rohden.denz.domain.records.setup
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.SQUAT
import dk.rohden.denz.testing.TREND_TODAY
import dk.rohden.denz.testing.trendData
import dk.rohden.denz.testing.trendSet
import dk.rohden.denz.testing.trendViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrendViewModelTest {
    private val data = MutableStateFlow<TrendData?>(null)
    private val units = MutableStateFlow(UnitDefaults(WeightUnit.KG, DistanceUnit.KM))

    private val recent = trendSet(TREND_TODAY.minusDays(10), 105.0)
    private val older = trendSet(TREND_TODAY.minusDays(40), 100.0)
    private val lastYear = trendSet(TREND_TODAY.minusMonths(8), 95.0)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun saved(vararg extra: Pair<String, String>) =
        SavedStateHandle(mapOf("exerciseId" to SQUAT.exerciseId, "optionId" to SQUAT.optionId, *extra))

    private fun observed(
        saved: SavedStateHandle = saved(),
        block: suspend ReceiveTurbine<TrendUiState>.(TrendViewModel) -> Unit,
    ) = runTest {
        val viewModel = trendViewModel(data.filterNotNull(), saved, units)
        viewModel.uiState.test {
            if (data.value == null) assertThat(awaitItem().loaded).isFalse()
            block(viewModel)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun TrendUiState.values() = points.map { it.value }

    @Test
    fun theFirstMetricAndSixMonthsAreShownFirstAndBothCanBeChanged() =
        observed { viewModel ->
            data.value = trendData(listOf(lastYear, older, recent))

            val first = awaitItem()
            assertThat(first.metrics)
                .containsExactly(TrendMetric.ESTIMATED_1RM, TrendMetric.TOP_SET, TrendMetric.VOLUME)
            assertThat(first.metric).isEqualTo(TrendMetric.ESTIMATED_1RM)
            assertThat(first.range).isEqualTo(TrendRange.SIX_MONTHS)
            assertThat(first.values()).containsExactly(100.0, 105.0)
            assertThat(first.summary?.change).isEqualTo(5.0)
            assertThat(first.summary?.latest).isEqualTo(105.0)

            viewModel.selectRange(TrendRange.ONE_YEAR)
            val year = awaitItem()
            assertThat(year.values()).containsExactly(95.0, 100.0, 105.0)
            assertThat(year.summary?.change).isEqualTo(10.0)

            viewModel.selectMetric(TrendMetric.VOLUME)
            val volume = awaitItem()
            assertThat(volume.metric).isEqualTo(TrendMetric.VOLUME)
            assertThat(volume.points.none { it.isRecord }).isTrue()
        }

    @Test
    fun theChoicesSurviveInTheSavedState() {
        val saved = saved()
        observed(saved) { viewModel ->
            data.value = trendData(listOf(older, recent))
            awaitItem()
            viewModel.selectRange(TrendRange.ONE_MONTH)
            awaitItem()
            viewModel.selectMetric(TrendMetric.TOP_SET)
            awaitItem()
        }
        observed(saved) {
            val restored = awaitItem()
            assertThat(restored.range).isEqualTo(TrendRange.ONE_MONTH)
            assertThat(restored.metric).isEqualTo(TrendMetric.TOP_SET)
        }
    }

    @Test
    fun aMetricAndWorkoutFromALinkChooseTheMetricAndMarkTheRecordsDate() =
        observed(saved("metric" to "TOP_SET", "focusWorkoutId" to recent.set.workoutId)) {
            data.value = trendData(listOf(older, recent))

            val shown = awaitItem()

            assertThat(shown.metric).isEqualTo(TrendMetric.TOP_SET)
            assertThat(shown.focusedDate).isEqualTo(TREND_TODAY.minusDays(10))
            assertThat(shown.points.last().isRecord).isTrue()
        }

    @Test
    fun aRangeWithoutWorkoutsTellsThatThereAreOlderOnes() =
        observed { viewModel ->
            data.value = trendData(listOf(lastYear))

            val empty = awaitItem()
            assertThat(empty.points).isEmpty()
            assertThat(empty.hasOtherPoints).isTrue()

            viewModel.selectRange(TrendRange.ALL)
            val all = awaitItem()
            assertThat(all.values()).containsExactly(95.0)
            assertThat(all.hasOtherPoints).isFalse()
        }

    @Test
    fun anUnknownTrackingTypeHasNoMetrics() =
        observed {
            val unknown = TrackingType.Unknown("swim_laps")
            data.value =
                trendData(
                    listOf(trendSet(TREND_TODAY, trackingType = unknown)),
                    setup = setup().copy(trackingType = unknown),
                )

            val shown = awaitItem()

            assertThat(shown.loaded).isTrue()
            assertThat(shown.metrics).isEmpty()
            assertThat(shown.metric).isNull()
        }

    @Test
    fun changedLogsAndUnitsUpdateWhatIsShown() =
        observed {
            data.value = trendData(listOf(older, recent))
            awaitItem()

            data.value = trendData(listOf(older, trendSet(TREND_TODAY.minusDays(10), 100.0)))
            val corrected = awaitItem()
            assertThat(corrected.values()).containsExactly(100.0, 100.0)
            assertThat(corrected.points.any { it.isRecord }).isFalse()

            units.value = UnitDefaults(WeightUnit.LB, DistanceUnit.KM)
            assertThat(awaitItem().units.weightUnit).isEqualTo(WeightUnit.LB)
        }

    @Test
    fun anUnknownExerciseKeepsItsTrend() =
        observed {
            data.value = trendData(listOf(recent), name = null)

            val shown = awaitItem()

            assertThat(shown.name).isNull()
            assertThat(shown.values()).containsExactly(105.0)
        }
}
