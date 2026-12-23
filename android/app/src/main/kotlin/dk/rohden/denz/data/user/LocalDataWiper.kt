package dk.rohden.denz.data.user

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class WipeResult {
    REMOVED,

    /** Nothing was changed. */
    CONDITION_NOT_MET,

    /** The removal is recorded but not finished; the next launch tries again. */
    INCOMPLETE,
}

/** Erases every record without tombstones and continues with a new local user. */
@Singleton
class LocalDataWiper
    @Inject
    constructor(
        private val queue: LocalUserWriteQueue,
        private val database: DenzDatabase,
        private val dataStore: DataStore<Preferences>,
        private val localUserRepository: LocalUserRepository,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        private val mutableRecoveryFailed = MutableStateFlow(false)

        /** True once a removal left by an earlier launch could not be finished either. */
        val recoveryFailed: StateFlow<Boolean> = mutableRecoveryFailed.asStateFlow()

        /**
         * [alsoStore] is written together with the record of the removal, which is the point of no return.
         * Throws, with nothing removed, when [condition] cannot be checked or that record cannot be written.
         */
        suspend fun wipe(
            condition: suspend () -> Boolean = { true },
            alsoStore: (MutablePreferences) -> Unit,
        ): WipeResult =
            queue.submit {
                if (!condition()) return@submit WipeResult.CONDITION_NOT_MET
                dataStore.edit { preferences ->
                    preferences[REMOVAL_PENDING_KEY] = true
                    alsoStore(preferences)
                }
                eraseAndStartOver()
            }

        /** Must run as an item of the write queue. */
        internal suspend fun finishPendingRemoval() {
            val pending =
                try {
                    dataStore.data.first()[REMOVAL_PENDING_KEY] == true
                } catch (_: IOException) {
                    false
                }
            if (pending && eraseAndStartOver() == WipeResult.INCOMPLETE) mutableRecoveryFailed.value = true
        }

        private suspend fun eraseAndStartOver(): WipeResult =
            try {
                withContext(ioDispatcher) { database.clearAllTables() }
                localUserRepository.ensureLocalUser()
                dataStore.edit { preferences ->
                    preferences.remove(DevicePreferencesRepository.WELCOME_CARD_HANDLED_KEY)
                    preferences.remove(REMOVAL_PENDING_KEY)
                }
                WipeResult.REMOVED
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                WipeResult.INCOMPLETE
            }

        internal companion object {
            val REMOVAL_PENDING_KEY = booleanPreferencesKey("local_data_removal_pending")
        }
    }
