package dk.rohden.denz.di

import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.recovery.ProjectedSessionsSource

@Module
@InstallIn(SingletonComponent::class)
abstract class RecoveryModule {
    @BindsOptionalOf
    abstract fun projectedSessionsSource(): ProjectedSessionsSource
}
