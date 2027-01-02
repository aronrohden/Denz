package dk.rohden.denz.progress.ui

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.progress.MilestoneMark
import dk.rohden.denz.data.progress.MilestoneStore
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.data.progress.RecentExercise
import dk.rohden.denz.domain.progress.FunPeriod
import dk.rohden.denz.domain.progress.FunTotals
import dk.rohden.denz.domain.progress.MilestoneKind
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.progress.PeriodTotal
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.homeSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import kotlin.coroutines.EmptyCoroutineContext

/** The FUN section and its milestones. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProgressFunViewModelTest {
    private val today = HOME_TODAY
    private val squat = RecordKey("squat", "barbell")
    private val data = MutableStateFlow<ProgressData?>(null)
    private val units = MutableStateFlow(UnitDefaults(WeightUnit.KG, DistanceUnit.KM))
    private val milestones = MilestoneStore(MemoryDataStore())
    private val viewModel = newViewModel()

    private fun newViewModel() =
        ProgressViewModel(
            data = { data.filterNotNull() },
            units = units,
            timelines = { flowOf(emptyMap()) },
            schedule = flowOf(homeSchedule()),
            performedIn = { flowOf(emptyList()) },
            achievementsSince = { flowOf(emptyList()) },
            milestones = milestones,
            computation = EmptyCoroutineContext,
        )

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun observed(block: suspend ReceiveTurbine<ProgressUiState>.() -> Unit) =
        runTest {
            viewModel.uiState.test {
                assertThat(awaitItem().shown).isEmpty()
                viewModel.useFirstDayOfWeek(DayOfWeek.MONDAY)
                block()
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun week(
        workouts: Int = 1,
        hasWorkouts: Boolean = true,
    ) = ProgressData(hasWorkouts, workouts, MuscleTotals())

    private fun withEverything() = week().copy(recent = listOf(RecentExercise(squat, "Barbell Squat", today)))

    private fun totals(
        allTimeKg: Double,
        distanceM: Double = 0.0,
        weekKg: Double = 19_200.0,
    ) = FunTotals(
        week = PeriodTotal(FunPeriod.WEEK, today, Volume(weekKg)),
        month = PeriodTotal(FunPeriod.MONTH, today, Volume(weekKg)),
        allTime = PeriodTotal(FunPeriod.ALL, null, Volume(allTimeKg), distanceM),
    )

    private fun lifted(
        allTimeKg: Double,
        distanceM: Double = 0.0,
    ) = week().copy(totals = totals(allTimeKg, distanceM))

    private suspend fun ReceiveTurbine<ProgressUiState>.awaitFun(wanted: (FunModel) -> Boolean = { true }): FunModel {
        while (true) {
            val totals = awaitItem().shown.filterIsInstance<FunModel>().singleOrNull()
            if (totals != null && wanted(totals)) return totals
        }
    }

    private fun FunModel.volumeMilestone() = milestones.single { it.kind == MilestoneKind.VOLUME }

    private suspend fun ReceiveTurbine<ProgressUiState>.awaitSections(vararg wanted: ProgressSection) {
        var state = awaitItem()
        while (state.shown.map { it.section } != wanted.toList()) state = awaitItem()
    }

    @Test
    fun withHistoryTheSectionsWithoutSlotsEndWithFun() =
        observed {
            data.value = withEverything()

            awaitSections(
                ProgressSection.HIGHLIGHTS,
                ProgressSection.THIS_WEEK,
                ProgressSection.TRENDS,
                ProgressSection.FUN,
            )
        }

    @Test
    fun funShowsTheTotalsWithComparisonsThatStayWhenItIsReopened() {
        var first = emptyList<FunPeriodModel>()
        observed {
            data.value = lifted(152_000.0)

            val shown = awaitFun()
            first = shown.periods

            assertThat(shown.periods.map { it.volume.kilograms }).containsExactly(19_200.0, 19_200.0, 152_000.0)
            assertThat(shown.periods.last().volumeComparison).isNotNull()
            assertThat(shown.showsDistance).isFalse()
            assertThat(shown.milestones.map { it.kind }).containsExactly(MilestoneKind.VOLUME)

            units.value = UnitDefaults(WeightUnit.LB, DistanceUnit.MI)
            val imperial = awaitFun { it.units.weightUnit == WeightUnit.LB }
            assertThat(imperial.periods).isEqualTo(first)
        }
        val reopened = newViewModel()
        runTest {
            reopened.uiState.test {
                reopened.useFirstDayOfWeek(DayOfWeek.MONDAY)
                assertThat(awaitFun().periods).isEqualTo(first)
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun funFollowsTheTotalsAndShowsDistanceOnceThereIsSome() =
        observed {
            data.value = lifted(1_000.0)
            awaitFun()

            data.value = lifted(2_000.0, distanceM = 5_200.0)

            val shown =
                awaitFun {
                    it.periods
                        .last()
                        .volume.kilograms == 2_000.0
                }
            assertThat(shown.showsDistance).isTrue()
            assertThat(shown.milestones.map { it.kind })
                .containsExactly(MilestoneKind.VOLUME, MilestoneKind.DISTANCE)
        }

    @Test
    fun existingHistoryIsRecordedSilently() =
        observed {
            data.value = lifted(300_000.0)

            val shown = awaitFun()

            assertThat(shown.volumeMilestone().last).isEqualTo(250_000.0)
            assertThat(shown.volumeMilestone().next).isEqualTo(500_000.0)
            assertThat(shown.celebrations).isEmpty()
        }

    @Test
    fun aNewMilestoneIsCelebratedOnceAlsoWhenTheTotalDropsAndPassesItAgain() =
        observed {
            data.value = lifted(98_000.0)
            assertThat(awaitFun().celebrations).isEmpty()

            data.value = lifted(101_000.0)

            val card = awaitFun { it.celebrations.isNotEmpty() }.celebrations.single()
            assertThat(card).isEqualTo(MilestoneCardModel(MilestoneKind.VOLUME, 5, 100_000.0))

            viewModel.dismissMilestone(card)
            awaitFun { it.celebrations.isEmpty() }
            data.value = lifted(99_000.0)
            awaitFun {
                it.periods
                    .last()
                    .volume.kilograms == 99_000.0
            }
            data.value = lifted(102_000.0)
            assertThat(
                awaitFun {
                    it.periods
                        .last()
                        .volume.kilograms == 102_000.0
                }.celebrations,
            ).isEmpty()
            cancelAndIgnoreRemainingEvents()
            assertThat(milestones.observe().first()[MilestoneKind.VOLUME]).isEqualTo(MilestoneMark(5, 5))
        }

    @Test
    fun nothingIsRecordedUntilEveryWorkoutIsReadAndFunWaits() =
        observed {
            data.value = week().copy(totals = null)
            assertThat(awaitItem().shown.filterIsInstance<FunModel>()).isEmpty()
            assertThat(milestones.observe().first()).isEqualTo(emptyMap<MilestoneKind, MilestoneMark>())

            data.value = lifted(300_000.0)

            assertThat(awaitFun().celebrations).isEmpty()
        }

    @Test
    fun beforeTheFirstWorkoutFunIsHiddenAndTheFirstMilestoneIsStillCelebrated() =
        observed {
            data.value = week(workouts = 0, hasWorkouts = false)
            assertThat(awaitItem().shown.filterIsInstance<FunModel>()).isEmpty()

            data.value = lifted(1_200.0)

            assertThat(awaitFun { it.celebrations.isNotEmpty() }.celebrations.single().threshold).isEqualTo(1_000.0)
        }
}
