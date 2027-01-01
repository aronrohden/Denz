package dk.rohden.denz.logdetail.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.program.liveRows
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.NoBodyweight
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PlanTreeBuilder
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.HistoryKey
import dk.rohden.denz.domain.workout.NoteTarget
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.util.Locale

private val STARTED = Instant.parse("2027-01-04T22:30:00Z")
private val FINISHED = STARTED.plusSeconds(3_900)

/** The log detail over real storage: what it shows, and how past workouts are edited, discarded and saved. */
@RunWith(RobolectricTestRunner::class)
class LogDetailViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val closed = ClosedWorkouts(workouts.store)
    private val savedState = SavedStateHandle(mapOf("workoutId" to "log"))
    private lateinit var viewModel: LogDetailViewModel
    private var shown = 0

    private val state get() = viewModel.uiState.value
    private val actions get() = viewModel.actions

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun set(
        id: String,
        position: Int = 0,
        values: SetValues = SetValues(reps = 8, weightKg = 60.0),
        status: SetStatus = SetStatus.Known.COMPLETED,
        kind: SetKind = SetKind.Known.WORKING,
        targets: SetValues = SetValues(),
    ) = WorkoutSet(
        id = id,
        position = position,
        kind = kind,
        status = status,
        values = values,
        targets = targets,
        completedAt = FINISHED.takeIf { status == SetStatus.Known.COMPLETED },
    )

    private fun exercise(
        id: String,
        vararg sets: WorkoutSet,
        position: Int = 0,
        exerciseId: String = id,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    ) = WorkoutExercise(
        id = "$id-entry",
        position = position,
        exerciseId = exerciseId,
        optionId = "$exerciseId-option",
        plannedOptionId = "$exerciseId-option",
        blockId = null,
        trackingType = trackingType,
        convention = convention,
        sets = sets.toList(),
    )

    private fun workout(
        vararg exercises: WorkoutExercise,
        id: String = "log",
        name: String = "Push",
    ) = Workout(
        id = id,
        occurrence = null,
        programId = null,
        name = name,
        programName = null,
        phaseName = null,
        dayLabel = null,
        startedAt = STARTED,
        zoneId = "Europe/Copenhagen",
        state = WorkoutState.Known.COMPLETED,
        finishedAt = FINISHED,
        lastActivityAt = FINISHED,
        ownerInstallId = "tablet",
        exercises = exercises.toList(),
    )

    private fun insert(workout: Workout) =
        check(workouts.await { workouts.writer.insert(workout, workouts.writer.nextSequence()).await() })

    private fun library() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.addChestExercise("fly", "Chest fly", equipment = "dumbbell")
        data.useWeightUnit(WeightUnit.KG)
    }

    private fun show(bodyweight: BodyweightSource = NoBodyweight()) {
        viewModel =
            harness.register(
                "log${shown++}",
                LogDetailViewModel(
                    savedState,
                    workouts.store,
                    workouts.repository,
                    data.exerciseRepository,
                    data.programRepository,
                    workouts.installId,
                    workouts.starter,
                    bodyweight,
                    closed,
                    data.planWriter,
                    data.ids,
                    Dispatchers.Main,
                ),
            )
        val viewModel = viewModel
        data.scope.launch { viewModel.uiState.collect {} }
        harness.awaitTrue { viewModel.uiState.value.loaded }
    }

    private fun show(
        workout: Workout,
        bodyweight: BodyweightSource = NoBodyweight(),
    ) {
        insert(workout)
        show(bodyweight)
        harness.awaitTrue { state.exercises.firstOrNull()?.name != null }
    }

    private fun stored(id: String = "log") = checkNotNull(workouts.stored(id)).toWorkout()

    private fun storedSet(id: String) = stored().set(id)

    private fun shownSet(id: String) = state.exercises.flatMap { it.sets }.first { it.id == id }

    private fun await(condition: () -> Boolean) = harness.awaitTrue(condition)

    private fun history(
        exerciseId: String,
        excluding: String = "none",
    ) = workouts.await {
        HistoryReader(data.database, Dispatchers.Default)
            .observe(setOf(HistoryKey(exerciseId, "$exerciseId-option")), excluding)
            .first()
            .values
            .single()
    }

    private fun records(exerciseId: String) =
        workouts.await {
            workouts
                .records(Dispatchers.Default)
                .observeTimelines(setOf(RecordKey(exerciseId, "$exerciseId-option")))
                .first()
                .values
                .single()
                .current()
        }

    private fun heaviest(exerciseId: String) = records(exerciseId)[RecordType.HEAVIEST]?.value

    private fun plan(programId: String): Program =
        runBlocking(Dispatchers.IO) {
            val row = checkNotNull(data.database.programDao().findByIdIncludingDeleted(programId))
            checkNotNull(PlanTreeBuilder.build(data.database.planDao().liveRows(row)))
        }

    private fun type(
        setId: String,
        field: SetField,
        text: String,
    ) {
        actions.type(setId, field, text, Locale.US)
        harness.settle()
    }

    @Test
    fun aPerformedWorkoutShowsWhenWhereAndWhatWasDone() {
        library()
        show(
            workout(
                exercise(
                    "press",
                    set("warm", 0, SetValues(reps = 5, weightKg = 20.0), kind = SetKind.Known.WARMUP),
                    set("done", 1, targets = SetValues(reps = 8, weightKg = 57.5)),
                    set("missed", 2, SetValues(), status = SetStatus.Known.SKIPPED),
                ).copy(planNote = "Slow", note = "elbows in"),
                exercise("fly", set("fly", values = SetValues(reps = 10, weightKg = 10.0)), position = 1),
            ).copy(programName = "Strength", phaseName = "Base", dayLabel = "Day 1", gymName = "Home", note = "good"),
        )

        assertThat(state.name).isEqualTo("Push")
        assertThat(state.planNames).containsExactly("Strength", "Base", "Day 1")
        assertThat(state.startedAtMillis).isEqualTo(STARTED.toEpochMilli())
        assertThat(state.zoneId).isEqualTo("Europe/Copenhagen")
        assertThat(state.durationSeconds).isEqualTo(3_900.0)
        assertThat(state.outcome).isEqualTo(WorkoutState.Known.COMPLETED)
        assertThat(state.gymName).isEqualTo("Home")
        assertThat(state.note).isEqualTo("good")
        assertThat(state.volume).isEqualTo(Volume(kilograms = 5 * 20.0 + 8 * 60.0 + 10 * 10.0))
        assertThat(state.exercises.map { it.name?.full }).containsExactly("Barbell Bench press", "Dumbbell Chest fly")
        val press = state.exercises.first()
        assertThat(press.status).isEqualTo(ExerciseStatus.PARTIAL)
        assertThat(press.planNote).isEqualTo("Slow")
        assertThat(press.note).isEqualTo("elbows in")
        assertThat(press.sets.map { it.number }).containsExactly(null, 1, 2)
        assertThat(press.sets.map { it.status })
            .containsExactly(SetProgress.COMPLETED, SetProgress.COMPLETED, SetProgress.SKIPPED)
        assertThat(press.sets[1].values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        assertThat(press.sets[1].target).isEqualTo(SetValues(reps = 8, weightKg = 57.5))
    }

    @Test
    fun volumeCountsBodyweightSetsAsRepsUntilABodyweightIsKnown() {
        library()
        show(
            workout(
                exercise("press", set("p1"), set("p2", 1), set("p3", 2)),
                exercise(
                    "fly",
                    *Array(3) { set("u$it", it, SetValues(reps = 15)) },
                    position = 1,
                    convention = WeightConvention.Known.BODYWEIGHT,
                ),
            ),
        )

        assertThat(state.volume).isEqualTo(Volume(kilograms = 1_440.0, bodyweightReps = 45))
    }

    @Test
    fun aKnownBodyweightCountsTowardsTheVolume() {
        library()
        val source =
            object : BodyweightSource {
                override fun observeLookup() = flowOf(BodyweightLookup { _, _ -> 80.0 })
            }

        show(
            workout(
                exercise(
                    "press",
                    set("p1", values = SetValues(reps = 10, weightKg = 20.0)),
                    convention = WeightConvention.Known.ASSISTED,
                ),
            ),
            source,
        )

        assertThat(state.volume).isEqualTo(Volume(kilograms = 600.0))
    }

    @Test
    fun aCorrectedTypoIsStoredAndNoLongerCountsAsThePb() {
        library()
        show(workout(exercise("press", set("p1", values = SetValues(reps = 8, weightKg = 600.0)))))
        assertThat(heaviest("press")).isEqualTo(RecordValue(weightKg = 600.0, reps = 8))

        type("p1", SetField.WEIGHT, "60")

        assertThat(storedSet("p1")?.values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        assertThat(storedSet("p1")?.status).isEqualTo(SetStatus.Known.COMPLETED)
        await { shownSet("p1").values.weightKg == 60.0 }
        assertThat(state.volume).isEqualTo(Volume(kilograms = 480.0))
        assertThat(heaviest("press")).isEqualTo(RecordValue(weightKg = 60.0, reps = 8))
    }

    @Test
    fun aValueTypedOutOfRangeIsNotStored() {
        library()
        show(workout(exercise("press", set("p1"))))

        type("p1", SetField.REPS, "1500")

        assertThat(storedSet("p1")?.values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        await { shownSet("p1").drafts[SetField.REPS]?.error != null }
    }

    @Test
    fun anAutoFinishedExerciseIsCorrectedToCompletedWithItsValues() {
        library()
        val skipped = SetStatus.Known.SKIPPED
        show(
            workout(exercise("fly", *Array(3) { set("c$it", it, SetValues(), status = skipped) }))
                .copy(state = WorkoutState.Known.AUTO_FINISHED),
        )
        assertThat(state.exercises.single().status).isEqualTo(ExerciseStatus.SKIPPED)
        assertThat(shownSet("c0").missing).containsExactly(SetField.REPS, SetField.WEIGHT)

        actions.toggleCompleted("c0")
        harness.settle()
        assertThat(storedSet("c0")?.status).isEqualTo(skipped)

        repeat(3) {
            actions.type("c$it", SetField.REPS, "12", Locale.US)
            actions.type("c$it", SetField.WEIGHT, "15", Locale.US)
            actions.toggleCompleted("c$it")
        }
        harness.settle()

        val done = SetValues(reps = 12, weightKg = 15.0)
        assertThat(
            stored()
                .exercises
                .single()
                .sets
                .map { it.status to it.values },
        ).isEqualTo(List(3) { SetStatus.Known.COMPLETED to done })
        assertThat(storedSet("c0")?.completedAt).isEqualTo(FINISHED)
        await { state.exercises.single().status == ExerciseStatus.COMPLETED }
        assertThat(history("fly").lastResult).containsExactly(done, done, done)
    }

    @Test
    fun aCompletedSetCanBeMarkedSkipped() {
        library()
        show(workout(exercise("press", set("p1"))))

        actions.toggleCompleted("p1")
        harness.settle()

        assertThat(storedSet("p1")?.status).isEqualTo(SetStatus.Known.SKIPPED)
        assertThat(storedSet("p1")?.completedAt).isNull()
        await { state.volume == null }
    }

    @Test
    fun aRemovedSetReturnsUnchangedOnUndo() {
        library()
        show(workout(exercise("press", set("p1"), set("p2", 1).copy(note = "knee"))))
        val before = storedSet("p2")

        actions.removeSet("p2", "Barbell Bench press")
        harness.settle()

        assertThat(storedSet("p2")).isNull()
        await {
            state.exercises
                .single()
                .sets.size == 1
        }
        assertThat(state.undo?.message).isEqualTo(R.string.workout_set_removed)

        actions.offers.undo(checkNotNull(state.undo).id)
        harness.settle()

        assertThat(storedSet("p2")).isEqualTo(before)
        await {
            state.undo == null && state.exercises
                .single()
                .sets.size == 2
        }
    }

    @Test
    fun setsAreAddedAndNotesAreStoredAsTyped() {
        library()
        show(workout(exercise("press", set("p1"))))

        actions.addSet("press-entry")
        actions.writeNote(NoteTarget.WholeWorkout, "short on time")
        actions.writeNote(NoteTarget.Exercise("press-entry"), "seat 4")
        actions.writeNote(NoteTarget.OfSet("p1"), "knee felt off")
        harness.settle()

        val entry = stored().exercises.single()
        assertThat(entry.sets.map { it.status to it.values })
            .isEqualTo(List(2) { SetStatus.Known.COMPLETED to SetValues(reps = 8, weightKg = 60.0) })
        assertThat(stored().note).isEqualTo("short on time")
        assertThat(entry.note).isEqualTo("seat 4")
        assertThat(entry.sets.first().note).isEqualTo("knee felt off")
    }

    @Test
    fun editingAPastWorkoutNeverChangesThePlan() {
        val occurrence = workouts.startStrength()
        data.useWeightUnit(WeightUnit.KG)
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        workouts.store.apply(AutoFinish(data.clock.instant(), AutoFinishReason.Known.INACTIVITY))
        data.awaitWrites()
        val before = plan("strength")
        savedState["workoutId"] = id
        show()
        await { state.exercises.firstOrNull()?.name != null }
        val first =
            state.exercises
                .first()
                .sets
                .first()

        type(first.id, SetField.WEIGHT, "62.5")
        actions.toggleCompleted(first.id)
        actions.addSet(state.exercises.first().id)
        actions.removeSet(
            state.exercises
                .first()
                .sets[1]
                .id,
            "Barbell Bench press",
        )
        harness.settle()

        assertThat(stored(id).set(first.id)?.values).isEqualTo(SetValues(reps = 8, weightKg = 62.5))
        assertThat(plan("strength")).isEqualTo(before)
    }

    @Test
    fun aDiscardedPastWorkoutLeavesHistoryAndReturnsUnchangedOnUndo() {
        library()
        show(workout(exercise("press", set("p1"))))
        val before = stored()

        actions.discard()
        harness.settle()

        assertThat(stored().discardedAt).isNotNull()
        await { state.gone }
        assertThat(history("press").everDone).isFalse()
        val offered = checkNotNull(closed.undoable.value)
        assertThat(offered.name to offered.discarded).isEqualTo("Push" to true)

        closed.undo(offered.id)
        data.awaitWrites()

        assertThat(stored()).isEqualTo(before)
    }

    private fun hotelGym() =
        workout(
            exercise(
                "press",
                set("warm", 0, SetValues(reps = 10), kind = SetKind.Known.WARMUP),
                *Array(3) { set("a$it", it + 1, SetValues(reps = 15)) },
                convention = WeightConvention.Known.BODYWEIGHT,
            ),
            exercise(
                "fly",
                *Array(3) { set("b$it", it, SetValues(reps = 12, weightKg = 20.0)) },
                set("b3", 3, SetValues(), status = SetStatus.Known.SKIPPED),
                position = 1,
            ),
            exercise(
                "plank",
                set("c0", values = SetValues(), status = SetStatus.Known.SKIPPED),
                position = 2,
                exerciseId = "press",
            ),
            name = "Hotel gym",
        )

    @Test
    fun aQuickWorkoutIsSavedAsADraftProgramOfWhatWasCompleted() {
        library()
        show(hotelGym())
        assertThat(state.canSaveAsSession).isTrue()

        actions.session.save()
        await { state.savedProgramId != null }

        val programId = checkNotNull(state.savedProgramId)
        val program = plan(programId)
        assertThat(program.name).isEqualTo("Hotel gym")
        assertThat(program.lifecycle).isEqualTo(Lifecycle.Known.DRAFT)
        val blocks =
            program.phases
                .single()
                .days
                .single()
                .sessions
                .single()
                .blocks
        assertThat(blocks.map { it.exerciseId to it.optionId })
            .containsExactly("press" to "press-option", "fly" to "fly-option")
        assertThat(blocks[0].sets.map { Triple(it.kind, it.reps, it.weightKg) })
            .containsExactly(
                Triple(SetKind.Known.WARMUP, 10, null),
                Triple(SetKind.Known.WORKING, 15, null),
                Triple(SetKind.Known.WORKING, 15, null),
                Triple(SetKind.Known.WORKING, 15, null),
            )
        assertThat(blocks[1].sets.map { it.reps to it.weightKg }).isEqualTo(List(3) { 12 to 20.0 })
        assertThat(state.undo?.message).isEqualTo(R.string.workout_saved_as_session)

        actions.offers.undo(checkNotNull(state.undo).id)
        await { state.savedProgramId == null }
        data.awaitWrites()

        assertThat(data.programRow(programId)?.deletedAt).isNotNull()
    }

    @Test
    fun savingAsASessionIsNotOfferedForAPlannedWorkout() {
        val occurrence = workouts.startStrength()
        data.useWeightUnit(WeightUnit.KG)
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        workouts.store.apply(AutoFinish(data.clock.instant(), AutoFinishReason.Known.INACTIVITY))
        data.awaitWrites()
        savedState["workoutId"] = id
        show()
        await { state.exercises.firstOrNull()?.name != null }
        actions.toggleCompleted(
            state.exercises
                .first()
                .sets
                .first()
                .id,
        )
        await {
            state.exercises
                .first()
                .sets
                .first()
                .status == SetProgress.COMPLETED
        }

        assertThat(state.canSaveAsSession).isFalse()
        actions.session.save()
        harness.settle()
        assertThat(state.savedProgramId).isNull()
    }

    @Test
    fun aSyncedValueOutOfRangeIsShownButNeverCounts() {
        library()
        show(workout(exercise("press", set("bad", values = SetValues(reps = 5_000, weightKg = 90.0)), set("ok", 1))))

        assertThat(shownSet("bad").values).isEqualTo(SetValues(reps = 5_000, weightKg = 90.0))
        assertThat(state.volume).isEqualTo(Volume(kilograms = 480.0))
        assertThat(records("press").all.map { it.value.weightKg }.distinct()).containsExactly(60.0)
        assertThat(heaviest("press")).isEqualTo(RecordValue(weightKg = 60.0, reps = 8))
        assertThat(history("press").lastResult).containsExactly(SetValues(reps = 8, weightKg = 60.0))

        // The other value of that set can still be corrected.
        type("bad", SetField.WEIGHT, "80")

        assertThat(storedSet("bad")?.values).isEqualTo(SetValues(reps = 5_000, weightKg = 80.0))
    }

    @Test
    fun aSetWithAnUnknownStatusIsReadOnlyAndTheRestWorks() {
        library()
        val unknown = SetStatus.fromCode("paused")
        show(workout(exercise("press", set("odd", status = unknown), set("ok", 1))))

        assertThat(shownSet("odd").editable).isFalse()
        assertThat(shownSet("odd").fields).isEmpty()
        actions.toggleCompleted("odd")
        actions.removeSet("odd", "Barbell Bench press")
        actions.toggleCompleted("ok")
        harness.settle()

        assertThat(storedSet("odd")?.status).isEqualTo(unknown)
        assertThat(storedSet("ok")?.status).isEqualTo(SetStatus.Known.SKIPPED)
    }

    @Test
    fun unknownCodesInvalidZonesAndOverLongTextsCannotBreakTheLog() {
        library()
        show(
            workout(
                exercise(
                    "press",
                    set("p1", values = SetValues(reps = 8, weightKg = Double.POSITIVE_INFINITY)),
                    trackingType = TrackingType.fromCode("laps"),
                ),
                name = "n".repeat(61),
            ).copy(state = WorkoutState.fromCode("paused"), zoneId = "Nowhere/Town", note = "x".repeat(1_001)),
        )

        assertThat(state.zoneId).isEqualTo("Z")
        assertThat(state.name).isEqualTo("n".repeat(59) + "…")
        assertThat(state.note).isEqualTo("x".repeat(999) + "…")
        assertThat(state.editable).isFalse()
        assertThat(state.outcome).isNull()
        assertThat(shownSet("p1").editable).isFalse()
        assertThat(shownSet("p1").values).isEqualTo(SetValues(reps = 8))
        // Reading never rewrites what is stored.
        assertThat(
            workouts
                .stored("log")
                ?.log
                ?.name,
        ).isEqualTo("n".repeat(61))
    }

    @Test
    fun setsAndExercisesWithoutTheirParentAreHidden() {
        library()
        show(workout(exercise("press", set("p1")), exercise("fly", set("f1"), position = 1)))

        // As rows that sync before their parent, or whose parent was deleted elsewhere.
        runBlocking(Dispatchers.IO) {
            val rows = checkNotNull(data.database.workoutDao().findIncludingDeleted("log"))
            val entry = rows.exercises.single { it.id == "fly-entry" }
            data.database.workoutDao().updateExercises(listOf(entry.copy(deletedAt = FINISHED)))
            val orphan = rows.sets.single { it.id == "p1" }.copy(id = "orphan", exerciseEntryId = "not-here")
            data.database.workoutDao().insertSets(listOf(orphan))
            data.database.workoutDao().insertSets(listOf(orphan.copy(id = "lost", workoutId = "no-workout")))
        }

        await { state.exercises.size == 1 }
        assertThat(state.exercises.flatMap { it.sets }.map { it.id }).containsExactly("p1")
        assertThat(state.volume).isEqualTo(Volume(kilograms = 480.0))
    }
}
