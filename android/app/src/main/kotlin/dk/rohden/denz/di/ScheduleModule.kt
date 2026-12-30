package dk.rohden.denz.di

import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.schedule.ProcessScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.schedule.SystemScheduleZoneProvider
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.data.workout.WorkoutLoggingBridgeImpl
import dk.rohden.denz.schedule.ui.ScheduleActionHandler
import dk.rohden.denz.schedule.ui.ScheduleActions

@Module
@InstallIn(SingletonComponent::class)
abstract class ScheduleModule {
    @Binds
    abstract fun bindScheduleSource(repository: ScheduleRepository): ScheduleSource

    @BindsOptionalOf
    abstract fun optionalScheduleSource(): ScheduleSource

    @Binds
    abstract fun bindScheduleActionHandler(actions: ScheduleActions): ScheduleActionHandler

    @BindsOptionalOf
    abstract fun optionalScheduleActionHandler(): ScheduleActionHandler

    @Binds
    abstract fun bindWorkoutLoggingBridge(bridge: WorkoutLoggingBridgeImpl): WorkoutLoggingBridge

    @Binds
    abstract fun bindScheduleZoneProvider(provider: SystemScheduleZoneProvider): ScheduleZoneProvider

    @Binds
    abstract fun bindScheduleResumeEvents(provider: ProcessScheduleResumeEvents): ScheduleResumeEvents
}
