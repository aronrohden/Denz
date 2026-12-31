package dk.rohden.denz.data.workout

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.UndoComplete
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** The change times that decide which device wins when a workout was finished or taken over. */
@RunWith(RobolectricTestRunner::class)
class WorkoutStampTest {
    private val clock = MutableClock(NOW)
    private val data = MasterDataFixture(clock = clock)
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private lateinit var setIds: List<String>

    /** Three sets: the first completed, the second completed and undone, both at the last activity. */
    private fun startWithTwoLoggedSets(): String {
        val occurrence = workouts.startStrength()
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        harness.awaitTrue { workouts.stored(id)?.sets?.size == 3 }
        setIds =
            checkNotNull(workouts.store.workout.value)
                .exercises
                .flatMap { it.sets }
                .map { it.id }
        val (first, second) = setIds
        clock.advance(Duration.ofMinutes(10))
        workouts.store.apply(CompleteSet(first, SetValues(reps = 8, weightKg = 60.0)))
        workouts.store.apply(CompleteSet(second, SetValues(reps = 8, weightKg = 60.0)))
        workouts.store.apply(UndoComplete(second))
        data.awaitWrites()
        return id
    }

    private fun rows(id: String) = checkNotNull(workouts.stored(id))

    private fun sets(id: String) = rows(id).sets.sortedBy { setIds.indexOf(it.id) }

    @Test
    fun anAutomaticFinishIsStampedWithTheLastActivity() {
        val id = startWithTwoLoggedSets()
        val lastActivity = rows(id).log.lastActivityAt
        val before = sets(id)
        clock.advance(Duration.ofHours(4))

        workouts.store.apply(AutoFinish(clock.instant(), AutoFinishReason.Known.INACTIVITY))
        data.awaitWrites()

        val log = rows(id).log
        assertThat(
            listOf(
                log.stateChangedAt,
                log.finishedAtChangedAt,
                log.autoFinishReasonChangedAt,
                log.reviewPendingChangedAt,
                log.reviewCountChangedAt,
            ),
        ).containsExactly(lastActivity, lastActivity, lastActivity, lastActivity, lastActivity)
        assertThat(log.finishedAt).isEqualTo(clock.instant())
        // The undone set was changed at the last activity itself, so its stamp has to pass that.
        assertThat(sets(id).map { it.statusChangedAt })
            .containsExactly(before[0].statusChangedAt, before[1].statusChangedAt.plusMillis(1), lastActivity)
    }

    @Test
    fun continuingHereStampsTheActiveStateAndThePendingSetsWithTheTakeover() {
        val id = startWithTwoLoggedSets()
        assertThat(rows(id).toWorkout().continuedAt).isNull()
        val log = rows(id).log
        workouts.await { data.database.workoutDao().update(log.copy(ownerInstallId = "tablet")) }
        val before = sets(id)
        workouts.endProcess()
        clock.advance(Duration.ofHours(1))
        val takeover = clock.instant()

        assertThat(workouts.await { workouts.starter.continueHere(id) }).isEqualTo(true)
        data.awaitWrites()

        val after = rows(id).log
        assertThat(
            listOf(
                after.ownerInstallIdChangedAt,
                after.lastActivityAtChangedAt,
                after.stateChangedAt,
                after.finishedAtChangedAt,
                after.autoFinishReasonChangedAt,
                after.reviewPendingChangedAt,
                after.reviewCountChangedAt,
            ),
        ).containsExactly(takeover, takeover, takeover, takeover, takeover, takeover, takeover)
        assertThat(after.lastActivityAt).isEqualTo(takeover)
        assertThat(after.nameChangedAt).isEqualTo(log.nameChangedAt)
        assertThat(sets(id).map { it.status })
            .containsExactly(SetStatus.Known.COMPLETED.code, SetStatus.Known.PENDING.code, SetStatus.Known.PENDING.code)
        assertThat(sets(id).map { it.statusChangedAt })
            .containsExactly(before[0].statusChangedAt, takeover, takeover)
        assertThat(sets(id).map { it.repsChangedAt }).isEqualTo(before.map { it.repsChangedAt })
        assertThat(rows(id).toWorkout().continuedAt).isEqualTo(takeover)
    }
}
