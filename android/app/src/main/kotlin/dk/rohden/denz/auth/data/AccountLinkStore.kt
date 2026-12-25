package dk.rohden.denz.auth.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.data.user.LocalDataWiper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Clock
import javax.inject.Inject

class AccountLink(
    val accountId: String,
    val username: String?,
    /** When the account signed in, in epoch milliseconds. Null for a link stored before this was recorded. */
    val signedInAt: Long?,
)

/** Which account this device is linked to. Per-device state in the device preferences, never synced. */
class AccountLinkStore internal constructor(
    internal val dataStore: DataStore<Preferences>,
    private val tenantId: String,
    private val clock: Clock,
) {
    @Inject
    constructor(dataStore: DataStore<Preferences>, clock: Clock) : this(dataStore, BuildConfig.TENANT_ID, clock)

    /** Null when signed out, also when the stored link belongs to another tenant. */
    suspend fun link(): AccountLink? = dataStore.readOrEmpty().linkOf(tenantId)

    /** As [link], but throws when the store cannot be read, instead of looking signed out. */
    suspend fun linkOrThrow(): AccountLink? = dataStore.data.first().linkOf(tenantId)

    /** The link and the record of a pending removal from one read. Throws when the store cannot be read. */
    suspend fun syncAccount(): AccountRepository.SyncAccount {
        val preferences = dataStore.data.first()
        val link = preferences.linkOf(tenantId)
        return when {
            preferences[PENDING_DELETION_KEY] != null -> AccountRepository.SyncAccount.DeletionPending
            link == null -> AccountRepository.SyncAccount.SignedOut
            preferences[LocalDataWiper.REMOVAL_PENDING_KEY] == true -> AccountRepository.SyncAccount.RemovalPending
            else -> AccountRepository.SyncAccount.Linked(link.accountId, link.signedInAt)
        }
    }

    /** Whether a deletion of the account has started. */
    val deletionPending: Flow<Boolean> = dataStore.dataOrEmpty().map { it[PENDING_DELETION_KEY] != null }

    /**
     * The account the local data was last used with, when that account signed out and kept it. Throws when the store
     * cannot be read: without the answer another account would get the data without a question.
     */
    suspend fun previousAccountId(): String? = dataStore.data.first()[PREVIOUS_ACCOUNT_ID_KEY]

    suspend fun tokenCleanupPending(): Boolean = dataStore.readOrEmpty()[TOKEN_CLEANUP_PENDING_KEY] == true

    /** Whether the sign-in component may hold an account that Denz does not use. */
    suspend fun setTokenCleanupPending(pending: Boolean) {
        dataStore.edit {
            if (pending) it[TOKEN_CLEANUP_PENDING_KEY] = true else it.remove(TOKEN_CLEANUP_PENDING_KEY)
        }
    }

    suspend fun save(account: AuthAccount) {
        dataStore.edit { writeLink(it, account) }
    }

    /** Stores [account] again only if it is still linked, in one step, so that a sign-out is never undone. */
    suspend fun saveIfLinked(account: AuthAccount): Boolean {
        var linked = false
        dataStore.edit { preferences ->
            linked = preferences.linkOf(tenantId)?.accountId == account.objectId
            if (linked) writeLink(preferences, account)
        }
        return linked
    }

    fun writeLink(
        preferences: MutablePreferences,
        account: AuthAccount,
    ) {
        preferences[ACCOUNT_ID_KEY] = account.objectId
        preferences[TENANT_ID_KEY] = account.tenantId
        preferences[SIGNED_IN_AT_KEY] = clock.millis()
        val username = account.username
        if (username == null) preferences.remove(USERNAME_KEY) else preferences[USERNAME_KEY] = username
        preferences.remove(PREVIOUS_ACCOUNT_ID_KEY)
        preferences.remove(TOKEN_CLEANUP_PENDING_KEY)
        preferences.remove(DELETED_MESSAGE_PENDING_KEY)
        preferences.remove(ELSEWHERE_MESSAGE_PENDING_KEY)
    }

    /** Remembers the account, so that the same one can return to the kept data without a question. */
    suspend fun signOutKeepingData() {
        dataStore.edit { preferences ->
            val accountId = preferences[ACCOUNT_ID_KEY]
            writeSignOut(preferences)
            if (accountId != null) preferences[PREVIOUS_ACCOUNT_ID_KEY] = accountId
        }
    }

    /** Unlinks without remembering the account, and leaves its tokens to be removed. */
    fun writeSignOut(preferences: MutablePreferences) {
        preferences.remove(ACCOUNT_ID_KEY)
        preferences.remove(TENANT_ID_KEY)
        preferences.remove(USERNAME_KEY)
        preferences.remove(SIGNED_IN_AT_KEY)
        preferences.remove(PREVIOUS_ACCOUNT_ID_KEY)
        preferences[TOKEN_CLEANUP_PENDING_KEY] = true
    }

    internal companion object {
        val ACCOUNT_ID_KEY = stringPreferencesKey("account_id")
        val TENANT_ID_KEY = stringPreferencesKey("account_tenant_id")
        val USERNAME_KEY = stringPreferencesKey("account_username")
        val SIGNED_IN_AT_KEY = longPreferencesKey("account_signed_in_at")
        val PREVIOUS_ACCOUNT_ID_KEY = stringPreferencesKey("previous_account_id")
        val TOKEN_CLEANUP_PENDING_KEY = booleanPreferencesKey("token_cleanup_pending")

        /** Set from the start of an account deletion to its end; the value says what happens to the local data. */
        val PENDING_DELETION_KEY = stringPreferencesKey("pending_account_deletion")

        val DELETED_MESSAGE_PENDING_KEY = booleanPreferencesKey("account_deleted_message_pending")

        /** The value of [PENDING_DELETION_KEY] for a deletion made elsewhere; the local data is kept. */
        const val DELETED_ELSEWHERE = "elsewhere"

        val ELSEWHERE_MESSAGE_PENDING_KEY = booleanPreferencesKey("account_deleted_elsewhere_message_pending")
    }
}

internal fun Preferences.linkOf(tenantId: String): AccountLink? {
    val accountId = this[AccountLinkStore.ACCOUNT_ID_KEY]
    if (accountId == null || this[AccountLinkStore.TENANT_ID_KEY] != tenantId) return null
    return AccountLink(accountId, this[AccountLinkStore.USERNAME_KEY], this[AccountLinkStore.SIGNED_IN_AT_KEY])
}

internal suspend fun DataStore<Preferences>.readOrEmpty(): Preferences = dataOrEmpty().first()

private fun DataStore<Preferences>.dataOrEmpty(): Flow<Preferences> =
    data.catch { exception ->
        if (exception is IOException) emit(emptyPreferences()) else throw exception
    }
