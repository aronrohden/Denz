package dk.rohden.denz.testing

import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.account.data.AccountDeletionRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.sync.data.SyncScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** The real deletion over the fixture's account and storage. */
internal fun AccountFixture.deletion() =
    AccountDeletionRepository(
        ApplicationProvider.getApplicationContext(),
        dataStore,
        repository,
        SyncScheduler(ApplicationProvider.getApplicationContext()),
        scope,
    )

/** Through the real sign-in, to an account without cloud data on a device without local data. */
internal fun AccountFixture.signInToDelete() {
    repository.signIn(activity)
    runBlocking { repository.state.first { it is AccountState.SignedIn } }
}
