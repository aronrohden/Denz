package dk.rohden.denz.account.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.LocalDataWiper
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** The part of a deletion that happens on this device, once the cloud has confirmed it. */
class AccountLocalFinisher
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val account: AccountRepository,
        private val database: DenzDatabase,
        private val localDataWiper: LocalDataWiper,
    ) {
        /**
         * Must run as an item of the write queue. Does nothing before the cloud has confirmed the deletion, and can be
         * repeated after an interruption at any point.
         */
        internal suspend fun finish() {
            val preferences = dataStore.data.first()
            if (preferences[PENDING_DELETION_STAGE_KEY] != LOCAL_STAGE) return
            if (preferences[AccountLinkStore.PENDING_DELETION_KEY] == LocalDataChoice.Remove.stored) {
                localDataWiper.wipeAsQueueItem()
            } else {
                keepData()
            }
            account.deletion.finished { it.remove(PENDING_DELETION_STAGE_KEY) }
        }

        /** The data stays and counts as never uploaded. */
        private suspend fun keepData() = database.syncStateDao().clearAll()
    }
