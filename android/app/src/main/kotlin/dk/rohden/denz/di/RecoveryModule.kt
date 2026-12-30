package dk.rohden.denz.di

import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.data.schedule.ScheduleProjectedSessionsSource

@Module
@InstallIn(SingletonComponent::class)
abstract class RecoveryModule {
    @Binds
    abstract fun bindProjectedSessionsSource(source: ScheduleProjectedSessionsSource): ProjectedSessionsSource

    @BindsOptionalOf
    abstract fun projectedSessionsSource(): ProjectedSessionsSource
}
