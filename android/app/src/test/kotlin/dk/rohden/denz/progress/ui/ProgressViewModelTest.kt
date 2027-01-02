package dk.rohden.denz.progress.ui

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.domain.bodymap.BodyRegion
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.MuscleRef
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.progress.MuscleVolume
import dk.rohden.denz.domain.progress.WeekWindow
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.performedWorkout
import dk.rohden.denz.testing.projectedSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressViewModelTest {
    private val data = MutableStateFlow<ProgressData?>(null)
    private val unit = MutableStateFlow(WeightUnit.KG)
    private val askedFor = mutableListOf<DayOfWeek>()
    private val schedule = MutableStateFlow(homeSchedule())
    private val performed = MutableStateFlow(emptyList<Performed>())
    private val weeks = mutableListOf<WeekWindow>()

    private val viewModel =
        ProgressViewModel(
            data = { firstDay ->
                firstDay.flatMapLatest { day ->
                    askedFor += day
                    flow { data.collect { if (it != null) emit(it) } }
                }
            },
            weightUnit = unit,
            schedule = schedule,
            performedIn = { week ->
                weeks += week
                performed
            },
            computation = EmptyCoroutineContext,
        )

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun volume(
        name: String,
        kilograms: Double,
        sets: Int = 9,
        defaultKey: String? = "muscle." + name.lowercase(),
    ) = MuscleVolume(MuscleRef(name, name, defaultKey), kilograms, sets)

    private fun week(
        vararg muscles: MuscleVolume,
        workouts: Int = 1,
        hasWorkouts: Boolean = true,
    ) = ProgressData(hasWorkouts, workouts, MuscleTotals(muscles.toList()))

    private fun ProgressUiState.thisWeek() = shown.single() as ThisWeekModel

    private fun observed(block: suspend ReceiveTurbine<ProgressUiState>.() -> Unit) =
        runTest {
            viewModel.uiState.test {
                assertThat(awaitItem().shown).isEmpty()
                viewModel.useFirstDayOfWeek(DayOfWeek.MONDAY)
                block()
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun theSectionIsPendingUntilTheDataIsReadAndThenShowsVolumeLevelsAndSets() =
        observed {
            data.value = week(volume("Chest", 4200.0), volume("Triceps", 1050.0))

            val shown = awaitItem().thisWeek()

            assertThat(askedFor).containsExactly(DayOfWeek.MONDAY)
            assertThat(shown.muscles)
                .containsExactly(
                    MuscleRow("Chest", "Chest", "muscle.chest", 4200.0, 9, Emphasis.STRONG),
                    MuscleRow("Triceps", "Triceps", "muscle.triceps", 1050.0, 9, Emphasis.LIGHT),
                )
            assertThat(shown.levels[BodyRegion.CHEST]).isEqualTo(Emphasis.STRONG)
            assertThat(shown.levels[BodyRegion.TRICEPS]).isEqualTo(Emphasis.LIGHT)
            assertThat(shown.weightUnit).isEqualTo(WeightUnit.KG)
        }

    @Test
    fun aGroupWithoutARegionIsListedAndShadesNothing() =
        observed {
            data.value = week(volume("Grip", 500.0, defaultKey = null))

            val shown = awaitItem().thisWeek()

            assertThat(shown.muscles.single().name).isEqualTo("Grip")
            assertThat(BodyRegion.entries.filter { shown.levels[it] != Emphasis.NONE }).isEmpty()
        }

    @Test
    fun changedLogsAndUnitsUpdateWhatIsShownAndADiscardedWeekIsEmpty() =
        observed {
            data.value = week(volume("Chest", 1000.0))
            assertThat(
                awaitItem()
                    .thisWeek()
                    .muscles
                    .single()
                    .volumeKg,
            ).isEqualTo(1000.0)

            data.value = week(volume("Chest", 800.0))
            assertThat(
                awaitItem()
                    .thisWeek()
                    .muscles
                    .single()
                    .volumeKg,
            ).isEqualTo(800.0)

            unit.value = WeightUnit.LB
            assertThat(awaitItem().thisWeek().weightUnit).isEqualTo(WeightUnit.LB)

            data.value = week(workouts = 0)
            val empty = awaitItem().thisWeek()
            assertThat(empty.muscles).isEmpty()
            assertThat(empty.workouts).isEqualTo(0)
        }

    @Test
    fun withNoWorkoutEverThereIsOnlyTheFirstUseMessage() =
        observed {
            data.value = week(workouts = 0, hasWorkouts = false)

            val shown = awaitItem()

            assertThat(shown.firstUse).isTrue()
            assertThat(shown.shown).isEmpty()

            data.value = week(volume("Chest", 100.0))
            assertThat(awaitItem().firstUse).isFalse()
        }

    private fun session(
        name: String,
        day: Int,
        status: SessionStatus,
    ) = projectedSession(name, HOME_TODAY.withDayOfMonth(1).plusDays(day - 1L), status = status)

    // Today is Saturday 2 January, so the Danish week runs from Monday 28 December.
    private val strength =
        arrayOf(
            session("Push", -1, SessionStatus.DONE),
            session("Pull", 1, SessionStatus.DONE),
            session("Legs", 2, SessionStatus.DONE),
            session("Arms", 3, SessionStatus.PLANNED),
        )

    private fun ProgressUiState.strip() = thisWeek().consistency as Consistency.Sessions

    /** The week once its strip is [wanted], past the states in which only some of the inputs have arrived. */
    private suspend fun ReceiveTurbine<ProgressUiState>.awaitStrip(wanted: (Consistency?) -> Boolean): ThisWeekModel {
        var week = awaitItem().thisWeek()
        while (!wanted(week.consistency)) week = awaitItem().thisWeek()
        return week
    }

    private suspend fun ReceiveTurbine<ProgressUiState>.awaitSessions(wanted: (Consistency.Sessions) -> Boolean) =
        awaitStrip { it is Consistency.Sessions && wanted(it) }.consistency as Consistency.Sessions

    @Test
    fun theStripShowsTheWeeksSessionsAndFollowsThePlanAndTheWorkouts() {
        schedule.value = homeSchedule(*strength)
        observed {
            data.value = week(volume("Chest", 100.0))

            val first = awaitSessions { true }
            assertThat(first.done to first.planned).isEqualTo(3 to 4)
            assertThat(first.segments.map { it.status })
                .containsExactly(SessionStatus.DONE, SessionStatus.DONE, SessionStatus.DONE, SessionStatus.PLANNED)
            assertThat(weeks.last().start).isEqualTo(LocalDate.of(2026, 12, 28))

            performed.value =
                listOf(performedWorkout(strength[0], PerformedState.COMPLETED).copy(occurrence = null))
            awaitSessions { it.extra == 1 }

            performed.value = emptyList()
            awaitSessions { it.extra == 0 }

            schedule.value = homeSchedule()
            awaitStrip { it == Consistency.Empty }
        }
    }

    @Test
    fun theStripFollowsTheFirstDayOfTheRegionsWeek() {
        schedule.value = homeSchedule(session("Run", 3, SessionStatus.PLANNED))
        observed {
            data.value = week(volume("Chest", 100.0))
            assertThat(awaitSessions { true }.planned).isEqualTo(1)

            viewModel.useFirstDayOfWeek(DayOfWeek.SUNDAY)

            awaitStrip { it == Consistency.Empty }
            assertThat(weeks.last().start).isEqualTo(LocalDate.of(2026, 12, 27))
        }
    }

    @Test
    fun beforeTheFirstWorkoutThePlannedSessionsAreShownWithoutTheVolume() {
        schedule.value = homeSchedule(session("Push", 3, SessionStatus.PLANNED))
        observed {
            data.value = week(workouts = 0, hasWorkouts = false)

            val shown = awaitItem()

            assertThat(shown.firstUse).isTrue()
            assertThat(shown.thisWeek().showsVolume).isFalse()
            assertThat(shown.strip().planned).isEqualTo(1)
        }
    }

    @Test
    fun aScheduleThatCannotBeReadLeavesTheVolumeWithoutAStrip() =
        runTest {
            val broken =
                ProgressViewModel(
                    data = { flowOf(week(volume("Chest", 100.0))) },
                    weightUnit = unit,
                    schedule = flow { error("unreadable") },
                    performedIn = { performed },
                    computation = EmptyCoroutineContext,
                )
            broken.uiState.test {
                broken.useFirstDayOfWeek(DayOfWeek.MONDAY)
                var state = awaitItem()
                while (state.shown.isEmpty()) state = awaitItem()

                assertThat(state.thisWeek().consistency).isNull()
                assertThat(state.thisWeek().muscles.size).isEqualTo(1)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun theSectionsAreInTheirFixedOrderAndEndBeforeTheFirstPendingOne() {
        val slots = setOf(ProgressSection.GOALS, ProgressSection.BODY, ProgressSection.ACHIEVEMENTS)
        val all = ProgressSection.entries.map { SectionState.Ready(it.name) }
        val withoutSlots =
            ProgressSection.entries.map { if (it in slots) SectionState.Hidden else SectionState.Ready(it.name) }
        val waiting =
            ProgressSection.entries.map {
                if (it == ProgressSection.TRENDS) SectionState.Pending else SectionState.Ready(it.name)
            }

        assertThat(shownSections(all))
            .containsExactly("HIGHLIGHTS", "GOALS", "THIS_WEEK", "TRENDS", "BODY", "FUN", "ACHIEVEMENTS")
        assertThat(shownSections(withoutSlots)).containsExactly("HIGHLIGHTS", "THIS_WEEK", "TRENDS", "FUN")
        assertThat(shownSections(waiting)).containsExactly("HIGHLIGHTS", "GOALS", "THIS_WEEK")
        assertThat(ProgressUiState().sections.size).isEqualTo(ProgressSection.entries.size)
        assertThat(ProgressUiState().shown).isEmpty()
    }
}
