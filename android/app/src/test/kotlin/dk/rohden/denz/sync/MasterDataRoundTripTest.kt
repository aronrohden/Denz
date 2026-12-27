package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.FieldKind
import dk.rohden.denz.data.sync.FieldSpec
import dk.rohden.denz.data.sync.LocalRow
import dk.rohden.denz.data.sync.SyncEntityType
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private val ITEM_TYPES =
    listOf(
        "muscle_group",
        "equipment",
        "variation",
        "exercise",
        "exercise_equipment_option",
        "gym",
        "gym_equipment",
        "gym_plate",
        "program",
        "program_phase",
        "program_day",
        "program_session",
        "program_block",
        "program_set",
    )

/** Every field of the master data, gym and program types, from one device to the other. */
@RunWith(RobolectricTestRunner::class)
class MasterDataRoundTripTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phone: SyncDevice
    private lateinit var tablet: SyncDevice

    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server)
        tablet = SyncDevice(folder.root.resolve("tablet"), server)
    }

    @After
    fun close() {
        tablet.close()
        phone.close()
    }

    @Test
    fun everyValueArrivesAsItWasSent() = roundTrip { _, field -> value(field) }

    @Test
    fun everyMissingValueArrivesAsMissing() = roundTrip { _, field -> if (field.nullable) null else value(field) }

    @Test
    fun codesOfANewerVersionArriveAsTheyWereSent() =
        roundTrip { _, field -> if (field.kind == FieldKind.CODE) "from_a_newer_version" else value(field) }

    private fun roundTrip(value: (SyncEntityType, FieldSpec) -> Any?) =
        runTest {
            phone.signIn()
            tablet.signIn()
            later(serverClock, phone, tablet)
            val sent =
                ITEM_TYPES.map { code ->
                    val type = checkNotNull(SyncRegistry().find(code))
                    val now = phone.clock.millis()
                    val fields = type.fields.associate { it.name to SyncField(value(type, it), now) }
                    // One row as the user makes them, one with the id of default content and one with a derived id.
                    val ids =
                        listOf(noteId(1), DefaultIds.of(code, "test.item"), DefaultIds.derived(code, noteId(1), "2500"))
                    val rows =
                        ids.map { id ->
                            LocalRow(id, now, null, localRevision = 1, syncedRevision = 0, fields)
                                .also { phone.store.insert(type, it) }
                        }
                    type to rows
                }

            syncAll(phone, tablet)

            sent.forEach { (type, rows) ->
                rows.forEach { row ->
                    val received = tablet.store.find(type, row.id)
                    assertThat(received, name = type.code).isNotNull()
                    assertThat(received?.fields, name = type.code).isEqualTo(row.fields)
                }
            }
        }

    // A value within the field's limits that no default has.
    private fun value(field: FieldSpec): Any =
        when (field.kind) {
            FieldKind.TEXT -> "Ægte ${field.name}".take(checkNotNull(field.maxLength))
            FieldKind.CODE -> "per_hand"
            FieldKind.REF -> noteId(2)
            FieldKind.INTEGER, FieldKind.INSTANT -> field.max?.toLong() ?: 1L
            FieldKind.REAL -> checkNotNull(field.max).toDouble() - 0.5
            FieldKind.BOOLEAN -> true
        }
}
