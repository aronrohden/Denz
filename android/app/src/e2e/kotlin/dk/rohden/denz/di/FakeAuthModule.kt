package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.auth.data.AccountApiFactory
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.FakeAccountApiFactory
import dk.rohden.denz.auth.data.FakeAuthClient
import dk.rohden.denz.sync.data.FakeSyncApiFactory
import dk.rohden.denz.sync.data.SyncApiFactory
import javax.inject.Singleton

/** The sign-in and Denz API of the e2e build type, in place of AuthModule. */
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
    fun provideSyncApiFactory(): SyncApiFactory = FakeSyncApiFactory()
}
