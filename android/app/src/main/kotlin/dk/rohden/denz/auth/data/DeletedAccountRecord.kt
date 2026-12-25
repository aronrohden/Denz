package dk.rohden.denz.auth.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit

/**
 * As [AccountLinkStore.signOutKeepingData] for a deleted account: in the same step the pending deletion ends and the
 * message that says so is recorded as not yet shown.
 */
internal suspend fun AccountLinkStore.finishDeletion(alsoStore: (MutablePreferences) -> Unit) {
    dataStore.edit { preferences ->
        val accountId = preferences[AccountLinkStore.ACCOUNT_ID_KEY]
        writeSignOut(preferences)
        if (accountId != null) preferences[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY] = accountId
        preferences.remove(AccountLinkStore.PENDING_DELETION_KEY)
        preferences[AccountLinkStore.DELETED_MESSAGE_PENDING_KEY] = true
        alsoStore(preferences)
    }
}

internal suspend fun AccountLinkStore.deletedMessagePending(): Boolean =
    dataStore.readOrEmpty()[AccountLinkStore.DELETED_MESSAGE_PENDING_KEY] == true

internal suspend fun AccountLinkStore.deletedMessageShown() {
    dataStore.edit { it.remove(AccountLinkStore.DELETED_MESSAGE_PENDING_KEY) }
}
