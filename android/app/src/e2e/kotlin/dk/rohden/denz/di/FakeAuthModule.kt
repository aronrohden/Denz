package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.FakeAuthClient
import dk.rohden.denz.auth.data.FakeMeApi
import dk.rohden.denz.auth.data.MeApi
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
    fun provideMeApi(): MeApi = FakeMeApi()
}
