package dk.rohden.denz.sync.data

import android.os.Looper
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncRow
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.START
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

private val TIMEOUT = 60.seconds

internal fun FakeSyncServer.storeNotes(count: Int) {
    val time = START.toEpochMilli()
    repeat(count) {
        val fields = mapOf("title" to SyncField("note $it", time), "pinned" to SyncField(false, time))
        store(SyncRow("test_note", noteId(it), time, null, fields))
    }
}

/** Sync never blocks the app: no lock is held while the network is used, and each batch is short. */
@RunWith(RobolectricTestRunner::class)
class SyncResponsivenessTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeSyncServer(MutableClock())
    private lateinit var phone: SyncDevice

    // Whether each statement ran on the main thread; only recorded while a test asks for it.
    private val statements = CopyOnWriteArrayList<Pair<String, Boolean>>()

    @Volatile
    private var recording = false

    @Before
    fun open() {
        phone =
            SyncDevice(folder.root.resolve("phone"), server, registryWithNotes) {
                if (recording) statements += it to Looper.getMainLooper().isCurrentThread
            }
        phone.createNoteTable()
    }

    @After
    fun close() = phone.close()

    private fun test(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) =
        runBlocking { withTimeout(TIMEOUT) { block() } }

    private fun noteCount(): Int =
        phone.fixture.database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM test_note").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    @Test
    fun anEditIsStoredWhileABatchOfALargeFirstUploadIsOnItsWay() =
        test {
            phone.signIn()
            repeat(200) { phone.addNote(it, "note $it") }
            val arrived = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val onMainThread = CopyOnWriteArrayList<Boolean>()
            server.before = {
                onMainThread += Looper.getMainLooper().isCurrentThread
                arrived.complete(Unit)
                release.await()
            }
            val run = async(Dispatchers.Default) { phone.sync() }
            arrived.await()

            phone.fixture.localUser.setDisplayName("During the upload")

            assertThat(phone.name()).isEqualTo("During the upload")
            release.complete(Unit)
            assertThat(run.await()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(onMainThread.any { it }).isFalse()
            assertThat(
                server
                    .row("user_profile")
                    ?.fields
                    ?.get("display_name")
                    ?.v,
            ).isEqualTo("During the upload")
        }

    @Test
    fun aLargeFirstUploadStartedOnTheMainThreadUsesTheNetworkAndTheDatabaseElsewhere() =
        test {
            phone.signIn()
            repeat(200) { phone.addNote(it, "note $it") }
            val requestsOnMain = CopyOnWriteArrayList<Boolean>()
            server.before = { requestsOnMain += Looper.getMainLooper().isCurrentThread }
            assertThat(Looper.getMainLooper().isCurrentThread).isTrue()
            recording = true

            // Undispatched: the run starts on this, the main thread, and has to leave it by itself.
            val run = async(start = CoroutineStart.UNDISPATCHED) { phone.sync() }
            assertThat(run.await()).isEqualTo(SyncOutcome.SUCCESS)
            recording = false

            assertThat(server.pushes.sumOf { it.size }).isEqualTo(200)
            assertThat(requestsOnMain.size).isGreaterThan(1)
            assertThat(requestsOnMain.filter { it }).isEmpty()
            assertThat(statements.filter { "test_note" in it.first }.size).isGreaterThan(200)
            assertThat(statements.filter { it.second }).isEmpty()
        }

    @Test
    fun aCloudThatNeverAnswersDelaysNoEdit() =
        test {
            phone.signIn()
            val arrived = CompletableDeferred<Unit>()
            server.before = {
                arrived.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
            val run = async(Dispatchers.Default) { phone.sync() }
            arrived.await()

            repeat(3) { phone.fixture.localUser.setDisplayName("Edit $it") }

            assertThat(phone.name()).isEqualTo("Edit 2")
            run.cancelAndJoin()
        }

    @Test
    fun editsProceedWhilePagesOfAHundredRowsAreStoredOneTransactionEach() =
        test {
            phone.signIn()
            server.storeNotes(250)
            val notesAtEachPull = CopyOnWriteArrayList<Int>()
            server.before = { if (it.pushed == null) notesAtEachPull += noteCount() }
            val edits = AtomicInteger()
            val writer =
                launch(Dispatchers.Default) {
                    while (isActive) {
                        phone.fixture.localUser.setDisplayName("Edit ${edits.get()}")
                        edits.incrementAndGet()
                    }
                }

            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            writer.cancelAndJoin()

            assertThat(notesAtEachPull.take(3)).containsExactly(0, 100, 200)
            assertThat(noteCount()).isEqualTo(250)
            assertThat(edits.get()).isGreaterThan(0)
        }
}
