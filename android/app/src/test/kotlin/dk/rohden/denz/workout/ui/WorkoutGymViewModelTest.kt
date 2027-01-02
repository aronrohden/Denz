package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isCloseTo
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.designsystem.setInputText
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.PlateLoad
import dk.rohden.denz.domain.gym.PlateResult
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymPlateRow
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

private val DANISH = Locale.forLanguageTag("da-DK")

/** The gym of a workout, stepping and typing its values, plates and missing equipment, over real gyms. */
@RunWith(RobolectricTestRunner::class)
class WorkoutGymViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private lateinit var viewModel: WorkoutViewModel
    private lateinit var workoutId: String
    private var savedState = SavedStateHandle()

    private val state get() = viewModel.uiState.value
    private val exercise get() = state.exercises.first()

    @After
    fun close() {
        harness.close()
        data.close()
    }

    /** A configured gym with the equipment [has], with unlimited plates unless [plateGrams] are given. */
    private fun addGym(
        id: String,
        name: String,
        vararg has: String,
        range: Triple<Double, Double, Double>? = null,
        plateGrams: List<Int> = emptyList(),
        order: Long = 0,
    ) {
        val gym = gymRow(id, name, everythingAvailable = false, createdAt = MasterDataFixture.NOW.plusSeconds(order))
        data.insert(gym.copy(platesUnlimited = plateGrams.isEmpty()))
        has.forEach { slug ->
            val row = gymEquipmentRow(id, equipmentId(slug))
            data.insert(
                if (range == null) {
                    row
                } else {
                    row.copy(rangeFromKg = range.first, rangeToKg = range.second, rangeStepKg = range.third)
                },
            )
        }
        plateGrams.forEach { data.insert(gymPlateRow(id, it, pairs = 4)) }
    }

    /** A quick workout with one exercise whose options use [equipment] in order; the first is the current one. */
    private fun start(
        vararg equipment: Pair<String, WeightConvention.Known>,
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
        sets: Int = 2,
        unit: WeightUnit = WeightUnit.KG,
    ) {
        data.seed()
        // The seeded "My gym" goes, so that the only gyms are the test's own.
        data.storedGyms().filter { it.name == "My gym" }.forEach {
            runBlocking { data.database.gymDao().update(it.copy(deletedAt = MasterDataFixture.NOW)) }
        }
        data.useWeightUnit(unit)
        data.useDistanceUnit(DistanceUnit.KM)
        data.exerciseRepository.saveMovement(
            "lift",
            "Pulldown",
            NewExercise(
                muscleIds = listOf(defaultId("chest")),
                options =
                    equipment.mapIndexed { index, (slug, convention) ->
                        NewOption("option-$slug", equipmentId(slug), convention, index)
                    },
            ),
        )
        data.awaitWrites()
        workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        val (first, convention) = equipment.first()
        store.apply(
            AddExercise(
                WorkoutExercise(
                    id = "added",
                    position = 0,
                    exerciseId = "lift",
                    optionId = "option-$first",
                    plannedOptionId = null,
                    blockId = null,
                    trackingType = trackingType,
                    convention = convention,
                    sets = List(sets) { WorkoutSet("added-$it", it, SetKind.Known.WORKING) },
                ),
            ),
        )
        show()
    }

    private fun barbell() = "barbell" to WeightConvention.Known.TOTAL_INCL_BAR

    private fun dumbbell() = "dumbbell" to WeightConvention.Known.PER_HAND

    private fun machine() = "machine" to WeightConvention.Known.STACK

    private fun cable() = "cable" to WeightConvention.Known.STACK

    private fun show(key: String = "workout") {
        if (savedState.get<String>("workoutId") == null) savedState["workoutId"] = workoutId
        viewModel =
            harness.register(
                key,
                WorkoutViewModel(
                    savedState,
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
        harness.awaitTrue { state.exercises.isNotEmpty() && state.exercises.first().name != null }
    }

    private fun currentSet() = state.exercises.flatMap { it.sets }.single { it.status == SetProgress.CURRENT }

    private fun storedWorkout() = checkNotNull(workouts.stored(workoutId)).toWorkout()

    private fun storedSets() = storedWorkout().exercises.flatMap { it.sets }

    private fun type(
        text: String,
        field: SetField = SetField.WEIGHT,
        locale: Locale = Locale.US,
    ) {
        viewModel.values.type(currentSet().id, field, text, locale)
        harness.settle()
    }

    private fun step(
        up: Boolean = true,
        field: SetField = SetField.WEIGHT,
    ) {
        viewModel.values.step(currentSet().id, field, up)
    }

    private fun awaitWeight(kilograms: Double) =
        harness.awaitTrue { currentSet().values.weightKg?.let { kotlin.math.abs(it - kilograms) < 0.001 } == true }

    private fun awaitStoredWeight(kilograms: Double) {
        data.awaitWrites()
        harness.awaitTrue { storedSets()[0].values.weightKg != null }
        assertThat(storedSets()[0].values.weightKg).isNotNull().isCloseTo(kilograms, 0.001)
    }

    private fun awaitButtons() = harness.awaitTrue { currentSet().steps[SetField.WEIGHT] != null }

    @Test
    fun theDefaultGymIsPresetAndItsNameIsStored() {
        addGym("home", "Home", "barbell", order = 1)
        addGym("central", "Central", "barbell")
        start(barbell())

        harness.awaitTrue { state.gym.name == "Central" }

        assertThat(state.gym.selectedId).isEqualTo("central")
        assertThat(state.gym.choices.map { it.name }).containsExactly("Central", "Home")
        data.awaitWrites()
        assertThat(storedWorkout().gymId).isEqualTo("central")
        assertThat(storedWorkout().gymName).isEqualTo("Central")
    }

    @Test
    fun changingTheGymMovesTheStepsOfPendingSetsAndKeepsTheCompletedOne() {
        addGym("central", "Central", "dumbbell", range = Triple(2.0, 80.0, 2.0))
        addGym("home", "Home", "dumbbell", range = Triple(5.0, 100.0, 5.0), order = 1)
        start(dumbbell())
        type("60")
        type("8", SetField.REPS)
        viewModel.setDone(currentSet().id)
        harness.awaitTrue { exercise.sets[0].status == SetProgress.COMPLETED }
        type("60")
        harness.awaitTrue { currentSet().steps[SetField.WEIGHT]?.up == 62.0 }

        viewModel.setGym("home")

        harness.awaitTrue { currentSet().steps[SetField.WEIGHT]?.up == 65.0 }
        assertThat(state.gym.name).isEqualTo("Home")
        assertThat(exercise.sets[0].values.weightKg).isEqualTo(60.0)
        data.awaitWrites()
        assertThat(storedSets()[0].values.weightKg).isEqualTo(60.0)
        assertThat(storedWorkout().gymId).isEqualTo("home")
        assertThat(storedWorkout().gymName).isEqualTo("Home")
    }

    @Test
    fun aDeletedGymLeavesItsNameOnTheWorkout() {
        addGym("central", "Central", "barbell")
        addGym("home", "Home", "barbell", order = 1)
        start(barbell())
        harness.awaitTrue { state.gym.choices.size == 2 }
        viewModel.setGym("home")
        harness.awaitTrue { state.gym.name == "Home" }
        data.awaitWrites()

        runBlocking { data.gymRepository.delete("home") }

        harness.awaitTrue { state.gym.choices.size == 1 }
        assertThat(state.gym.name).isEqualTo("Home")
        assertThat(storedWorkout().gymName).isEqualTo("Home")
    }

    @Test
    fun withoutAnyGymEverythingIsAvailableAndTheDefaultIncrementSteps() {
        start(machine())
        type("40")

        awaitButtons()
        step()

        awaitWeight(45.0)
        assertThat(state.gym.name).isNull()
        assertThat(exercise.missingEquipment).isNull()
        awaitStoredWeight(45.0)
    }

    @Test
    fun theStepsFollowTheDumbbellRackAndStopAtItsTop() {
        addGym("central", "Central", "dumbbell", range = Triple(2.0, 40.0, 2.0))
        start(dumbbell())
        type("20")
        harness.awaitTrue { currentSet().steps[SetField.WEIGHT]?.up == 22.0 }

        step()

        awaitWeight(22.0)
        awaitStoredWeight(22.0)
        type("40")
        harness.awaitTrue { currentSet().steps[SetField.WEIGHT]?.down == 38.0 }
        assertThat(currentSet().steps.getValue(SetField.WEIGHT).up).isNull()
        step()
        data.awaitWrites()
        assertThat(storedSets()[0].values.weightKg).isEqualTo(40.0)
    }

    @Test
    fun aBarbellStepsByTheGymsSmallestPlatePair() {
        addGym("central", "Central", "barbell", plateGrams = listOf(20_000, 10_000, 5_000, 2_500))
        start(barbell())
        type("60")
        harness.awaitTrue { currentSet().steps[SetField.WEIGHT]?.up == 65.0 }

        step()

        awaitWeight(65.0)
        awaitStoredWeight(65.0)
    }

    @Test
    fun aPoundRackStepsInPounds() {
        val pound = WeightUnit.LB
        addGym(
            "central",
            "Central",
            "dumbbell",
            range = Triple(pound.toCanonical(5.0), pound.toCanonical(100.0), pound.toCanonical(5.0)),
        )
        start(dumbbell(), unit = pound)
        type("50")
        awaitButtons()

        step()

        awaitWeight(pound.toCanonical(55.0))
        assertThat(setInputText(SetField.WEIGHT, currentSet().values, state.units, Locale.US)).isEqualTo("55")
        awaitStoredWeight(pound.toCanonical(55.0))
    }

    @Test
    fun quickTapsEachStepFromTheLatestValueAndRepsStepByOne() {
        start(machine())
        type("40")
        type("8", SetField.REPS)
        awaitButtons()

        step()
        step()
        step(up = false, field = SetField.REPS)

        awaitWeight(50.0)
        harness.awaitTrue { currentSet().values.reps == 7 }
        data.awaitWrites()
        assertThat(storedSets()[0].values).isEqualTo(SetValues(reps = 7, weightKg = 50.0))
    }

    @Test
    fun aDurationAndADistanceStep() {
        start(machine(), trackingType = TrackingType.Known.DISTANCE_DURATION)
        type("5", SetField.DISTANCE)
        type("25:00", SetField.DURATION)

        step(field = SetField.DISTANCE)
        step(up = false, field = SetField.DURATION)

        harness.awaitTrue { currentSet().values.durationSeconds == 1_495.0 }
        data.awaitWrites()
        assertThat(storedSets()[0].values).isEqualTo(SetValues(distanceM = 5_100.0, durationSeconds = 1_495.0))
    }

    @Test
    fun aDanishDecimalCommaIsStoredAfterThePause() {
        start(barbell())

        viewModel.values.type(currentSet().id, SetField.WEIGHT, "62,5", DANISH)

        harness.awaitTrue { currentSet().values.weightKg == 62.5 }
        harness.advanceBy(299)
        data.awaitWrites()
        assertThat(storedSets()[0].values.weightKg).isNull()
        harness.advanceBy(1)
        awaitStoredWeight(62.5)
        assertThat(setInputText(SetField.WEIGHT, storedSets()[0].values, state.units, DANISH)).isEqualTo("62,5")
    }

    @Test
    fun aDecimalPointIsReadInPoundsUnderTheUsRegion() {
        start(barbell(), unit = WeightUnit.LB)

        type("137.5")

        awaitStoredWeight(137.5 * 0.45359237)
        assertThat(setInputText(SetField.WEIGHT, storedSets()[0].values, state.units, Locale.US)).isEqualTo("137.5")
    }

    @Test
    fun repsOutOfRangeShowAnErrorAndKeepThePreviousReps() {
        start(barbell())
        type("8", SetField.REPS)

        type("1500", SetField.REPS)

        harness.awaitTrue { currentSet().drafts[SetField.REPS]?.error != null }
        data.awaitWrites()
        assertThat(storedSets()[0].values.reps).isEqualTo(8)
    }

    @Test
    fun aMalformedWeightShowsAnErrorAndStoresNothing() {
        start(barbell())

        type("6,2,5", locale = DANISH)

        harness.awaitTrue { currentSet().drafts[SetField.WEIGHT]?.error != null }
        data.awaitWrites()
        assertThat(storedSets()[0].values.weightKg).isNull()
    }

    @Test
    fun setDoneStoresWhatIsStillWaiting() {
        start(barbell())
        viewModel.values.type(currentSet().id, SetField.REPS, "8", Locale.US)
        viewModel.values.type(currentSet().id, SetField.WEIGHT, "62.5", Locale.US)
        harness.awaitTrue { (state.primary as PrimaryAction.SetDone).missing.isEmpty() }

        viewModel.setDone(currentSet().id)

        harness.awaitTrue { exercise.sets[0].status == SetProgress.COMPLETED }
        data.awaitWrites()
        assertThat(storedSets()[0].status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(storedSets()[0].values).isEqualTo(SetValues(reps = 8, weightKg = 62.5))
    }

    @Test
    fun leavingStoresWhatIsStillWaiting() {
        start(barbell())
        viewModel.values.type(currentSet().id, SetField.WEIGHT, "62.5", Locale.US)

        viewModel.values.flush()

        awaitStoredWeight(62.5)
    }

    @Test
    fun typedValuesComeBackAfterTheProcessEnded() {
        start(barbell())
        viewModel.values.type(currentSet().id, SetField.WEIGHT, "62,5", DANISH)
        viewModel.values.type(currentSet().id, SetField.REPS, "1500", DANISH)
        savedState = SavedStateHandle(savedState.keys().associateWith { savedState.get<Any>(it) })
        harness.store.clear()

        show("restored")

        harness.awaitTrue { currentSet().drafts[SetField.REPS]?.text == "1500" }
        assertThat(currentSet().drafts.getValue(SetField.REPS).error).isNotNull()
        harness.settle()
        awaitStoredWeight(62.5)
        assertThat(storedSets()[0].values.reps).isNull()
    }

    @Test
    fun thePlatesOfAnExactLoadAreShownHeaviestFirst() {
        addGym("central", "Central", "barbell", plateGrams = listOf(25_000, 10_000, 5_000))
        start(barbell())
        type("100")

        harness.awaitTrue { exercise.plates?.targetKg == 100.0 }

        val plates = checkNotNull(exercise.plates)
        assertThat(plates.barKg).isEqualTo(20.0)
        assertThat(plates.result).isEqualTo(PlateResult.Exact(PlateLoad(100.0, listOf(25.0, 10.0, 5.0))))
    }

    // As `gyms` specifies the solver: unlimited plates include 15 kg, and the fewest plates win.
    @Test
    fun unlimitedPlatesLoadTheFewestOfThem() {
        start(barbell())
        type("100")

        harness.awaitTrue { exercise.plates?.targetKg == 100.0 }

        assertThat(exercise.plates?.result).isEqualTo(PlateResult.Exact(PlateLoad(100.0, listOf(25.0, 15.0))))
    }

    @Test
    fun aWeightThatCannotBeLoadedOffersTheNearestAndOneCanBeUsed() {
        addGym("central", "Central", "barbell", plateGrams = listOf(20_000, 10_000, 5_000))
        start(barbell())
        type("62,5", locale = DANISH)
        harness.awaitTrue { exercise.plates?.result is PlateResult.Nearest }
        val nearest = exercise.plates?.result as PlateResult.Nearest
        assertThat(nearest.lower?.totalKg).isEqualTo(60.0)
        assertThat(nearest.higher?.totalKg).isEqualTo(70.0)

        viewModel.values.useWeight(currentSet().id, 60.0)

        harness.awaitTrue { exercise.plates?.result is PlateResult.Exact }
        awaitWeight(60.0)
        awaitStoredWeight(60.0)
    }

    @Test
    fun dumbbellsAreOfferedNoPlateCalculator() {
        start(dumbbell())
        type("20")
        awaitButtons()

        assertThat(exercise.plates).isNull()
    }

    @Test
    fun missingEquipmentOffersWhatTheGymHasInOrderAndTheChoiceIsStoredOnTheWorkout() {
        addGym("home", "Home", "machine", "dumbbell")
        start(cable(), machine(), dumbbell())

        harness.awaitTrue { exercise.missingEquipment != null }
        val missing = checkNotNull(exercise.missingEquipment)
        assertThat(missing.equipment).isEqualTo("Cable")
        assertThat(missing.options.map { it.equipment }).containsExactly("Machine", "Dumbbell")

        viewModel.changes.switchOption(exercise.id, missing.options.first().optionId)

        harness.awaitTrue { exercise.missingEquipment == null }
        data.awaitWrites()
        val entry = storedWorkout().exercises.single()
        assertThat(entry.optionId).isEqualTo("option-machine")
        assertThat(entry.convention).isEqualTo(WeightConvention.Known.STACK)
    }

    @Test
    fun withoutAnAvailableAlternativeNoEquipmentIsOffered() {
        addGym("home", "Home", "machine")
        start(cable())

        harness.awaitTrue { exercise.missingEquipment != null }

        assertThat(checkNotNull(exercise.missingEquipment).options).isEmpty()
    }

    @Test
    fun theMissingOptionCanBeLoggedAnyway() {
        addGym("home", "Home", "machine")
        start(cable(), machine())
        harness.awaitTrue { exercise.missingEquipment != null }
        type("40")
        type("8", SetField.REPS)

        viewModel.setDone(currentSet().id)

        harness.awaitTrue { exercise.sets[0].status == SetProgress.COMPLETED }
        data.awaitWrites()
        assertThat(storedWorkout().exercises.single().optionId).isEqualTo("option-cable")
        assertThat(storedSets()[0].status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(exercise.missingEquipment).isNotNull()
        assertThat(checkNotNull(exercise.missingEquipment).canChange).isFalse()
        assertThat(checkNotNull(exercise.missingEquipment).options).isEmpty()
    }

    @Test
    fun anArchivedOptionIsNotOffered() {
        addGym("home", "Home", "machine", "dumbbell")
        start(cable(), machine(), dumbbell())
        data.update(checkNotNull(data.optionRow("option-machine")).copy(archived = true))

        harness.awaitTrue {
            exercise.missingEquipment
                ?.options
                ?.map { it.equipment } == listOf("Dumbbell")
        }
    }
}
