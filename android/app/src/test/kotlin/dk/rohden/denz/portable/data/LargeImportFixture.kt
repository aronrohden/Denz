package dk.rohden.denz.portable.data

import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.portable.EquipmentV1
import dk.rohden.denz.domain.portable.ExerciseV1
import dk.rohden.denz.domain.portable.OptionV1
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.RootV1
import dk.rohden.denz.domain.portable.SCHEMA_VERSION
import dk.rohden.denz.domain.portable.ValidatedContent
import dk.rohden.denz.testing.Importing
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.Instant

internal const val LARGE_FILE_EXERCISES = 1_000

/** A file just under the size limit; every exercise is one of the user's own with three options. */
internal fun largeFile(): PortableFileV3 {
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
            (0 until LARGE_FILE_EXERCISES).map {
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

/** The importing side and the plan of a file whose unit uses all the exercises of [largeFile]. */
internal fun MasterDataFixture.planAllExercises(): Pair<Importing, ImportPlan> {
    val importing =
        Importing(
            database,
            queue,
            clock,
            exerciseRepository,
            importer(),
            ids,
            mapOf("exercise_block" to AllExercises),
        )
    val content = ValidatedContent(largeFile().copy(root = RootV1("exercise_block", "all")))
    return importing to runBlocking(Dispatchers.IO) { importing.planner.plan(content) }
}
