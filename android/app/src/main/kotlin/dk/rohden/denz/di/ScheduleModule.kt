package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.schedule.NoWorkoutLogging
import dk.rohden.denz.data.schedule.ProcessScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.schedule.SystemScheduleZoneProvider
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge

@Module
@InstallIn(SingletonComponent::class)
abstract class ScheduleModule {
    @Binds
    abstract fun bindScheduleSource(repository: ScheduleRepository): ScheduleSource

    @Binds
    abstract fun bindWorkoutLoggingBridge(noWorkoutLogging: NoWorkoutLogging): WorkoutLoggingBridge

    @Binds
    abstract fun bindScheduleZoneProvider(provider: SystemScheduleZoneProvider): ScheduleZoneProvider

    @Binds
    abstract fun bindScheduleResumeEvents(provider: ProcessScheduleResumeEvents): ScheduleResumeEvents
}
