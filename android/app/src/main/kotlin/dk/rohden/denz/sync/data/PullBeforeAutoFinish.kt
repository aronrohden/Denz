package dk.rohden.denz.sync.data

import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.network.NetworkMonitor
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

private val LONGEST_WAIT = 15.seconds

/**
 * Fetches the account's changes before a due auto-finish, so that a workout that was continued or logged elsewhere is
 * not finished here. Without a sync, or without one that answers in time, the finish goes ahead.
 */
class PullBeforeAutoFinish internal constructor(
    private val account: StateFlow<AccountState>,
    private val network: NetworkMonitor,
    private val requestSync: suspend () -> Unit,
    private val database: DenzDatabase,
    private val clock: Clock,
) {
    @Inject
    constructor(
        account: AccountRepository,
        network: NetworkMonitor,
        scheduler: SyncScheduler,
        database: DenzDatabase,
        clock: Clock,
    ) : this(account.state, network, scheduler::syncNow, database, clock)

    suspend fun await() {
        if (account.first { it != AccountState.Loading } !is AccountState.SignedIn || !network.isOnline()) return
        val startedAt = clock.millis()
        withTimeoutOrNull(LONGEST_WAIT) { awaitSync(startedAt) }
    }

    // A run succeeds only after its pull. A failure counts when a run that started after the wait began records it.
    private suspend fun awaitSync(startedAt: Long) {
        val states = database.syncStateDao()
        var earlier = states.find()
        requestSync()
        states.observe().first { state ->
            when {
                state == null -> {
                    false
                }

                (state.lastSuccessAt ?: 0) >= startedAt -> {
                    true
                }

                (state.lastAttemptAt ?: 0) < startedAt -> {
                    earlier = state
                    false
                }

                else -> {
                    state.failedSince(earlier)
                }
            }
        }
    }

    private fun SyncStateEntity.failedSince(earlier: SyncStateEntity?): Boolean =
        consecutiveFailures > (earlier?.consecutiveFailures ?: 0) ||
            (lastError != null && lastError != earlier?.lastError)
}
