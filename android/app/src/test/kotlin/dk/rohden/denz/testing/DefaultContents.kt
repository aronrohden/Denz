package dk.rohden.denz.testing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.gym.GymUnitHandler
import dk.rohden.denz.data.program.PlanImports
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.formatReaders
import dk.rohden.denz.portable.data.DEFAULT_CONTENT_VERSION
import dk.rohden.denz.portable.data.DefaultBundle
import dk.rohden.denz.portable.data.DefaultContentImporter
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.time.Clock
import java.util.UUID

/** The bundled default content, as committed. */
val bundleFile: PortableFileV3 by lazy {
    formatReaders.getValue(2)(File("src/main/assets/default_content/defaults.denz.json").readBytes())
}

/** How many default items each table holds. */
val DEFAULT_COUNTS: Map<String, Int> by lazy {
    with(bundleFile) {
        mapOf(
            "muscle_group" to muscleGroups.size,
            "equipment" to equipment.size,
            "variation" to variations.size,
            "exercise" to exercises.size,
            "exercise_equipment_option" to exercises.sumOf { it.options.size },
            "gym" to gyms.size,
        )
    }
}

/** A bundle of another app version, made from the committed one. */
fun defaultBundle(
    version: Int = DEFAULT_CONTENT_VERSION,
    change: PortableFileV3.() -> PortableFileV3 = { this },
) = DefaultBundle(version) { PortableJson.encode(bundleFile.change()) }

fun defaultContentImporter(
    context: Context,
    database: DenzDatabase,
    dataStore: DataStore<Preferences>,
    queue: LocalUserWriteQueue,
    clock: Clock,
    bundle: DefaultBundle = DefaultBundle(context),
) = DefaultContentImporter(
    bundle,
    database,
    dataStore,
    queue,
    gymUnitHandler(database),
    PlanImports(database, clock, IdGenerator { UUID.randomUUID().toString() }),
    clock,
    Dispatchers.IO,
)

private fun gymUnitHandler(database: DenzDatabase) =
    GymUnitHandler(database, IdGenerator { UUID.randomUUID().toString() }, Dispatchers.Default)

/** Only the starter exercises: what an install from before the full default content holds, and a short list. */
fun starterBundle() =
    defaultBundle {
        copy(
            exercises =
                exercises.filter {
                    it.defaultKey?.removePrefix("exercise.") in
                        StarterFixture.exercises
                },
        )
    }

/** The default exercise that the list shows first. */
const val FIRST_DEFAULT_EXERCISE = "Ab Wheel Rollout"
