package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.data.network.ConnectivityNetworkMonitor
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.data.network.denzHttpClient
import dk.rohden.denz.data.network.denzRetrofit
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideHttpClient(): OkHttpClient = denzHttpClient()

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient): Retrofit = denzRetrofit(BuildConfig.API_BASE_URL, client)

    @Provides
    fun provideNetworkMonitor(monitor: ConnectivityNetworkMonitor): NetworkMonitor = monitor
}
