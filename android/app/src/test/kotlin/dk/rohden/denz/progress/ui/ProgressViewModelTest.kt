package dk.rohden.denz.progress.ui

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.progress.Lately
import dk.rohden.denz.data.progress.MilestoneStore
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.data.progress.RecentAchievement
import dk.rohden.denz.data.progress.RecentExercise
import dk.rohden.denz.domain.bodymap.BodyRegion
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.MuscleRef
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.progress.MuscleVolume
import dk.rohden.denz.domain.progress.ProgressLink
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.progress.WeekWindow
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordSet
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
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.performedWorkout
import dk.rohden.denz.testing.projectedSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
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
import java.time.ZoneOffset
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
    private val achievements = MutableStateFlow(emptyList<RecentAchievement>())
    private val askedSince = mutableListOf<LocalDate>()
    private val milestones = MilestoneStore(MemoryDataStore())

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
            achievementsSince = { since ->
                askedSince += since
                achievements
            },
            milestones = milestones,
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
                    achievementsSince = { achievements },
                    milestones = milestones,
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

    private val today = HOME_TODAY

    /** A workout [daysAgo] with one set, which is called after it. */
    private fun squatSet(
        daysAgo: Int,
        weightKg: Double,
    ): RecordSet {
        val startedAt = today.minusDays(daysAgo.toLong()).atTime(12, 0).toInstant(ZoneOffset.UTC)
        return recordSet(0, 5, weightKg)
            .copy(setId = "$daysAgo", workoutId = "$daysAgo", startedAt = startedAt, completedAt = startedAt)
    }

    private fun squatTimeline(vararg sets: RecordSet) = squat to RecordTimeline.fold(squat, sets.toList(), setup())

    private fun lately(
        vararg sets: RecordSet,
        names: Map<RecordKey, String?> = mapOf(squat to "Barbell Squat"),
    ) = week(volume("Chest", 100.0)).copy(
        lately =
            Lately(
                today,
                sets
                    .associate { it.workoutId to LocalDate.ofInstant(it.startedAt, ZoneOffset.UTC) }
                    .filterValues { it > today.minusDays(30) },
                names,
            ),
    )

    private fun ProgressUiState.highlights() = shown.filterIsInstance<HighlightsModel>().singleOrNull()

    private suspend fun ReceiveTurbine<ProgressUiState>.awaitHighlights(
        wanted: (HighlightsModel) -> Boolean,
    ): HighlightsModel {
        while (true) {
            val highlights = awaitItem().highlights()
            if (highlights != null && wanted(highlights)) return highlights
        }
    }

    private fun HighlightsModel.heaviest() =
        entries.filterIsInstance<HighlightEntry.Record>().filter { it.record.type == RecordType.HEAVIEST }

    @Test
    fun aRecentRecordIsHighlightedWithItsNameDateAndTrend() {
        val sets = arrayOf(squatSet(40, 80.0), squatSet(3, 85.0))
        timelines.value = mapOf(squatTimeline(*sets))
        observed {
            data.value = lately(*sets)

            val highlight = awaitHighlights { it.entries.isNotEmpty() }.heaviest().single()

            assertThat(highlight.name).isEqualTo("Barbell Squat")
            assertThat(highlight.record.value.weightKg).isEqualTo(85.0)
            assertThat(highlight.date).isEqualTo(today.minusDays(3))
            assertThat(highlight.link).isEqualTo(ProgressLink.Trend(squat, TrendMetric.TOP_SET, "3"))
            assertThat(askedKeys.last()).isEqualTo(setOf(squat))
            assertThat(askedSince.last()).isEqualTo(today.minusDays(29))
        }
    }

    @Test
    fun highlightsFollowAnEditedLog() {
        val sets = arrayOf(squatSet(40, 80.0), squatSet(3, 105.0))
        timelines.value = mapOf(squatTimeline(*sets))
        observed {
            data.value = lately(*sets)
            awaitHighlights {
                it
                    .heaviest()
                    .singleOrNull()
                    ?.record
                    ?.value
                    ?.weightKg == 105.0
            }

            timelines.value = mapOf(squatTimeline(sets[0], sets[1].copy(weightKg = 100.0)))
            awaitHighlights {
                it
                    .heaviest()
                    .singleOrNull()
                    ?.record
                    ?.value
                    ?.weightKg == 100.0
            }

            timelines.value = mapOf(squatTimeline(sets[0], sets[1].copy(weightKg = 70.0)))
            awaitHighlights { it.entries.isEmpty() }
        }
    }

    @Test
    fun anOlderRecordLeavesHighlightsEmptyAndHistoryStaysInOrder() {
        val sets = arrayOf(squatSet(60, 80.0), squatSet(31, 85.0))
        timelines.value = mapOf(squatTimeline(*sets))
        observed {
            data.value = lately(*sets).copy(recent = listOf(RecentExercise(squat, "Barbell Squat", today)))

            val shown =
                awaitSections(
                    ProgressSection.HIGHLIGHTS,
                    ProgressSection.THIS_WEEK,
                    ProgressSection.TRENDS,
                    ProgressSection.FUN,
                )

            assertThat(shown.highlights()?.entries).isEqualTo(emptyList<HighlightEntry>())
        }
    }

    @Test
    fun highlightsAndWhatIsBelowThemWaitForTheRecordsOfTheRecentDays() {
        val sets = arrayOf(squatSet(40, 80.0), squatSet(3, 85.0))
        timelines.value = null
        observed {
            data.value = lately(*sets)
            expectNoEvents()

            timelines.value = mapOf(squatTimeline(*sets))

            assertThat(awaitHighlights { true }.heaviest().size).isEqualTo(1)
        }
    }

    @Test
    fun achievementsAreListedWithTheRecordsAndAloneAreRecordsOnly() {
        val sets = arrayOf(squatSet(40, 80.0), squatSet(4, 85.0))
        timelines.value = mapOf(squatTimeline(*sets))
        observed {
            data.value = lately(*sets)
            assertThat(awaitHighlights { true }.entries.filterIsInstance<HighlightEntry.Achievement>()).isEmpty()

            val link = ProgressLink.LogDetail("one")
            val earnedAt = today.minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)
            achievements.value = listOf(RecentAchievement("first", "First 100", "medal", earnedAt, link))

            val mixed = awaitHighlights { it.entries.any { entry -> entry is HighlightEntry.Achievement } }
            assertThat(mixed.entries.first())
                .isEqualTo(HighlightEntry.Achievement("First 100", earnedAt, link))
            assertThat(mixed.entries[1]).isInstanceOf<HighlightEntry.Record>()
        }
    }

    @Test
    fun recordsThatCannotBeReadHideHighlightsWithoutHoldingBackTheRest() =
        runTest {
            val broken =
                ProgressViewModel(
                    data = { flowOf(lately(squatSet(3, 85.0))) },
                    units = units,
                    timelines = { flow { error("unreadable") } },
                    schedule = schedule,
                    performedIn = { performed },
                    achievementsSince = { flow { error("unreadable") } },
                    milestones = milestones,
                    computation = EmptyCoroutineContext,
                )
            broken.uiState.test {
                broken.useFirstDayOfWeek(DayOfWeek.MONDAY)
                var state = awaitItem()
                while (state.shown.isEmpty()) state = awaitItem()

                assertThat(state.highlights()).isNull()
                assertThat(state.shown.first()).isInstanceOf<ThisWeekModel>()
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun slot(isShown: Flow<Boolean> = flowOf(true)) = ProgressSlot(isShown) {}

    private suspend fun ReceiveTurbine<ProgressUiState>.awaitSections(
        vararg wanted: ProgressSection,
    ): ProgressUiState {
        var state = awaitItem()
        while (state.shown.map { it.section } != wanted.toList()) state = awaitItem()
        return state
    }

    private fun withEverything() = recent(RecentExercise(squat, "Barbell Squat", today))

    @Test
    fun providedSlotsTakeTheirPlacesInTheOrder() {
        viewModel.useSlots(ProgressSlots(goals = slot(), body = slot(), achievementsEntry = slot()))
        observed {
            data.value = withEverything()

            awaitSections(
                ProgressSection.HIGHLIGHTS,
                ProgressSection.GOALS,
                ProgressSection.THIS_WEEK,
                ProgressSection.TRENDS,
                ProgressSection.BODY,
                ProgressSection.FUN,
                ProgressSection.ACHIEVEMENTS,
            )
        }
    }

    @Test
    fun aSlotThatShowsNothingIsHiddenAndFollowsAChange() {
        val hasGoals = MutableStateFlow(false)
        viewModel.useSlots(ProgressSlots(goals = slot(hasGoals)))
        observed {
            data.value = withEverything()
            awaitSections(
                ProgressSection.HIGHLIGHTS,
                ProgressSection.THIS_WEEK,
                ProgressSection.TRENDS,
                ProgressSection.FUN,
            )

            hasGoals.value = true

            awaitSections(
                ProgressSection.HIGHLIGHTS,
                ProgressSection.GOALS,
                ProgressSection.THIS_WEEK,
                ProgressSection.TRENDS,
                ProgressSection.FUN,
            )
        }
    }

    @Test
    fun aSlowSlotIsAddedBelowWhatIsShownAndNothingMoves() {
        val hasBody = MutableSharedFlow<Boolean>()
        val slots = ProgressSlots(body = slot(hasBody), achievementsEntry = slot())
        viewModel.useSlots(slots)
        observed {
            data.value = withEverything()
            var before =
                awaitSections(
                    ProgressSection.HIGHLIGHTS,
                    ProgressSection.THIS_WEEK,
                    ProgressSection.TRENDS,
                )
            // FUN is worked out behind the waiting slot, which changes nothing that is shown.
            while (before.sections[ProgressSection.FUN.ordinal] !is SectionState.Ready) before = awaitItem()
            expectNoEvents()

            hasBody.emit(true)

            val after =
                awaitSections(
                    ProgressSection.HIGHLIGHTS,
                    ProgressSection.THIS_WEEK,
                    ProgressSection.TRENDS,
                    ProgressSection.BODY,
                    ProgressSection.FUN,
                    ProgressSection.ACHIEVEMENTS,
                )
            assertThat(after.shown.take(before.shown.size)).isEqualTo(before.shown)
        }
    }

    @Test
    fun aSlotThatFailsIsHidden() {
        viewModel.useSlots(ProgressSlots(goals = slot(flow { error("unreadable") })))
        observed {
            data.value = withEverything()

            awaitSections(
                ProgressSection.HIGHLIGHTS,
                ProgressSection.THIS_WEEK,
                ProgressSection.TRENDS,
                ProgressSection.FUN,
            )
        }
    }
}
