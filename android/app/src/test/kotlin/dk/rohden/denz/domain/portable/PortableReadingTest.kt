package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.runBlocking
import org.junit.Test

private const val MAX_DISTANCE_M = 1_609_344

/** The checks that every file passes before anything is made of it. */
class PortableReadingTest {
    private val valid = portableResource("v1/exercise.denz.json").decodeToString()
    private val block = formatReaders.getValue(1)(portableResource("v1/exercise-block.denz.json"))
    private val exercise = formatReaders.getValue(1)(valid.encodeToByteArray())

    private fun read(
        bytes: ByteArray,
        format: String = SHARE_FORMAT,
    ) = runBlocking { readPortableFile(bytes, setOf(UnitType.EXERCISE), format) }

    private fun errorOf(bytes: ByteArray) = (read(bytes) as? ReadResult.Refused)?.error

    private fun errorOf(text: String) = errorOf(text.encodeToByteArray())

    private fun errorOf(file: PortableFileV3) = errorOf(PortableJson.encode(file))

    private fun hostile(name: String) = portableResource("hostile/$name")

    private fun accepted(bytes: ByteArray): PortableFileV3 = (read(bytes) as ReadResult.Accepted).content.file

    private fun changed(
        old: String,
        new: String,
    ): String {
        check(old in valid) { "No $old" }
        return valid.replace(old, new)
    }

    private fun invalid(category: InvalidCategory) = PortableError.Invalid(category)

    private fun exerciseWith(change: (ExerciseV1) -> ExerciseV1) =
        errorOf(exercise.copy(exercises = listOf(change(exercise.exercises.single()))))

    @Test
    fun aValidExerciseFileIsAccepted() {
        assertThat(accepted(valid.encodeToByteArray())).isEqualTo(exercise)
    }

    @Test
    fun aFileCutOffInTheMiddleIsDamaged() {
        assertThat(errorOf(hostile("truncated.denz.json"))).isEqualTo(PortableError.Damaged)
    }

    @Test
    fun aJsonFileThatIsNoShareFileIsNotADenzFile() {
        assertThat(errorOf(hostile("not-denz.json"))).isEqualTo(PortableError.NotDenz)
        for (text in listOf("[1]", "5", "{}", changed("\"denz.share\"", "\"denz.defaults\""))) {
            assertThat(errorOf(text), name = text.take(20)).isEqualTo(PortableError.NotDenz)
        }
    }

    @Test
    fun aRecoveryPeriodOutOfRangeIsInvalid() {
        val text = changed("\"recoverySeconds\": 172800", "\"recoverySeconds\": 1800000")

        assertThat(errorOf(text)).isEqualTo(invalid(InvalidCategory.RANGE))
    }

    @Test
    fun aMinimumDistanceIsCheckedAsInTheApp() {
        fun distance(metres: Int) = changed("\"pbMinReps\": 5", "\"pbMinDistanceM\": $metres")

        assertThat(errorOf(distance(MAX_DISTANCE_M))).isNull()
        assertThat(errorOf(distance(MAX_DISTANCE_M + 1))).isEqualTo(invalid(InvalidCategory.RANGE))
    }

    @Test
    fun anUnknownFieldIsInvalid() {
        assertThat(errorOf(hostile("unknown-field.denz.json"))).isEqualTo(invalid(InvalidCategory.STRUCTURE))
    }

    @Test
    fun anUnknownCodeIsInvalid() {
        val codes =
            listOf(
                changed(""""trackingType": "reps_weight"""", """"trackingType": "telepathy""""),
                changed(""""convention": "per_hand"""", """"convention": "per_foot""""),
                changed(""""icon": "kettlebell"""", """"icon": "rocket""""),
                changed(""""type": "exercise"""", """"type": "banana""""),
            )

        for (text in codes) assertThat(errorOf(text)).isEqualTo(invalid(InvalidCategory.CODE))
    }

    @Test
    fun aMovementWithALineBreakOrTooLongIsInvalid() {
        for (movement in listOf("Chest\\nPress", "a".repeat(61), "\\u202EChest", "Chest\\uD800")) {
            val text = changed("\"Chest Press\"", "\"$movement\"")

            assertThat(errorOf(text), name = movement).isEqualTo(invalid(InvalidCategory.TEXT))
        }
    }

    @Test
    fun threeVariationsTheSameOneTwiceOrSixAlternateNamesAreInvalid() {
        val three = List(3) { VariationV1("v${it + 1}", name = "Variation $it") }
        val withThree =
            exercise.copy(
                variations = three,
                exercises = listOf(exercise.exercises.single().copy(variations = three.map { it.ref })),
            )

        assertThat(errorOf(withThree)).isEqualTo(invalid(InvalidCategory.RANGE))
        assertThat(exerciseWith { it.copy(variations = listOf("v1", "v1")) })
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(exerciseWith { it.copy(alsoKnownAs = "a, b, c, d, e, f") })
            .isEqualTo(invalid(InvalidCategory.TEXT))
    }

    @Test
    fun aValueOfAnotherTypeThanItsFieldsIsInvalid() {
        val texts =
            listOf(
                changed(""""cooldownSeconds": 90""", """"cooldownSeconds": "90""""),
                changed(""""showInName": true""", """"showInName": "true""""),
                changed(""""defaultIncrementKg": 2.0""", """"defaultIncrementKg": "2.0""""),
                changed(""""name": "Serratus"""", """"name": 5"""),
                changed(""""name": "Serratus"""", """"name": null"""),
                changed("\"cooldownSeconds\": 90", "\"cooldownSeconds\": 1${"0".repeat(400)}"),
                changed("\"defaultIncrementKg\": 2.0", "\"defaultIncrementKg\": 1e400"),
                changed("\"defaultIncrementKg\": 2.0", "\"defaultIncrementKg\": NaN"),
                changed(""""name": "Serratus"""", """"name": "Serratus", "name": "Neck""""),
            )

        for (text in texts) assertThat(errorOf(text)).isEqualTo(invalid(InvalidCategory.STRUCTURE))
    }

    @Test
    fun aFileOverOneMebibyteIsTooLarge() {
        val padded = valid + " ".repeat(Limits.FILE_BYTES - valid.encodeToByteArray().size)

        assertThat(errorOf(padded)).isNull()
        assertThat(errorOf("$padded ")).isEqualTo(PortableError.TooLarge)
    }

    @Test
    fun moreItemsThanALimitAllowsIsTooLarge() {
        val plain = exercise.exercises.single().copy(variations = emptyList(), muscles = emptyList())
        val option = plain.options.single()
        val blockRoot = block.copy(root = RootV1("exercise", "x1"))
        val tooMany =
            listOf(
                exercise.copy(exercises = List(1_001) { plain.copy(ref = "x${it + 1}", options = emptyList()) }),
                exercise.copy(muscleGroups = List(201) { MuscleGroupV1("m$it", name = "M", recoverySeconds = 0) }),
                exercise.copy(equipment = List(201) { exercise.equipment.single().copy(ref = "q$it") }),
                exercise.copy(variations = List(201) { VariationV1("v$it", name = "V") }),
                exercise.copy(exercises = listOf(plain.copy(options = List(21) { option }))),
                blockRoot.copy(
                    exerciseBlocks =
                        listOf(block.exerciseBlocks.single().copy(sets = List(51) { SetV1("working", reps = 1) })),
                ),
                blockRoot.copy(
                    exerciseBlocks = List(5_000) { ExerciseBlockV1("b$it", "x1", sets = listOf(SetV1("working"))) },
                ),
            )

        for (file in tooMany) {
            val bytes = PortableJson.encode(file)
            check(bytes.size <= Limits.FILE_BYTES)

            assertThat(errorOf(bytes)).isEqualTo(PortableError.TooLarge)
        }
    }

    @Test
    fun aNoteOfAHundredThousandCharactersIsInvalid() {
        fun noted(length: Int) =
            block.copy(
                root = RootV1("exercise", "x1"),
                exerciseBlocks = listOf(block.exerciseBlocks.single().copy(notes = "n".repeat(length))),
            )

        assertThat(errorOf(noted(100_000))).isEqualTo(invalid(InvalidCategory.STRUCTURE))
        assertThat(errorOf(noted(1_001))).isEqualTo(invalid(InvalidCategory.TEXT))
        assertThat(errorOf(noted(1_000))).isNull()
    }

    @Test
    fun thousandsOfNestedArraysAreInvalid() {
        val nested = "[".repeat(10_000) + "]".repeat(10_000)

        assertThat(errorOf(changed("\"m1\",", "$nested,"))).isEqualTo(invalid(InvalidCategory.STRUCTURE))
    }

    @Test
    fun aMissingMuscleGroupIsInvalid() {
        assertThat(errorOf(hostile("missing-muscle-group.denz.json"))).isEqualTo(invalid(InvalidCategory.REFERENCE))
    }

    @Test
    fun aTagThatRefersToEquipmentIsInvalid() {
        assertThat(exerciseWith { it.copy(muscles = listOf("q1")) }).isEqualTo(invalid(InvalidCategory.REFERENCE))
    }

    @Test
    fun aRootThatIsNotThereIsInvalid() {
        assertThat(errorOf(exercise.copy(root = RootV1("exercise", "x9"))))
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(errorOf(exercise.copy(root = null))).isEqualTo(invalid(InvalidCategory.REFERENCE))
    }

    @Test
    fun whatTheRootDoesNotUseIsLeftOut() {
        val file = accepted(hostile("unused-item.denz.json"))

        assertThat(file.muscleGroups.map { it.name }).containsExactly("Chest", "Serratus")
        assertThat(file).isEqualTo(exercise)
    }

    @Test
    fun creditOnAnExerciseIsIgnored() {
        assertThat(accepted(hostile("credit.denz.json")).credit).isNull()
    }

    // A program cannot be imported yet, so the rule is checked on the validator alone.
    @Test
    fun theCreditOfAProgramFollowsTheDisplayNameRules() {
        fun validated(name: String) =
            PortableValidator.validate(exercise.copy(root = RootV1("program", "x1"), credit = CreditV1(name)))

        assertThat(validated("a".repeat(40))).isEqualTo(InvalidCategory.REFERENCE)
        for (name in listOf("", "  ", "a".repeat(41), "Ann\nBo", "\u202EAnn")) {
            assertThat(validated(name), name = name).isEqualTo(InvalidCategory.TEXT)
        }
    }

    @Test
    fun aNameThatLooksLikeAPathIsOnlyText() {
        val file = accepted(hostile("path-text.denz.json"))

        assertThat(file.exercises.single().movement).isEqualTo("../../databases/denz.db")
    }

    @Test
    fun aNewerVersionIsRefusedWhateverElseTheFileHolds() {
        assertThat(errorOf(hostile("newer-version.denz.json"))).isEqualTo(PortableError.NewerVersion)
        assertThat(errorOf("""{"format": "denz.share", "schemaVersion": 4, "holograms": []}"""))
            .isEqualTo(PortableError.NewerVersion)
    }

    @Test
    fun aMissingOrNonNumericVersionIsNotADenzFile() {
        assertThat(errorOf(hostile("missing-version.denz.json"))).isEqualTo(PortableError.NotDenz)
        for (version in listOf("\"1\"", "1.5", "null", "0")) {
            val text = changed("\"schemaVersion\": 1", "\"schemaVersion\": $version")

            assertThat(errorOf(text), name = version).isEqualTo(PortableError.NotDenz)
        }
    }

    @Test
    fun aValidBlockFileCannotBeImportedYet() {
        assertThat(errorOf(portableResource("v1/exercise-block.denz.json")))
            .isEqualTo(PortableError.UnsupportedUnit(UnitType.EXERCISE_BLOCK))
        assertThat(errorOf(changed(""""type": "exercise"""", """"type": "gym"""")))
            .isEqualTo(PortableError.UnsupportedUnit(UnitType.GYM))
    }

    @Test
    fun theDefaultContentFormatHasAVersionAndNoRoot() {
        val defaults = exercise.copy(format = DEFAULTS_FORMAT, root = null, defaultsVersion = 1)

        fun readDefaults(file: PortableFileV3) = read(PortableJson.encode(file), DEFAULTS_FORMAT)

        assertThat(readDefaults(defaults)).isInstanceOf<ReadResult.Accepted>()
        assertThat(readDefaults(defaults.copy(defaultsVersion = null)))
            .isEqualTo(ReadResult.Refused(invalid(InvalidCategory.RANGE)))
        assertThat(readDefaults(defaults.copy(root = exercise.root)))
            .isEqualTo(ReadResult.Refused(invalid(InvalidCategory.STRUCTURE)))
    }
}
