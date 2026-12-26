package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExerciseRepositoryTest {
    private val data = MasterDataFixture()

    @Before
    fun seed() = data.seed()

    @After
    fun close() = data.close()

    private fun library() = runBlocking { data.exerciseRepository.observe().first() }

    private fun exercise(slug: String) = library().exercises.single { it.id == exerciseId(slug) }

    private fun row(slug: String) = checkNotNull(data.exerciseRow(exerciseId(slug)))

    @Test
    fun anExerciseIsGivenOutWithTheNameOfItselfAndOfEachOption() {
        val pullUp = exercise("pull_up")

        assertThat(pullUp.name.full).isEqualTo("Pull-Up")
        assertThat(pullUp.options.map { it.name.full })
            .containsExactly(
                "Pull-Up",
                "Weighted Pull-Up",
                "Assisted Machine Pull-Up",
                "Assisted Resistance Band Pull-Up",
            )
        assertThat(
            pullUp.options
                .first()
                .name.setup,
        ).isEqualTo("Bodyweight")
        assertThat(exercise("rowing").options.map { it.name.full }).containsExactly("Rowing")
    }

    @Test
    fun aRenamedPartShowsInTheNameAtOnce() {
        data.equipmentRepository.saveName(equipmentId("dumbbell"), "DB", NewEquipment())
        data.awaitWrites()

        val incline = exercise("incline_chest_press")

        assertThat(incline.options.map { it.name.full }).contains("Incline DB Chest Press")
        assertThat(incline.options.map { it.equipmentName }).contains("DB")
    }

    @Test
    fun muscleTagsAreInRoleOrderAndHoldOnlyWhatIsTagged() {
        assertThat(exercise("chest_press").muscles.map { it.name })
            .containsExactly("Chest", "Triceps", "Front delts")
        // Groups never contain each other: a Biceps tag brings no other group.
        data.update(
            row("biceps_curl").copy(secondaryMuscleId = null, tertiaryMuscleId = null),
        )
        assertThat(exercise("biceps_curl").muscles.map { it.name }).containsExactly("Biceps")
    }

    @Test
    fun danglingAndRepeatedTagsAreHiddenAndCompactedWithoutWriting() {
        val stored =
            row("chest_press").copy(
                primaryMuscleId = "not-arrived",
                secondaryMuscleId = MasterDataFixture.defaultId("triceps"),
                tertiaryMuscleId = MasterDataFixture.defaultId("triceps"),
            )
        data.update(stored)

        assertThat(exercise("chest_press").muscles.map { it.name }).containsExactly("Triceps")
        assertThat(row("chest_press")).isEqualTo(stored)
    }

    @Test
    fun archivedGroupsAndVariationsKeepTheirPlaceAndDeletedOnesAreLeftOut() {
        data.archive("Chest")
        data.update(checkNotNull(data.variationNamed("Incline")).copy(archived = true))

        assertThat(exercise("incline_chest_press").muscles.map { it.name }).contains("Chest")
        assertThat(exercise("incline_chest_press").name.full).isEqualTo("Incline Chest Press")

        data.update(checkNotNull(data.variationNamed("Incline")).copy(deletedAt = MasterDataFixture.NOW))
        assertThat(exercise("incline_chest_press").name.full).isEqualTo("Chest Press")
    }

    @Test
    fun aVariationThatHasNotArrivedIsLeftOutAndAGapIsClosed() {
        data.update(
            row("chest_press").copy(
                variation1Id = "not-arrived",
                variation2Id = MasterDataFixture.variationId("seated"),
            ),
        )

        assertThat(exercise("chest_press").name.full).isEqualTo("Seated Chest Press")
    }

    @Test
    fun anOptionIsHiddenWhileItsEquipmentOrExerciseIsMissingOrDeleted() {
        val options = data.storedOptions().filter { it.exerciseId == exerciseId("triceps_pushdown") }
        data.update(options.single().copy(equipmentId = "not-arrived"))

        assertThat(exercise("triceps_pushdown").incomplete).isTrue()

        data.update(options.single())
        data.update(row("triceps_pushdown").copy(deletedAt = MasterDataFixture.NOW))
        assertThat(library().exercises.map { it.id }).doesNotContain(exerciseId("triceps_pushdown"))
    }

    @Test
    fun archivedAndDeletedOptionsAreNotListedAndTheRestKeepTheUsersOrder() {
        val options = data.storedOptions().filter { it.exerciseId == exerciseId("lat_pulldown") }
        val machine = options.single { it.equipmentId == equipmentId("machine") }
        data.update(machine.copy(position = 0))
        data.update(options.single { it.id != machine.id }.copy(position = 1))
        assertThat(exercise("lat_pulldown").options.map { it.equipmentName }).containsExactly("Machine", "Cable")

        data.update(machine.copy(archived = true))
        assertThat(exercise("lat_pulldown").options.map { it.equipmentName }).containsExactly("Cable")
    }

    @Test
    fun anUnknownTrackingTypeOrConventionIsKeptAndMarkedUnsupported() {
        data.update(row("plank").copy(trackingType = "tempo", icon = "rocket"))

        val plank = exercise("plank")
        assertThat(plank.unsupported).isTrue()
        assertThat(plank.trackingType).isEqualTo(TrackingType.Unknown("tempo"))
        assertThat(plank.icon).isEqualTo(ExerciseIcon.REPS_WEIGHT)
        assertThat(row("plank").trackingType).isEqualTo("tempo")
        assertThat(exercise("crunch").unsupported).isFalse()

        val option = data.storedOptions().single { it.exerciseId == exerciseId("crunch") }
        data.update(option.copy(convention = "tempo"))
        assertThat(exercise("crunch").unsupported).isTrue()
    }

    @Test
    fun theIconFollowsTheTrackingTypeUnlessOneIsStored() {
        assertThat(exercise("running").icon).isEqualTo(ExerciseIcon.DISTANCE_DURATION)

        data.update(row("running").copy(icon = "duration"))

        assertThat(exercise("running").icon).isEqualTo(ExerciseIcon.DURATION)
    }

    @Test
    fun namesFromElsewhereThatAreTooLongAreCutForDisplayOnly() {
        data.update(row("plank").copy(movement = "a".repeat(61)))

        assertThat(exercise("plank").movement).isEqualTo("a".repeat(60) + "…")
        assertThat(row("plank").movement).isEqualTo("a".repeat(61))
        assertThat(exercise("plank").alternateNames).isEmpty()
    }
}
