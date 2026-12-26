package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExerciseEditingRepositoryTest {
    private val data = MasterDataFixture()

    @Before
    fun seed() = data.seed()

    @After
    fun close() = data.close()

    private fun library() = runBlocking { data.exerciseRepository.observe().first() }

    private fun row(id: String) = checkNotNull(data.exerciseRow(id))

    private fun worked(id: String) =
        runBlocking { data.exerciseRepository.observeMusclesWorked(id).first() }.map { it.name }

    private fun save(
        id: String,
        movement: String,
        new: NewExercise = NewExercise(),
    ) {
        data.exerciseRepository.saveMovement(id, movement, new)
        data.awaitWrites()
    }

    @Test
    fun aNewExerciseStartsAsRepsAndWeightWithNinetySecondsAndNothingElse() {
        save("new", "  Landmine Press ")

        val stored = row("new")
        assertThat(stored.movement).isEqualTo("Landmine Press")
        assertThat(stored.trackingType).isEqualTo(TrackingType.Known.REPS_WEIGHT.code)
        assertThat(stored.cooldownSeconds).isEqualTo(90.0)
        assertThat(stored.variation1Id).isNull()
        assertThat(stored.variation2Id).isNull()
        assertThat(stored.primaryMuscleId).isNull()
        assertThat(stored.alsoKnownAs).isNull()
        assertThat(stored.icon).isNull()
        assertThat(stored.defaultKey).isNull()
        assertThat(stored.syncedRevision).isEqualTo(0L)
        assertThat(data.storedOptions().filter { it.exerciseId == "new" }).isEmpty()
    }

    @Test
    fun anInvalidMovementIsNotStoredAndADeletedExerciseStaysDeleted() {
        save("new", "   ")
        save("new", "a".repeat(61))
        assertThat(data.exerciseRow("new")).isNull()

        data.deleteExercise(exerciseId("crunch"))
        save(exerciseId("crunch"), "Sit-Up")
        data.exerciseRepository.setVariations(exerciseId("crunch"), listOf(variationId("decline")))
        data.awaitWrites()

        assertThat(row(exerciseId("crunch")).movement).isEqualTo("Crunch")
        assertThat(row(exerciseId("crunch")).variation1Id).isNull()
    }

    @Test
    fun onlyTheChangedFieldsGetANewChangeTime() {
        val before = row(exerciseId("chest_press"))

        data.exerciseRepository.setVariations(before.id, listOf(variationId("decline")))
        data.awaitWrites()

        val after = row(before.id)
        assertThat(after.variation1Id).isEqualTo(variationId("decline"))
        assertThat(after.variation1IdChangedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(after.variation2IdChangedAt).isEqualTo(before.variation2IdChangedAt)
        assertThat(after.movementChangedAt).isEqualTo(before.movementChangedAt)
        assertThat(after.localRevision).isEqualTo(before.localRevision + 1)

        data.exerciseRepository.setVariations(before.id, listOf(variationId("decline")))
        data.awaitWrites()
        assertThat(row(before.id)).isEqualTo(after)
    }

    @Test
    fun renamingAVariationRenamesEveryExerciseThatUsesIt() {
        val eccentric = variationId("eccentric")
        listOf("chest_press", "back_squat", "deadlift").forEach {
            data.exerciseRepository.setVariations(exerciseId(it), listOf(eccentric))
        }
        data.awaitWrites()
        val stored = data.storedExercises()

        data.variationRepository.saveName(eccentric, "Negative")
        data.awaitWrites()

        assertThat(library().exercises.filter { e -> e.variations.any { it.id == eccentric } }.map { it.name.full })
            .containsExactlyInAnyOrder("Negative Chest Press", "Negative Back Squat", "Negative Deadlift")
        assertThat(data.storedExercises()).isEqualTo(stored)
    }

    @Test
    fun everyRoleCountsTheSameWhenTheMusclesWorkedAreAskedFor() {
        assertThat(worked(exerciseId("chest_press"))).containsExactlyInAnyOrder("Chest", "Triceps", "Front delts")
    }

    @Test
    fun anArchivedGroupStillCountsAndADeletedOneDoesNot() {
        save("shrug", "Shrug", NewExercise(muscleIds = listOf(data.storedNamed("Neck")!!.id)))
        data.archive("Neck")
        assertThat(worked("shrug")).containsExactly("Neck")

        data.delete("Neck")
        assertThat(worked("shrug")).isEmpty()
    }

    @Test
    fun anExerciseTaggedOnlyWithBicepsWorksNothingElse() {
        save("curl", "Cable Curl", NewExercise(muscleIds = listOf(data.storedNamed("Biceps")!!.id)))

        assertThat(worked("curl")).containsExactly("Biceps")
    }
}
