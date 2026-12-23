package dk.rohden.denz.profile.ui

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.NameEdits
import dk.rohden.denz.data.user.validateDisplayName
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
    private val account: ProfileAccount,
    observationScope: CoroutineScope? = null,
) : ViewModel() {
    internal constructor(
        user: ProfileUser,
        account: ProfileAccount,
        applicationScope: CoroutineScope,
        observationScope: CoroutineScope? = null,
    ) : this(
        NameEdits(LocalUserWriteQueue(applicationScope), user.observe(), user::setDisplayName),
        account,
        observationScope,
    )

    internal constructor(edits: LocalUserEdits, account: ProfileAccount) : this(edits.name, account)

    @Inject
    constructor(edits: LocalUserEdits, accountRepository: AccountRepository) :
        this(edits, RepositoryProfileAccount(accountRepository))

    private val mutableUiState = MutableStateFlow(ProfileUiState(account = account.state.value))
    val uiState: StateFlow<ProfileUiState> = mutableUiState.asStateFlow()

    private val lock = Any()

    init {
        val scope = observationScope ?: viewModelScope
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

    fun messageHandled(id: Long) = account.messageHandled(id)

    fun useCloudData() = account.useCloudData()

    fun useWithThisAccount() = account.useWithThisAccount()

    fun staySignedOut() = account.staySignedOut()

    private fun publish() {
        synchronized(lock) {
            val shown = name.state.value
            mutableUiState.value =
                ProfileUiState(
                    shown.value,
                    avatarInitial(shown.value, Locale.getDefault()),
                    nameReady = shown.ready,
                    account = account.state.value,
                    message = account.message.value,
                )
        }
    }
}
