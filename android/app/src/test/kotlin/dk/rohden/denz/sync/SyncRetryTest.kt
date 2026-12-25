package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncRow
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.noteType
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Duration

/** Runs that fail part-way, and rows the server refuses. More than 30 notes take more than one request. */
@RunWith(RobolectricTestRunner::class)
class SyncRetryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeSyncServer(MutableClock())
    private lateinit var device: SyncDevice

    @Before
    fun open() {
        device = SyncDevice(folder.root, server, registryWithNotes)
    }

    @After
    fun close() = device.close()

    @Test
    fun aBatchSentAgainAfterALostAnswerChangesNothingAndIsMarkedSynced() =
        runTest {
            signInWithNotes(10)
            server.after = { throw SocketTimeoutException() }
            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)
            val stored = server.rows()
            assertThat(dirty(10)).isEqualTo((1..10).toList())

            server.after = {}
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.pushes.map { it.size }).containsExactly(10, 10)
            assertThat(server.rows()).isEqualTo(stored)
            assertThat(dirty(10)).isEmpty()
        }

    // The accepted exception: the cloud cannot tell this resend from a new edit.
    @Test
    fun aResendAfterALostAnswerFromAClockFarAheadLeavesEveryDeviceWithTheSameValue() =
        runTest {
            val cloud = device.clock.now
            device.clock.advance(Duration.ofHours(1))
            SyncDevice(folder.root.resolve("tablet"), server, registryWithNotes).use { tablet ->
                signInWithNotes(1)
                tablet.createNoteTable()
                tablet.signIn()
                server.after = { throw SocketTimeoutException() }
                assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)
                assertThat(title(server)).isEqualTo("note 0")
                server.after = {}
                tablet.clock.now = cloud.plusSeconds(1)
                assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)
                tablet.editNote(1, "tablet")
                assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)

                assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)
                assertThat(tablet.sync()).isEqualTo(SyncOutcome.SUCCESS)

                val value = title(server)
                assertThat(listOf("note 0", "tablet")).contains(value)
                listOf(device, tablet).forEach {
                    assertThat(
                        it
                            .note(1)
                            ?.fields
                            ?.get("title")
                            ?.v,
                    ).isEqualTo(value)
                    assertThat(it.note(1)?.isDirty).isEqualTo(false)
                }
            }
        }

    @Test
    fun aProcessKilledWhileSendingLosesAndDuplicatesNothing() =
        runTest {
            signInWithNotes(70)
            // The server has stored the second batch when the process dies.
            server.after = { if (server.requests.size == 2) throw CancellationException("killed") }
            assertThat(runCatching { device.sync() }.exceptionOrNull()!!).isInstanceOf<CancellationException>()

            restart()
            assertThat(dirty(70).size).isEqualTo(40)
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.rows().map { it.id }.sorted()).isEqualTo((1..70).map(::noteId))
            assertThat(noteCount()).isEqualTo(70)
            assertThat(dirty(70)).isEmpty()
        }

    @Test
    fun aProcessKilledWhileFetchingLosesAndDuplicatesNothing() =
        runTest {
            device.createNoteTable()
            device.signIn()
            (1..150).forEach { server.store(remoteNote(it)) }
            server.after = { if (server.requests.size == 2) throw CancellationException("killed") }
            assertThat(runCatching { device.sync() }.exceptionOrNull()!!).isInstanceOf<CancellationException>()
            assertThat(noteCount()).isEqualTo(100)

            restart()
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(noteCount()).isEqualTo(150)
            assertThat(dirty(150)).isEmpty()
        }

    @Test
    fun aDroppedConnectionKeepsWhatWasAcceptedAndSendsTheRestLater() =
        runTest {
            signInWithNotes(70)
            server.before = { if (server.requests.size == 2) throw IOException("dropped") }
            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)
            val accepted = server.rows().map { it.id }.toSet()
            assertThat(accepted.size).isEqualTo(30)
            assertThat(dirty(70).map(::noteId).toSet()).isEqualTo((1..70).map(::noteId).toSet() - accepted)

            server.before = {}
            val sentBefore = server.pushes.size
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            val resent = server.pushes.drop(sentBefore).flatten()
            assertThat(resent.map { it.id }.toSet()).isEqualTo((1..70).map(::noteId).toSet() - accepted)
            assertThat(dirty(70)).isEmpty()
        }

    @Test
    fun aRefusedRowStaysUnchangedAndBlocksNoOtherRow() =
        runTest {
            signInWithNotes(40)
            refuse(5)
            val refused = device.note(5)

            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.rows().size).isEqualTo(39)
            assertThat(dirty(40)).containsExactly(5)
            assertThat(device.note(5)).isEqualTo(refused)
            assertThat(rejections().map { listOf(it.type, it.id, it.code, it.registryVersion) })
                .containsExactly(listOf("test_note", noteId(5), "invalid_value", "server-version"))
            assertThat(rejections().single().appVersionCode).isEqualTo(BuildConfig.VERSION_CODE)
        }

    @Test
    fun aRefusedRowIsSentAgainAfterTheCloudIsUpdatedWithoutAnyOtherChange() =
        runTest {
            refusedNote()

            server.registryVersion = "updated"
            server.reject = { null }
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertAccepted()
        }

    @Test
    fun anUpdateOfTheCloudLearnedFromAnotherRowSendsTheRefusedRowInTheSameRun() =
        runTest {
            refusedNote()

            server.registryVersion = "updated"
            server.reject = { null }
            device.addNote(2, "other")
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertAccepted()
        }

    @Test
    fun aRefusedRowIsSentAgainAfterTheAppIsUpdated() =
        runTest {
            refusedNote()
            val rejection = rejections().single()
            device.fixture.database
                .syncStateDao()
                .reject(rejection.copy(appVersionCode = BuildConfig.VERSION_CODE - 1))

            server.reject = { null }
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertAccepted()
        }

    private suspend fun signInWithNotes(count: Int) {
        device.createNoteTable()
        device.signIn()
        repeat(count) { device.addNote(it + 1, "note $it") }
    }

    private fun refuse(number: Int) {
        server.reject = { row -> "invalid_value".takeIf { row.id == noteId(number) } }
    }

    private suspend fun refusedNote() {
        signInWithNotes(1)
        refuse(1)
        assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)
        assertThat(dirty(1)).containsExactly(1)
    }

    private suspend fun assertAccepted() {
        assertThat(
            server
                .row(noteType.code, noteId(1))
                ?.fields
                ?.get("title")
                ?.v,
        ).isEqualTo("note 0")
        assertThat(dirty(1)).isEmpty()
        assertThat(rejections()).isEmpty()
    }

    private fun title(cloud: FakeSyncServer) =
        cloud
            .row(noteType.code, noteId(1))
            ?.fields
            ?.get("title")
            ?.v

    private fun restart() {
        server.after = {}
        device.fixture.restart()
        device.fixture.auth.cached = account()
    }

    private fun remoteNote(number: Int) =
        SyncRow(
            type = noteType.code,
            id = noteId(number),
            createdAt = device.clock.millis(),
            deletedAt = null,
            fields =
                mapOf(
                    "title" to SyncField("remote $number", device.clock.millis()),
                    "pinned" to SyncField(false, device.clock.millis()),
                ),
        )

    private fun dirty(count: Int): List<Int> = (1..count).filter { device.note(it)?.isDirty == true }

    private fun noteCount(): Int =
        device.fixture.database.openHelper.writableDatabase
            .query("SELECT COUNT(*) FROM test_note")
            .use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }

    private suspend fun rejections() =
        device.fixture.database
            .syncStateDao()
            .rejections()
}
