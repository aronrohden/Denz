package dk.rohden.denz.sync.data

import androidx.room.withTransaction
import dk.rohden.denz.account.data.AccountGoneHandler
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncOutcome {
    /** Done, or nothing to do. */
    SUCCESS,

    /** Try again later. */
    RETRY,

    /** Do not try again until something changes. */
    FAILURE,

    /** The run used its time; run again for the rest. */
    CONTINUE,
}

internal class SyncStopped(
    val outcome: SyncOutcome,
) : Exception()

private const val UNAUTHORIZED = 401
private const val GONE = 410
private const val NEEDS_SIGN_IN = "needs_sign_in"
private const val NETWORK = "network"

/** One sync run for the linked account: binds the local data to it, sends the changes and fetches the account's. */
@Singleton
class SyncEngine
    @Inject
    constructor(
        private val account: AccountRepository,
        private val apis: SyncApiFactory,
        private val database: DenzDatabase,
        private val registry: SyncRegistry,
        private val store: SyncRowStore,
        private val localUser: LocalUserRepository,
        private val clock: Clock,
        private val idGenerator: IdGenerator,
        private val undoWindow: UndoWindow,
        private val scheduler: SyncScheduler,
        private val accountGone: AccountGoneHandler,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        // The one-time and the periodic work are separate to WorkManager, which could run both at once.
        private val running = Mutex()

        suspend fun run(): SyncOutcome =
            running.withLock {
                withContext(ioDispatcher) {
                    when (val gate = account.syncAccount()) {
                        AccountRepository.SyncAccount.SignedOut,
                        AccountRepository.SyncAccount.DeletionPending,
                        -> SyncOutcome.SUCCESS

                        AccountRepository.SyncAccount.RemovalPending,
                        AccountRepository.SyncAccount.Unreadable,
                        -> SyncOutcome.RETRY

                        is AccountRepository.SyncAccount.Linked -> run(gate.accountId)
                    }
                }
            }

        private suspend fun run(accountId: String): SyncOutcome =
            try {
                val run = SyncRun(database, account, accountId, bind(accountId))
                when (account.silentToken(accountId)) {
                    is AccountRepository.SilentToken.Granted -> transfer(run)
                    AccountRepository.SilentToken.NeedsSignIn -> run.failed(NEEDS_SIGN_IN, SyncOutcome.FAILURE)
                    AccountRepository.SilentToken.NetworkError -> run.failed(NETWORK)
                    AccountRepository.SilentToken.AccountChanged -> SyncOutcome.SUCCESS
                }
            } catch (stopped: SyncStopped) {
                stopped.outcome
            }

        // Data bound to another account, or to none, is all sent to this one and everything of it is fetched.
        private suspend fun bind(accountId: String): Long =
            database.withTransaction {
                account.checkGate(accountId)
                val dao = database.syncStateDao()
                val now = clock.millis()
                val stored = dao.find()
                val state =
                    if (stored?.accountId != accountId) {
                        registry.types.forEach(store::resetSynced)
                        dao.clearRejections()
                        SyncStateEntity(
                            accountId = accountId,
                            boundAt = now,
                            cursor = "",
                            registryHash = registry.version,
                        )
                    } else if (stored.registryHash != registry.version) {
                        // Fetches what the previous app version skipped.
                        dao.clearRejections()
                        stored.copy(cursor = "", registryHash = registry.version)
                    } else {
                        stored
                    }
                dao.save(state.copy(lastAttemptAt = now))
                state.boundAt
            }

        private suspend fun transfer(run: SyncRun): SyncOutcome =
            try {
                val api = apis.create(run.accountId)
                val transfer =
                    SyncTransfer(
                        run,
                        api,
                        database,
                        registry,
                        store,
                        localUser,
                        clock,
                        idGenerator,
                        undoWindow.duration(),
                    )
                transfer.transfer()
                run.guarded { state ->
                    database.syncStateDao().save(
                        state.copy(lastSuccessAt = clock.millis(), consecutiveFailures = 0, lastError = null),
                    )
                }
                // Last: this run may itself be the delayed one that this replaces.
                transfer.heldUntil?.let { scheduler.syncAfter(Duration.ofMillis(it - clock.millis())) }
                SyncOutcome.SUCCESS
            } catch (stopped: SyncStopped) {
                throw stopped
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: HttpException) {
                when (failure.code()) {
                    UNAUTHORIZED -> {
                        account.sessionRefused(run.accountId)
                        run.failed(NEEDS_SIGN_IN, SyncOutcome.FAILURE)
                    }

                    GONE -> {
                        accountGone.handle(run.accountId)
                        SyncOutcome.SUCCESS
                    }

                    else -> {
                        run.failed("http_${failure.code()}")
                    }
                }
            } catch (_: IOException) {
                run.failed(NETWORK)
            } catch (_: SerializationException) {
                run.failed("invalid_response")
            } catch (_: Exception) {
                run.failed("failed")
            }

        private suspend fun SyncRun.failed(
            error: String,
            outcome: SyncOutcome = SyncOutcome.RETRY,
        ): SyncOutcome {
            guarded { state ->
                val failures = state.consecutiveFailures + if (outcome == SyncOutcome.RETRY) 1 else 0
                database.syncStateDao().save(state.copy(consecutiveFailures = failures, lastError = error))
            }
            return outcome
        }
    }

/**
 * The batch guard: every transaction of a run reads the gate again, before any row, and stops the run unless the same
 * account is linked with no removal or deletion pending and the data is still bound as it was when the run started.
 */
internal class SyncRun(
    private val database: DenzDatabase,
    private val account: AccountRepository,
    val accountId: String,
    private val boundAt: Long,
) {
    suspend fun <T> guarded(block: suspend (SyncStateEntity) -> T): T =
        database.withTransaction {
            account.checkGate(accountId)
            val state = database.syncStateDao().find()
            if (state == null || state.accountId != accountId || state.boundAt != boundAt) {
                throw SyncStopped(SyncOutcome.RETRY)
            }
            block(state)
        }
}

private suspend fun AccountRepository.checkGate(accountId: String) {
    val outcome =
        when (val gate = syncAccount()) {
            is AccountRepository.SyncAccount.Linked -> {
                if (gate.accountId == accountId) return
                SyncOutcome.SUCCESS
            }

            AccountRepository.SyncAccount.SignedOut,
            AccountRepository.SyncAccount.DeletionPending,
            -> {
                SyncOutcome.SUCCESS
            }

            AccountRepository.SyncAccount.RemovalPending,
            AccountRepository.SyncAccount.Unreadable,
            -> {
                SyncOutcome.RETRY
            }
        }
    throw SyncStopped(outcome)
}
