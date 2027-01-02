package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.toEntity
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.LocalDate
import java.util.Locale

private const val BARBELL = "lift-barbell"
private const val DUMBBELL = "lift-dumbbell"

/** Changing a running workout without touching the plan, over real storage. */
@RunWith(RobolectricTestRunner::class)
class WorkoutChangeViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private lateinit var viewModel: WorkoutViewModel
    private lateinit var workoutId: String

    private val state get() = viewModel.uiState.value
    private val changes get() = viewModel.changes

    @Before
    fun library() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.useDistanceUnit(DistanceUnit.KM)
        movement(
            "lift",
            "Chest Press",
            NewOption(BARBELL, equipmentId("barbell"), WeightConvention.Known.TOTAL_INCL_BAR, 0),
            NewOption(DUMBBELL, equipmentId("dumbbell"), WeightConvention.Known.PER_HAND, 1),
        )
        movement("rows", "Rows", option("rows", "cable", WeightConvention.Known.STACK))
        movement("curls", "Curls", option("curls", "cable", WeightConvention.Known.STACK))
        movement(
            "pullup",
            "Pull-Up",
            option("pullup", "machine", WeightConvention.Known.ASSISTED),
            cooldownSeconds = 150,
        )
        data.awaitWrites()
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun option(
        exerciseId: String,
        equipment: String,
        convention: WeightConvention,
    ) = NewOption("$exerciseId-option", equipmentId(equipment), convention, 0)

    private fun movement(
        id: String,
        name: String,
        vararg options: NewOption,
        cooldownSeconds: Int = 90,
    ) = data.exerciseRepository.saveMovement(
        id,
        name,
        NewExercise(
            muscleIds = listOf(defaultId("chest")),
            cooldownSeconds = cooldownSeconds,
            options = options.toList(),
        ),
    )

    /** An entry of the quick workout, whose id is its exercise's. */
    private fun entry(
        exerciseId: String,
        position: Int,
        sets: Int = 3,
    ) = WorkoutExercise(
        id = exerciseId,
        position = position,
        exerciseId = exerciseId,
        optionId = if (exerciseId == "lift") BARBELL else "$exerciseId-option",
        plannedOptionId = null,
        blockId = null,
        trackingType = TrackingType.Known.REPS_WEIGHT,
        convention = WeightConvention.Known.TOTAL_INCL_BAR,
        sets = List(sets) { WorkoutSet("$exerciseId-$it", it, SetKind.Known.WORKING) },
    )

    private fun quick(vararg exercises: String) {
        workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        exercises.forEachIndexed { position, id -> store.apply(AddExercise(entry(id, position))) }
        show()
    }

    /** "Push" with the press, 8 reps at 60 kg with the barbell, then rows, or without any exercise. */
    private fun planned(exercises: Boolean = true) {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("push-day", "strength", "base"))
        data.insertSessions(sessionRow("push", "strength", "push-day", name = "Push"))
        if (exercises) {
            data.insertBlocks(blockRow("press-block", "strength", "push", "lift"))
            data.insertBlocks(blockRow("rows-block", "strength", "push", "rows", position = 1))
            data.insertSets(
                setRow("press-1", "strength", "press-block"),
                setRow("press-2", "strength", "press-block", position = 1),
                setRow("rows-1", "strength", "rows-block"),
            )
        }
        check(workouts.await { data.planWriter.start("strength", LocalDate.now(data.clock)).await() })
        val run =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            }
        val occurrence =
            dk.rohden.denz.domain.schedule.OccurrenceKey(
                run.id,
                dk.rohden.denz.domain.schedule
                    .SlotKey("base", 0, "push-day"),
                "push",
            )
        workoutId = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        show()
    }

    private fun show() {
        viewModel =
            harness.register(
                "workout",
                WorkoutViewModel(
                    SavedStateHandle(mapOf("workoutId" to workoutId)),
                    store,
                    ClosedWorkouts(store),
                    UndoWindow(ApplicationProvider.getApplicationContext<Context>()),
                    data.exerciseRepository,
                    data.programRepository,
                    WorkoutGymReader(data.gymRepository, GymWeights(data.database, data.preferences, Dispatchers.Main)),
                    HistoryReader(data.database, Dispatchers.Main),
                    workouts.records(),
                    workouts.recovery(),
                    MachineNoteRepository(data.database, data.queue, data.clock),
                    workouts.device,
                    workouts.rest,
                    workouts.notificationPermission,
                    workouts.interactions,
                    data.ids,
                    Dispatchers.Main,
                ),
            )
        data.scope.launch { viewModel.uiState.collect {} }
        harness.awaitTrue { state.loaded && state.exercises.all { it.name != null } }
    }

    /** A finished workout of an hour ago with one completed set of the press. */
    private fun performed(
        optionId: String,
        reps: Int,
        kilograms: Double,
    ) {
        val set =
            WorkoutSet(
                "earlier-set",
                0,
                SetKind.Known.WORKING,
                SetStatus.Known.COMPLETED,
                SetValues(reps, kilograms),
            )
        val convention =
            if (optionId == DUMBBELL) WeightConvention.Known.PER_HAND else WeightConvention.Known.TOTAL_INCL_BAR
        val entry =
            entry("lift", 0)
                .copy(id = "earlier-entry", optionId = optionId, convention = convention, sets = listOf(set))
        val startedAt = data.clock.instant().minus(Duration.ofHours(1))
        val workout =
            activeWorkout(entry).copy(id = "earlier", state = WorkoutState.Known.COMPLETED, startedAt = startedAt)
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(startedAt))
            data.database.workoutDao().insertExercises(listOf(entry.toEntity("earlier", startedAt)))
            data.database.workoutDao().insertSets(listOf(set.toEntity("earlier", entry.id, startedAt)))
        }
    }

    private fun exercise(id: String) = state.exercises.single { it.id == id }

    private fun current() = state.exercises.single { it.id == state.currentExerciseId }

    private fun names() = state.exercises.map { it.name?.full }

    private fun currentSet() = state.exercises.flatMap { it.sets }.single { it.status == SetProgress.CURRENT }

    private fun stored(): dk.rohden.denz.domain.workout.Workout {
        data.awaitWrites()
        return checkNotNull(workouts.stored(workoutId)).toWorkout()
    }

    private fun setDone() {
        val set = currentSet().id
        viewModel.setDone(set)
        harness.awaitTrue { (state.primary as? PrimaryAction.SetDone)?.setId != set }
    }

    private fun log(
        reps: String,
        kilograms: String,
    ) {
        viewModel.values.type(currentSet().id, SetField.REPS, reps, Locale.US)
        viewModel.values.type(currentSet().id, SetField.WEIGHT, kilograms, Locale.US)
        harness.settle()
        setDone()
    }

    private fun plan() = workouts.first(data.programRepository.observeSession("push"))

    @Test
    fun doNowSwapsTheChosenExerciseWithTheCurrentOneAndCanBeUndone() {
        quick("lift", "rows", "curls")

        changes.doNow("curls")

        harness.awaitTrue { state.currentExerciseId == "curls" }
        assertThat(state.exercises.map { it.id }).containsExactly("curls", "rows", "lift")
        assertThat(stored().exercises.map { it.id }).containsExactly("curls", "rows", "lift")

        changes.undo(checkNotNull(state.undo).id)

        harness.awaitTrue { state.currentExerciseId == "lift" }
        assertThat(stored().exercises.map { it.id }).containsExactly("lift", "rows", "curls")
    }

    @Test
    fun doNowLeavesThePartlyDoneExerciseWithItsSets() {
        quick("lift", "rows")
        log("8", "60")

        changes.doNow("rows")

        harness.awaitTrue { state.currentExerciseId == "rows" }
        assertThat(stored().exercise("lift")?.sets?.map { it.status })
            .isEqualTo(listOf(SetStatus.Known.COMPLETED, SetStatus.Known.PENDING, SetStatus.Known.PENDING))
    }

    @Test
    fun changeOffersTheOtherEquipmentMarkedByWhetherTheGymHasIt() {
        data.storedGyms().forEach {
            runBlocking { data.database.gymDao().update(it.copy(deletedAt = MasterDataFixture.NOW)) }
        }
        data.insert(gymRow("central", "Central", everythingAvailable = false))
        data.insert(gymEquipmentRow("central", equipmentId("barbell")))
        quick("lift")

        harness.awaitTrue {
            current()
                .change
                ?.equipment
                ?.singleOrNull()
                ?.available == false
        }

        assertThat(current().name?.full).isEqualTo("Barbell Chest Press")
        assertThat(current().change?.equipment?.map { it.optionId }).isEqualTo(listOf(DUMBBELL))
        assertThat(current().change?.canChange).isEqualTo(true)
        assertThat(current().missingEquipment).isNull()
    }

    @Test
    fun anExerciseWithOneEquipmentOffersNoOther() {
        quick("rows")

        assertThat(current().change?.equipment.orEmpty()).isEmpty()
        assertThat(current().change?.canChange).isEqualTo(true)
    }

    @Test
    fun afterACompletedSetOnlySkippingIsLeft() {
        quick("lift", "rows")
        log("8", "60")

        assertThat(current().change).isEqualTo(ChangeModel(canChange = false))
        changes.switchOption("lift", DUMBBELL)
        changes.replace("lift", "pullup", "pullup-option")
        harness.settle()

        assertThat(stored().exercise("lift")?.optionId).isEqualTo(BARBELL)
        assertThat(stored().exercise("lift")?.exerciseId).isEqualTo("lift")
        assertThat(state.undo).isNull()
    }

    @Test
    fun otherEquipmentBringsItsOwnHistoryAndTheTargetReturnsWithThePlannedOne() {
        performed(DUMBBELL, 8, 26.0)
        planned()
        val before = plan()
        val press = current().id

        changes.switchOption(press, DUMBBELL)

        harness.awaitTrue {
            current().name?.full == "Dumbbell Chest Press" &&
                currentSet().references?.let { it.last != null && it.pb != null } == true
        }
        assertThat(currentSet().references?.target).isNull()
        assertThat(currentSet().references?.last).isEqualTo(SetValues(8, 26.0))
        assertThat(
            currentSet()
                .references
                ?.pb
                ?.main
                ?.value,
        ).isEqualTo(RecordValue(weightKg = 26.0, reps = 8))
        assertThat(currentSet().values).isEqualTo(SetValues(8, 26.0))
        harness.awaitTrue { currentSet().steps[SetField.WEIGHT]?.up != null }
        assertThat(currentSet().steps[SetField.WEIGHT]?.up).isEqualTo(28.0)
        assertThat(stored().exercise(press)?.optionId).isEqualTo(DUMBBELL)
        assertThat(plan()).isEqualTo(before)

        changes.switchOption(press, BARBELL)

        harness.awaitTrue { currentSet().references?.target != null }
        assertThat(currentSet().references?.target).isEqualTo(SetValues(8, 60.0))
        assertThat(currentSet().values).isEqualTo(SetValues(8, 60.0))
    }

    @Test
    fun aNeverDoneCombinationIsFirstTimeAndEmptyUntilTheSwitchIsUndone() {
        planned()
        viewModel.values.type(currentSet().id, SetField.WEIGHT, "62.5", Locale.US)
        harness.settle()

        changes.switchOption(current().id, DUMBBELL)

        harness.awaitTrue { current().firstTime && current().name?.setup == "Dumbbell" }
        assertThat(current().sets.map { it.values }).containsExactly(SetValues(), SetValues())
        assertThat(
            stored()
                .exercises
                .first()
                .sets[0]
                .values,
        ).isEqualTo(SetValues())

        changes.undo(checkNotNull(state.undo).id)

        harness.awaitTrue { current().name?.setup == "Barbell" }
        assertThat(currentSet().values).isEqualTo(SetValues(8, 62.5))
        assertThat(
            stored()
                .exercises
                .first()
                .sets[0]
                .values.weightKg,
        ).isEqualTo(62.5)
    }

    @Test
    fun aCompletedSetEndsTheOfferToUndoAnEquipmentChange() {
        quick("lift")
        changes.switchOption("lift", DUMBBELL)
        harness.awaitTrue { state.undo != null }

        log("8", "26")

        harness.awaitTrue { state.undo == null }
        assertThat(state.undo).isNull()
    }

    @Test
    fun aReplacedExerciseTakesThePlaceWithItsSetsAndCanBeBroughtBack() {
        planned()
        val press = current().id

        changes.replace(press, "pullup", "pullup-option")

        harness.awaitTrue { current().name?.full == "Assisted Machine Pull-Up" }
        assertThat(names()).containsExactly("Assisted Machine Pull-Up", "Cable Rows")
        assertThat(current().id).isEqualTo(press)
        assertThat(current().workingSets).isEqualTo(2)
        val replaced = stored().exercises.first()
        assertThat(replaced.exerciseId).isEqualTo("pullup")
        assertThat(replaced.convention).isEqualTo(WeightConvention.Known.ASSISTED)
        assertThat(replaced.blockId).isNull()
        assertThat(replaced.sets.map { it.targets }.toSet()).isEqualTo(setOf(SetValues()))
        assertThat(replaced.sets.map { it.cooldownSeconds }.toSet()).isEqualTo(setOf(150.0))

        changes.undo(checkNotNull(state.undo).id)

        harness.awaitTrue { current().name?.full == "Barbell Chest Press" }
        assertThat(
            stored()
                .exercises
                .first()
                .sets
                .map { it.targets }
                .toSet(),
        ).isEqualTo(setOf(SetValues(8, 60.0)))
        assertThat(stored().exercises.first().blockId).isEqualTo("press-block")
    }

    @Test
    fun replacingWithTheSameExerciseChangesOnlyItsEquipment() {
        planned()
        val press = current().id

        changes.replace(press, "lift", DUMBBELL)

        harness.awaitTrue { current().name?.full == "Dumbbell Chest Press" }
        assertThat(stored().exercise(press)?.plannedOptionId).isEqualTo(BARBELL)
        changes.switchOption(press, BARBELL)
        harness.awaitTrue { currentSet().values == SetValues(8, 60.0) }
        assertThat(currentSet().references?.target).isEqualTo(SetValues(8, 60.0))
    }

    @Test
    fun anAddedExerciseComesLastWithThreeSets() {
        quick("lift", "rows")

        changes.addExercise("curls", "curls-option")

        harness.awaitTrue { state.exercises.size == 3 && state.exercises.last().name != null }
        assertThat(names()).containsExactly("Barbell Chest Press", "Cable Rows", "Cable Curls")
        assertThat(state.exercises.last().workingSets).isEqualTo(3)
        assertThat(
            stored()
                .exercises
                .last()
                .sets.size,
        ).isEqualTo(3)
        assertThat(stored().exercises.last().position).isEqualTo(2)
        assertThat(stored().exercises.last().convention).isEqualTo(WeightConvention.Known.STACK)
    }

    @Test
    fun anAddedExerciseStartsFromTheLastResult() {
        performed(BARBELL, 6, 70.0)
        quick()

        changes.addExercise("lift", BARBELL)

        harness.awaitTrue { state.exercises.isNotEmpty() && currentSet().values == SetValues(6, 70.0) }
    }

    @Test
    fun aFullWorkoutOffersNoFurtherExercise() {
        workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        repeat(39) { store.apply(AddExercise(entry("rows", it, sets = 1).copy(id = "rows-$it"))) }
        show()
        assertThat(state.canAddExercise).isTrue()

        changes.addExercise("curls", "curls-option")

        harness.awaitTrue { state.exercises.size == 40 }
        assertThat(state.canAddExercise).isFalse()
    }

    @Test
    fun aPlannedSessionWithoutExercisesOffersToAddOne() {
        planned(exercises = false)
        assertThat(state.exercises).isEmpty()
        assertThat(state.canAddExercise).isTrue()

        changes.addExercise("lift", BARBELL)

        harness.awaitTrue { state.currentExerciseId != null }
        assertThat(stored().exercises.single().exerciseId).isEqualTo("lift")
    }

    @Test
    fun oneMoreSetStartsFromTheLastOneAndBecomesCurrent() {
        quick("lift", "rows")
        log("8", "60")
        log("8", "60")
        log("8", "62.5")
        assertThat(state.currentExerciseId).isEqualTo("rows")

        changes.addSet("lift")

        harness.awaitTrue { state.currentExerciseId == "lift" }
        assertThat(current().sets.size).isEqualTo(4)
        assertThat(currentSet().number).isEqualTo(4)
        assertThat(currentSet().values).isEqualTo(SetValues(8, 62.5))
        assertThat(
            stored()
                .exercise("lift")
                ?.sets
                ?.last()
                ?.status,
        ).isEqualTo(SetStatus.Known.PENDING)
    }

    @Test
    fun skippingTheCurrentExerciseMovesOnAndUndoBringsItBack() {
        quick("rows", "curls")

        changes.skipExercise("rows")

        harness.awaitTrue { state.currentExerciseId == "curls" }
        assertThat(exercise("rows").status).isEqualTo(ExerciseStatus.SKIPPED)
        assertThat(
            stored()
                .exercise("rows")
                ?.sets
                ?.map { it.status }
                ?.toSet(),
        ).isEqualTo(setOf(SetStatus.Known.SKIPPED))
        assertThat(state.undo?.subject).isEqualTo("Cable Rows")

        changes.undo(checkNotNull(state.undo).id)

        harness.awaitTrue { state.currentExerciseId == "rows" }
        assertThat(
            stored()
                .exercise("rows")
                ?.sets
                ?.count { it.status == SetStatus.Known.PENDING },
        ).isEqualTo(3)
    }

    @Test
    fun aSkippedSetIsReopenedWithItsValuesAndBecomesCurrent() {
        quick("lift", "rows")
        viewModel.values.type("lift-2", SetField.REPS, "5", Locale.US)
        changes.skipSet("lift-2")
        log("8", "60")
        log("8", "60")
        harness.awaitTrue { state.currentExerciseId == "rows" }
        assertThat(exercise("lift").status).isEqualTo(ExerciseStatus.PARTIAL)

        changes.reopenSet("lift-2")

        harness.awaitTrue { state.currentExerciseId == "lift" }
        assertThat(currentSet().id).isEqualTo("lift-2")
        assertThat(currentSet().values.reps).isEqualTo(5)
        assertThat(stored().set("lift-2")?.status).isEqualTo(SetStatus.Known.PENDING)
    }

    @Test
    fun aPendingSetIsRemovedAndBroughtBackWithWhatWasTypedInIt() {
        quick("lift", "rows")
        viewModel.values.type("lift-0", SetField.REPS, "5", Locale.US)

        changes.removeSet("lift-0")

        harness.awaitTrue { currentSet().id == "lift-1" }
        assertThat(stored().exercise("lift")?.sets?.map { it.id }).isEqualTo(listOf("lift-1", "lift-2"))
        assertThat(state.undo?.subject).isEqualTo("Barbell Chest Press")

        changes.undo(checkNotNull(state.undo).id)

        harness.awaitTrue { currentSet().id == "lift-0" }
        assertThat(stored().exercise("lift")?.sets?.map { it.id }).isEqualTo(listOf("lift-0", "lift-1", "lift-2"))
        assertThat(stored().set("lift-0")?.values?.reps).isEqualTo(5)
    }

    @Test
    fun onlyAPendingSetIsOfferedToBeRemoved() {
        quick("lift")
        log("8", "60")
        changes.skipSet("lift-2")

        harness.awaitTrue { current().sets.last().status == SetProgress.SKIPPED }
        assertThat(current().sets.map { it.canRemove }).containsExactly(false, true, false)
    }

    @Test
    fun changingTheWorkoutLeavesThePlannedSessionAsItWas() {
        planned()
        val before = plan()
        val press = current().id
        val rows = state.exercises[1].id

        changes.switchOption(press, DUMBBELL)
        changes.addExercise("curls", "curls-option")
        harness.awaitTrue { state.exercises.size == 3 }
        changes.doNow(rows)
        changes.skipSet(exercise(press).sets[0].id)
        changes.addSet(rows)
        changes.skipExercise(rows)

        data.awaitWrites()
        assertThat(plan()).isNotNull()
        assertThat(plan()).isEqualTo(before)
    }
}
