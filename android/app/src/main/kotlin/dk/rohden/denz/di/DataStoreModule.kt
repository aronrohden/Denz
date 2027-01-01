package dk.rohden.denz.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

private val Context.devicePreferences by preferencesDataStore(name = "device_preferences")

// State of this device, not settings, in its own file so that preferences are not rewritten with every change of it.
private val Context.deviceState by preferencesDataStore(
    name = "device_state",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

@Qualifier
annotation class DeviceState

@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {
    @Provides
    @Singleton
    fun provideDevicePreferences(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.devicePreferences

    @Provides
    @Singleton
    @DeviceState
    fun provideDeviceState(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.deviceState
}
