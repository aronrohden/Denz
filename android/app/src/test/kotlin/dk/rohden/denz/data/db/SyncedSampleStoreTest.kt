package dk.rohden.denz.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.di.RandomUuidGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SyncedSampleStoreTest {
    private lateinit var database: SyncedSampleDatabase
    private lateinit var store: SyncedSampleStore
    private val dao get() = database.syncedSampleDao()

    @Before
    fun setUp() {
        database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext<Context>(),
                    SyncedSampleDatabase::class.java,
                ).build()
        store = SyncedSampleStore(database)
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun aRecordCanBeCreatedLocallyWithItsIdImmediately() =
        runBlocking(Dispatchers.IO) {
            val createdAt = Instant.parse("2026-12-15T08:00:00Z")
            val created = store.create("First", RandomUuidGenerator(), createdAt)
            val stored = dao.findByIdIncludingDeleted(created.id)

            val generatedId = UUID.fromString(created.id)
            assertThat(generatedId.toString()).isEqualTo(created.id)
            assertThat(generatedId.version()).isEqualTo(4)
            assertThat(stored!!.id).isEqualTo(created.id)
            assertThat(stored.localRevision > stored.syncedRevision).isTrue()
        }

    @Test
    fun newRecordFieldTimestampsEqualTheCreatedInstantInStoredState() =
        runBlocking(Dispatchers.IO) {
            val createdAt = Instant.parse("2026-12-15T08:00:00Z")

            val created = store.create("First", RandomUuidGenerator(), createdAt)

            val stored = dao.findByIdIncludingDeleted(created.id)!!
            assertThat(stored.createdAt).isEqualTo(createdAt)
            assertThat(stored.updatedAt).isEqualTo(createdAt)
            assertThat(stored.labelChangedAt).isEqualTo(createdAt)
        }

    @Test
    fun aDeletedRecordIsHiddenFromDisplayListsAndCounts() =
        runBlocking(Dispatchers.IO) {
            val first = store.create("First", RandomUuidGenerator(), CREATED_AT)
            val second = store.create("Second", RandomUuidGenerator(), CREATED_AT)
            store.delete(first.id, DELETED_AT)

            assertThat(dao.allLive()).isEqualTo(listOf(second))
            assertThat(dao.countLive()).isEqualTo(1)
        }

    @Test
    fun deletionKeepsTheIdAndStoresTheDeletionInstantAsTheUpdatedTime() =
        runBlocking(Dispatchers.IO) {
            val created = store.create("First", RandomUuidGenerator(), CREATED_AT)

            store.delete(created.id, DELETED_AT)

            val tombstone = dao.findByIdIncludingDeleted(created.id)!!
            assertThat(tombstone.id).isEqualTo(created.id)
            assertThat(tombstone.deletedAt).isEqualTo(DELETED_AT)
            assertThat(tombstone.updatedAt).isEqualTo(DELETED_AT)
        }

    @Test
    fun restoringPreservesFieldsAndTimesAndRemainsDirtyAfterAnAcknowledgedDeletion() =
        runBlocking(Dispatchers.IO) {
            val created = store.create("Original", RandomUuidGenerator(), CREATED_AT)
            val fieldChangedAt = CREATED_AT.plusSeconds(60)
            store.changeLabel(created.id, "Edited", fieldChangedAt)
            val beforeDelete = dao.findByIdIncludingDeleted(created.id)!!
            store.delete(created.id, DELETED_AT)
            store.acknowledge(created.id)
            val deleted = dao.findByIdIncludingDeleted(created.id)!!
            val restoredAt = DELETED_AT.plusSeconds(1)

            store.restore(created.id, restoredAt)

            val restored = dao.findByIdIncludingDeleted(created.id)!!
            assertThat(restored.label).isEqualTo(beforeDelete.label)
            assertThat(restored.labelChangedAt).isEqualTo(beforeDelete.labelChangedAt)
            assertThat(restored.id).isEqualTo(beforeDelete.id)
            assertThat(restored.deletedAt).isNull()
            assertThat(restored.updatedAt).isGreaterThan(deleted.updatedAt)
            assertThat(restored.localRevision).isEqualTo(deleted.localRevision + 1)
            assertThat(restored.isDirty()).isTrue()
            assertThat(dao.allLive()).contains(restored)
        }

    @Test
    fun offlineSignedOutDeletionImmediatelyHidesAndRetainsTheTombstone() =
        runBlocking(Dispatchers.IO) {
            val created = store.create("Local", RandomUuidGenerator(), CREATED_AT)

            store.delete(created.id, DELETED_AT)

            assertThat(dao.allLive()).isEqualTo(emptyList())
            assertThat(dao.findByIdIncludingDeleted(created.id)!!.deletedAt).isEqualTo(DELETED_AT)
        }

    @Test
    fun editsAndDeletionNeverChangeAnIdOrReuseItForTheNextRecord() =
        runBlocking(Dispatchers.IO) {
            val idGenerator = RandomUuidGenerator()
            val created = store.create("Original", idGenerator, CREATED_AT)
            store.changeLabel(created.id, "First edit", CREATED_AT.plusSeconds(10))
            store.changeLabel(created.id, "Second edit", CREATED_AT.plusSeconds(20))
            store.delete(created.id, DELETED_AT)
            val tombstone = dao.findByIdIncludingDeleted(created.id)!!
            val later = store.create("Later", idGenerator, DELETED_AT.plusSeconds(1))

            assertThat(tombstone.id).isEqualTo(created.id)
            assertThat(later.id).isNotEqualTo(created.id)
        }

    private companion object {
        val CREATED_AT = Instant.parse("2026-12-15T08:00:00Z")
        val DELETED_AT = Instant.parse("2026-12-15T10:00:00Z")
    }
}
