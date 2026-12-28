package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.testing.portableResource
import org.junit.Assert.assertThrows
import org.junit.Test

class PortableFormatTest {
    private val block = versionOne("v1/exercise-block.denz.json")

    @Test
    fun theCommittedVersionOneFilesKeepTheirMeaningAndBytes() {
        for (name in listOf("v1/exercise.denz.json", "v1/exercise-block.denz.json")) {
            val file = versionOne(name)
            val asWritten = portableResource(name).decodeToString()

            assertThat(PortableValidator.validate(file), name = name).isNull()
            assertThat(PortableJson.encode(file).decodeToString(), name = name)
                .isEqualTo(asWritten.replace(""""schemaVersion": 1""", """"schemaVersion": 3"""))
        }
    }

    @Test
    fun theCommittedVersionTwoFilesKeepTheirMeaningAndBytes() {
        for (name in listOf("v2/gym-everything-available.denz.json", "v2/gym-configured.denz.json")) {
            val bytes = portableResource(name)
            val file = versionTwo(name)

            assertThat(PortableValidator.validate(file), name = name).isNull()
            assertThat(PortableJson.encode(file).decodeToString(), name = name)
                .isEqualTo(bytes.decodeToString().replace(""""schemaVersion": 2""", """"schemaVersion": 3"""))
        }
    }

    @Test
    fun aGymNeedsANameAndAKeyOfItsOwnKind() {
        val file = versionTwo("v2/gym-configured.denz.json")

        fun validated(gym: GymV2) = PortableValidator.validate(file.copy(gyms = listOf(gym)))

        assertThat(validated(file.gyms.single().copy(name = " "))).isEqualTo(InvalidCategory.TEXT)
        assertThat(validated(file.gyms.single().copy(defaultKey = "muscle.chest"))).isEqualTo(InvalidCategory.TEXT)
        assertThat(validated(file.gyms.single().copy(defaultKey = "gym.default"))).isNull()
    }

    @Test
    fun moreThanTwentyGymsMakeTheFileInvalid() {
        val file = versionTwo("v2/gym-configured.denz.json")

        fun validated(count: Int) =
            PortableValidator.validate(
                file.copy(gyms = List(count) { file.gyms.single().copy(ref = "g${it + 1}") }),
            )

        assertThat(validated(20)).isNull()
        assertThat(validated(21)).isEqualTo(InvalidCategory.LIMIT)
    }

    private fun versionOne(name: String) = formatReaders.getValue(1)(portableResource(name))

    private fun versionTwo(name: String) = formatReaders.getValue(2)(portableResource(name))

    @Test
    fun aBlockIsReadBackAsItWasWritten() {
        val written =
            block.copy(
                exerciseBlocks =
                    listOf(
                        ExerciseBlockV1(
                            ref = "b1",
                            exercise = "x1",
                            option = 0,
                            notes = "Pause on the chest.\nKeep the elbows in.",
                            sets =
                                listOf(SetV1(SetKind.WARMUP.code, reps = 10, weightKg = 40.0)) +
                                    List(2) { SetV1(SetKind.WORKING.code, reps = 8, weightKg = 60.0) } +
                                    SetV1(SetKind.WORKING.code, reps = 8, weightKg = 60.0, cooldownSeconds = 120),
                        ),
                    ),
            )

        val read = PortableJson.decode(PortableJson.encode(written))

        assertThat(read).isEqualTo(written)
        assertThat(read).isEqualTo(block)
    }

    @Test
    fun theSixUnitTypesHaveStableCodes() {
        assertThat(UnitType.entries.map { it.code })
            .containsExactly("exercise", "exercise_block", "session", "routine", "program", "gym")
    }

    @Test
    fun aFieldTheFormatDoesNotKnowIsNotRead() {
        val text = portableResource("v1/exercise.denz.json").decodeToString()
        val added = text.replace(""""movement"""", """"archived": true, "movement"""")

        assertThrows(IllegalArgumentException::class.java) { PortableJson.decode(added.encodeToByteArray()) }
    }

    @Test
    fun setsThatDoNotMatchTheTrackingTypeMakeTheFileInvalid() {
        val plank = block.exercises.single().copy(movement = "Plank", trackingType = "duration")
        val refused = block.copy(exercises = listOf(plank))
        val timed =
            refused.copy(
                exerciseBlocks =
                    listOf(block.exerciseBlocks.single().copy(sets = listOf(SetV1("working", durationSeconds = 60)))),
            )

        assertThat(PortableValidator.validate(refused)).isEqualTo(InvalidCategory.CODE)
        assertThat(PortableValidator.validate(timed)).isNull()
    }

    @Test
    fun valuesOutsideTheExerciseRulesMakeTheFileInvalid() {
        fun validated(set: SetV1) =
            PortableValidator.validate(
                block.copy(exerciseBlocks = listOf(block.exerciseBlocks.single().copy(sets = listOf(set)))),
            )

        for (reps in listOf(1, 1_000)) assertThat(validated(SetV1("working", reps = reps))).isNull()
        for (seconds in listOf(0, 600)) assertThat(validated(SetV1("working", cooldownSeconds = seconds))).isNull()
        for (set in listOf(
            SetV1("working", reps = 0),
            SetV1("working", reps = 1_001),
            SetV1("working", cooldownSeconds = -5),
            SetV1("working", cooldownSeconds = 605),
            SetV1("working", weightKg = 1_000.5),
        )) {
            assertThat(validated(set), name = "$set").isEqualTo(InvalidCategory.RANGE)
        }
        assertThat(validated(SetV1("dropset"))).isEqualTo(InvalidCategory.CODE)
    }

    @Test
    fun referencesMustResolveToTheirOwnKind() {
        val exercise = block.exercises.single()

        fun validated(changed: ExerciseV1) = PortableValidator.validate(block.copy(exercises = listOf(changed)))

        assertThat(validated(exercise.copy(muscles = listOf("q1")))).isEqualTo(InvalidCategory.REFERENCE)
        assertThat(validated(exercise.copy(ref = "q1"))).isEqualTo(InvalidCategory.REFERENCE)
        assertThat(PortableValidator.validate(block.copy(root = RootV1("exercise", "b1"))))
            .isEqualTo(InvalidCategory.REFERENCE)
    }
}
