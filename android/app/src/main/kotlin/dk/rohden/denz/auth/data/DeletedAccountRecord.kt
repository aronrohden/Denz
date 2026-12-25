package dk.rohden.denz.auth.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit

/**
 * As [AccountLinkStore.signOutKeepingData] for a deleted account: in the same step the pending deletion ends and the
 * message that says so is recorded as not yet shown. Returns that message.
 */
internal suspend fun AccountLinkStore.finishDeletion(
    alsoStore: (MutablePreferences) -> Unit,
): AccountState.MessageKind {
    var message = AccountState.MessageKind.AccountDeleted
    dataStore.edit { preferences ->
        val elsewhere = preferences[AccountLinkStore.PENDING_DELETION_KEY] == AccountLinkStore.DELETED_ELSEWHERE
        val accountId = preferences[AccountLinkStore.ACCOUNT_ID_KEY]
        writeSignOut(preferences)
        if (accountId != null) preferences[AccountLinkStore.PREVIOUS_ACCOUNT_ID_KEY] = accountId
        preferences.remove(AccountLinkStore.PENDING_DELETION_KEY)
        if (elsewhere) {
            message = AccountState.MessageKind.DeletedElsewhere
            preferences[AccountLinkStore.ELSEWHERE_MESSAGE_PENDING_KEY] = true
        } else {
            preferences[AccountLinkStore.DELETED_MESSAGE_PENDING_KEY] = true
        }
        alsoStore(preferences)
    }
    return message
}

/** The message of a finished deletion that has not been shown yet. */
internal suspend fun AccountLinkStore.pendingDeletedMessage(): AccountState.MessageKind? {
    val preferences = dataStore.readOrEmpty()
    return when {
        preferences[AccountLinkStore.ELSEWHERE_MESSAGE_PENDING_KEY] == true -> AccountState.MessageKind.DeletedElsewhere
        preferences[AccountLinkStore.DELETED_MESSAGE_PENDING_KEY] == true -> AccountState.MessageKind.AccountDeleted
        else -> null
    }
}

internal suspend fun AccountLinkStore.deletedMessageShown() {
    dataStore.edit {
        it.remove(AccountLinkStore.DELETED_MESSAGE_PENDING_KEY)
        it.remove(AccountLinkStore.ELSEWHERE_MESSAGE_PENDING_KEY)
    }
}
