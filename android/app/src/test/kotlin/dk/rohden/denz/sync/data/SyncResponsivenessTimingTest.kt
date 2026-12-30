package dk.rohden.denz.sync.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNotNull
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.Dispatchers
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

@RunWith(RobolectricTestRunner::class)
class SyncResponsivenessTimingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeSyncServer(MutableClock())
    private lateinit var phone: SyncDevice

    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server, registryWithNotes)
        phone.createNoteTable()
    }

    @After
    fun close() = phone.close()

    @Test
    fun editsAreQuickWhilePagesOfAHundredRowsAreStored() =
        runBlocking {
            withTimeout(TIMEOUT) {
                phone.signIn()
                server.storeNotes(250)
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

                assertThat(durations.maxOrNull()).isNotNull().isLessThan(BATCH_BOUND)
            }
        }
}
