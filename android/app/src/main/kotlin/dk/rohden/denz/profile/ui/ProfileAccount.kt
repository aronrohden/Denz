package dk.rohden.denz.profile.ui

import android.app.Activity
import dk.rohden.denz.account.data.AccountDeletionRepository
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import kotlinx.coroutines.flow.StateFlow

internal interface ProfileAccount {
    val state: StateFlow<AccountState>
    val message: StateFlow<AccountState.Message?>

    fun signIn(activity: Activity)

    fun retry(activity: Activity)

    fun messageHandled(id: Long)

    fun useCloudData()

    fun useWithThisAccount()

    fun staySignedOut()

    fun signOut(removeData: Boolean)

    fun profileShown()

    fun signInToContinueDeletion(activity: Activity)

    fun retryDeletion()
}

internal class RepositoryProfileAccount(
    private val repository: AccountRepository,
    private val deletion: AccountDeletionRepository,
) : ProfileAccount {
    override val state = repository.state
    override val message = repository.message

    override fun signIn(activity: Activity) = repository.signIn(activity)

    override fun retry(activity: Activity) = repository.retry(activity)

    override fun messageHandled(id: Long) = repository.messageHandled(id)

    override fun useCloudData() = repository.useCloudData()

    override fun useWithThisAccount() = repository.useWithThisAccount()

    override fun staySignedOut() = repository.staySignedOut()

    override fun signOut(removeData: Boolean) = repository.signOut(removeData)

    override fun profileShown() {
        repository.profileShown()
    }

    override fun signInToContinueDeletion(activity: Activity) = deletion.signInToContinue(activity)

    override fun retryDeletion() = deletion.tryAgain()
}
