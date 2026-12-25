package dk.rohden.denz.sync.data

import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.sync.DirtyRow
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val ChangeDebounce = 5.seconds

/** Schedules sync at app start and, while signed in, shortly after the last of a burst of changes. */
@Singleton
class SyncTriggers internal constructor(
    private val account: AccountRepository,
    private val store: SyncRowStore,
    private val registry: SyncRegistry,
    private val scheduler: SyncScheduler,
    private val queue: LocalUserWriteQueue,
    private val firstFrame: FirstFrame,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val debounce: Duration,
) {
    @Inject
    constructor(
        account: AccountRepository,
        store: SyncRowStore,
        registry: SyncRegistry,
        scheduler: SyncScheduler,
        queue: LocalUserWriteQueue,
        firstFrame: FirstFrame,
        @ApplicationScope scope: CoroutineScope,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(account, store, registry, scheduler, queue, firstFrame, scope, ioDispatcher, ChangeDebounce)

    /** Call once at app start, after `LocalUserInitializer.initialize()`. Nothing happens before the first frame. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        // Undispatched: with the frame already drawn, the start is queued before this returns.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            firstFrame.await()
            // In the write order, so that an interrupted removal of local data is finished first.
            queue.enqueue {
                val gate = account.syncAccount()
                if (gate is AccountRepository.SyncAccount.Linked ||
                    gate == AccountRepository.SyncAccount.RemovalPending
                ) {
                    scheduler.onSignedIn()
                }
            }
            account.state
                .map { it is AccountState.SignedIn }
                .distinctUntilChanged()
                .flatMapLatest { signedIn ->
                    if (signedIn) {
                        store.dirtyRows(registry.types).flowOn(ioDispatcher).afterBurstsOfChanges(debounce)
                    } else {
                        emptyFlow()
                    }
                }.collect { scheduler.syncNow() }
        }
    }
}

/**
 * Emits once, [quiet] after the last of a burst of local writes: a row became dirty, or a dirty row was written again.
 * Rows that got synced do not count, nor do the rows already dirty in the first set: the sync of the app start or of
 * the sign-in covers them.
 */
@OptIn(FlowPreview::class)
internal fun Flow<Set<DirtyRow>>.afterBurstsOfChanges(quiet: Duration = ChangeDebounce): Flow<Unit> =
    flow {
        var known: Set<DirtyRow>? = null
        collect { rows ->
            val changed = known?.containsAll(rows) == false
            known = rows
            if (changed) emit(Unit)
        }
    }.debounce(quiet)
