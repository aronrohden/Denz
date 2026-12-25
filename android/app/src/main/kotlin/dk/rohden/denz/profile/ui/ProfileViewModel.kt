package dk.rohden.denz.profile.ui

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.account.data.AccountDeletionRepository
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.ui.SignOutChoice
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.NameEdits
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.sync.data.SyncStatus
import dk.rohden.denz.sync.data.SyncStatusRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

internal interface ProfileUser {
    fun observe(): Flow<LocalUser?>

    suspend fun setDisplayName(displayName: String?)
}

@HiltViewModel
class ProfileViewModel private constructor(
    private val name: NameEdits,
    internal val account: ProfileAccount,
    private val sync: ProfileSync,
    private val observation: CoroutineScope? = null,
) : ViewModel() {
    internal constructor(
        user: ProfileUser,
        account: ProfileAccount,
        applicationScope: CoroutineScope,
        observationScope: CoroutineScope? = null,
        sync: ProfileSync = NoProfileSync,
    ) : this(
        NameEdits(LocalUserWriteQueue(applicationScope), user.observe(), user::setDisplayName),
        account,
        sync,
        observationScope,
    )

    internal constructor(edits: LocalUserEdits, account: ProfileAccount) : this(edits.name, account, NoProfileSync)

    @Inject
    constructor(
        edits: LocalUserEdits,
        accountRepository: AccountRepository,
        deletion: AccountDeletionRepository,
        syncStatus: SyncStatusRepository,
    ) : this(edits.name, RepositoryProfileAccount(accountRepository, deletion), RepositoryProfileSync(syncStatus))

    private val mutableUiState = MutableStateFlow(ProfileUiState(account = account.state.value))
    val uiState: StateFlow<ProfileUiState> = mutableUiState.asStateFlow()

    /** Apart from [uiState], so that its clock only ticks while the screen collects it. */
    val syncStatus: StateFlow<SyncStatus> = sync.status

    private val scope get() = observation ?: viewModelScope

    private val lock = Any()

    // The open sign-out dialog; kept here so that it survives rotation.
    private var signOutChoice: SignOutChoice? = null

    init {
        scope.launch { name.state.collect { publish() } }
        scope.launch { account.state.collect { publish() } }
        scope.launch { account.message.collect { publish() } }
    }

    fun saveDisplayName(input: String): DisplayNameResult {
        val result = validateDisplayName(input)
        if (result is DisplayNameResult.Accepted) {
            name.save(result.displayName)
            publish()
        }
        return result
    }

    fun signIn(activity: Activity) = account.signIn(activity)

    fun retry(activity: Activity) = account.retry(activity)

    fun signInToContinueDeletion(activity: Activity) = account.signInToContinueDeletion(activity)

    fun retrySync() {
        scope.launch { sync.tryAgain() }
    }

    /** Opens the dialog, with keeping the data selected every time. */
    fun askSignOut() = chooseSignOut(SignOutChoice.Keep)

    fun confirmSignOut() {
        val choice = synchronized(lock) { signOutChoice } ?: return
        chooseSignOut(null)
        account.signOut(removeData = choice == SignOutChoice.Remove)
    }

    /** Null closes the dialog. */
    fun chooseSignOut(choice: SignOutChoice?) {
        synchronized(lock) {
            signOutChoice = choice
            publish()
        }
    }

    private fun publish() {
        synchronized(lock) {
            val shown = name.state.value
            val state = account.state.value
            if (state !is AccountState.SignedIn && state !is AccountState.SignInAgain) signOutChoice = null
            mutableUiState.value =
                ProfileUiState(
                    shown.value,
                    avatarInitial(shown.value, Locale.getDefault()),
                    nameReady = shown.ready,
                    account = state,
                    message = account.message.value,
                    signOut = signOutChoice,
                )
        }
    }
}
