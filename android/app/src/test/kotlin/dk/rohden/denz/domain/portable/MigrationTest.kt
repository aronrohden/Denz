package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.junit.Test

/**
 * The later versions change nothing that version 1 held, so the upgrade of an older file is also proven with a made-up
 * version 0 that gave recovery periods in hours.
 */
internal object OlderFile {
    @Serializable
    private data class FileV0(
        val format: String,
        val schemaVersion: Int,
        val root: RootV1,
        val muscleGroups: List<MuscleGroupV0>,
        val exercises: List<ExerciseV1>,
    )

    @Serializable
    private data class MuscleGroupV0(
        val ref: String,
        val name: String,
        val recoveryHours: Int,
    )

    val readers =
        formatReaders + (0 to { bytes: ByteArray -> migrate(PortableJson.decode(bytes, FileV0.serializer())) })

    val bytes =
        """
        {"format": "denz.share", "schemaVersion": 0, "root": {"type": "exercise", "ref": "x1"},
         "muscleGroups": [{"ref": "m1", "name": "Serratus", "recoveryHours": 24}],
         "exercises": [{"ref": "x1", "movement": "Punch", "variations": [], "trackingType": "reps",
                        "muscles": ["m1"], "cooldownSeconds": 90, "options": []}]}
        """.trimIndent().encodeToByteArray()

    private fun migrate(old: FileV0) =
        PortableFileV1(
            format = old.format,
            schemaVersion = 1,
            root = old.root,
            muscleGroups = old.muscleGroups.map { MuscleGroupV1(it.ref, null, it.name, it.recoveryHours * 3_600) },
            exercises = old.exercises,
        ).toV2().toV3()
}

class MigrationTest {
    private val older = OlderFile.bytes

    private fun read(bytes: ByteArray) =
        runBlocking { readPortableFile(bytes, setOf(UnitType.EXERCISE), readers = OlderFile.readers) }

    @Test
    fun anOlderFileIsUpgradedAndThenCheckedLikeACurrentOne() {
        val file = (read(older) as ReadResult.Accepted).content.file

        assertThat(file.schemaVersion).isEqualTo(SCHEMA_VERSION)
        assertThat(file.muscleGroups.single().recoverySeconds).isEqualTo(86_400)
        assertThat(file.exercises.single().movement).isEqualTo("Punch")
    }

    @Test
    fun anUpgradedFileStillHasToKeepTheRules() {
        val broken = older.decodeToString().replace("24}", "500}").encodeToByteArray()

        assertThat(read(broken)).isEqualTo(ReadResult.Refused(PortableError.Invalid(InvalidCategory.RANGE)))
    }

    @Test
    fun aVersionOneFileIsReadAsTheCurrentVersionWithNoGyms() {
        val file = (read(portableResource("v1/exercise.denz.json")) as ReadResult.Accepted).content.file

        assertThat(file.schemaVersion).isEqualTo(SCHEMA_VERSION)
        assertThat(file.gyms).isEmpty()
    }

    @Test
    fun everyVersionTheAppHasWrittenCanBeRead() {
        assertThat(formatReaders.keys.sorted()).containsExactly(*(1..SCHEMA_VERSION).toList().toTypedArray())
    }
}
