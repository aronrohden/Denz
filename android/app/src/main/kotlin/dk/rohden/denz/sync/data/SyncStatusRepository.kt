package dk.rohden.denz.sync.data

import androidx.room.withTransaction
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.data.sync.SyncEntityType
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isNeverSent
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

private class Stored(
    val state: SyncStateEntity? = null,
    val rejections: Int = 0,
    val signedInAt: Long? = null,
)

/** The sync status of the signed-in account, updated while collected, from the first frame on. */
@Singleton
class SyncStatusRepository internal constructor(
    private val account: AccountRepository,
    private val database: DenzDatabase,
    private val store: SyncRowStore,
    private val registry: SyncRegistry,
    private val network: NetworkMonitor,
    private val scheduler: SyncScheduler,
    private val clock: Clock,
    private val firstFrame: FirstFrame,
    scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val tick: Duration,
) {
    @Inject
    constructor(
        account: AccountRepository,
        database: DenzDatabase,
        store: SyncRowStore,
        registry: SyncRegistry,
        network: NetworkMonitor,
        scheduler: SyncScheduler,
        clock: Clock,
        firstFrame: FirstFrame,
        @ApplicationScope scope: CoroutineScope,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(account, database, store, registry, network, scheduler, clock, firstFrame, scope, ioDispatcher, 1.minutes)

    val status: StateFlow<SyncStatus> =
        inputs(running = scheduler.running(), waiting = waiting())
            .map { SyncStatusRules.status(it, clock.instant()) }
            .flowOn(ioDispatcher)
            .stateIn(scope, SharingStarted.WhileSubscribed(), SyncStatus.Hidden)

    /**
     * Does not ask WorkManager what runs, so showing it never initialises WorkManager, nor what waits to be sent,
     * which it does not depend on.
     */
    val attention: StateFlow<Boolean> =
        inputs(running = flowOf(false), waiting = flowOf(0))
            .map { SyncStatusRules.needsAttention(it, clock.instant()) }
            .distinctUntilChanged()
            .flowOn(ioDispatcher)
            .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    /** Forgets the refusals and syncs at once. */
    suspend fun tryAgain() {
        withContext(ioDispatcher) {
            database.syncStateDao().clearRejections()
            scheduler.retryNow()
        }
    }

    private fun inputs(
        running: Flow<Boolean>,
        waiting: Flow<Int>,
    ): Flow<SyncStatusInput> =
        flow {
            firstFrame.await()
            emitAll(accountInputs(running, waiting))
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun accountInputs(
        running: Flow<Boolean>,
        waiting: Flow<Int>,
    ): Flow<SyncStatusInput> =
        account.state.flatMapLatest { state ->
            if (state !is AccountState.SignedIn && state !is AccountState.SignInAgain) {
                flowOf(SyncStatusInput(signedIn = false))
            } else {
                combine(network.observe(), running, stored(), waiting, ticks()) { online, busy, stored, dirty, _ ->
                    SyncStatusInput(
                        signedIn = true,
                        online = online,
                        running = busy,
                        dirtyCount = dirty,
                        rejectionCount = stored.rejections,
                        needsSignIn = state is AccountState.SignInAgain,
                        consecutiveFailures = stored.state?.consecutiveFailures ?: 0,
                        lastSuccessAt = stored.state?.lastSuccessAt?.let(Instant::ofEpochMilli),
                        signedInAt = stored.signedInAt?.let(Instant::ofEpochMilli),
                    )
                }
            }
        }

    // What was stored for another account says nothing about the linked one.
    private fun stored(): Flow<Stored> =
        flow {
            val dao = database.syncStateDao()
            emitAll(
                combine(dao.observe(), dao.observeRejectionCount()) { state, rejections ->
                    val linked = account.syncAccount() as? AccountRepository.SyncAccount.Linked
                    if (state?.accountId == linked?.accountId) {
                        Stored(state, rejections, linked?.signedInAt)
                    } else {
                        Stored(signedInAt = linked?.signedInAt)
                    }
                },
            )
        }

    // Untouched rows are stored and not synced, but never sent.
    private fun waiting(): Flow<Int> =
        flow {
            emitAll(
                store.dirtyRows(registry.types).map {
                    database.withTransaction { registry.types.sumOf(::waitingOf) }
                },
            )
        }

    private fun waitingOf(type: SyncEntityType): Int {
        var waiting = 0
        store.forEachDirty(type) { row ->
            if (!row.isNeverSent(type)) waiting++
            true
        }
        return waiting
    }

    // Times pass without anything being stored.
    private fun ticks(): Flow<Unit> =
        flow {
            while (true) {
                emit(Unit)
                delay(tick)
            }
        }
}
