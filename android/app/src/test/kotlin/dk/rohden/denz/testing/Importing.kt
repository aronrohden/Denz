package dk.rohden.denz.testing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.gym.GymUnitHandler
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.program.PlanImports
import dk.rohden.denz.data.program.PlanUnitHandler
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.domain.portable.ValidatedContent
import dk.rohden.denz.domain.portable.readPortableFile
import dk.rohden.denz.portable.data.EquipmentUnitHandler
import dk.rohden.denz.portable.data.ExerciseUnitHandler
import dk.rohden.denz.portable.data.ImportPlanner
import dk.rohden.denz.portable.data.ImportWriter
import dk.rohden.denz.portable.data.MuscleGroupUnitHandler
import dk.rohden.denz.portable.data.UnitHandler
import dk.rohden.denz.portable.data.VariationUnitHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.Clock

/** The import of a device over its own storage, as Hilt puts it together. */
class Importing(
    database: DenzDatabase,
    queue: LocalUserWriteQueue,
    clock: Clock,
    repository: ExerciseRepository,
    defaults: DefaultContent,
    ids: IdGenerator,
    others: Map<String, UnitHandler> = emptyMap(),
) {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val planImports = PlanImports(database, clock, ids)

    private fun planHandler(
        type: UnitType,
        database: DenzDatabase,
        ids: IdGenerator,
    ) = PlanUnitHandler(type, context, database, planImports, ids)

    val handlers: Map<String, UnitHandler> =
        mapOf(
            "muscle_group" to MuscleGroupUnitHandler(database, defaults, ids),
            "equipment" to EquipmentUnitHandler(database, defaults, ids),
            "variation" to VariationUnitHandler(database, defaults, ids),
            "exercise" to ExerciseUnitHandler(database, repository, defaults, ids, Dispatchers.Default),
            "gym" to GymUnitHandler(database, ids, Dispatchers.Default),
            "exercise_block" to planHandler(UnitType.EXERCISE_BLOCK, database, ids),
            "session" to planHandler(UnitType.SESSION, database, ids),
            "routine" to planHandler(UnitType.ROUTINE, database, ids),
            "program" to planHandler(UnitType.PROGRAM, database, ids),
        ) + others
    val planner = ImportPlanner(database, handlers, defaults, Dispatchers.IO)
    val writer = ImportWriter(database, queue, handlers, clock)
}

/** What the reading pipeline makes of a file that it accepts. */
fun accepted(bytes: ByteArray): ValidatedContent {
    val result = runBlocking { readPortableFile(bytes, UnitType.entries.toSet()) }
    return (result as ReadResult.Accepted).content
}

fun accepted(file: PortableFileV3): ValidatedContent = accepted(PortableJson.encode(file))

/** The committed exercise without its default key, so that it is new on every device. */
fun ownExerciseFile(): ByteArray =
    portableResource("v1/exercise.denz.json")
        .decodeToString()
        .replace(""""defaultKey": "exercise.incline_chest_press",""", "")
        .encodeToByteArray()
