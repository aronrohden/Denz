package dk.rohden.denz.notifications.pinned

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.HistorySummary
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.historyKey
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import org.junit.Test

private const val WORKOUT_ID = "0f8fad5b-d9cb-469f-a165-70867728950e"

class PinnedCardRulesTest {
    private fun entry(
        index: Int,
        vararg statuses: SetStatus,
    ): WorkoutExercise {
        val entry = restEntry("e$index", *Array(statuses.size) { null }, position = index)
        return entry.copy(sets = entry.sets.mapIndexed { i, set -> set.copy(status = statuses[i]) })
    }

    private val done = SetStatus.Known.COMPLETED
    private val skipped = SetStatus.Known.SKIPPED
    private val pending = SetStatus.Known.PENDING

    private fun workout(vararg entries: WorkoutExercise) = restWorkout("me", *entries, id = WORKOUT_ID)

    private fun rest(
        endsInSeconds: Long,
        workoutId: String = WORKOUT_ID,
    ) = RestTimer("t", workoutId, "e0-1", NOW, NOW.plusSeconds(endsInSeconds), 90)

    private fun history(workout: Workout) =
        workout.exercises.associate { it.historyKey to HistorySummary.of(emptyList()) }

    private fun model(
        workout: Workout?,
        rest: RestTimer? = null,
        enabled: Boolean = true,
        dismissed: String? = null,
    ) = PinnedCardRules.model(
        PinnedCardInputs(
            workout,
            rest,
            workout?.let(::history).orEmpty(),
            enabled,
            dismissed,
            NOW,
        ),
    ) { "Name ${it.exerciseId}" }

    private fun sixExercises() =
        workout(
            entry(0, done, done),
            entry(1, done, done, done),
            entry(2, skipped, skipped),
            entry(3, pending, pending),
            entry(4, pending),
            entry(5, pending, pending, pending, pending),
        )

    @Test
    fun duringASetItHasTheTitleTheSetAndTheProgress() {
        val model = checkNotNull(model(sixExercises()))

        assertThat(model.title).isEqualTo("Push")
        assertThat(model.set).isEqualTo(CardSet("e3-1", "e3-entry", "Name e3", 1, 2))
        assertThat(model.rest).isNull()
        assertThat(model.startedAt).isEqualTo(NOW)
        assertThat(model.counts).isEqualTo(ExerciseCounts(completed = 2, skipped = 1, total = 6))
        assertThat(model.segments)
            .containsExactly(
                CardSegment(2, ExerciseStatus.COMPLETED),
                CardSegment(3, ExerciseStatus.COMPLETED),
                CardSegment(2, ExerciseStatus.SKIPPED),
                CardSegment(2, ExerciseStatus.CURRENT),
                CardSegment(1, ExerciseStatus.PENDING),
                CardSegment(4, ExerciseStatus.PENDING),
            )
        assertThat(model.currentSegment).isEqualTo(3)
        assertThat(model.resolvedSets).isEqualTo(7)
        assertThat(model.totalSets).isEqualTo(14)
        assertThat(model.actions).isEqualTo(CardActions(setDone = true, skip = CardSkip.SET))
    }

    @Test
    fun aPartlyDoneExerciseThatIsNotCurrentIsPartial() {
        val workout = workout(entry(0, done, pending), entry(1, pending)).copy(currentExerciseId = "e1-entry")

        assertThat(checkNotNull(model(workout)).segments.first().status).isEqualTo(ExerciseStatus.PARTIAL)
    }

    @Test
    fun aWarmUpHasNoNumberAndWorkingSetsAreCountedWithoutIt() {
        val warmFirst = restEntry("e0", null, null, null, warmUpFirst = true)
        assertThat(warmFirst.sets.first().kind).isEqualTo(SetKind.Known.WARMUP)

        val set = checkNotNull(checkNotNull(model(workout(warmFirst))).set)

        assertThat(set.number).isNull()
        assertThat(set.workingSets).isEqualTo(2)
    }

    @Test
    fun duringARestItCountsDownAndOffersToSkipTheRest() {
        val model = checkNotNull(model(sixExercises(), rest(90)))

        assertThat(model.rest).isEqualTo(CardRest("t", NOW.plusSeconds(90)))
        assertThat(model.actions.skip).isEqualTo(CardSkip.REST)
    }

    @Test
    fun aRestThatIsOverOrOfAnotherWorkoutIsNoRest() {
        assertThat(checkNotNull(model(sixExercises(), rest(0))).rest).isNull()
        assertThat(checkNotNull(model(sixExercises(), rest(90, "other"))).rest).isNull()
    }

    @Test
    fun setDoneIsNotOfferedWhileAValueIsMissing() {
        val entry = restEntry("e0", null)
        val empty = entry.copy(sets = entry.sets.map { it.copy(values = SetValues()) })

        val model = checkNotNull(model(workout(empty)))

        assertThat(model.actions).isEqualTo(CardActions(setDone = false, skip = CardSkip.SET))
        assertThat(PinnedCardRules.setDoneValues(workout(empty), history(workout(empty)))).isNull()
    }

    @Test
    fun setDoneRecordsThePrefilledValuesOnceTheHistoryIsRead() {
        val workout = sixExercises()

        assertThat(PinnedCardRules.setDoneValues(workout, history(workout)))
            .isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        assertThat(PinnedCardRules.setDoneValues(workout, emptyMap())).isNull()
    }

    @Test
    fun withEverySetResolvedThereIsNoSetAndNoAction() {
        val model = checkNotNull(model(workout(entry(0, done), entry(1, skipped))))

        assertThat(model.set).isNull()
        assertThat(model.currentSegment).isNull()
        assertThat(model.actions).isEqualTo(CardActions(setDone = false, skip = null))
    }

    @Test
    fun thereIsNoCardWithoutAWorkoutWhenTurnedOffOrWhenSwipedAway() {
        assertThat(model(null)).isNull()
        assertThat(model(sixExercises(), enabled = false)).isNull()
        assertThat(model(sixExercises(), dismissed = WORKOUT_ID)).isNull()
        assertThat(model(sixExercises(), dismissed = "an-earlier-workout")?.title).isEqualTo("Push")
    }

    @Test
    fun aLongWorkoutIsMergedToWhatTheBarCanHoldWithTheTrailingPendingOnesFirst() {
        val entries =
            List(40) { index ->
                when {
                    index < 3 -> entry(index, done)
                    index == 3 -> entry(index, skipped)
                    else -> entry(index, pending)
                }
            }

        val model = checkNotNull(model(workout(*entries.toTypedArray())))

        assertThat(model.segments.size).isEqualTo(PinnedCardRules.MAX_SEGMENTS)
        assertThat(model.segments.take(5).map { it.status })
            .containsExactly(
                ExerciseStatus.COMPLETED,
                ExerciseStatus.COMPLETED,
                ExerciseStatus.COMPLETED,
                ExerciseStatus.SKIPPED,
                ExerciseStatus.CURRENT,
            )
        assertThat(model.segments.last()).isEqualTo(CardSegment(31, ExerciseStatus.PENDING))
        assertThat(model.segments.sumOf { it.length }).isEqualTo(40)
        assertThat(model.currentSegment).isEqualTo(4)
        assertThat(model.counts.total).isEqualTo(40)
    }

    @Test
    fun fourteenExercisesShowTheFirstNineAloneAndTheLastFivePendingAsOne() {
        val entries = List(14) { entry(it, if (it < 2) done else pending) }

        val model = checkNotNull(model(workout(*entries.toTypedArray())))

        assertThat(model.segments.map { it.length }).containsExactly(1, 1, 1, 1, 1, 1, 1, 1, 1, 5)
        assertThat(model.segments[2]).isEqualTo(CardSegment(1, ExerciseStatus.CURRENT))
        assertThat(model.segments.last()).isEqualTo(CardSegment(5, ExerciseStatus.PENDING))
        assertThat(model.counts).isEqualTo(ExerciseCounts(completed = 2, skipped = 0, total = 14))
    }

    @Test
    fun lateInALongWorkoutTheCurrentExerciseKeepsItsOwnSegment() {
        val entries =
            List(40) { index ->
                when {
                    index < 38 -> entry(index, if (index % 2 == 0) done else skipped)
                    else -> entry(index, pending)
                }
            }

        val model = checkNotNull(model(workout(*entries.toTypedArray())))

        assertThat(model.segments.size).isLessThanOrEqualTo(PinnedCardRules.MAX_SEGMENTS)
        assertThat(model.segments.sumOf { it.length }).isEqualTo(40)
        val current = model.segments[checkNotNull(model.currentSegment)]
        assertThat(current).isEqualTo(CardSegment(1, ExerciseStatus.CURRENT))
        assertThat(model.segments.any { it.status == ExerciseStatus.PARTIAL }).isTrue()
        assertThat(model.segments.count { it.status == ExerciseStatus.CURRENT } > 1).isFalse()
    }
}
