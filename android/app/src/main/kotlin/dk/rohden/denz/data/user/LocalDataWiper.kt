package dk.rohden.denz.data.user

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

enum class WipeResult {
    REMOVED,

    /** Nothing was changed. */
    CONDITION_NOT_MET,

    /** The removal is recorded but not finished; it is repeated until it succeeds. */
    INCOMPLETE,
}

private val retryDelaysMillis = listOf(1_000L, 2_000L, 5_000L, 10_000L)

internal fun removalRetryDelayMillis(failedAttempts: Int): Long =
    retryDelaysMillis[minOf(failedAttempts, retryDelaysMillis.lastIndex)]

/** Files with the user's data that are kept outside the database. */
fun interface LocalFiles {
    /** Throws when a file remains. */
    suspend fun clear()
}

/**
 * Erases every record without tombstones and continues with a new local user and the default content. A removal stays
 * at the head of the write queue until it has succeeded, so nothing is stored that it could still erase.
 */
@Singleton
class LocalDataWiper
    @Inject
    constructor(
        private val queue: LocalUserWriteQueue,
        private val database: DenzDatabase,
        private val dataStore: DataStore<Preferences>,
        private val localUserRepository: LocalUserRepository,
        private val defaultContent: DefaultContent,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val localFiles: LocalFiles,
    ) {
        private val mutableRemovalDelayed = MutableStateFlow(false)
        private val delayReported = AtomicBoolean()

        /** [REMOVAL_WAIT_MILLIS], except where a test shortens it. */
        internal var removalWaitMillis = REMOVAL_WAIT_MILLIS

        /** True from the first failed attempt until [removalDelayShown] or success, at most once per process. */
        val removalDelayed: StateFlow<Boolean> = mutableRemovalDelayed.asStateFlow()

        fun removalDelayShown() {
            mutableRemovalDelayed.value = false
        }

        /**
         * [alsoStore] is written together with the record of the removal, which is the point of no return.
         * Returns [WipeResult.INCOMPLETE] after the first failed attempt, while the removal carries on.
         * Throws, with nothing removed, when [condition] cannot be checked, that record cannot be written, or an
         * earlier removal still holds the queue after [removalWaitMillis].
         */
        suspend fun wipe(
            condition: suspend () -> Boolean = { true },
            alsoStore: (MutablePreferences) -> Unit,
        ): WipeResult {
            // Claimed by whoever is first: the queue starting the removal, or the caller withdrawing it.
            val claimed = AtomicBoolean()
            val turn = CompletableDeferred<Unit>()
            val result = CompletableDeferred<WipeResult>()
            queue.enqueue {
                if (!claimed.compareAndSet(false, true)) return@enqueue
                turn.complete(Unit)
                val outcome =
                    runCatching {
                        if (!condition()) return@runCatching WipeResult.CONDITION_NOT_MET
                        dataStore.edit { preferences ->
                            preferences[REMOVAL_PENDING_KEY] = true
                            alsoStore(preferences)
                        }
                        removeUntilDone(onDelayed = { result.complete(WipeResult.INCOMPLETE) })
                        WipeResult.REMOVED
                    }
                result.completeWith(outcome)
                outcome.onFailure { if (it is CancellationException) throw it }
            }
            val turnTaken = withTimeoutOrNull(removalWaitMillis) { turn.await() } != null
            if (!turnTaken && claimed.compareAndSet(false, true)) throw IOException("An earlier removal is not done")
            return result.await()
        }

        /**
         * As [wipe] for a caller that already is an item of the write queue. Returns once the data is removed.
         * [alsoStore] is written together with the record of the removal.
         */
        internal suspend fun wipeAsQueueItem(alsoStore: (MutablePreferences) -> Unit) {
            dataStore.edit {
                it[REMOVAL_PENDING_KEY] = true
                alsoStore(it)
            }
            removeUntilDone()
        }

        /** Must run as an item of the write queue. */
        internal suspend fun finishPendingRemoval() {
            if (removalPending()) removeUntilDone()
        }

        // Unreadable is not "no removal": an edit stored now could be erased at the next launch.
        private suspend fun removalPending(): Boolean {
            var failedReads = 0
            while (true) {
                try {
                    return dataStore.data.first()[REMOVAL_PENDING_KEY] == true
                } catch (_: CorruptionException) {
                    // No later launch can find a marker in a damaged file.
                    return false
                } catch (_: IOException) {
                    delay(removalRetryDelayMillis(failedReads++))
                }
            }
        }

        private suspend fun removeUntilDone(onDelayed: () -> Unit = {}) {
            var failedAttempts = 0
            while (!eraseAndStartOver()) {
                if (failedAttempts == 0) {
                    if (delayReported.compareAndSet(false, true)) mutableRemovalDelayed.value = true
                    onDelayed()
                }
                delay(removalRetryDelayMillis(failedAttempts++))
            }
        }

        private suspend fun eraseAndStartOver(): Boolean {
            var wasDelayed = false
            return try {
                withContext(ioDispatcher) { database.clearAllTables() }
                localFiles.clear()
                localUserRepository.ensureLocalUser()
                defaultContent.importAgain()
                dataStore.edit { preferences ->
                    preferences.remove(DevicePreferencesRepository.WELCOME_CARD_HANDLED_KEY)
                    preferences.remove(REMOVAL_PENDING_KEY)
                    // Before the marker is gone from disk, so whoever sees it gone sees no delay either.
                    wasDelayed = mutableRemovalDelayed.getAndUpdate { false }
                }
                true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                if (wasDelayed) mutableRemovalDelayed.value = true
                false
            }
        }

        internal companion object {
            val REMOVAL_PENDING_KEY = booleanPreferencesKey("local_data_removal_pending")

            /** How long sign-in, or another removal, waits for a delayed removal. */
            const val REMOVAL_WAIT_MILLIS = 15_000L
        }
    }
