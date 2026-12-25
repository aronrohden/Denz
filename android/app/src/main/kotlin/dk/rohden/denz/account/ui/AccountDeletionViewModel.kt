package dk.rohden.denz.account.ui

import android.app.Activity
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.R
import dk.rohden.denz.account.data.AccountDeletionRepository
import dk.rohden.denz.account.data.LocalDataChoice
import dk.rohden.denz.auth.data.AccountDeletionAccess
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.designsystem.MessagePrompt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val CHOICE_KEY = "choice"
private const val ACKNOWLEDGED_KEY = "acknowledged"

@Immutable
data class AccountDeletionUiState(
    val email: String? = null,
    val choice: LocalDataChoice = LocalDataChoice.Keep,
    val acknowledged: Boolean = false,
    /** From the tap until the sign-in that confirms it has ended. */
    val confirming: Boolean = false,
    val message: MessagePrompt? = null,
    /** There is no account left to delete from here: the deletion has started. */
    val done: Boolean = false,
) {
    val canDelete: Boolean get() = acknowledged && !confirming
}

@HiltViewModel
class AccountDeletionViewModel internal constructor(
    private val account: AccountRepository,
    private val deletion: AccountDeletionRepository,
    private val network: NetworkMonitor,
    private val savedState: SavedStateHandle,
    private val observation: CoroutineScope?,
) : ViewModel() {
    @Inject
    constructor(
        account: AccountRepository,
        deletion: AccountDeletionRepository,
        network: NetworkMonitor,
        savedState: SavedStateHandle,
    ) : this(account, deletion, network, savedState, null)

    private val mutableUiState =
        MutableStateFlow(
            AccountDeletionUiState(
                choice = savedState[CHOICE_KEY] ?: LocalDataChoice.Keep,
                acknowledged = savedState[ACKNOWLEDGED_KEY] ?: false,
            ),
        )
    val uiState: StateFlow<AccountDeletionUiState> = mutableUiState.asStateFlow()

    private val scope get() = observation ?: viewModelScope

    private var messageId = 0L

    init {
        scope.launch { account.state.collect(::show) }
    }

    fun choose(choice: LocalDataChoice) {
        savedState[CHOICE_KEY] = choice
        mutableUiState.update { it.copy(choice = choice) }
    }

    fun acknowledge(acknowledged: Boolean) {
        savedState[ACKNOWLEDGED_KEY] = acknowledged
        mutableUiState.update { it.copy(acknowledged = acknowledged) }
    }

    fun messageHandled(id: Long) {
        mutableUiState.update { if (it.message?.id == id) it.copy(message = null) else it }
    }

    /** Asks for a new sign-in and, after it, starts the deletion. */
    fun delete(activity: Activity) {
        if (!mutableUiState
                .getAndUpdate {
                    it.copy(confirming = it.confirming || it.acknowledged, message = null)
                }.canDelete
        ) {
            return
        }
        scope.launch {
            try {
                confirmAndStart(activity)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                post(R.string.account_message_failed)
            } finally {
                mutableUiState.update { it.copy(confirming = false) }
            }
        }
    }

    private suspend fun confirmAndStart(activity: Activity) {
        if (!network.isOnline()) return post(R.string.account_deletion_offline)
        when (val outcome = account.deletion.reauthenticate(activity)) {
            is AccountDeletionAccess.Outcome.Confirmed -> {
                deletion.start(mutableUiState.value.choice, outcome.accountId)
            }

            AccountDeletionAccess.Outcome.Cancelled -> {}

            AccountDeletionAccess.Outcome.DifferentAccount -> {
                post(R.string.account_deletion_different_account)
            }

            AccountDeletionAccess.Outcome.Failed -> {
                post(R.string.account_message_failed)
            }
        }
    }

    private fun post(message: Int) {
        mutableUiState.update { it.copy(message = MessagePrompt(++messageId, message)) }
    }

    private fun show(state: AccountState) {
        mutableUiState.update {
            when (state) {
                is AccountState.SignedIn -> it.copy(email = state.username)
                is AccountState.SignInAgain -> it.copy(email = state.username)
                is AccountState.Deleting, AccountState.SignedOut -> it.copy(done = true)
                else -> it
            }
        }
    }
}
