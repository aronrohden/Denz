package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.account.data.AccountDeletionApiFactory
import dk.rohden.denz.account.data.HttpAccountDeletionApiFactory
import dk.rohden.denz.auth.data.AccountApiFactory
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.HttpAccountApiFactory
import dk.rohden.denz.auth.data.MsalAuthClient
import dk.rohden.denz.sync.data.HttpSyncApiFactory
import dk.rohden.denz.sync.data.SyncApiFactory
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** The real sign-in and Denz API. The e2e build type has fakes instead. */
@Module
@InstallIn(SingletonComponent::class)
object AuthModule {
    @Provides
    @Singleton
    fun provideAuthClient(client: MsalAuthClient): AuthClient = client

    @Provides
    @Singleton
    fun provideAccountApiFactory(client: OkHttpClient): AccountApiFactory =
        HttpAccountApiFactory(client, BuildConfig.API_BASE_URL)

    @Provides
    @Singleton
    fun provideSyncApiFactory(
        client: OkHttpClient,
        account: AccountRepository,
    ): SyncApiFactory = HttpSyncApiFactory(client, account, BuildConfig.API_BASE_URL)

    @Provides
    @Singleton
    fun provideAccountDeletionApiFactory(
        client: OkHttpClient,
        account: AccountRepository,
    ): AccountDeletionApiFactory = HttpAccountDeletionApiFactory(client, account, BuildConfig.API_BASE_URL)
}
