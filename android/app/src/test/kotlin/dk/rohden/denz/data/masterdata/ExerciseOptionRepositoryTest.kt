package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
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
class ExerciseOptionRepositoryTest {
    private val data = MasterDataFixture()
    private val options = data.optionRepository

    @Before
    fun seed() {
        data.seed()
        data.exerciseRepository.saveMovement(OWN, "Landmine Press", NewExercise())
        data.awaitWrites()
    }

    @After
    fun close() = data.close()

    private fun option(
        id: String,
        equipment: String,
        convention: Known,
        position: Int = 0,
    ) = NewOption(id, equipmentId(equipment), convention, position)

    private fun add(vararg new: NewOption) {
        new.forEach { options.add(OWN, it) }
        data.awaitWrites()
    }

    private fun own() =
        data
            .storedOptions()
            .filter { it.exerciseId == OWN }
            .sortedBy { it.position }

    private fun exercise(id: String): Exercise =
        runBlocking(Dispatchers.IO) {
            data.exerciseRepository
                .observe()
                .first()
                .exercises
                .first { it.id == id }
        }

    private fun row(id: String = OWN) = checkNotNull(data.exerciseRow(id))

    @Test
    fun optionsKeepTheUsersOrderAndTheSameTypeCanHaveTwoConventions() {
        add(
            option("b", "dumbbell", Known.PER_HAND, 0),
            option("a", "barbell", Known.TOTAL_INCL_BAR, 1),
            option("c", "dumbbell", Known.SINGLE, 2),
        )

        assertThat(exercise(OWN).options.map { it.id }).containsExactly("b", "a", "c")
        assertThat(exercise(OWN).options.map { it.name.full })
            .containsExactly(
                "Dumbbell Landmine Press (pair)",
                "Barbell Landmine Press",
                "Dumbbell Landmine Press (single)",
            )
    }

    @Test
    fun aPairOfEquipmentAndConventionIsThereOnce() {
        add(option("a", "dumbbell", Known.PER_HAND), option("b", "dumbbell", Known.PER_HAND, 1))
        assertThat(own().map { it.id }).containsExactly("a")

        add(option("c", "dumbbell", Known.SINGLE, 1))
        val before = own()
        options.setConvention("c", Known.PER_HAND)
        data.awaitWrites()

        assertThat(own()).isEqualTo(before)
    }

    @Test
    fun aRemovedOptionIsRestoredWithItsConventionThresholdAndPlace() {
        add(option("a", "barbell", Known.TOTAL_INCL_BAR), option("b", "dumbbell", Known.SINGLE, 1))
        data.update(checkNotNull(data.optionRow("a")).copy(pbMinReps = 8))

        options.remove("a")
        data.awaitWrites()
        assertThat(checkNotNull(data.optionRow("a")).deletedAt).isNotNull()
        assertThat(own().map { it.id }).containsExactly("b")

        options.restore(OWN, option("a", "barbell", Known.TOTAL_INCL_BAR))
        data.awaitWrites()

        val restored = checkNotNull(data.optionRow("a"))
        assertThat(restored.deletedAt).isNull()
        assertThat(restored.convention).isEqualTo("total_incl_bar")
        assertThat(restored.pbMinReps).isEqualTo(8)
        assertThat(restored.position).isEqualTo(0)
        assertThat(restored.localRevision > restored.syncedRevision).isTrue()
    }

    @Test
    fun theOptionsChosenBeforeTheMovementAreStoredWithTheNewExercise() {
        val new = NewExercise(options = listOf(option("x", "barbell", Known.TOTAL_INCL_BAR)))
        options.add("later", new.options.single())
        data.awaitWrites()
        assertThat(data.storedOptions().none { it.exerciseId == "later" }).isTrue()

        data.exerciseRepository.saveMovement("later", "Row", new)
        data.awaitWrites()

        assertThat(data.storedOptions().single { it.exerciseId == "later" }.id).isEqualTo("x")
    }

    @Test
    fun changingTheDefaultConventionLeavesTheOptionsThatUseTheType() {
        add(option("a", "kettlebell", Known.SINGLE))

        data.equipmentRepository.setDefaultConvention(equipmentId("kettlebell"), Known.PER_HAND)
        data.awaitWrites()

        assertThat(own().single().convention).isEqualTo("single")
    }

    @Test
    fun turningShowInNameOffShortensTheNameButKeepsTheEquipmentOnTheCard() {
        val id = optionId("running", "treadmill", "bodyweight")
        val running = { exercise(exerciseId("running")).options.single { it.id == id }.name }
        assertThat(running().full).isEqualTo("Treadmill Running")

        data.equipmentRepository.setShowInName(equipmentId("treadmill"), false)
        data.awaitWrites()

        assertThat(running().full).isEqualTo("Running")
        assertThat(running().setup).isEqualTo("Treadmill")
    }

    @Test
    fun aTrackingTypeChangeIsStoredAndTheConventionKept() {
        add(option("a", "dumbbell", Known.PER_HAND))

        data.exerciseRepository.setTrackingType(OWN, TrackingType.Known.DURATION)
        data.awaitWrites()
        assertThat(row().trackingType).isEqualTo("duration")
        data.exerciseRepository.setTrackingType(OWN, TrackingType.Known.REPS)
        data.exerciseRepository.setTrackingType(OWN, TrackingType.Known.REPS_WEIGHT)
        data.awaitWrites()

        assertThat(row().trackingType).isEqualTo("reps_weight")
        assertThat(own().single().convention).isEqualTo("per_hand")
    }

    @Test
    fun anUnknownTrackingTypeIsKeptAndItsOptionsAreNotChanged() {
        add(option("a", "barbell", Known.TOTAL_INCL_BAR))
        data.update(row().copy(trackingType = "carry_time"))
        val before = own()

        data.exerciseRepository.saveMovement(OWN, "Landmine Row", NewExercise())
        data.exerciseRepository.setCooldown(OWN, 120)
        data.exerciseRepository.setTrackingType(OWN, TrackingType.Known.REPS)
        options.setConvention("a", Known.STACK)
        options.remove("a")
        options.add(OWN, option("b", "dumbbell", Known.PER_HAND, 1))
        data.awaitWrites()

        assertThat(row().movement).isEqualTo("Landmine Row")
        assertThat(row().trackingType).isEqualTo("carry_time")
        assertThat(own()).isEqualTo(before)
        assertThat(exercise(OWN).unsupported).isTrue()
    }

    @Test
    fun anUnknownConventionIsKeptAndNothingAboutTrackingOrOptionsChanges() {
        add(option("a", "barbell", Known.TOTAL_INCL_BAR))
        data.update(checkNotNull(data.optionRow("a")).copy(convention = "per_side"))

        data.exerciseRepository.saveMovement(OWN, "Landmine Row", NewExercise())
        data.exerciseRepository.setTrackingType(OWN, TrackingType.Known.REPS)
        options.setConvention("a", Known.STACK)
        options.remove("a")
        data.awaitWrites()

        assertThat(row().trackingType).isEqualTo("reps_weight")
        assertThat(own().single().convention).isEqualTo("per_side")
        assertThat(exercise(OWN).unsupported).isTrue()
    }

    @Test
    fun aPickedIconAndTheCooldownAreStored() {
        assertThat(exercise(OWN).cooldownSeconds).isEqualTo(90)

        data.exerciseRepository.setIcon(OWN, ExerciseIcon.ROWING)
        data.exerciseRepository.setCooldown(OWN, 120)
        data.exerciseRepository.setTrackingType(OWN, TrackingType.Known.DISTANCE)
        data.awaitWrites()

        assertThat(row().icon).isEqualTo("rowing")
        assertThat(row().cooldownSeconds).isEqualTo(120.0)
        assertThat(exercise(OWN).icon).isEqualTo(ExerciseIcon.ROWING)
    }
}
