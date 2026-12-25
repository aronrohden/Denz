package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.account.data.AccountDeletionApiFactory
import dk.rohden.denz.account.data.FakeAccountDeletionApiFactory
import dk.rohden.denz.auth.data.AccountApiFactory
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.FakeAccountApiFactory
import dk.rohden.denz.auth.data.FakeAuthClient
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.sync.data.FakeSyncApi
import dk.rohden.denz.sync.data.SyncApiFactory
import java.time.Clock
import javax.inject.Singleton

/** The sign-in and Denz API of the e2e and benchmark build types, in place of AuthModule. */
@Module
@InstallIn(SingletonComponent::class)
object FakeAuthModule {
    @Provides
    @Singleton
    fun provideAuthClient(client: FakeAuthClient): AuthClient = client

    @Provides
    @Singleton
    fun provideAccountApiFactory(): AccountApiFactory = FakeAccountApiFactory()

    @Provides
    @Singleton
    fun provideSyncApiFactory(
        account: AccountRepository,
        networkMonitor: NetworkMonitor,
        clock: Clock,
    ): SyncApiFactory = SyncApiFactory { FakeSyncApi(account, it, networkMonitor, clock) }

    @Provides
    @Singleton
    fun provideAccountDeletionApiFactory(): AccountDeletionApiFactory = FakeAccountDeletionApiFactory()
}
