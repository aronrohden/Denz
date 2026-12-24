package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.network.ConnectivityNetworkMonitor
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.data.network.denzHttpClient
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideHttpClient(): OkHttpClient = denzHttpClient()

    @Provides
    fun provideNetworkMonitor(monitor: ConnectivityNetworkMonitor): NetworkMonitor = monitor
}
