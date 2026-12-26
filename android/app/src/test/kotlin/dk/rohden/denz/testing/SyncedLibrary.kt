package dk.rohden.denz.testing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.data.masterdata.VariationRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.portable.data.DefaultBundle
import dk.rohden.denz.portable.data.DefaultContentRepository
import dk.rohden.denz.sync.data.SyncOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.UUID

/** The master data of one device of the two-device harness, through the repositories the screens use. */
internal class SyncedLibrary(
    val device: SyncDevice,
) {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database get() = device.fixture.database
    private val queue get() = device.fixture.queue

    val muscleGroups = MuscleGroupRepository(database, queue, device.clock)
    val equipment = EquipmentRepository(database, queue, device.clock)
    val variations = VariationRepository(database, queue, device.clock)
    val exercises = ExerciseRepository(context, database, queue, device.clock, emptySet())
    val options = ExerciseOptionRepository(database, queue, device.clock, emptySet())

    private val defaultContent by lazy {
        defaultContentImporter(context, database, device.fixture.dataStore, queue, device.clock)
    }

    val defaults by lazy {
        DefaultContentRepository(database, queue, defaultContent, device.fixture.preferences, device.clock)
    }

    val importing by lazy {
        Importing(
            database,
            queue,
            device.clock,
            exercises,
            defaultContent,
            IdGenerator { UUID.randomUUID().toString() },
        )
    }

    suspend fun seed() = withContext(Dispatchers.IO) { defaultContent.import() }

    /** As an install of another version of the default content, such as [starterBundle]. */
    suspend fun seed(bundle: DefaultBundle) =
        withContext(Dispatchers.IO) {
            defaultContentImporter(context, database, device.fixture.dataStore, queue, device.clock, bundle).import()
        }

    /** Returns once every write that was queued before is stored. */
    suspend fun await() = device.fixture.drain()

    suspend fun library() = exercises.observe().first()

    suspend fun exercise(id: String) = library().exercises.single { it.id == id }

    suspend fun muscleGroup(id: String) = muscleGroups.observe().first().singleOrNull { it.id == id }

    suspend fun equipmentType(id: String) = equipment.observe().first().singleOrNull { it.id == id }

    suspend fun variation(id: String) = variations.observe().first().singleOrNull { it.id == id }

    /** The default keys of every stored row of [table], deleted ones included. */
    fun defaultKeys(table: String): List<String> =
        database.openHelper.readableDatabase
            .query("SELECT default_key FROM $table WHERE default_key IS NOT NULL ORDER BY default_key")
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    fun assertOneRowPerDefaultItem() {
        DEFAULT_COUNTS.forEach { (table, count) ->
            val keys = defaultKeys(table)
            assertThat(keys.size, name = table).isEqualTo(count)
            assertThat(keys.distinct(), name = table).isEqualTo(keys)
        }
    }
}

/** Moves every clock past the time in which a deletion can still be undone. */
internal fun later(
    server: MutableClock,
    vararg devices: SyncDevice,
) {
    (devices.map { it.clock } + server).forEach { it.advance(Duration.ofMinutes(1)) }
}

/** Every run succeeds and nothing is refused. */
internal suspend fun syncAll(vararg devices: SyncDevice) {
    devices.forEach {
        assertThat(it.sync()).isEqualTo(SyncOutcome.SUCCESS)
        assertThat(
            it.fixture.database
                .syncStateDao()
                .rejections(),
        ).isEmpty()
    }
}
