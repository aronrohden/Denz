package dk.rohden.denz.testing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.MuscleGroupEntity
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.data.masterdata.StarterSet
import dk.rohden.denz.data.masterdata.StarterSetSeeder
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

/** Real master data storage in memory, with a fixed clock and counted ids. */
class MasterDataFixture : AutoCloseable {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    val database: DenzDatabase =
        Room.inMemoryDatabaseBuilder(context, DenzDatabase::class.java).allowMainThreadQueries().build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val dataStore = MemoryDataStore()
    private val generated = AtomicInteger()

    val queue = LocalUserWriteQueue(scope)
    val clock: Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    val ids = IdGenerator { "group-${generated.incrementAndGet()}" }
    val repository = MuscleGroupRepository(database, queue, clock)

    fun seeder(starterSet: StarterSet = StarterSet()) =
        StarterSetSeeder(context, starterSet, database, dataStore, queue, clock)

    fun seed(starterSet: StarterSet = StarterSet()) = runBlocking(Dispatchers.IO) { seeder(starterSet).seed() }

    /** Returns once every write that was queued before is stored. */
    fun awaitWrites() = runBlocking(Dispatchers.IO) { queue.submit {} }

    fun stored(): List<MuscleGroupEntity> = runBlocking(Dispatchers.IO) { database.muscleGroupDao().findLive() }

    fun storedNamed(name: String): MuscleGroupEntity? = stored().firstOrNull { it.name == name }

    fun row(id: String): MuscleGroupEntity? =
        runBlocking(Dispatchers.IO) { database.muscleGroupDao().findByIdIncludingDeleted(id) }

    fun update(group: MuscleGroupEntity) = runBlocking(Dispatchers.IO) { database.muscleGroupDao().update(group) }

    fun archive(name: String) = update(checkNotNull(storedNamed(name)).copy(archived = true))

    fun delete(name: String) = update(checkNotNull(storedNamed(name)).copy(deletedAt = NOW))

    override fun close() {
        awaitWrites()
        scope.cancel()
        database.close()
    }

    companion object {
        val NOW: Instant = Instant.parse("2026-12-20T08:00:00Z")

        fun defaultId(slug: String) = DefaultIds.of("muscle_group", "muscle.$slug")
    }
}

private class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(state.value).also { state.value = it }
}
