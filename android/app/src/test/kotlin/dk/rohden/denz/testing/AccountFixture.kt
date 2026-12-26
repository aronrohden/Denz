package dk.rohden.denz.testing

import android.app.Activity
import android.content.Context
import android.os.LocaleList
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import dagger.Lazy
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.account.data.AccountDeletionRecovery
import dk.rohden.denz.auth.data.AccountApiFactory
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountSession
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.FirstSignIn
import dk.rohden.denz.auth.data.LocalDataDetector
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.masterdata.StarterSet
import dk.rohden.denz.data.masterdata.StarterSetSeeder
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserInitializer
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.sync.data.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private val BLOCKING_LIMIT = 30.seconds
private const val RENAME_ATTEMPTS = 50
private const val RENAME_RETRY_MILLIS = 10L

// Not synchronous: two threads that follow queued work would then lock WorkManager and Room in opposite orders.
internal val workTaskExecutor: Executor = ForkJoinPool.commonPool()

/** Repeats [tap] until it has had its effect, or fails: runTest cannot stop a busy loop. */
internal fun tapUntil(
    accepted: () -> Boolean,
    tap: () -> Unit,
) {
    val start = TimeSource.Monotonic.markNow()
    while (!accepted()) {
        check(start.elapsedNow() < BLOCKING_LIMIT) { "The tap had no effect within $BLOCKING_LIMIT" }
        tap()
    }
}

/** A DataStore that can refuse writes, or run something before the next read. */
internal class HookedDataStore(
    private val delegate: DataStore<Preferences>,
) : DataStore<Preferences> {
    @Volatile
    var failWrites = false

    @Volatile
    var beforeNextRead: (suspend () -> Unit)? = null

    /** Runs before a write, with what is stored; suspending forever here is a process killed before the write. */
    @Volatile
    var beforeWrite: (suspend (Preferences) -> Unit)? = null

    /** As [beforeWrite], but after the write is on disk. */
    @Volatile
    var afterWrite: (suspend (Preferences) -> Unit)? = null

    /** How many values readers have been given. */
    val reads = MutableStateFlow(0)

    // Windows also refuses to open the file while a writer is replacing it.
    private val readable =
        delegate.data.retryWhen { refused, attempt ->
            val retry = attempt < RENAME_ATTEMPTS - 1 && refused.isRefusedByWindows()
            if (retry) withContext(Dispatchers.IO) { delay(RENAME_RETRY_MILLIS) }
            retry
        }

    override val data: Flow<Preferences> =
        flow {
            beforeNextRead?.also { beforeNextRead = null }?.invoke()
            readable.collect {
                reads.update { count -> count + 1 }
                emit(it)
            }
        }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        if (failWrites) throw IOException("refused")
        beforeWrite?.invoke(readable.first())
        return replacingTheFile { delegate.updateData(transform) }.also { afterWrite?.invoke(it) }
    }

    // Windows, unlike Android, refuses to replace the file while a reader has it open.
    private suspend fun replacingTheFile(write: suspend () -> Preferences): Preferences {
        repeat(RENAME_ATTEMPTS - 1) {
            try {
                return write()
            } catch (refused: IOException) {
                if (!refused.isRefusedByWindows()) throw refused
                // On a real dispatcher, so that a test with a virtual clock does not have to advance it.
                withContext(Dispatchers.IO) { delay(RENAME_RETRY_MILLIS) }
            }
        }
        return write()
    }

    private fun Throwable.isRefusedByWindows(): Boolean =
        message?.startsWith("Unable to rename") == true ||
            generateSequence(this) { it.cause }.any { it is FileNotFoundException }
}

/** The real repository over file-backed Room and DataStore; only sign-in, the API and the network are fakes. */
internal class AccountFixture(
    private val folder: File,
    private val clock: Clock = Clock.fixed(Instant.parse("2026-12-15T08:00:00Z"), ZoneOffset.UTC),
    region: String = "da-DK",
    /** Called for every statement, on the thread that runs it. */
    private val onQuery: ((String) -> Unit)? = null,
) {
    val auth = FakeAuthClient()
    val me = FakeMeApi()

    val network = FakeNetworkMonitor()
    var online by network::online
    val activity = Activity()
    val authClientRequests = AtomicInteger()
    val meApiRequests = AtomicInteger()

    private val previousLocales = LocaleList.getDefault()
    private val ids = AtomicInteger()

    lateinit var scope: CoroutineScope
        private set
    lateinit var database: DenzDatabase
        private set
    lateinit var dataStore: HookedDataStore
        private set
    lateinit var localUser: LocalUserRepository
        private set
    lateinit var preferences: UserPreferencesRepository
        private set
    lateinit var device: DevicePreferencesRepository
        private set
    lateinit var edits: LocalUserEdits
        private set
    lateinit var repository: AccountRepository
        private set
    lateinit var wiper: LocalDataWiper
        private set
    lateinit var queue: LocalUserWriteQueue
        private set

    init {
        LocaleList.setDefault(LocaleList(Locale.forLanguageTag(region)))
        open()
    }

    private fun initializeWorkManager(context: Context) {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .setTaskExecutor(workTaskExecutor)
                .build(),
        )
    }

    private fun open(finishStartUp: Boolean = true) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Sign-out cancels sync work; a test that runs it initialises WorkManager again with its own worker factory.
        initializeWorkManager(context)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        database =
            Room
                .databaseBuilder(
                    context,
                    DenzDatabase::class.java,
                    File(folder, "denz.db").path,
                ).apply { onQuery?.let { setQueryCallback({ sql, _ -> it(sql) }, Runnable::run) } }
                .build()
        dataStore =
            HookedDataStore(
                PreferenceDataStoreFactory.create(scope = scope) { File(folder, "device.preferences_pb") },
            )
        val idPrefix = "user-${ids.incrementAndGet()}"
        val created = AtomicInteger()
        localUser = LocalUserRepository(database, clock, IdGenerator { "$idPrefix-${created.incrementAndGet()}" })
        preferences = UserPreferencesRepository(database, localUser, clock)
        device = DevicePreferencesRepository(dataStore)
        queue = LocalUserWriteQueue(scope)
        edits = LocalUserEdits(localUser, preferences, queue)
        val seeder = StarterSetSeeder(context, StarterSet(), database, dataStore, queue, clock)
        wiper = LocalDataWiper(queue, database, dataStore, localUser, seeder, Dispatchers.IO)
        val linkStore = AccountLinkStore(dataStore, BuildConfig.TENANT_ID, clock)
        val authClient =
            Lazy<AuthClient> {
                authClientRequests.incrementAndGet()
                auth
            }
        val meApi =
            Lazy<AccountApiFactory> {
                meApiRequests.incrementAndGet()
                me
            }
        repository =
            AccountRepository(
                session = AccountSession(authClient, linkStore),
                firstSignIn =
                    FirstSignIn(
                        meApi,
                        linkStore,
                        LocalDataDetector(database, Dispatchers.IO),
                        wiper,
                        queue,
                        Dispatchers.IO,
                    ),
                networkMonitor = network,
                linkStore = linkStore,
                localDataWiper = wiper,
                syncScheduler = SyncScheduler(context),
                scope = scope,
            )
        if (finishStartUp) finishStartUp()
        // Sign-in and sign-out are ignored until the stored link is read.
        runBlocking(Dispatchers.IO) {
            withTimeout(BLOCKING_LIMIT) { repository.state.first { it != AccountState.Loading } }
        }
    }

    /**
     * As at app start: an interrupted removal is finished first, unless the storage refuses it. Returns once everything
     * queued is stored, or once a refused removal holds it back.
     */
    fun finishStartUp() {
        LocalUserInitializer(queue, wiper, localUser, AccountDeletionRecovery(finisher(), deletion())).initialize()
        runBlocking(Dispatchers.IO) {
            withTimeout(BLOCKING_LIMIT) {
                val drained = async { drain() }
                val delayed = async { wiper.removalDelayed.first { it } }
                select {
                    drained.onAwait {}
                    delayed.onAwait {}
                }
                drained.cancel()
                delayed.cancel()
            }
        }
    }

    /** Waits until everything queued so far is stored. */
    suspend fun drain() = queue.submit { }

    /** The storage refuses to remove local data until [allowRemoval]. */
    fun refuseRemoval() {
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE DELETE ON user_profile BEGIN SELECT RAISE(ABORT, 'refused'); END",
        )
    }

    fun allowRemoval() {
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse")
    }

    /** The process is killed; [restart] launches again. */
    fun kill() {
        runBlocking { withTimeout(BLOCKING_LIMIT) { scope.coroutineContext[Job]?.cancelAndJoin() } }
    }

    /**
     * As after the process was killed: everything in memory is gone, the files stay. Without [finishStartUp] the
     * process has started but the app has done nothing yet, as when WorkManager starts it for a sync.
     */
    fun restart(finishStartUp: Boolean = true) {
        shutDown()
        open(finishStartUp)
    }

    fun close() {
        shutDown()
        LocaleList.setDefault(previousLocales)
    }

    private fun shutDown() {
        kill()
        database.close()
    }

    suspend fun awaitState(state: AccountState) {
        repository.state.first { it == state }
    }

    suspend fun awaitMessage(): AccountState.MessageKind = repository.message.first { it != null }!!.kind

    suspend fun awaitStored(condition: (Preferences) -> Boolean): Preferences = dataStore.data.first(condition)

    suspend fun stored(): Preferences = dataStore.data.first()

    suspend fun store(change: suspend (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit { change(it) }
    }

    /** A name, a changed unit and device preferences. */
    suspend fun storeUserData() {
        localUser.setDisplayName("Aron")
        preferences.setWeightUnit(WeightUnit.LB)
        device.setTheme(ThemePreference.DARK)
        device.setWelcomeCardHandled(true)
    }

    suspend fun userData(): Pair<LocalUser?, UserPreferences?> =
        localUser.observe().first() to preferences.observe().first()
}
