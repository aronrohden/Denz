package dk.rohden.denz.sync.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestDriver
import androidx.work.testing.WorkManagerTestInitHelper
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.sync.DirtyRow
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.drawnFirstFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executor
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val TIMEOUT = 20.seconds
internal val SHORT_DEBOUNCE = 500.milliseconds
internal const val WORK_CLOCK = 1_000_000_000_000L

/** The real engine, repository, storage, scheduler and worker in WorkManager's test driver. */
@RunWith(RobolectricTestRunner::class)
abstract class SyncSchedulingHarness {
    @get:Rule
    val folder = TemporaryFolder()

    internal val context: Context = ApplicationProvider.getApplicationContext()
    internal val server = FakeSyncServer(MutableClock())
    internal val scheduler = SyncScheduler(context)
    internal lateinit var phone: SyncDevice
    internal lateinit var tablet: SyncDevice
    internal lateinit var workManager: WorkManager
    internal lateinit var driver: TestDriver

    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server)
        tablet = SyncDevice(folder.root.resolve("tablet"), server)
        initializeWorkManager()
    }

    @After
    fun close() {
        tablet.close()
        phone.close()
    }

    internal open fun taskExecutor(): Executor = SynchronousExecutor()

    internal open fun worker(
        appContext: Context,
        workerClassName: String,
        parameters: WorkerParameters,
    ): ListenableWorker = SyncWorker(appContext, parameters, phone.engine(), scheduler) {}

    private fun initializeWorkManager() {
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = worker(appContext, workerClassName, workerParameters)
            }
        val configuration =
            androidx.work.Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(taskExecutor())
                .setClock { WORK_CLOCK }
                .setWorkerFactory(factory)
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
        workManager = WorkManager.getInstance(context)
        driver = checkNotNull(WorkManagerTestInitHelper.getTestDriver(context))
    }

    internal fun triggers(
        debounce: kotlin.time.Duration = SHORT_DEBOUNCE,
        firstFrame: FirstFrame = drawnFirstFrame(),
    ) = SyncTriggers(
        account = phone.fixture.repository,
        store = phone.store,
        registry = SyncRegistry(),
        scheduler = scheduler,
        queue = phone.fixture.queue,
        firstFrame = firstFrame,
        scope = phone.fixture.scope,
        ioDispatcher = Dispatchers.IO,
        debounce = debounce,
    )

    internal fun test(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) =
        runBlocking { withTimeout(TIMEOUT) { block() } }

    internal suspend fun works(name: String = SYNC_WORK): List<WorkInfo> =
        workManager.getWorkInfosForUniqueWorkFlow(name).first()

    internal suspend fun workIds(): List<UUID> = works().map { it.id }

    internal suspend fun allSyncWork(): List<WorkInfo> = workManager.getWorkInfosByTagFlow(SYNC_TAG).first()

    internal suspend fun queued(name: String = SYNC_WORK): WorkInfo =
        works(name).single { it.state == WorkInfo.State.ENQUEUED }

    internal suspend fun awaitWork(
        id: UUID,
        condition: (WorkInfo) -> Boolean,
    ): WorkInfo = checkNotNull(workManager.getWorkInfoByIdFlow(id).first { it != null && condition(it) })

    /** The network is there: runs the queued one-time sync to its end. */
    internal suspend fun runQueuedSync(): WorkInfo {
        val id = queued().id
        driver.setAllConstraintsMet(id)
        return awaitWork(id) { it.state.isFinished }
    }

    internal suspend fun signedInAndSynced() {
        phone.signIn()
        assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
        server.requests.clear()
    }

    internal fun later() {
        phone.clock.advance(Duration.ofMinutes(1))
        tablet.clock.advance(Duration.ofMinutes(1))
    }

    internal suspend fun dirtyRows(): Set<DirtyRow> = phone.store.dirtyRows(SyncRegistry().types).first()
}
