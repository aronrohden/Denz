package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isBetween
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.portable.EquipmentV1
import dk.rohden.denz.domain.portable.ExerciseV1
import dk.rohden.denz.domain.portable.OptionV1
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.RootV1
import dk.rohden.denz.domain.portable.SCHEMA_VERSION
import dk.rohden.denz.domain.portable.ValidatedContent
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.testing.Importing
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.accepted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

/** The design's targets are for the reference device; a test machine gets this much more. */
private const val SLACK = 5

private const val EXERCISES = 1_000

/** A file just under the size limit; every exercise is one of the user's own with three options. */
private fun largeFile(): PortableFileV3 {
    val alternateNames = (1..5).joinToString(", ") { "A rather long other name number $it" }
    return PortableFileV3(
        format = "denz.share",
        schemaVersion = SCHEMA_VERSION,
        root = RootV1("exercise", "x0"),
        equipment =
            listOf(
                EquipmentV1("q1", null, "Sled", "total_incl_bar", 2.5, true),
                EquipmentV1("q2", null, "Prowler", "total_incl_bar", 2.5, true),
                EquipmentV1("q3", null, "Yoke", "total_incl_bar", 2.5, true),
            ),
        exercises =
            (0 until EXERCISES).map {
                ExerciseV1(
                    ref = "x$it",
                    movement = "Loaded carry number $it",
                    variations = emptyList(),
                    alsoKnownAs = alternateNames,
                    trackingType = "weight_distance",
                    muscles = emptyList(),
                    cooldownSeconds = 90,
                    options =
                        listOf("q1", "q2", "q3").map { equipment ->
                            OptionV1(equipment, "total_incl_bar", 5)
                        },
                )
            },
    )
}

/** As a later unit type that needs many exercises: the file's root is a unit of its own that refers to them all. */
private object AllExercises : UnitHandler {
    override val order = 4
    override val countLabel = 0

    override suspend fun needs(file: PortableFileV3) = mapOf("all" to file.exercises.map { it.ref })

    override suspend fun plan(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
        needed: Set<String>,
        target: ImportTarget?,
    ) = SectionPlan(
        rows = emptyMap(),
        reused = emptySet(),
        created = emptyList(),
        insert = {},
        root = PlannedRoot("all", "All", 0, ExerciseIcon.REPS_WEIGHT),
    )

    override suspend fun isLive(id: String) = true

    override suspend fun delete(
        ids: List<String>,
        now: Instant,
    ) = Unit
}

@RunWith(RobolectricTestRunner::class)
class ImportTimingTest {
    private val data = MasterDataFixture().apply { seed() }

    @After
    fun close() = data.close()

    // The file shares one exercise, and the others are dropped as unused only after all of them have been checked.
    @Test
    fun aFileOfAMebibyteReachesThePreviewInTime() {
        val bytes = PortableJson.encode(largeFile())
        assertThat(bytes.size).isBetween(700_000, 1_048_576)
        // The first run also loads and compiles the code, which the app has done at its start.
        accepted(bytes)

        val (plan, taken) =
            measureTimedValue {
                runBlocking(Dispatchers.IO) { data.importing.planner.plan(accepted(bytes)) }
            }

        assertThat(plan.root.name).isEqualTo("Loaded carry number 0")
        assertThat(taken).isLessThan(1.seconds * SLACK)
    }

    // No shared file holds this many exercises that are used yet, so a unit that uses them all stands in.
    @Test
    fun aThousandExercisesAreSavedInTime() {
        val importing =
            Importing(
                data.database,
                data.queue,
                data.clock,
                data.exerciseRepository,
                data.importer(),
                data.ids,
                mapOf("exercise_block" to AllExercises),
            )
        val content = ValidatedContent(largeFile().copy(root = RootV1("exercise_block", "all")))
        val plan = runBlocking(Dispatchers.IO) { importing.planner.plan(content) }

        val taken = measureTime { runBlocking(Dispatchers.IO) { importing.writer.write(plan) } }

        assertThat(data.storedExercises().count { it.movement.startsWith("Loaded carry") }).isEqualTo(EXERCISES)
        assertThat(taken).isLessThan(2.seconds * SLACK)
    }
}
