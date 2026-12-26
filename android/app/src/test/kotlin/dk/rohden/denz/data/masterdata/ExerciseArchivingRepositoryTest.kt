package dk.rohden.denz.data.masterdata

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val OWN = "landmine"

@RunWith(RobolectricTestRunner::class)
class ExerciseArchivingRepositoryTest {
    private val data = MasterDataFixture()
    private val exercises = data.exerciseRepository
    private val options = data.optionRepository

    @Before
    fun seed() {
        data.seed()
        exercises.saveMovement(
            OWN,
            "Landmine Press",
            NewExercise(
                options =
                    listOf(
                        NewOption("bar", equipmentId("barbell"), Known.TOTAL_INCL_BAR, 0),
                        NewOption("bell", equipmentId("dumbbell"), Known.PER_HAND, 1),
                    ),
            ),
        )
        data.awaitWrites()
    }

    @After
    fun close() = data.close()

    private fun row() = checkNotNull(data.exerciseRow(OWN))

    private fun option(id: String) = checkNotNull(data.optionRow(id))

    private fun delete() = runBlocking(Dispatchers.IO) { exercises.delete(OWN) }

    private fun removed(id: String) = runBlocking(Dispatchers.IO) { options.remove(id).await() }

    private fun shown() =
        runBlocking(Dispatchers.IO) {
            exercises
                .observe()
                .first()
                .exercises
                .single { it.id == OWN }
        }

    private fun references() = runBlocking(Dispatchers.IO) { exercises.observeReferences(OWN).first() }

    private fun referToExercise() {
        data.references.exercises.value = setOf(OWN)
    }

    private fun referToOption(id: String) {
        data.references.options.value = setOf(id)
    }

    @Test
    fun deletingAnUnreferencedExerciseTombstonesItsOptionsAndUndoRestoresThem() {
        assertThat(removed("bell")).isTrue()

        val deleted = checkNotNull(delete())

        assertThat(row().deletedAt).isNotNull()
        assertThat(row().localRevision).isGreaterThan(row().syncedRevision)
        assertThat(option("bar").deletedAt).isNotNull()
        assertThat(deleted.optionIds).containsExactly("bar")

        exercises.restore(deleted)
        data.awaitWrites()

        assertThat(row().deletedAt).isNull()
        assertThat(option("bar").deletedAt).isNull()
        assertThat(option("bar").convention).isEqualTo(Known.TOTAL_INCL_BAR.code)
        assertThat(option("bell").deletedAt).isNotNull()
    }

    @Test
    fun aReferencedExerciseIsNotDeleted() {
        referToExercise()
        val before = row()

        assertThat(delete()).isNull()

        assertThat(row()).isEqualTo(before)
        assertThat(option("bar").deletedAt).isNull()
    }

    @Test
    fun anExerciseWithAReferencedOptionIsNotDeleted() {
        referToOption("bell")

        assertThat(delete()).isNull()
        assertThat(row().deletedAt).isNull()
        assertThat(references()).isEqualTo(ExerciseReferences(exercise = true, optionIds = setOf("bell")))
    }

    @Test
    fun referencesAreReportedAsTheyAreMade() {
        runBlocking {
            exercises.observeReferences(OWN).test {
                assertThat(awaitItem()).isEqualTo(ExerciseReferences())
                referToExercise()
                assertThat(awaitItem()).isEqualTo(ExerciseReferences(exercise = true))
                referToOption("bar")
                assertThat(awaitItem()).isEqualTo(ExerciseReferences(exercise = true, optionIds = setOf("bar")))
            }
        }
    }

    @Test
    fun anArchivedExerciseKeepsItsReferencesAndCanBeRestored() {
        referToExercise()

        exercises.setArchived(OWN, true)
        data.awaitWrites()

        assertThat(row().archived).isTrue()
        assertThat(shown().name.full).isEqualTo("Landmine Press")
        assertThat(references().exercise).isTrue()

        exercises.setArchived(OWN, false)
        data.awaitWrites()

        assertThat(row().archived).isFalse()
    }

    @Test
    fun theTrackingTypeOfAReferencedExerciseStays() {
        referToExercise()

        exercises.setTrackingType(OWN, TrackingType.Known.DURATION)
        data.awaitWrites()

        assertThat(row().trackingType).isEqualTo(TrackingType.Known.REPS_WEIGHT.code)
    }

    @Test
    fun theTrackingTypeOfAnUnreferencedExerciseChanges() {
        exercises.setTrackingType(OWN, TrackingType.Known.DURATION)
        data.awaitWrites()

        assertThat(row().trackingType).isEqualTo(TrackingType.Known.DURATION.code)
    }

    @Test
    fun theOtherValuesOfAReferencedExerciseStayEditable() {
        referToExercise()

        exercises.saveMovement(OWN, "Angled Press", NewExercise())
        exercises.setVariations(OWN, listOf(variationId("seated")))
        exercises.setMuscles(OWN, listOf(MasterDataFixture.defaultId("chest")))
        exercises.setCooldown(OWN, 120)
        data.awaitWrites()

        assertThat(shown().name.full).isEqualTo("Seated Angled Press")
        assertThat(shown().muscles.map { it.name }).containsExactly("Chest")
        assertThat(shown().cooldownSeconds).isEqualTo(120)
    }

    @Test
    fun anOptionThatALogRefersToKeepsItsConventionAndCannotBeDeleted() {
        referToOption("bell")
        val before = option("bell")

        options.setConvention("bell", Known.SINGLE)
        data.awaitWrites()

        assertThat(removed("bell")).isFalse()
        assertThat(option("bell")).isEqualTo(before)

        options.setConvention("bar", Known.STACK)
        data.awaitWrites()

        assertThat(option("bar").convention).isEqualTo(Known.STACK.code)
    }

    @Test
    fun anArchivedOptionLeavesTheExerciseAndComesBackWhenItsPairIsAddedAgain() {
        referToOption("bell")
        data.update(option("bell").copy(pbMinReps = 8))

        options.archive("bell")
        data.awaitWrites()

        assertThat(shown().options.map { it.id }).containsExactly("bar")
        assertThat(shown().archivedOptions.map { it.id }).containsExactly("bell")

        options.add(OWN, NewOption("again", equipmentId("dumbbell"), Known.PER_HAND, 2))
        data.awaitWrites()

        assertThat(data.optionRow("again")).isNull()
        assertThat(option("bell").archived).isFalse()
        assertThat(option("bell").pbMinReps).isEqualTo(8)
        assertThat(shown().options.map { it.id }).containsExactly("bar", "bell")
    }

    @Test
    fun anOptionCannotTakeThePairOfAnArchivedOne() {
        options.add(OWN, NewOption("single", equipmentId("dumbbell"), Known.SINGLE, 2))
        options.archive("single")
        data.awaitWrites()

        options.setConvention("bell", Known.SINGLE)
        data.awaitWrites()

        assertThat(option("bell").convention).isEqualTo(Known.PER_HAND.code)
    }

    @Test
    fun unarchivingBringsTheOptionBack() {
        options.archive("bar")
        options.unarchive(OWN, NewOption("bar", equipmentId("barbell"), Known.TOTAL_INCL_BAR, 0))
        data.awaitWrites()

        assertThat(option("bar").archived).isFalse()
    }
}
