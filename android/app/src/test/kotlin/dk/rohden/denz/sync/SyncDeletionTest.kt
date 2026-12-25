package dk.rohden.denz.sync

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.noteType
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** Deletions and their undo, on two devices that both hold one note. */
@RunWith(RobolectricTestRunner::class)
class SyncDeletionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phone: SyncDevice
    private lateinit var tablet: SyncDevice

    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server, registryWithNotes)
        tablet = SyncDevice(folder.root.resolve("tablet"), server, registryWithNotes)
    }

    @After
    fun close() {
        tablet.close()
        phone.close()
    }

    @Test
    fun aDeleteWinsOverAConcurrentEditWhenItSyncsFirst() = deleteAgainstEdit(deleteFirst = true)

    @Test
    fun aDeleteWinsOverAConcurrentEditWhenTheEditSyncsFirst() = deleteAgainstEdit(deleteFirst = false)

    @Test
    fun aDeletionReachesADeviceThatWasOfflineForWeeks() =
        runTest {
            noteOnBoth()
            phone.deleteNote(1)
            pass(Duration.ofSeconds(20))
            sync(phone)

            pass(Duration.ofDays(21))
            sync(tablet)

            assertDeleted(tablet)
            // The marker is kept.
            pass(Duration.ofDays(60))
            sync(tablet, phone)
            assertDeleted(tablet)
            assertDeleted(phone)
        }

    @Test
    fun aDeletionUndoneWithinTheWindowNeverLeavesTheDevice() =
        runTest {
            noteOnBoth()
            phone.deleteNote(1)
            pass(Duration.ofSeconds(9))

            sync(phone, tablet)
            assertThat(tablet.note(1)?.deletedAt).isNull()
            phone.undoDeleteNote(1)
            pass(Duration.ofMinutes(1))
            sync(phone, tablet)

            assertNoDeletionSent()
            listOf(phone, tablet).forEach {
                assertThat(it.note(1)?.deletedAt).isNull()
                assertThat(it.note(1)?.isDirty).isEqualTo(false)
            }
        }

    @Test
    fun aLongerAccessibilityTimeoutKeepsTheDeletionBackForAsLongAsTheSnackbarShows() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            shadowOf(context.getSystemService(AccessibilityManager::class.java)).setInteractiveUiTimeout(30_000)
            noteOnBoth()
            phone.deleteNote(1)
            pass(Duration.ofSeconds(15))

            sync(phone)
            phone.undoDeleteNote(1)
            sync(phone, tablet)

            assertNoDeletionSent()
            assertThat(phone.note(1)?.deletedAt).isNull()
            assertThat(tablet.note(1)?.deletedAt).isNull()

            phone.deleteNote(1)
            pass(Duration.ofSeconds(31))
            sync(phone, tablet)
            assertDeleted(tablet)
        }

    @Test
    fun aDeletionNotUndoneReachesEveryDeviceOnceTheWindowHasEnded() =
        runTest {
            noteOnBoth()
            phone.deleteNote(1)

            sync(phone)
            assertNoDeletionSent()
            assertThat(phone.note(1)?.isDirty).isEqualTo(true)
            pass(Duration.ofSeconds(11))
            sync(phone, tablet)

            assertDeleted(phone)
            assertDeleted(tablet)
        }

    @Test
    fun aDeletionStampedAheadOfACorrectedClockIsHeldForOneWindowOnly() =
        runTest {
            noteOnBoth()
            phone.clock.advance(Duration.ofDays(1))
            phone.deleteNote(1)
            phone.clock.advance(Duration.ofDays(-1))

            sync(phone)
            assertNoDeletionSent()
            // A later run does not start the window again.
            pass(Duration.ofSeconds(6))
            sync(phone)
            assertNoDeletionSent()
            pass(Duration.ofSeconds(5))
            sync(phone, tablet)

            assertDeleted(phone)
            assertDeleted(tablet)
        }

    @Test
    fun anUnsyncedEditOnAnOldDeviceDoesNotBringAnUploadedDeletionBack() =
        runTest {
            noteOnBoth()
            phone.deleteNote(1)
            pass(Duration.ofSeconds(20))
            sync(phone)

            pass(Duration.ofMinutes(1))
            tablet.editNote(1, "Edited")
            sync(tablet, phone)

            assertThat(
                server.pushes
                    .last()
                    .single()
                    .deletedAt,
            ).isNull()
            assertDeleted(tablet)
            assertDeleted(phone)

            // Not even the device that deleted it can restore it any more.
            phone.undoDeleteNote(1)
            sync(phone, tablet)
            assertDeleted(phone)
            assertDeleted(tablet)
        }

    private fun deleteAgainstEdit(deleteFirst: Boolean) =
        runTest {
            noteOnBoth()
            phone.deleteNote(1)
            pass(Duration.ofSeconds(20))
            tablet.editNote(1, "Edited")

            if (deleteFirst) sync(phone, tablet, phone) else sync(tablet, phone, tablet)

            assertDeleted(phone)
            assertDeleted(tablet)
        }

    private suspend fun noteOnBoth() {
        listOf(phone, tablet).forEach {
            it.createNoteTable()
            it.signIn()
        }
        phone.addNote(1, "Squat")
        sync(phone, tablet)
        pass(Duration.ofMinutes(1))
    }

    private fun pass(duration: Duration) {
        listOf(phone.clock, tablet.clock, serverClock).forEach { it.advance(duration) }
    }

    private suspend fun sync(vararg devices: SyncDevice) {
        devices.forEach { assertThat(it.sync()).isEqualTo(SyncOutcome.SUCCESS) }
    }

    private fun assertNoDeletionSent() {
        assertThat(server.pushes.flatten().filter { it.deletedAt != null }).isEmpty()
        assertThat(server.row(noteType.code, noteId(1))?.deletedAt).isNull()
    }

    private fun assertDeleted(device: SyncDevice) {
        assertThat(device.note(1)?.deletedAt).isNotNull()
        assertThat(device.note(1)?.isDirty).isEqualTo(false)
        assertThat(server.row(noteType.code, noteId(1))?.deletedAt).isNotNull()
    }
}
