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
import dk.rohden.denz.data.progress.RecentExercise
import dk.rohden.denz.domain.bodymap.BodyRegion
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.MuscleRef
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.progress.MuscleVolume
import dk.rohden.denz.domain.progress.WeekWindow
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.recordSet
import dk.rohden.denz.domain.records.setup
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.performedWorkout
import dk.rohden.denz.testing.projectedSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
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
    private val units = MutableStateFlow(UnitDefaults(WeightUnit.KG, DistanceUnit.KM))
    private val timelines = MutableStateFlow<Map<RecordKey, RecordTimeline>?>(emptyMap())
    private val askedKeys = mutableListOf<Set<RecordKey>>()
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
            units = units,
            timelines = { keys ->
                askedKeys += keys
                timelines.filterNotNull()
            },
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

    private fun ProgressUiState.thisWeek() = shown.filterIsInstance<ThisWeekModel>().single()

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
            suspend fun awaitWeek(wanted: (ThisWeekModel) -> Boolean): ThisWeekModel {
                var shown = awaitItem().thisWeek()
                while (!wanted(shown)) shown = awaitItem().thisWeek()
                return shown
            }
            data.value = week(volume("Chest", 1000.0))
            awaitWeek { it.muscles.single().volumeKg == 1000.0 }

            data.value = week(volume("Chest", 800.0))
            awaitWeek { it.muscles.single().volumeKg == 800.0 }

            units.value = UnitDefaults(WeightUnit.LB, DistanceUnit.KM)
            awaitWeek { it.weightUnit == WeightUnit.LB }

            data.value = week(workouts = 0)
            assertThat(awaitWeek { it.muscles.isEmpty() }.workouts).isEqualTo(0)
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
                    units = units,
                    timelines = { flowOf(emptyMap()) },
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

    private val squat = RecordKey("squat", "barbell")
    private val dumbbell = RecordKey("press", "dumbbell")

    private fun recent(vararg exercises: RecentExercise) =
        week(volume("Chest", 100.0)).copy(recent = exercises.toList())

    private fun ProgressUiState.trends() = shown.filterIsInstance<TrendsModel>().singleOrNull()

    private suspend fun ReceiveTurbine<ProgressUiState>.awaitTrends(wanted: (TrendsModel) -> Boolean): TrendsModel {
        while (true) {
            val trends = awaitItem().trends()
            if (trends != null && wanted(trends)) return trends
        }
    }

    @Test
    fun trendsListsTheRecentOnesWithTheirMainRecordAndDateInOrder() {
        timelines.value =
            mapOf(
                squat to RecordTimeline.fold(squat, listOf(recordSet(1, 5, 100.0), recordSet(2, 5, 105.0)), setup()),
                dumbbell to
                    RecordTimeline.fold(dumbbell, emptyList(), setup(convention = WeightConvention.Known.PER_HAND)),
            )
        observed {
            data.value =
                recent(
                    RecentExercise(squat, "Barbell Squat", HOME_TODAY.minusDays(1)),
                    RecentExercise(dumbbell, "Dumbbell Chest Press", HOME_TODAY.minusDays(7)),
                )

            val trends = awaitTrends { it.rows.size == 2 }

            assertThat(trends.rows.map { it.name }).containsExactly("Barbell Squat", "Dumbbell Chest Press")
            assertThat(trends.rows.map { it.lastTrained })
                .containsExactly(HOME_TODAY.minusDays(1), HOME_TODAY.minusDays(7))
            assertThat(
                trends.rows[0]
                    .record
                    ?.value
                    ?.weightKg,
            ).isEqualTo(105.0)
            assertThat(trends.rows[0].record?.type).isEqualTo(RecordType.HEAVIEST)
            assertThat(trends.rows[1].record).isNull()
            assertThat(trends.rows[1].convention).isEqualTo(WeightConvention.Known.PER_HAND)
            assertThat(askedKeys.last()).isEqualTo(setOf(squat, dumbbell))
            assertThat(trends.units.weightUnit).isEqualTo(WeightUnit.KG)
        }
    }

    @Test
    fun trendsWaitsForItsRecordsWithoutHoldingBackThisWeek() {
        timelines.value = null
        observed {
            data.value = recent(RecentExercise(squat, "Barbell Squat", HOME_TODAY))

            val waiting = awaitItem()
            assertThat(waiting.thisWeek().muscles.size).isEqualTo(1)
            assertThat(waiting.trends()).isNull()

            timelines.value = emptyMap()
            assertThat(awaitTrends { true }.rows.single().record).isNull()
        }
    }

    @Test
    fun trendsIsPendingUntilEnoughIsReadAndHiddenBeforeTheFirstWorkout() {
        observed {
            data.value = week(volume("Chest", 100.0)).copy(recent = null)
            assertThat(awaitItem().trends()).isNull()

            data.value = week(workouts = 0, hasWorkouts = false)
            assertThat(awaitItem().trends()).isNull()

            data.value = recent()
            assertThat(awaitTrends { true }.rows).isEmpty()
        }
    }
}
