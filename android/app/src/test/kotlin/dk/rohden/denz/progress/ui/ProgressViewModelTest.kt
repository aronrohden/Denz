package dk.rohden.denz.progress.ui

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.domain.bodymap.BodyRegion
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.progress.MuscleRef
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.progress.MuscleVolume
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressViewModelTest {
    private val data = MutableStateFlow<ProgressData?>(null)
    private val unit = MutableStateFlow(WeightUnit.KG)
    private val askedFor = mutableListOf<DayOfWeek>()

    private val viewModel =
        ProgressViewModel(
            data = { firstDay ->
                firstDay.flatMapLatest { day ->
                    askedFor += day
                    flow { data.collect { if (it != null) emit(it) } }
                }
            },
            weightUnit = unit,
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
