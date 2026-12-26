package dk.rohden.denz.sync.data

import androidx.room.withTransaction
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.sync.FieldKind
import dk.rohden.denz.data.sync.FieldSpec
import dk.rohden.denz.data.sync.LocalRow
import dk.rohden.denz.data.sync.SyncEntityType
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncMerge
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRow
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.noteId
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The generic row store on every registered type, and the transactions of pulled pages. */
@RunWith(RobolectricTestRunner::class)
class SyncRowStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var device: SyncDevice
    private val store get() = device.store
    private val types = SyncRegistry().types

    @Before
    fun open() {
        device = SyncDevice(folder.root, server)
    }

    @After
    fun close() = device.close()

    private fun dirty(type: SyncEntityType): List<LocalRow> = buildList { store.forEachDirty(type) { add(it) } }

    private fun sample(
        kind: FieldKind,
        time: Long,
    ): SyncField =
        SyncField(
            when (kind) {
                FieldKind.INTEGER, FieldKind.INSTANT -> 7L
                FieldKind.REAL -> 7.5
                FieldKind.BOOLEAN -> true
                else -> "lb"
            },
            time,
        )

    private fun storedRow(type: SyncEntityType): LocalRow {
        val fields = type.fields.associate { it.name to sample(it.kind, 2) }
        val row = LocalRow(noteId(1), createdAt = 1, deletedAt = null, localRevision = 1, syncedRevision = 0, fields)
        store.insert(type, row)
        return row
    }

    @Test
    fun everyRegisteredTypeIsSelectedWhenDirtyAndReadBackAsWritten() {
        types.forEach { type ->
            // A singleton has its row from the start; other types get one here.
            val row = store.findLive(type) ?: storedRow(type)
            store.markSynced(type, row.id, row.localRevision)
            assertThat(dirty(type)).isEmpty()

            val changed =
                row.copy(
                    localRevision = row.localRevision + 1,
                    syncedRevision = row.localRevision,
                    fields = type.fields.associate { it.name to sample(it.kind, row.createdAt + 5) },
                )
            store.update(type, changed)

            assertThat(dirty(type)).containsExactly(changed)
            assertThat(store.find(type, row.id)).isEqualTo(changed)

            store.resetSynced(type)
            assertThat(dirty(type)).containsExactly(changed.copy(syncedRevision = 0))
        }
    }

    @Test
    fun everyRegisteredTypeStoresADeletionMarkerItHasNeverSeen() {
        types.forEach { type ->
            val marker = SyncRow(type.code, "self", createdAt = 10, deletedAt = 20, fields = emptyMap())
            val received = SyncMerge.received(type, noteId(1), marker)

            store.insert(type, received)

            assertThat(store.find(type, noteId(1))).isEqualTo(received)
            assertThat(dirty(type).map { it.id }.filter { it == noteId(1) }).isEmpty()
        }
    }

    @Test
    fun everyFieldKindKeepsItsValue() {
        val type =
            SyncEntityType(
                code = "test_kinds",
                singleton = false,
                fields = FieldKind.entries.map { FieldSpec(it.name.lowercase() + "_value", it, nullable = true) },
            )
        device.fixture.database.openHelper.writableDatabase.execSQL(
            "CREATE TABLE test_kinds (id TEXT NOT NULL PRIMARY KEY, created_at INTEGER NOT NULL, " +
                "updated_at INTEGER NOT NULL, deleted_at INTEGER, local_revision INTEGER NOT NULL, " +
                "synced_revision INTEGER NOT NULL, text_value TEXT, text_value_changed_at INTEGER, " +
                "code_value TEXT, code_value_changed_at INTEGER, ref_value TEXT, ref_value_changed_at INTEGER, " +
                "integer_value INTEGER, integer_value_changed_at INTEGER, real_value REAL, " +
                "real_value_changed_at INTEGER, boolean_value INTEGER, boolean_value_changed_at INTEGER, " +
                "instant_value INTEGER, instant_value_changed_at INTEGER)",
        )
        val row =
            LocalRow(
                id = noteId(1),
                createdAt = 1,
                deletedAt = null,
                localRevision = 1,
                syncedRevision = 0,
                fields = type.fields.associate { it.name to sample(it.kind, 2) },
            )
        val empty = row.copy(id = noteId(2), fields = type.fields.associate { it.name to SyncField(null, 0) })

        store.insert(type, row)
        store.insert(type, empty)

        assertThat(store.find(type, row.id)).isEqualTo(row)
        assertThat(store.find(type, empty.id)).isEqualTo(empty)
    }

    @Test
    fun aPageAndItsCursorAreStoredTogetherOrNotAtAll() =
        runTest {
            device.signIn()
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)
            val cursor = cursor()
            storeFromAnotherDevice()
            val database = device.fixture.database.openHelper.writableDatabase
            // The second row of the page cannot be stored.
            database.execSQL(
                "CREATE TRIGGER refuse BEFORE UPDATE ON user_preferences BEGIN SELECT RAISE(ABORT, 'refused'); END",
            )

            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)

            assertThat(cursor()).isEqualTo(cursor)
            assertThat(device.name()).isNull()

            database.execSQL("DROP TRIGGER refuse")
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(cursor()).isEqualTo("2")
            assertThat(device.name()).isEqualTo("Aron")
            assertThat(
                device.fixture
                    .userData()
                    .second
                    ?.weightUnit,
            ).isEqualTo(WeightUnit.LB)
        }

    @Test
    fun pulledRowsOfUnknownTypesAndOfOtherIdsAreSkipped() =
        runTest {
            device.signIn()
            val time = serverClock.millis()
            server.store(SyncRow("future_type", noteId(1), time, null, mapOf("title" to SyncField("x", time))))
            server.store(SyncRow("user_profile", noteId(2), time, null, mapOf("display_name" to SyncField("x", time))))
            server.store(
                SyncRow("user_preferences", "self", time, null, mapOf("weight_unit" to SyncField(5L, time))),
            )
            val before = device.fixture.userData()

            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(device.fixture.userData()).isEqualTo(before)
            assertThat(cursor()).isEqualTo("3")
        }

    private suspend fun cursor(): String? =
        device.fixture.database.withTransaction {
            device.fixture.database
                .syncStateDao()
                .find()
                ?.cursor
        }

    private fun storeFromAnotherDevice() {
        val time = serverClock.millis()
        server.store(
            SyncRow("user_profile", "self", time, null, mapOf("display_name" to SyncField("Aron", time))),
        )
        server.store(
            SyncRow("user_preferences", "self", time, null, mapOf("weight_unit" to SyncField("lb", time))),
        )
    }
}
