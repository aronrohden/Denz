package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsAtLeast
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.isBetween
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.portable.CreditV1
import dk.rohden.denz.domain.portable.DEFAULTS_FORMAT
import dk.rohden.denz.domain.portable.ExerciseV1
import dk.rohden.denz.domain.portable.Limits
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.readPortableFile
import dk.rohden.denz.testing.StarterFixture
import dk.rohden.denz.testing.bundleFile
import dk.rohden.denz.testing.withDemoProgram
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

private const val COOLDOWN_SECONDS = 90
private val SLUG = Regex("[a-z0-9_]{1,40}")
private val LINKING_WORDS = setOf("a", "an", "and", "of", "on", "the", "to", "with")

private fun String.isTitleCase() = split(' ', '-').filterNot { it in LINKING_WORDS }.all { it.first().isUpperCase() }

private fun PortableFileV3.keysByPrefix() =
    listOf(
        "muscle" to muscleGroups.map { it.defaultKey },
        "equipment" to equipment.map { it.defaultKey },
        "variation" to variations.map { it.defaultKey },
        "exercise" to exercises.map { it.defaultKey },
        "gym" to gyms.map { it.defaultKey },
        "program" to programs.map { it.defaultKey },
    )

private fun PortableFileV3.namesItsAuthor() = programs.isEmpty() || credit != null

/** What the bundle breaks, beyond what every file must keep. */
private fun defaultsLint(file: PortableFileV3): List<String> =
    buildList {
        fun rule(
            holds: Boolean,
            problem: String,
        ) {
            if (!holds) add(problem)
        }
        val keyed = file.keysByPrefix()
        keyed.forEach { (prefix, keys) ->
            keys.forEach {
                val slug = it?.removePrefix("$prefix.")
                rule(slug != null && slug != it && SLUG.matches(slug), "bad $prefix key $it")
            }
        }
        val equipmentSlugs = file.equipment.associate { it.ref to it.defaultKey?.removePrefix("equipment.") }
        file.exercises.forEach { exercise ->
            val slug = exercise.defaultKey?.removePrefix("exercise.")
            exercise.options.forEach {
                val expected = "option.$slug.${equipmentSlugs[it.equipment]}.${it.convention}"
                rule(it.defaultKey == expected, "option key ${it.defaultKey} is not $expected")
            }
        }
        val keys = keyed.flatMap { it.second } + file.exercises.flatMap { e -> e.options.map { it.defaultKey } }
        rule(keys.size == keys.toSet().size, "keys are not unique")

        rule(file.namesItsAuthor(), "the default programs name no author")

        rule(file.gyms.size == 1, "${file.gyms.size} gyms")
        rule(file.exercises.size in 50..100, "${file.exercises.size} exercises")
        rule(
            file.exercises.map { it.trackingType }.toSet() ==
                TrackingType.Known.entries
                    .map { it.code }
                    .toSet(),
            "a tracking type is missing",
        )
        rule(
            file.exercises.flatMap { e -> e.options.map { it.convention } }.toSet() ==
                WeightConvention.Known.entries
                    .map { it.code }
                    .toSet(),
            "a convention is missing",
        )
        // Variations may be unused, as the picker offers them anyway.
        val muscles = file.exercises.flatMap { it.muscles }.toSet()
        val equipment = file.exercises.flatMap { e -> e.options.map { it.equipment } }.toSet()
        file.muscleGroups.filterNot { it.ref in muscles }.forEach { add("unused ${it.name}") }
        file.equipment.filterNot { it.ref in equipment }.forEach { add("unused ${it.name}") }

        val prefixes = file.variations.map { it.name } + file.equipment.map { it.name }
        file.exercises.forEach { exercise ->
            val movement = exercise.movement
            rule(movement.isTitleCase(), "$movement is not in title case")
            prefixes
                .filter { "$movement ".startsWith("$it ", ignoreCase = true) }
                .forEach { add("$movement starts with $it") }
            rule(exercise.cooldownSeconds == COOLDOWN_SECONDS, "$movement rests ${exercise.cooldownSeconds}")
        }
        val names = file.exercises.map { it.movement.lowercase() to it.variations.toSet() }
        rule(names.size == names.toSet().size, "two exercises have the same movement and variations")
        val movements = file.exercises.map { it.movement.lowercase() }.toSet()
        file.exercises
            .flatMap { it.alsoKnownAs?.split(", ").orEmpty() }
            .filter { it.lowercase() in movements }
            .forEach { add("$it is both a movement and an alternate name") }
    }

class DefaultBundleTest {
    private val bytes = File("src/main/assets/default_content/defaults.denz.json").readBytes()

    private fun read(content: ByteArray) = runBlocking { readPortableFile(content, emptySet(), DEFAULTS_FORMAT) }

    private fun exercise(key: String) = bundleFile.exercises.single { it.defaultKey == "exercise.$key" }

    private fun ref(variation: String) = bundleFile.variations.single { it.defaultKey == "variation.$variation" }.ref

    @Test
    fun theBundlePassesTheReadingPipelineAndTheDefaultsLint() {
        val result = read(bytes)

        assertThat(result).isInstanceOf<ReadResult.Accepted>()
        assertThat((result as ReadResult.Accepted).content.file).isEqualTo(bundleFile)
        assertThat(defaultsLint(bundleFile)).isEmpty()
    }

    @Test
    fun theBundleIsFarBelowTheSizeCap() {
        assertThat(bytes.size).isLessThan(Limits.FILE_BYTES / 8)
    }

    @Test
    fun theVersionConstantIsTheBundlesVersion() {
        assertThat(bundleFile.defaultsVersion).isEqualTo(DEFAULT_CONTENT_VERSION)
    }

    @Test
    fun theProgramsConstantSaysWhetherTheBundleHasAProgram() {
        assertThat(PortableJson.encode(bundleFile).decodeToString().contains("\"programs\""))
            .isEqualTo(DEFAULT_CONTENT_HAS_PROGRAMS)
    }

    @Test
    fun theBundleCoversTheLibrary() {
        assertThat(bundleFile.exercises.size).isBetween(50, 100)
        assertThat(
            bundleFile.exercises
                .map { it.trackingType }
                .toSet()
                .size,
        ).isEqualTo(6)
        assertThat(
            bundleFile.exercises
                .flatMap { e -> e.options.map { it.convention } }
                .toSet()
                .size,
        ).isEqualTo(7)
        assertThat(bundleFile.muscleGroups.size).isEqualTo(StarterFixture.muscleGroups.size)
        assertThat(bundleFile.equipment.size).isEqualTo(StarterFixture.equipment.size)
        assertThat(bundleFile.variations.size).isEqualTo(StarterFixture.variations.size)
    }

    @Test
    fun everyStarterItemIsInTheBundleWithIdenticalValues() {
        val muscles = bundleFile.muscleGroups.associate { it.defaultKey to it }
        StarterFixture.muscleGroups.forEach { (slug, name) ->
            val group = muscles.getValue("muscle.$slug")
            assertThat(group.name).isEqualTo(name)
            assertThat(group.recoverySeconds).isEqualTo(172_800)
        }
        val equipment =
            bundleFile.equipment.associate {
                it.defaultKey to "${it.name}|${it.defaultConvention}|${it.defaultIncrementKg}|${it.showInName}"
            }
        StarterFixture.equipment.forEach { (slug, values) ->
            assertThat(equipment["equipment.$slug"], name = slug).isEqualTo(values)
        }
        val variations = bundleFile.variations.associate { it.defaultKey to it.name }
        StarterFixture.variations.forEach { (slug, name) ->
            assertThat(variations["variation.$slug"], name = slug).isEqualTo(name)
        }
        StarterFixture.exercises.forEach { (slug, values) ->
            assertThat(values(exercise(slug)), name = slug).isEqualTo(values)
            assertThat(exercise(slug).icon).isEqualTo(null)
        }
    }

    // As the fixture writes an exercise; the option keys follow from it, which the lint checks.
    private fun values(exercise: ExerciseV1): String {
        fun slug(key: String?) = checkNotNull(key).substringAfter('.')
        val muscles = bundleFile.muscleGroups.associate { it.ref to slug(it.defaultKey) }
        val equipment = bundleFile.equipment.associate { it.ref to slug(it.defaultKey) }
        val variations = bundleFile.variations.associate { it.ref to slug(it.defaultKey) }
        return listOf(
            exercise.variations.joinToString(",") { variations.getValue(it) },
            exercise.movement,
            exercise.alsoKnownAs.orEmpty(),
            exercise.trackingType,
            exercise.muscles.joinToString(",") { muscles.getValue(it) },
            exercise.options.joinToString(",") { "${equipment.getValue(it.equipment)}:${it.convention}" },
        ).joinToString("|")
    }

    @Test
    fun pressesAreExercisesOfTheirOwn() {
        val presses = listOf("Overhead Press", "Shoulder Press", "Military Press")

        assertThat(bundleFile.exercises.map { it.movement }).containsAtLeast(*presses.toTypedArray())
        assertThat(bundleFile.exercises.flatMap { it.alsoKnownAs?.split(", ").orEmpty() })
            .containsNoneOfThe(presses)
    }

    @Test
    fun curlsAreExercisesOfTheirOwnAndConcentrationCurlHasADumbbell() {
        assertThat(bundleFile.exercises.map { it.movement })
            .containsAtLeast("Biceps Curl", "Hammer Curl", "Concentration Curl")
        val dumbbell = bundleFile.equipment.single { it.defaultKey == "equipment.dumbbell" }.ref
        assertThat(exercise("concentration_curl").options.map { it.equipment }).contains(dumbbell)
    }

    @Test
    fun benchPressIsOnlyAnotherWordForChestPress() {
        assertThat(exercise("chest_press").alsoKnownAs).isEqualTo("Bench Press")
        assertThat(exercise("incline_chest_press").alsoKnownAs).isEqualTo("Bench Press")
        assertThat(exercise("incline_chest_press").variations).containsExactlyInAnyOrder(ref("incline"))
        assertThat(bundleFile.exercises.map { it.movement }).doesNotContain("Bench Press")
    }

    @Test
    fun aMovementThatStartsWithAnEquipmentOrVariationNameFailsTheLint() {
        fun renamed(movement: String) =
            bundleFile.copy(
                exercises = bundleFile.exercises.map { if (it.ref == "x1") it.copy(movement = movement) else it },
            )

        assertThat(defaultsLint(renamed("Cable Crossover"))).contains("Cable Crossover starts with Cable")
        assertThat(defaultsLint(renamed("Seated Press"))).contains("Seated Press starts with Seated")
    }

    @Test
    fun theBundleHasOneDefaultGymWithEverythingAvailable() {
        val gym = bundleFile.gyms.single()

        assertThat(gym.defaultKey).isEqualTo("gym.default")
        assertThat(gym.name).isEqualTo("My gym")
        assertThat(gym.everythingAvailable).isTrue()
        assertThat(gym.platesUnlimited).isTrue()
    }

    @Test
    fun aBundleWithoutExactlyOneGymOrWithAnotherKindOfKeyFailsTheLint() {
        val gym = bundleFile.gyms.single()

        assertThat(defaultsLint(bundleFile.copy(gyms = emptyList()))).contains("0 gyms")
        assertThat(defaultsLint(bundleFile.copy(gyms = listOf(gym, gym.copy(ref = "g2", defaultKey = "gym.other")))))
            .contains("2 gyms")
        assertThat(defaultsLint(bundleFile.copy(gyms = listOf(gym.copy(defaultKey = "muscle.default")))))
            .contains("bad gym key muscle.default")
    }

    @Test
    fun aBundleWithTheDemoProgramPassesTheReadingPipelineAndTheDefaultsLint() {
        val demo = bundleFile.withDemoProgram()

        assertThat(read(PortableJson.encode(demo))).isInstanceOf<ReadResult.Accepted>()
        assertThat(defaultsLint(demo)).isEmpty()
    }

    @Test
    fun aDefaultProgramWithoutAKeyOfItsKindOrAnAuthorFails() {
        val demo = bundleFile.withDemoProgram()
        val program = demo.programs.single()

        assertThat(defaultsLint(demo.copy(programs = listOf(program.copy(defaultKey = null)))))
            .contains("bad program key null")
        assertThat(defaultsLint(demo.copy(credit = null))).contains("the default programs name no author")
        listOf(
            demo.copy(programs = listOf(program.copy(defaultKey = "gym.demo"))),
            demo.copy(credit = CreditV1(" ")),
        ).forEach {
            assertThat(read(PortableJson.encode(it))).isInstanceOf<ReadResult.Refused>()
        }
    }

    @Test
    fun aBrokenBundleFailsTheChecks() {
        val missingReference = bundleFile.copy(muscleGroups = bundleFile.muscleGroups.drop(1))
        val outOfRange =
            bundleFile.copy(exercises = bundleFile.exercises.map { it.copy(cooldownSeconds = 601) })

        listOf(missingReference, outOfRange).forEach {
            assertThat(read(PortableJson.encode(it))).isInstanceOf<ReadResult.Refused>()
        }
        assertThat(defaultsLint(bundleFile.copy(exercises = bundleFile.exercises.take(49))))
            .contains("49 exercises")
    }
}

private fun assertk.Assert<List<String>>.containsNoneOfThe(names: List<String>) =
    given { actual -> assertThat(actual.filter { it in names }).isEmpty() }
