package dk.rohden.denz.account.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.LocalDataWiper
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** The removal chosen with the deletion is recorded, so a repeated finish does not remove what was stored since. */
private val DATA_REMOVED_KEY = booleanPreferencesKey("pending_account_deletion_data_removed")

/** The part of a deletion that happens on this device, once the cloud has confirmed it. */
class AccountLocalFinisher
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val account: AccountRepository,
        private val database: DenzDatabase,
        private val localDataWiper: LocalDataWiper,
        private val linkStore: AccountLinkStore,
    ) {
        /**
         * Must run as an item of the write queue. Does nothing before the cloud has confirmed the deletion, unless no
         * account is linked any more, which ends it with the data kept. Can be repeated after an interruption at any
         * point.
         */
        internal suspend fun finish() {
            val preferences = dataStore.data.first()
            val stage = preferences[PENDING_DELETION_STAGE_KEY]
            val confirmed = stage == LOCAL_STAGE
            if (!confirmed && !(stage == CLOUD_STAGE && linkStore.linkOrThrow() == null)) return
            if (confirmed && preferences[AccountLinkStore.PENDING_DELETION_KEY] == LocalDataChoice.Remove.stored) {
                if (preferences[DATA_REMOVED_KEY] == true) {
                    localDataWiper.finishPendingRemoval()
                } else {
                    localDataWiper.wipeAsQueueItem { it[DATA_REMOVED_KEY] = true }
                }
            } else {
                keepData()
            }
            account.deletion.finished(confirmed) {
                it.remove(PENDING_DELETION_STAGE_KEY)
                it.remove(DATA_REMOVED_KEY)
            }
        }

        /** The data stays and counts as never uploaded. */
        private suspend fun keepData() = database.syncStateDao().clearAll()
    }
