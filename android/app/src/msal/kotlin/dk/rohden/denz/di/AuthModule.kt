package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.MeApi
import dk.rohden.denz.auth.data.MsalAuthClient
import retrofit2.Retrofit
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
    fun provideMeApi(retrofit: Retrofit): MeApi = retrofit.create(MeApi::class.java)
}
