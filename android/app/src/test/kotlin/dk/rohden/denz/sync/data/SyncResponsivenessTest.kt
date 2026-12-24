package dk.rohden.denz.sync.data

import android.os.Looper
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import assertk.assertions.isNotNull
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private val TIMEOUT = 60.seconds

// A regression guard on a shared CI machine; the target on the reference device is 100 ms.
private val BATCH_BOUND = 1.seconds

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

    private fun storeNotesInTheCloud(count: Int) {
        val time = START.toEpochMilli()
        repeat(count) {
            val fields = mapOf("title" to SyncField("note $it", time), "pinned" to SyncField(false, time))
            server.store(SyncRow("test_note", noteId(it), time, null, fields))
        }
    }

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
            storeNotesInTheCloud(250)
            val notesAtEachPull = CopyOnWriteArrayList<Int>()
            server.before = { if (it.pushed == null) notesAtEachPull += noteCount() }
            val durations = CopyOnWriteArrayList<Duration>()
            val writer =
                launch(Dispatchers.Default) {
                    var edit = 0
                    while (isActive) {
                        val start = TimeSource.Monotonic.markNow()
                        phone.fixture.localUser.setDisplayName("Edit ${edit++}")
                        durations += start.elapsedNow()
                    }
                }

            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            writer.cancelAndJoin()

            assertThat(notesAtEachPull.take(3)).containsExactly(0, 100, 200)
            assertThat(noteCount()).isEqualTo(250)
            assertThat(durations.size).isGreaterThan(0)
            assertThat(durations.maxOrNull()).isNotNull().isLessThan(BATCH_BOUND)
        }
}
